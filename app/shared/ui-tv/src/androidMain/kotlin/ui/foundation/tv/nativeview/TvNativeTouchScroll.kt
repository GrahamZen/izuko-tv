/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.PointF
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.AnimationUtils
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import android.widget.EdgeEffect
import androidx.recyclerview.widget.RecyclerView
import me.him188.ani.app.ui.foundation.tv.TvRowStops
import me.him188.ani.app.ui.foundation.tv.TvTouchScrollPhysics
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * 原生列表 (海报墙、横排卡片行、网格页、查看全部、菜单里的长列表…) 的触屏滚动手感, 与 iPad 上的 Compose 列表同一套 (数见 [TvTouchScrollPhysics]):
 * - 甩出去按 iOS 的减速曲线滚, 松手太慢不甩: 交给 RecyclerView 自己的平滑滚动 (按给的插值器与时长), 滚动状态照常是「拖 → 惯性 → 停」,
 *   停稳后的逻辑都不用改.
 * - 拉过头: 橡皮筋, 内容跟着手指挪一截, 往回拖先收这一截; 松手照速度弹回 (朝里甩得够快时越过边界接着甩内容).
 * - 甩到头: 到头那一帧停下, 带着那一刻的速度冲出去一点再弹回.
 * - 起点那头可以有一档停靠位 (探索页拉出大图, 见 [install] 的 startDetent): 过了它还拉得动 (橡皮筋), 松手落在它上面停住, 往回拖先收回.
 * - 横排卡片行 (见 [install] 的 stops) 不照减速滑: 松手按手速落到一张卡的左缘贴着行首的位置 ([TvTouchScrollPhysics.rowLanding]).
 * - 横排列表锁方向: 行停着时一下手势横着的多就整个归这一行 (拉到头也不交给外面竖着滚的列表), 竖着的多才交出去; 行还在动 (落位、甩、弹) 时
 *   按下去整个手势都归这一行.
 *
 * 只在 [enabled] 时起作用 (TV 根部按平板模式给). 电视上没有手指拖动与甩动, 这几条路本来也走不到, 另外关着时一律交回系统默认.
 * 回弹默认画在动画矩阵上 (View.setAnimationMatrix, 安卓 10 起): 列表自己的位移被页面拿去做 hero 上移、换页滑动, 叠在上面互不干扰; 更老的系统只换减速、
 * 不回弹. 动画矩阵只是画面 (点击与框的位置不跟着走), 要停在停靠位上的列表由调用方自己挪 (install 的 place).
 */
object TvNativeTouchScroll {
    /** 平板模式: TV 根部按 LocalTvTouchInputEnabled 设. */
    @Volatile
    var enabled: Boolean = false

    /**
     * 给 [list] 装上 (建列表时调一次, 放在列表自己设完 overScrollMode 之后): 平板模式下把拉过头打开 —— 有的列表为了不要安卓的拉伸效果关掉了它,
     * 关着的话系统根本不报拉过头.
     *
     * @param startDetent 起点那头的停靠位 (px, 内容挪的量; 0 = 没有, 每次用时现取): 停靠位以内跟手、过了照橡皮筋, 松手按落点预估吸到停靠位 (停在那里) 或回 0,
     * 停在那里时往回拖先收回它 (见 [TvTouchScrollPhysics.detentSettle]).
     * @param place 给了就由调用方按拉过头的量 (px, 橡皮筋之后; 起点那头拉开为正, 回到 0 也报) 挪列表与跟着动的东西 (真挪, 点击与框的位置跟着走;
     * 停在停靠位上要这样). 没给时画在列表的动画矩阵上 (只是画面, 安卓 10 起).
     * @param stops 横排卡片行此刻的停位 (每次松手时现取; null = 还没排出来): 给了就松手落位, 不照减速滑.
     */
    internal fun install(
        list: RecyclerView,
        startDetent: (() -> Float)? = null,
        stops: (() -> TvRowStops?)? = null,
        place: ((Float) -> Unit)? = null,
    ): TvNativeTouchScrollHandle {
        if (enabled) list.overScrollMode = View.OVER_SCROLL_ALWAYS
        val physics = ListPhysics(list, startDetent, stops, place)
        list.onFlingListener = physics
        list.edgeEffectFactory = physics.edges
        list.addOnScrollListener(physics.watcher)
        list.addOnItemTouchListener(physics.touches)
        return physics
    }
}

/** 装好的一个列表 (见 [TvNativeTouchScroll.install]): 起点那头停靠位的状态与收回. */
internal interface TvNativeTouchScrollHandle {
    /** 停在起点那头的停靠位上 (不在弹). */
    val restingOnStartDetent: Boolean

    /** 起点那头拉开着 (停在停靠位或半路) 就弹回 0. */
    fun collapseStart()

    /** 当场停到起点那头的停靠位上, 不弹 (返回本页时恢复大图状态); 此刻没有停靠位就不动. */
    fun restOnStartDetent()

    /**
     * 横排卡片行 (装时给了 stops) 停着、停在两个停位之间时从静止落到最近的停位; 手指按着时等抬起再落. 等这一下事件 / 滚动回调派发完再看.
     */
    fun landBetweenStops()
}

/** 一个列表上的甩动与拉过头; [startDetent] / [stops] / [place] 见 [TvNativeTouchScroll.install]. */
private class ListPhysics(
    private val list: RecyclerView,
    private val startDetent: (() -> Float)?,
    private val stops: (() -> TvRowStops?)?,
    private val place: ((Float) -> Unit)?,
) : RecyclerView.OnFlingListener(), TvNativeTouchScrollHandle {
    /** 横着滚的列表. 多列的 VerticalGridView 横向也报能滚 (leanback), 能竖着滚的一律按竖向算. */
    private val horizontal: Boolean
        get() = list.layoutManager?.let { !it.canScrollVertically() && it.canScrollHorizontally() } == true

    private val minFlingVelocity: Float
        get() = TvTouchScrollPhysics.MIN_FLING_VELOCITY_DP * list.resources.displayMetrics.density

    /** 正在照 iOS 减速甩的那一下. */
    private var fling: Fling? = null

    /** 手指按下的次数: 甩动半路停下时据此分辨是手指接住还是到头了. */
    private var touchDowns = 0

    /**
     * 这一下按下时内容停在起点那头的停靠位上, 或者快弹到位了 ([Edges.nearlySettled]): 按下那一刻 EdgeEffect 报没拉着 (见 [Edge.getDistance]) ——
     * 不然 RecyclerView 按下就把手势当成「接住拉过头的动画」整个拦下, 里面的卡片点不到. 手指一动就恢复, 往回拖照常先收拉过头的那截.
     */
    private var passDown = false

    private val startDetentPx: Float get() = startDetent?.invoke()?.coerceAtLeast(0f) ?: 0f

    override val restingOnStartDetent: Boolean get() = edges.restingOnStartDetent

    override fun collapseStart() = edges.collapseStart()

    override fun restOnStartDetent() = edges.restOnStartDetent()

    override fun landBetweenStops() {
        if (stops != null) list.post(landFromRest)
    }

    /**
     * 一下甩动. 平滑滚动 (OverScroller 的 startScroll) 每帧滚到「时长内的比例 × 总距离」, 时间取动画时钟 —— 这里按同样的算法得出它这一帧要滚到哪
     * ([requested]), 与实际滚了多少 ([travelled]) 一比就知道到头时没滚完多少.
     */
    private class Fling(val velocity: Float, val startMillis: Long) {
        val durationMillis: Int = (TvTouchScrollPhysics.flingNanos(velocity) / 1_000_000L).toInt()

        /** 时长走完时曲线上的距离 (比减速曲线的终点只差不到半像素). */
        private val curveDistance = TvTouchScrollPhysics.flingTravelled(velocity, durationMillis * 1_000_000L)

        val distance: Int = curveDistance.roundToInt()

        val interpolator = Interpolator { u ->
            if (u >= 1f) 1f else TvTouchScrollPhysics.flingTravelled(velocity, (u * durationMillis * 1_000_000L).toLong()) / curveDistance
        }

        /** 已经滚了多远 (px, 带符号, 来自 onScrolled). */
        var travelled = 0

        /** 上一次 onScrolled 时的动画时钟. */
        var lastScrolledMillis = Long.MIN_VALUE

        fun finishedAt(millis: Long): Boolean = millis - startMillis >= durationMillis

        /** 平滑滚动在动画时钟 [millis] 这一帧要滚到哪 (px, 带符号; 同 OverScroller 的 SCROLL_MODE). */
        fun requested(millis: Long): Int {
            val elapsed = millis - startMillis
            if (elapsed >= durationMillis) return distance
            return Math.round(interpolator.getInterpolation(elapsed.toFloat() / durationMillis) * distance)
        }

        /** 动画时钟 [millis] 时的速度 (px/s, 带符号). */
        fun velocityAt(millis: Long): Float =
            TvTouchScrollPhysics.flingVelocityAt(velocity, (millis - startMillis).coerceAtLeast(0) * 1_000_000L) * (distance / curveDistance)
    }

    override fun onFling(velocityX: Int, velocityY: Int): Boolean {
        if (!TvNativeTouchScroll.enabled) return false
        val v = (if (horizontal) velocityX else velocityY).toFloat()
        // 拉着松手: 安卓 12 起系统先交给拉开的那一头 (Edge.onAbsorb), 更早的系统走到这里
        val pulledSign = edges.pulledSign()
        if (pulledSign != 0f) {
            edges.releaseWithVelocity(pulledSign, -pulledSign * v)
            list.stopScroll()
            return true
        }
        // 横排卡片行落位 (落点预估出了两头才照常甩); 不够快不甩, 当场停 (返回 true 免得系统照它的曲线甩)
        if (!land(v) && !startFling(v)) list.stopScroll()
        return true
    }

    /**
     * 横排卡片行 ([stops]) 以 [velocity] (px/s, 列表滚动方向为正; 松手太慢系统不报甩动时为 0) 落位: 平滑滚动按落位曲线
     * ([TvTouchScrollPhysics.rowLandingSpec]) 滚到停位. 不是横排卡片行、还没排出来、落点预估出了两头 (照常甩) 时返回 false.
     */
    private fun land(velocity: Float): Boolean {
        val stops = stops?.invoke() ?: return false
        val distance = TvTouchScrollPhysics.rowLanding(velocity, stops, minFlingVelocity) ?: return false
        val px = distance.roundToInt()
        if (px == 0) {
            list.stopScroll()
            return true
        }
        val spec = TvTouchScrollPhysics.rowLandingSpec
        val nanos = spec.getDurationNanos(0f, px.toFloat(), velocity)
        val interpolator = Interpolator { u ->
            if (u >= 1f) 1f else spec.getValueFromNanos((u * nanos).toLong(), 0f, px.toFloat(), velocity) / px
        }
        list.smoothScrollBy(if (horizontal) px else 0, if (horizontal) 0 else px, interpolator, (nanos / 1_000_000L).toInt().coerceAtLeast(1))
        return true
    }

    /** 以 [velocity] (px/s, 列表滚动方向为正) 甩出去; 不够快时不甩, 返回 false. */
    private fun startFling(velocity: Float): Boolean {
        if (abs(velocity) < minFlingVelocity) return false
        val f = Fling(velocity, AnimationUtils.currentAnimationTimeMillis())
        if (f.distance == 0 || f.durationMillis <= 0) return false
        fling = f
        list.smoothScrollBy(if (horizontal) f.distance else 0, if (horizontal) 0 else f.distance, f.interpolator, f.durationMillis)
        return true
    }

    /**
     * 拉过头松手、弹回时越过边界: 剩下的速度 (px/s, 列表滚动方向为正) 接着甩内容. 经 RecyclerView.fling 走 (列表自己的 fling 覆写照常记成手指甩的),
     * 再回到 [onFling].
     */
    fun continueFling(velocity: Float) {
        if (abs(velocity) < minFlingVelocity) return
        val v = velocity.roundToInt()
        list.fling(if (horizontal) v else 0, if (horizontal) 0 else v)
    }

    /** 甩动半路停下了 (到头): 带着那一刻的速度冲出去, 从这一帧没滚完的那截起步. */
    private fun bounceAtEdge(f: Fling, millis: Long) {
        val requested = f.requested(millis)
        val short = (requested - f.travelled).toFloat()
        val unconsumed = if (sign(short) == sign(f.velocity)) short else 0f
        edges.bounce(f.velocityAt(millis), unconsumed)
    }

    /** 上一次自己滚 (落位、甩) 停下的时刻 (SystemClock.uptimeMillis; 走完或被停住都算), 见 [movingAt]. */
    private var settledAtMillis = Long.MIN_VALUE

    /**
     * 按下 (事件时刻 [eventMillis]) 时列表还在动: 在自己滚、在弹, 或者是这一下按下才停住的 (列表的 onInterceptTouchEvent 先停住再交给
     * 这里, 见 stopScrollOnTouchDown).
     */
    private fun movingAt(eventMillis: Long): Boolean =
        list.scrollState == RecyclerView.SCROLL_STATE_SETTLING || settledAtMillis >= eventMillis || edges.animating

    val watcher = object : RecyclerView.OnScrollListener() {
        private var state = RecyclerView.SCROLL_STATE_IDLE

        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            val f = fling ?: return
            f.travelled += if (horizontal) dx else dy
            f.lastScrolledMillis = AnimationUtils.currentAnimationTimeMillis()
        }

        /**
         * 甩动没到时长就停了: 平滑滚动只在滚不动时自己停 (RecyclerView 在那一帧滚完后当场转停), 与这一帧的 onScrolled 同一个动画时钟 —— 那就是到头了.
         * 到头那一帧正好一点都没滚 (上一帧刚好停在边上) 时没有 onScrolled, 与手指按下接住分不清: 等这一下触摸事件派发完再看有没有按下.
         */
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (state == RecyclerView.SCROLL_STATE_SETTLING && newState != RecyclerView.SCROLL_STATE_SETTLING) settledAtMillis = SystemClock.uptimeMillis()
            state = newState
            if (newState == RecyclerView.SCROLL_STATE_SETTLING) return
            val f = fling ?: return
            fling = null
            if (newState != RecyclerView.SCROLL_STATE_IDLE) return
            val now = AnimationUtils.currentAnimationTimeMillis()
            if (f.finishedAt(now)) return
            if (f.lastScrolledMillis == now) {
                bounceAtEdge(f, now)
                return
            }
            val downs = touchDowns
            list.post {
                if (touchDowns == downs && fling == null && list.scrollState == RecyclerView.SCROLL_STATE_IDLE && !edges.animating) {
                    bounceAtEdge(f, now)
                }
            }
        }
    }

    /**
     * 横排列表的方向锁 (横排卡片行在竖着滚的页面里). 按下时行还在动 ([movingAt]: 落位、甩、弹) —— 这一下整个归这一行, 当场拦住外面
     * (同系统列表的「按住接住」; 行停得快, 见 [land]). 行停着: 手指挪过触摸阈值时横着的多 (含相等) 这一下就整个归这一行, 拉到头 (橡皮筋)
     * 也不放; 竖着的多什么都不做, 外面竖着滚的页面照它自己的阈值接走. 不锁的话 RecyclerView 要真滚动了才拦外面, 行首往右、行尾往左拉时滚不动,
     * 手指带一点竖向外面就把手势抢走. 只拦不放 (不先拦再放): 外面是 Compose (AndroidView) 时, 拦着的途中放开的那一下整个手势被取消
     * (PointerInteropFilter 把自己在 Initial 阶段吃掉的事件当成 Compose 抢走了), 竖着滑页面不动.
     */
    private var lockFrom: PointF? = null

    val touches = object : RecyclerView.SimpleOnItemTouchListener() {
        override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    stopSlowFling()
                    touchDowns++
                    fingerDown = true
                    restLandedFrom = Float.NaN
                    passDown = edges.restingOnStartDetent || edges.nearlySettled
                    lockFrom = null
                    if (TvNativeTouchScroll.enabled && horizontal) {
                        if (movingAt(e.eventTime)) list.parent?.requestDisallowInterceptTouchEvent(true) else lockFrom = PointF(e.rawX, e.rawY)
                    }
                }

                MotionEvent.ACTION_MOVE -> {
                    passDown = false
                    lockFrom?.let { from -> decideAxis(from, e) }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    fingerDown = false
                    passDown = false
                    // 松手太慢系统不报甩动、按住接住了还在落位的行、手势被外面接走: 停在两个停位之间
                    landBetweenStops()
                }

                else -> passDown = false
            }
            return false
        }
    }

    /**
     * 按下时还在甩、滑得慢 ([TvTouchScrollPhysics.tapPassesScroll]): 先停住, 这一下照常交给里面的那一项 (RecyclerView 不管多慢都当成接住).
     * 有自己一套按下规矩的列表 (见 stopScrollOnTouchDown) 走到这里时已经停住了.
     */
    private fun stopSlowFling() {
        val f = fling ?: return
        val dp = f.velocityAt(AnimationUtils.currentAnimationTimeMillis()) / list.resources.displayMetrics.density
        if (!TvTouchScrollPhysics.tapPassesScroll(dp)) return
        fling = null
        list.stopScroll()
    }

    /** 手指按在列表上 (按下到抬起 / 取消). */
    private var fingerDown = false

    /** 上一次从静止落位时的位置 (停位的 [TvRowStops.min], 即离第一张贴着停靠线多远); 手指按下就清掉. */
    private var restLandedFrom = Float.NaN

    /**
     * 见 [landBetweenStops]: 推迟到这一下派发完 —— 系统处理抬起时才报甩动 (那时就落位了)、松开拉过头. 上一次就是从这里落的 (落位没走动:
     * 算出来的尽头比列表实际滚得到的远一点) 不再落, 免得每停一次又滚一次.
     */
    private val landFromRest = Runnable {
        if (!TvNativeTouchScroll.enabled || fingerDown || list.scrollState != RecyclerView.SCROLL_STATE_IDLE || edges.animating) return@Runnable
        val at = stops?.invoke()?.min ?: return@Runnable
        if (at == restLandedFrom) return@Runnable
        restLandedFrom = at
        land(0f)
    }

    /** 手指从 [from] 挪过触摸阈值时定这一下归谁 (见 [lockFrom]). */
    private fun decideAxis(from: PointF, e: MotionEvent) {
        val dx = abs(e.rawX - from.x)
        val dy = abs(e.rawY - from.y)
        if (maxOf(dx, dy) <= ViewConfiguration.get(list.context).scaledTouchSlop) return
        lockFrom = null
        if (dx >= dy) list.parent?.requestDisallowInterceptTouchEvent(true)
    }

    val edges = Edges()

    /**
     * 拉过头 (橡皮筋) 与弹回. RecyclerView 按四个方向各要一个 EdgeEffect, 这里给的都画不出东西 (不要安卓的拉伸 / 光晕), 只记手指拉过头多少,
     * 内容按它挪 ([place]). [pull] = 手指拉过头多少 (未经橡皮筋): 起点那头 (左 / 上) 为正、终点那头为负. 弹簧推的是它.
     * 起点那头有停靠位 ([startDetentPx]) 时停靠位以内跟手、过了停靠位照橡皮筋 ([TvTouchScrollPhysics.detentOffset]), 松手按落点预估吸到停靠位或回 0.
     */
    inner class Edges : RecyclerView.EdgeEffectFactory() {
        private var pull = 0f
        private var spring: ValueAnimator? = null

        /** 正在弹的弹簧要停在哪、此刻的速度 (px/s), 都按 [pull] 算. */
        private var springTarget = 0f
        private var springVelocity = 0f
        private val matrix = Matrix()

        val dimension: Float get() = (if (horizontal) list.width else list.height).toFloat()

        override fun createEdgeEffect(view: RecyclerView, direction: Int): EdgeEffect {
            if (!TvNativeTouchScroll.enabled) return super.createEdgeEffect(view, direction)
            val start = direction == DIRECTION_LEFT || direction == DIRECTION_TOP
            val alongScroll = (direction == DIRECTION_LEFT || direction == DIRECTION_RIGHT) == horizontal
            return Edge(view, if (start) 1f else -1f, alongScroll)
        }

        /** 拉开的是哪头: 1 起点那头、−1 终点那头、0 没拉. */
        fun pulledSign(): Float = sign(pull)

        /** 这一头的拉出量 (px, ≥ 0). */
        fun pulled(sign: Float): Float = (pull * sign).coerceAtLeast(0f)

        /**
         * 起点那头这一下拉开时定下的停靠位 (px): 从 0 拉开的那一刻取 [startDetentPx], 回到 0 之前不变 —— 拉着的途中页面换了能不能停靠
         * (如 hero 态退回轮播的那段过渡刚走完), 同一截拉开的量不会突然换一种算法 (内容当场跳一下). 甩到头冲出去的那下为 0, 手指接住它时重取
         * (见 [latchStartDetent]).
         */
        private var latchedDetent = 0f

        /** 此刻起作用的停靠位: 拉开着用定下的那个, 没拉着照页面现在给的. */
        private val detent: Float get() = if (pull > 0f) latchedDetent else startDetentPx

        /** 内容此刻挪了多少 (px, 带符号). */
        private fun visible(): Float = TvTouchScrollPhysics.detentOffset(pull, detent, dimension)

        /** 停在起点那头的停靠位上 (不在弹). */
        val restingOnStartDetent: Boolean
            get() = spring == null && pull > 0f && pull == latchedDetent

        /** 正在弹, 快到位了 (见 [TvTouchScrollPhysics.tapPassesBounce]). */
        val nearlySettled: Boolean
            get() {
                if (spring == null) return false
                val density = list.resources.displayMetrics.density
                val remaining = visible() - TvTouchScrollPhysics.detentOffset(springTarget, detent, dimension)
                return TvTouchScrollPhysics.tapPassesBounce(remaining / density, springVelocity / density)
            }

        /** 这一头的拉出量加 [deltaPx] (可为负, 最多推回到 0); 返回实际变了多少. 弹的途中被手指按住 (加 0) 就停在那里. */
        fun pullBy(sign: Float, deltaPx: Float): Float {
            if (sign > 0f) latchStartDetent()
            val before = pulled(sign)
            val after = (before + deltaPx).coerceAtLeast(0f)
            if (before == 0f && after == 0f) return 0f
            stopSpring()
            pull = after * sign
            place()
            return after - before
        }

        /**
         * 手指拉起点那头时定停靠位 (见 [latchedDetent]): 从 0 拉开时取 [startDetentPx]; 手指接住正在弹的那一下时, 甩到头冲出去的那下没有停靠位,
         * 接住后照拉开算 —— 页面能停靠就换成停靠位, 拉出量换成此刻看到的位置对应的量 (内容不跳), 拉过一半松手照样停在那里.
         */
        private fun latchStartDetent() {
            val d = startDetentPx
            when {
                pull <= 0f -> latchedDetent = d
                spring != null && latchedDetent == 0f && d > 0f -> {
                    pull = TvTouchScrollPhysics.detentOverscroll(visible(), d, dimension)
                    latchedDetent = d
                }
            }
        }

        /** 拉着松手, 速度小到系统不算甩: 从静止弹回 (起点那头有停靠位时按位置吸到停靠位或回 0). */
        fun release() {
            if (spring != null || pull == 0f) return
            val target = if (pull > 0f) TvTouchScrollPhysics.detentSettle(visible(), 0f, detent) else 0f
            springTo(target, TvTouchScrollPhysics.RELEASE_STIFFNESS, 0f, handOff = false)
        }

        /**
         * 拉着 [sign] 那头松手, 手指速度 [outwardVelocity] (px/s; 往外拉为正). 起点那头有停靠位、落点过了它的一半: 带着这股速度吸到停靠位.
         * 否则往外甩: 内容甩不动, 弹簧带着这股速度 (不够甩的不算) 冲出去再回来; 朝里或不动: 弹回, 越过边界时剩下的速度接着甩内容.
         */
        fun releaseWithVelocity(sign: Float, outwardVelocity: Float) {
            if (sign > 0f) {
                val target = TvTouchScrollPhysics.detentSettle(visible(), outwardVelocity, detent)
                if (target > 0f) {
                    springTo(target, TvTouchScrollPhysics.RELEASE_STIFFNESS, outwardVelocity, handOff = false)
                    return
                }
            }
            if (outwardVelocity > 0f) {
                val v = if (outwardVelocity >= minFlingVelocity) outwardVelocity else 0f
                springTo(0f, TvTouchScrollPhysics.BOUNCE_STIFFNESS, sign * v, handOff = false)
            } else {
                springTo(0f, TvTouchScrollPhysics.RELEASE_STIFFNESS, sign * outwardVelocity, handOff = true)
            }
        }

        /** 甩到头: 速度 [scrollVelocity] (px/s, 列表滚动方向为正), 这一帧没滚完 [unconsumed] (px). 冲出的方向与内容的挪动相反; 不进停靠位 (照橡皮筋). */
        fun bounce(scrollVelocity: Float, unconsumed: Float) {
            if (pull == 0f) latchedDetent = 0f
            pull -= unconsumed
            springTo(0f, TvTouchScrollPhysics.BOUNCE_STIFFNESS, -scrollVelocity, handOff = false)
        }

        /** 当场停到起点那头的停靠位上 (见 [TvNativeTouchScrollHandle.restOnStartDetent]). */
        fun restOnStartDetent() {
            val d = startDetentPx
            if (d <= 0f) return
            stopSpring()
            latchedDetent = d
            pull = d
            place()
        }

        /** 起点那头拉开着 (停在停靠位或半路) 就弹回 0. */
        fun collapseStart() {
            if (pull > 0f) springTo(0f, TvTouchScrollPhysics.RELEASE_STIFFNESS, 0f, handOff = false)
        }

        fun stopSpring() {
            val s = spring ?: return
            spring = null
            s.cancel()
        }

        /** 还拉着或还在弹. */
        val animating: Boolean get() = pull != 0f || spring != null

        /** 手指拉过头这一截直接收回. */
        fun reset() {
            stopSpring()
            pull = 0f
            place()
        }

        /**
         * 拉过头从此刻的 [pull] 带着速度 [v0] (px/s, 与 [pull] 同一套符号) 弹到 [target] (0 或停靠位) 停住. [handOff] (只对 0): 越过边界就停,
         * 剩下的速度接着甩内容.
         */
        private fun springTo(target: Float, stiffness: Float, v0: Float, handOff: Boolean) {
            stopSpring()
            val spec = TvTouchScrollPhysics.spring(stiffness)
            val x0 = pull - target
            val nanos = spec.getDurationNanos(x0, 0f, v0)
            if (nanos <= 0L) {
                pull = target
                place()
                return
            }
            val startSign = sign(x0)
            springTarget = target
            springVelocity = v0
            spring = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = (nanos / 1_000_000L).coerceAtLeast(1L)
                interpolator = LinearInterpolator()
                addUpdateListener { animator ->
                    if (spring !== animator) return@addUpdateListener
                    val fraction = animator.animatedFraction
                    if (fraction >= 1f) {
                        spring = null
                        pull = target
                        place()
                        return@addUpdateListener
                    }
                    val t = (fraction * nanos).toLong()
                    val x = spec.getValueFromNanos(t, x0, 0f, v0)
                    if (handOff && target == 0f && startSign != 0f && sign(x) != startSign) {
                        val v = spec.getVelocityFromNanos(t, x0, 0f, v0)
                        stopSpring()
                        pull = 0f
                        place()
                        // 拉过头起点那头为正 = 内容往终点那头挪 = 列表往起点滚, 换成滚动方向的速度
                        continueFling(-v)
                        return@addUpdateListener
                    }
                    pull = target + x
                    springVelocity = spec.getVelocityFromNanos(t, x0, 0f, v0)
                    place()
                }
                start()
            }
        }

        /** 内容按拉过头的量挪: 调用方给了 [place] 就交给它 (真挪), 否则画在动画矩阵上 (安卓 10 以前没有这个口子, 不挪). */
        private fun place() {
            val px = visible()
            val owner = this@ListPhysics.place
            if (owner != null) {
                owner(px)
                return
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
            if (px == 0f) {
                list.animationMatrix = null
            } else {
                matrix.setTranslate(if (horizontal) px else 0f, if (horizontal) 0f else px)
                list.animationMatrix = matrix
                list.invalidate()
            }
        }
    }

    /**
     * 一头的 EdgeEffect: [sign] = 1 起点那头、−1 终点那头; [alongScroll] = false 时是横竖不对的那两头 (多列竖向网格的左右), 什么都不做.
     * RecyclerView 传来的拉动量是视口长的比例、往外拉为正; 安卓 12 起往回拖时它先问这里还拉着没有 ([getDistance]) 并把手指往回的量交给
     * [onPullDistance] 收回, 收回了的部分不再滚内容.
     */
    private inner class Edge(view: RecyclerView, private val sign: Float, private val alongScroll: Boolean) : EdgeEffect(view.context) {
        private val size: Float get() = edges.dimension

        override fun onPull(deltaDistance: Float) {
            if (alongScroll) edges.pullBy(sign, deltaDistance * size)
        }

        override fun onPull(deltaDistance: Float, displacement: Float) {
            if (alongScroll) edges.pullBy(sign, deltaDistance * size)
        }

        override fun onPullDistance(deltaDistance: Float, displacement: Float): Float {
            if (!alongScroll || size <= 0f) return 0f
            return edges.pullBy(sign, deltaDistance * size) / size
        }

        /**
         * 拉着时报一个远大于任何甩动距离的数: 系统松手时据此 (RecyclerView.fling 的 shouldAbsorb) 一律把甩动交给这一头 ([onAbsorb]), 由这里照 iOS 弹;
         * 报实际的拉出量的话甩得够快时系统会照它自己的曲线甩内容. 别处只看是不是 0, 收回多少看 [onPullDistance] 的返回值.
         * 停在停靠位上或快弹到位时按下的那一刻报 0 (见 [passDown]).
         */
        override fun getDistance(): Float = when {
            !alongScroll || edges.pulled(sign) <= 0f -> 0f
            passDown -> 0f
            else -> ABSORB_ALL_DISTANCE
        }

        override fun onRelease() {
            if (alongScroll) edges.release()
        }

        /** 拉着松手时系统交过来的速度 (px/s, 往外为正). 没拉着时是平滑滚动到头报的, 不可靠 (多为 0), 那一下由 watcher 接. */
        override fun onAbsorb(velocity: Int) {
            if (alongScroll && edges.pulled(sign) > 0f) edges.releaseWithVelocity(sign, velocity.toFloat())
        }

        override fun isFinished(): Boolean = !alongScroll || !edges.animating

        override fun finish() {
            if (alongScroll) edges.reset()
        }

        override fun draw(canvas: Canvas): Boolean = false
    }
}

/** 拉着时 Edge.getDistance 报的数 (视口长的倍数). */
private const val ABSORB_ALL_DISTANCE = 1000f
