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
import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.core.view.ViewCompat
import androidx.leanback.widget.BaseGridView
import androidx.leanback.widget.VerticalGridView
import androidx.recyclerview.widget.RecyclerView
import com.github.panpf.sketch.Sketch
import me.him188.ani.app.ui.foundation.focus.TvScrollSpring
import me.him188.ani.app.ui.foundation.tv.TvKeyRepeatGate
import me.him188.ani.app.ui.foundation.tv.TvWallDirection
import me.him188.ani.app.ui.foundation.tv.TvWallGridKey
import me.him188.ani.app.ui.foundation.tv.tvWallGridKey
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 网格海报墙的纵向停位 (px, 网格内容坐标: 首行行顶贴网格顶线时为 0). 各行定高, 停位按行号直接算, 不看网格现在停在哪 —— 从详情页返回、
 * 分页重载、程序送焦各条路径算出来的是同一个位置, 不会先被拉到别处再滚回来.
 *
 * @param rowCount 行数 (末行不满也算一行).
 * @param pitchPx 行高 + 行距.
 * @param rowHeightPx 行高 (海报 + 番名块).
 * @param viewportPx 视口高 (去掉上下出血).
 * @param endMarginPx 滚到底时末行底边离视口底边留的空.
 * @param heroLinePx hero 态聚焦行行顶停在网格顶线下方多远.
 */
internal data class TvNativeGridStops(
    val rowCount: Int,
    val pitchPx: Int,
    val rowHeightPx: Int,
    val viewportPx: Int,
    val endMarginPx: Int,
    val heroLinePx: Int,
) {
    /** 能滚到的最大量: 末行底边离视口底 [endMarginPx]; 内容不满一屏时为 0. */
    val maxScroll: Int
        get() = ((rowCount - 1).coerceAtLeast(0) * pitchPx + rowHeightPx + endMarginPx - viewportPx).coerceAtLeast(0)

    /**
     * 聚焦第 [row] 行时该滚到哪: 卡片墙这一行的中线对准视口中线 (Apple TV 的网格就是这样滚, 焦点尽量在屏幕中间); hero 态 ([hero]) 行顶对准
     * [heroLinePx]. 两头放不到就贴边: 开头几行不滚, 末尾停在 [maxScroll].
     */
    fun scrollFor(row: Int, hero: Boolean): Int = desiredScroll(row, hero).coerceIn(0, maxScroll)

    /** hero 态第 [row] 行滚不到 hero 线的那截 (px, 正 = 往下推): 首行往下推, 末行往上提, 由整片平移补. */
    fun heroShiftFor(row: Int): Int = scrollFor(row, hero = true) - desiredScroll(row, hero = true)

    private fun desiredScroll(row: Int, hero: Boolean): Int =
        if (hero) row * pitchPx - heroLinePx else row * pitchPx + rowHeightPx / 2 - viewportPx / 2
}

/** 网格的事件. */
interface TvNativeGridListener : TvNativeCardListener {
    /** 首行按上 (交给顶栏: 追番页的标签行 / 搜索页的关键词). 返回是否已处理. */
    fun onTopRowUp(): Boolean

    /**
     * 行缘按左 / 右 ([direction] −1 / +1, [row] 为所在行): 追番页在这里换标签页, 行首按左出页面. 返回 false = 不处理 (按右吞掉,
     * 按左放出去, 由外面的焦点搜索接).
     */
    fun onRowEdge(direction: Int, row: Int): Boolean = false

    /** hero 态里聚焦卡上的上下键 ([down] = 下): 接走 (返回 true, 比如把焦点送到 hero 那一行下面的一块) 就不换行. */
    fun onHeroVerticalKey(down: Boolean): Boolean = false
}

/**
 * 网格海报墙: leanback VerticalGridView ([TvNativeGridMetrics.columns] 列), 卡片定宽定高. 停位 ([TvNativeGridStops]):
 * - 卡片墙: 聚焦行 (海报 + 番名) 的中线对准视口正中, 开头几行贴网格顶线、末尾末行底边离视口底 [TvNativeGridMetrics.endMarginPx]
 *   (leanback 的两头贴边窗口对齐, 视口按去掉出血算);
 * - hero 态: 聚焦行行顶对准 hero 线; 滚不到的那截 (首行往下推 / 末行往上提) 由整片平移补. 进出 hero 态时 leanback 按新基线当场重排,
 *   这一跳先用反向平移抵掉, 再让平移按 [TvScrollSpring.Far] 走到位 (聚焦卡一路跟着走, 不闪); hero 态里换行, 平移跟着滚动同一档 spring 走.
 * 方向键网格自己走 (见 [navigate]): 上下落在同一列, 下面没有同列的卡时落到最后一张, 末行按下吞掉; 长按连发限速同 tvFocusMoveRateLimit.
 * 网格本身不可聚焦, 焦点只落在卡上.
 * 卡片墙上越过网格顶线的卡照常画, 从顶栏底下滑过 (同探索页; 顶栏控件自带玻璃底, 见 tvGlassBackground); hero 态里越过 hero 线的行
 * 淡没 (见 [heroDim]).
 * 上下各多排一屏 (setExtraLayoutSpace): 平移、连按时露出来的行都已经排好.
 */
@SuppressLint("ViewConstructor", "RestrictedApi")
class TvNativeGridView(
    context: Context,
    val style: TvNativeWallStyle,
    sketch: Sketch,
    metrics: TvNativeGridMetrics,
) : VerticalGridView(context) {
    val cards = TvNativeCardAdapter(style, sketch)
    var listener: TvNativeGridListener? = null
        set(value) {
            field = value
            cards.listener = value
        }

    var metrics: TvNativeGridMetrics = metrics
        set(value) {
            if (field == value) return
            field = value
            applyMetrics()
        }

    private val scroll = TvNativeSpringScroll()

    /** 动画滚动 (视觉效果流畅档关: 一步到位). */
    var animatedScroll: Boolean
        get() = scroll.animated
        set(value) {
            scroll.animated = value
        }

    private val verticalRepeat = TvKeyRepeatGate(TV_NATIVE_VERTICAL_REPEAT_MILLIS)
    private val horizontalRepeat = TvKeyRepeatGate(TV_NATIVE_HORIZONTAL_REPEAT_MILLIS)
    private var pendingFocus = -1
    private var farJumpTarget = -1

    /** 远跳途中按了确认 (见 [handleFarJumpKey]): 落到目标时点它. */
    private var farJumpConfirmQueued = false

    /** 落地后要点的那张 (远跳落地时目标还没排出来, 等它拿到焦点), -1 = 没有. */
    private var clickAfterFocus = -1

    /** hero 态: 停位换成 hero 线. */
    var heroActive: Boolean = false
        private set

    /** 进出 hero 态的淡化进度 (hero 态时间线的 above, 见 TvNativeHeroTimeline), 乘进越线行的淡没. */
    var heroAbove: Float = 0f
        set(value) {
            if (field == value) return
            field = value
            cards.refreshDim(this)
        }

    /** hero 态还在进出途中 (content 没走满): 越线的行不按位置淡 (见 [heroDim]). */
    var heroTransitioning: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            cards.refreshDim(this)
        }

    /**
     * 整屏背景对焦时卡片的淡没程度 (0..1, 见 TvNativeGridPageView 的对焦一节): 除 [pullKeepIndex] 那张以外都乘 (1 − 它); 淡到 0 的卡不画.
     */
    var pullFade: Float = 0f
        set(value) {
            if (field == value) return
            field = value
            cards.refreshDim(this)
        }

    /**
     * 墙不动的 hero 态 (网格页换成一张海报, 见 TvNativeGridPageView.heroPosterTopPx): 网格自己不进 hero 态 (停位、平移都不换), 只把 hero 态的
     * 上下键先交给 [TvNativeGridListener.onHeroVerticalKey] (焦点万一落在看不见的墙上时, 扩展接得到).
     */
    var heroKeys: Boolean = false

    /** 对焦时留着不淡的那张 (长按的那张); -1 = 全部跟着 [pullFade] 淡. */
    var pullKeepIndex: Int = -1
        set(value) {
            if (field == value) return
            field = value
            cards.refreshDim(this)
        }

    /** hero 态整片平移 (px, 正 = 往下推). */
    private var shiftY = 0f
    private var shiftAnimator: ValueAnimator? = null

    init {
        clipChildren = false
        clipToPadding = false
        TvNativeTouchScroll.install(this)
        // 网格本身不可聚焦 (RecyclerView 默认连触摸模式都可聚焦): 焦点只落在卡上
        isFocusable = false
        windowAlignment = BaseGridView.WINDOW_ALIGN_BOTH_EDGE
        windowAlignmentOffsetPercent = BaseGridView.WINDOW_ALIGN_OFFSET_PERCENT_DISABLED
        itemAlignmentOffsetPercent = BaseGridView.ITEM_ALIGN_OFFSET_PERCENT_DISABLED
        horizontalSpacing = style.columnSpacingPx
        verticalSpacing = style.rowSpacingPx
        initialPrefetchItemCount = style.prefetchItems
        layoutManager?.isItemPrefetchEnabled = true
        setSmoothScrollByBehavior(scroll)
        itemAnimator = null
        cards.dimOf = { index, view -> cardDim(index, view) }
        adapter = cards
        addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy != 0) cards.refreshDim(this@TvNativeGridView)
            }

            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING && !draggedByTouch) {
                    draggedByTouch = true
                    // 还没排出来的送焦目标作废: 手指翻到它时焦点落上去会带着网格挪
                    pendingFocus = -1
                    applyScrollStrategy()
                    onTouchDragStart?.invoke()
                }
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    if (draggedByTouch) settleAfterTouch()
                    finishFarJump()
                }
            }
        })
        addOnLayoutCompletedListener {
            finishPlacing()
            cards.refreshDim(this)
            val pending = pendingFocus
            if (pending >= 0 && focusItemNow(pending)) pendingFocus = -1
            if (pendingFocus < 0) clickIfFocused()
        }
        applyMetrics()
    }

    private fun applyMetrics() {
        val m = metrics
        setNumColumns(m.columns)
        setPadding(m.startPx, m.topBleedPx, m.endPx, m.bottomBleedPx + m.endMarginPx)
        applyAlignment()
    }

    private val viewportPx: Int get() = (height - metrics.topBleedPx - metrics.bottomBleedPx).coerceAtLeast(0)

    private val pitchPx: Int get() = style.cardBlockHeightPx + style.rowSpacingPx

    /** 按当前是否 hero 态设窗口对齐的基线 (leanback 在下一次布局里按它当场对齐). */
    private fun applyAlignment() {
        val m = metrics
        if (heroActive) {
            // 聚焦行行顶落在 hero 线: 对齐点用行顶
            itemAlignmentOffset = 0
            windowAlignmentOffset = m.topBleedPx + m.heroLinePx
        } else {
            itemAlignmentOffset = style.cardBlockHeightPx / 2
            windowAlignmentOffset = m.topBleedPx + viewportPx / 2
        }
    }

    /**
     * 手指拖动只滚竖向. 多列的 VerticalGridView 横向也能滚 (leanback 的 canScrollHorizontally 在列数大于 1 时为 true), 手指一横拖
     * 整块网格就滑出画面, 没有什么会把它拉回来. 触摸拖动的横向量在这里全部吃掉, 甩出去的横向速度清零; 方向键的滚动不经过这两处.
     */
    override fun dispatchNestedPreScroll(dx: Int, dy: Int, consumed: IntArray?, offsetInWindow: IntArray?, type: Int): Boolean {
        val handled = super.dispatchNestedPreScroll(dx, dy, consumed, offsetInWindow, type)
        if (type != ViewCompat.TYPE_TOUCH || dx == 0 || consumed == null) return handled
        consumed[0] = dx
        return true
    }

    /**
     * 手指甩出去时不照惯性滚 (停在哪是哪, 常停在两行之间): 记下速度、当场停住, 停稳时按它预判的落点挑最近的一行滚过去 (见 [settleAfterTouch]).
     * 只在手指拖过时这样, 按触屏的规矩走时 ([touchFree]) 照惯性滚; 其余 (点按带出的小速度) 照旧, 横向速度一律清零.
     */
    override fun fling(velocityX: Int, velocityY: Int): Boolean {
        if (draggedByTouch && !touchFree) {
            touchFlingVelocity = velocityY
            return false
        }
        return super.fling(0, velocityY)
    }

    /**
     * 此刻按触屏的规矩走 (平板, 页面按 TvNativeGridPageView.touchMode 给): 网格由手指滚, 停在哪是哪 (不就近停); 卡片墙上焦点不带着滚动
     * (按需挪: 焦点那张完整露着就不滚), hero 态里照对齐的停位走.
     */
    var touchFree: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            applyScrollStrategy()
        }

    /** 手指刚把网格拖起来 (页面据此按触屏的规矩把焦点停放、退出 hero 态). */
    var onTouchDragStart: (() -> Unit)? = null

    private val scrollSpeed = TvNativeScrollSpeed().also { addOnScrollListener(it) }

    // 墙不动的 hero 态 ([heroKeys]) 里卡片墙淡没了, 手指点不着、拖不动 (点到藏着的卡会把 hero 换成那一部); 页面自己的左右滑照常 (在网格页上判)
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = if (heroKeys) false else super.dispatchTouchEvent(ev)

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        // 网格还在滚时按下去先停住; 滑得慢时这一下交给卡片, 甩得快时只停住 (见 stopScrollOnTouchDown)
        val caught = touchFree && stopScrollOnTouchDown(e, scrollSpeed)
        return super.onInterceptTouchEvent(e) || caught
    }

    /**
     * leanback 的焦点滚动方式: 平时对齐 (焦点那张停到停位); 手指拖动途中与按触屏的规矩走的卡片墙上按需挪 —— 对齐的话 leanback 每次排版
     * (分页的新数据插进来就是一次) 都把焦点那张滚回停位, 手指翻下去的网格会跳回原处. 摆位置 ([placeAt]) 时先对齐.
     */
    private fun applyScrollStrategy() {
        setFocusScrollStrategy(if (scrollsOnDemand) BaseGridView.FOCUS_SCROLL_ITEM else BaseGridView.FOCUS_SCROLL_ALIGNED)
    }

    /** 此刻是不是按需挪 (见 [applyScrollStrategy]). */
    private val scrollsOnDemand: Boolean get() = placing == null && (draggedByTouch || touchFree && !heroActive)

    /** 要摆到的那张与它的顶 (见 [placeAt]); null = 摆好了. */
    private var placing: Placement? = null

    private class Placement(val index: Int, val top: Int?)

    /** 位置还没摆上 (见 [placeAt]): 这时读到的位置不是人看着的那个. */
    val isPlacing: Boolean get() = placing != null

    /**
     * 按触屏的规矩走的卡片墙换上来时 (页面重建 / 换标签) 摆到第 [index] 张, 它的顶在视图里 [top] 处 (见 [selectedCardTop]; null = 它的停位).
     * 按需挪的滚动方式下 leanback 排版不看选中哪张: 新建的从头排, 复用的从上一份停的地方排. 所以先按对齐的方式从这张排起, 条目到了、排好的
     * 那一次布局里再挪到 [top] (同一帧, 看不到跳) 并换回按需挪.
     */
    fun placeAt(index: Int, top: Int?) {
        placing = Placement(index.coerceAtLeast(0), top)
        selectedPosition = index.coerceAtLeast(0)
        applyScrollStrategy()
    }

    /**
     * 换条目. 按需挪时只重绑换了的那几张 (见 [TvNativeCardAdapter.submitByPosition]), 网格停在手指滚到的地方: 整体刷新后 leanback 从已经排出来的
     * 第一张 (屏外还多排着一屏) 重新排起, 墙往上跳最多一屏 —— 从详情页返回后那一部的资料刷新、分页取到后面几页都会换条目. 对齐时按选中的那张停,
     * 整体刷新也停在原处.
     */
    fun submitCards(cards: List<TvNativeCard?>) {
        if (scrollsOnDemand) this.cards.submitByPosition(cards) else this.cards.submit(cards) { it.toLong() }
        // 还没有条目时排的那一下把选中的那张清掉了 (leanback 空着排就清), 位置还没摆上的重新选
        val target = placing ?: return
        if (cards.isNotEmpty() && selectedPosition != target.index) selectedPosition = target.index
    }

    private fun finishPlacing() {
        val target = placing ?: return
        val count = cards.itemCount
        if (count == 0 || viewportPx == 0) return
        val card = findViewHolderForAdapterPosition(target.index.coerceAtMost(count - 1))?.itemView ?: return
        placing = null
        applyScrollStrategy()
        if (target.top != null && !heroActive) scrollBy(0, card.top - target.top)
    }

    /** 选中的那张 (没有就按第一张算) 的顶此刻在视图里的位置, 没排出来的按行距推; 一张都没排出来时 null. */
    fun selectedCardTop(): Int? = topOf(selectedPosition.coerceAtLeast(0))?.let { it + translationY.roundToInt() }

    /**
     * 这一轮滚动是手指拖出来的 (进过 SCROLL_STATE_DRAGGING, 只有触摸会进; 电视上恒 false). 拖动途中换成按需挪: 对齐策略下 leanback
     * 每次排版 (翻到底下时分页的新数据插进来就是一次) 都把聚焦那张滚回停位, 手指翻下去的网格会跳回原处. 停稳时换回对齐, 就近停到一行
     * (见 [settleAfterTouch]).
     */
    private var draggedByTouch = false

    /** 手指松手时的竖向速度 (见 [fling]), 停稳时用一次. */
    private var touchFlingVelocity = 0

    /**
     * 手指拖完 (松手或甩完) 停稳: 按松手速度预判照惯性会停在哪, 挑离那里最近的一行, 焦点挪到那一行原来那一列 (那一行短了就落末张), 网格滚到
     * 它的停位 (= 遥控器上下走到那一行). 目标没排出来 (甩得远) 时按远跳滚过去再落焦.
     */
    private fun settleAfterTouch() {
        draggedByTouch = false
        applyScrollStrategy()
        // 按触屏的规矩走时停在哪是哪 (见 touchFree)
        if (touchFree) {
            touchFlingVelocity = 0
            return
        }
        val travel = tvNativeFlingDistance(context, touchFlingVelocity)
        touchFlingVelocity = 0
        val cols = metrics.columns.coerceAtLeast(1)
        val count = cards.itemCount
        if (count == 0) return
        val first = (0 until childCount).map { getChildAt(it) }
            .filter { getChildAdapterPosition(it) >= 0 }
            .minByOrNull { getChildAdapterPosition(it) } ?: return
        // 第 r 行此刻的顶 = 第一张排出来的卡的顶 + 行距 × 行差; 滚过 travel 之后对准停位线的那一行
        val firstRow = getChildAdapterPosition(first) / cols
        val row = (firstRow + (windowAlignmentOffset - itemAlignmentOffset + travel - first.top).toFloat() / pitchPx)
            .roundToInt().coerceIn(0, rowCount() - 1)
        val focused = focusedChild?.let { getChildAdapterPosition(it) }?.takeIf { it >= 0 } ?: selectedPosition.coerceAtLeast(0)
        val target = (row * cols + focused % cols).coerceAtMost(count - 1)
        when {
            target == focused && hasFocus() -> scrollToStopOf(target)?.let { if (it != 0) smoothScrollBy(0, it) }
            findViewHolderForAdapterPosition(target) != null -> focusItem(target)
            else -> farJumpTo(target)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (h != oldh) {
            applyAlignment()
            // 上下各多排一屏
            setExtraLayoutSpace(viewportPx)
        }
    }

    /** 网格的行数 (末行不满也算一行). */
    private fun rowCount(): Int {
        val cols = metrics.columns.coerceAtLeast(1)
        return (cards.itemCount + cols - 1) / cols
    }

    private fun stops(): TvNativeGridStops =
        TvNativeGridStops(rowCount(), pitchPx, style.cardBlockHeightPx, viewportPx, metrics.endMarginPx, metrics.heroLinePx)

    /** 聚焦第 [index] 张时列表该滚到哪 (网格内容坐标, 已夹在两头): 卡片墙居中 / hero 态行顶对 hero 线. */
    private fun stopScrollFor(index: Int, hero: Boolean): Int =
        stops().scrollFor(index / metrics.columns.coerceAtLeast(1), hero)

    /** 第 [index] 张停稳时行顶在视图里的位置 (不含整片平移). */
    private fun stopTopFor(index: Int, hero: Boolean): Int {
        val row = index / metrics.columns.coerceAtLeast(1)
        return metrics.topBleedPx + row * pitchPx - stopScrollFor(index, hero)
    }

    /** hero 态下这一格所在行滚不到 hero 线的那截 (px, 正 = 往下推): 首行往下推, 末行往上提. */
    private fun heroShiftFor(index: Int): Float {
        if (index < 0) return 0f
        return stops().heroShiftFor(index / metrics.columns.coerceAtLeast(1)).toFloat()
    }

    /**
     * 进 / 出 hero 态: 停位换成 hero 线 / 视口正中, 滚不到的那截由整片平移补 ([TvNativeGridStops.heroShiftFor]). [animated] = false 时直接到位
     * (页面重建时恢复在 hero 态).
     */
    fun setHeroActive(active: Boolean, animated: Boolean) {
        if (heroActive == active) return
        val index = selectedPosition
        val before = findViewHolderForAdapterPosition(index)?.itemView?.top
        heroActive = active
        applyScrollStrategy()
        applyAlignment()
        val target = if (active) heroShiftFor(index) else 0f
        if (animated && before != null && index >= 0) {
            // leanback 下一次布局按新基线当场对齐, 这一跳先用平移抵掉, 平移再走到位: 聚焦行一路连续
            val after = stopTopFor(index, active)
            shiftAnimator?.cancel()
            shiftY += (before - after).toFloat()
            translationY = shiftY
            animateShift(target, TvScrollSpring.Far, animated = true)
        } else {
            animateShift(target, TvScrollSpring.Far, animated = false)
        }
        cards.refreshDim(this)
    }

    /**
     * 原地退回卡片墙 (按触屏的规矩走时): 网格不滚回聚焦行的停位, 只把 hero 态补的整片平移撤掉 (前几行靠上去不留空白, 末几行落回原处).
     * [animated] = false 时当场到位.
     */
    fun exitHeroInPlace(animated: Boolean) {
        if (!heroActive) return
        heroActive = false
        applyScrollStrategy()
        applyAlignment()
        animateShift(0f, TvScrollSpring.Far, animated)
        cards.refreshDim(this)
    }

    /** 已排出来的行里中线离视口中线最近的那一行第 [column] 列那张 (那一行短了落末张); 一张都没排出来时 null. */
    fun indexNearestViewportCenter(column: Int): Int? {
        val cols = metrics.columns.coerceAtLeast(1)
        val center = metrics.topBleedPx + viewportPx / 2f
        var bestRow = -1
        var best = Float.MAX_VALUE
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val index = getChildAdapterPosition(child)
            if (index < 0) continue
            val distance = abs(child.top + translationY + style.cardBlockHeightPx / 2f - center)
            if (distance < best) {
                best = distance
                bestRow = index / cols
            }
        }
        if (bestRow < 0) return null
        return (bestRow * cols + column.coerceIn(0, cols - 1)).coerceAtMost(cards.itemCount - 1)
    }

    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        // hero 态里换行: 平移跟着新行的停位走 (首行 / 末行滚不到 hero 线的那截), 与滚动同一档 spring
        if (heroActive && child != null) {
            val index = getChildAdapterPosition(child)
            if (index >= 0) animateShift(heroShiftFor(index), TvScrollSpring.Step, animated = scroll.animated)
        }
    }

    /** 整片平移走到 [target]. */
    private fun animateShift(target: Float, pace: TvScrollSpring, animated: Boolean) {
        shiftAnimator?.cancel()
        if (!animated || abs(target - shiftY) < 0.5f) {
            shiftY = target
            translationY = target
            cards.refreshDim(this)
            return
        }
        val from = shiftY
        val millis = tvSpringDurationMillis(pace, abs(target - from).roundToInt())
        shiftAnimator = ValueAnimator.ofFloat(from, target).apply {
            duration = millis.toLong()
            interpolator = tvSpringInterpolator(pace, millis)
            addUpdateListener {
                shiftY = it.animatedValue as Float
                translationY = shiftY
                cards.refreshDim(this@TvNativeGridView)
            }
            start()
        }
    }

    /**
     * 网格顶线以下第一张 (中线不高于顶线): 顶栏按下时落到它所在的那一行. 出血区里越过顶线的上一行也排在网格里,
     * 不能取第一个排出来的 —— 落到它上面, 网格就往回翻一行. 还没排出来时 null.
     */
    fun firstIndexBelowTopLine(): Int? {
        var best: Int? = null
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val index = getChildAdapterPosition(child)
            if (index < 0) continue
            val center = child.top + translationY - metrics.topBleedPx + child.height / 2f
            if (center >= 0f && (best == null || index < best)) best = index
        }
        return best
    }

    /** 送焦到第 [index] 张 (进页恢复 / 程序化落点): 已经排出来就当场给, 否则先选中 (直接到位) 等布局完成再给. */
    fun focusItem(index: Int) {
        // 新的落点请求: 远跳途中排队的确认作废
        farJumpConfirmQueued = false
        clickAfterFocus = -1
        val count = cards.itemCount
        if (count == 0) {
            pendingFocus = index.coerceAtLeast(0)
            holdLandingLook(pendingFocus)
            return
        }
        val target = index.coerceIn(0, count - 1)
        if (!focusItemNow(target)) {
            holdLandingLook(target)
            pendingFocus = target
            selectedPosition = target
        }
    }

    /**
     * 焦点从网格以外送进来 (返回本页重建 / 换标签落地) 而目标卡还没排出来: 先按住它的聚焦态, 排出来的第一帧就是放大的, 焦点到位时画面
     * 不变 (见 [TvNativeCardAdapter.setFocusLookHeld], 任何一张卡拿到焦点就放开). 网格里已有焦点 (连按超前) 时不按住.
     */
    private fun holdLandingLook(index: Int) {
        if (!hasFocus()) cards.setFocusLookHeld(this, index)
    }

    private fun focusItemNow(index: Int): Boolean {
        val count = cards.itemCount
        if (count == 0) return false
        val view = findViewHolderForAdapterPosition(index.coerceIn(0, count - 1))?.itemView ?: return false
        return view.requestFocus()
    }

    /**
     * 远跳到第 [index] 张 (返回键回首卡): 按像素距离走 [TvScrollSpring.Far] (Apple TV 页面滚动那一组), 途中不显示聚焦效果, 到位再把焦点
     * 给目标 (同 Apple TV 返回回顶: 一路滚上去, 不瞬移; 一路滚过的卡不挨个放大).
     */
    fun farJumpTo(index: Int) {
        val count = cards.itemCount
        if (count == 0) return
        val target = index.coerceIn(0, count - 1)
        val dy = scrollToStopOf(target)
        if (dy == null) {
            focusItem(target)
            return
        }
        if (dy == 0 || !scroll.animated) {
            if (dy != 0) scrollBy(0, dy)
            focusItem(target)
            return
        }
        // 新的远跳: 上一次排队的确认作废
        farJumpConfirmQueued = false
        clickAfterFocus = -1
        farJumpTarget = target
        setFocusEffectSuppressed(true)
        scroll.pace = TvScrollSpring.Far
        smoothScrollBy(0, dy)
        scroll.pace = TvScrollSpring.Step
    }

    /** 滚回第一行的停位 (触屏, 见 TvNativeGridPageView.scrollToTop). 焦点由调用方先停放. */
    fun scrollToTop() {
        val dy = scrollToStopOf(0) ?: return
        if (dy == 0) return
        if (!scroll.animated) {
            scrollBy(0, dy)
            return
        }
        scroll.pace = TvScrollSpring.Far
        smoothScrollBy(0, dy)
        scroll.pace = TvScrollSpring.Step
    }

    /** 第 [target] 张所在行离它的停位还差多少; 一张都没排出来时 null. */
    private fun scrollToStopOf(target: Int): Int? = topOf(target)?.let { it - stopTopFor(target, heroActive) }

    /** 第 [index] 张的顶在视图里的位置 (各行定高, 由第一张排出来的卡的顶按行数推出来); 一张都没排出来时 null. */
    private fun topOf(index: Int): Int? {
        val first = (0 until childCount).map { getChildAt(it) }
            .filter { getChildAdapterPosition(it) >= 0 }
            .minByOrNull { getChildAdapterPosition(it) } ?: return null
        val cols = metrics.columns.coerceAtLeast(1)
        return first.top + (index / cols - getChildAdapterPosition(first) / cols) * pitchPx
    }

    private fun finishFarJump() {
        val target = farJumpTarget
        if (target < 0) return
        farJumpTarget = -1
        val confirm = farJumpConfirmQueued
        focusItem(target)
        setFocusEffectSuppressed(false)
        if (confirm) {
            clickAfterFocus = target
            clickIfFocused()
        }
    }

    /**
     * 远跳还在滚就当场落到目标 (同途中按方向键, 排队的确认作废), 返回是否有远跳在滚. 页面在远跳途中又按了一下返回时调 (多半是嫌慢):
     * 返回键归页面的返回分层管, 到不了 [handleFarJumpKey].
     */
    fun landFarJump(): Boolean {
        if (farJumpTarget < 0) return false
        landFarJumpNow()
        return true
    }

    /** 远跳途中按了方向键: 当场落到目标 (排队的确认作废), 这一下吞掉, 之后的按键从目标接着走 (同探索页). */
    private fun landFarJumpNow() {
        val target = farJumpTarget
        if (target < 0) return
        farJumpConfirmQueued = false
        // 先摘掉远跳再停: 停下的回调 (SCROLL_STATE_IDLE) 会去落地
        farJumpTarget = -1
        stopScroll()
        scrollToStopOf(target)?.let { if (it != 0) scrollBy(0, it) }
        focusItem(target)
        setFocusEffectSuppressed(false)
    }

    /** 落地后要点的那张 ([clickAfterFocus]) 已经拿到焦点就点它 (走卡自己的点击, 同按一下确认). */
    private fun clickIfFocused() {
        val index = clickAfterFocus
        if (index < 0) return
        val view = findViewHolderForAdapterPosition(index)?.itemView ?: return
        if (!view.isFocused) return
        clickAfterFocus = -1
        view.performClick()
    }

    /** 远跳途中所有卡都画成未聚焦 (一路滚过的卡不挨个放大), 到位再按焦点恢复. */
    private fun setFocusEffectSuppressed(suppressed: Boolean) = cards.setFocusEffectSuppressed(this, suppressed)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val vertical = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
        val horizontal = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
        if (farJumpTarget >= 0 && handleFarJumpKey(event, vertical || horizontal)) return true
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.repeatCount == 0) {
                // 按了新键: 挂着的程序化落点作废, 从此刻的焦点接着走
                pendingFocus = -1
                clickAfterFocus = -1
            }
            val focused = focusedChild
            if ((vertical || horizontal) && focused != null) return navigate(code, getChildAdapterPosition(focused), event.repeatCount)
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * 远跳途中 (返回键回首卡) 的按键算作用在目标上 (同 Apple TV: 滚动途中的输入作用在目的地): 确认键记下 (按下与抬起都吞掉, 出发那张
     * 还持着焦点, 交给它就会打开返回前那张), 滚到位落焦后点目标; 方向键当场落到目标, 排队的确认作废. 其余按键 (返回等) 不管, 交给页面.
     * 返回是否吞掉这一下.
     */
    private fun handleFarJumpKey(event: KeyEvent, direction: Boolean): Boolean {
        if (tvNativeIsConfirmKey(event.keyCode)) {
            if (event.action == KeyEvent.ACTION_DOWN) farJumpConfirmQueued = true
            return true
        }
        if (!direction) return false
        if (event.action == KeyEvent.ACTION_DOWN) landFarJumpNow()
        return true
    }

    /**
     * 方向键网格自己走, 不交给系统找焦点 (焦点搜索落到 Compose 那边时按整个宿主里的几何挑目标, 不可预测); 往哪走见 [tvWallGridKey]:
     * 首行按上交给 [TvNativeGridListener.onTopRowUp], 行缘按左 / 右交给 [TvNativeGridListener.onRowEdge]; hero 态里的上下先问
     * [TvNativeGridListener.onHeroVerticalKey] (墙不动的 hero 态也问, 见 [heroKeys]). 返回是否吞掉这一下.
     */
    private fun navigate(code: Int, index: Int, repeatCount: Int): Boolean {
        // 焦点所在的卡正被换掉 (分页刷新途中): 这一下吞掉
        if (index == NO_POSITION) return true
        val direction = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> TvWallDirection.Up
            KeyEvent.KEYCODE_DPAD_DOWN -> TvWallDirection.Down
            KeyEvent.KEYCODE_DPAD_LEFT -> TvWallDirection.Left
            else -> TvWallDirection.Right
        }
        val vertical = direction == TvWallDirection.Up || direction == TvWallDirection.Down
        if (vertical && (heroActive || heroKeys) && listener?.onHeroVerticalKey(direction == TvWallDirection.Down) == true) return true
        if (!(if (vertical) verticalRepeat else horizontalRepeat).pass(repeatCount, SystemClock.uptimeMillis())) return true
        return when (val key = tvWallGridKey(direction, index, cards.itemCount, metrics.columns)) {
            is TvWallGridKey.MoveTo -> {
                moveFocusTo(key.index)
                true
            }

            TvWallGridKey.TopRowUp -> listener?.onTopRowUp() ?: false
            is TvWallGridKey.RowEdge -> listener?.onRowEdge(key.direction, key.row) == true || key.swallowWhenUnhandled
            TvWallGridKey.Swallow -> true
        }
    }

    /**
     * 不带动画地选中第 [index] 张 (停掉在走的滚动, 当场对到停位); 网格里有焦点时焦点跟过去. 画面上看不见网格时换位置用
     * (墙不动的 hero 态退出时, 墙还没淡回来就挪到翻到的那张).
     */
    fun jumpTo(index: Int) {
        if (index !in 0 until cards.itemCount) return
        val animated = scroll.animated
        scroll.animated = false
        try {
            stopScroll()
            if (hasFocus()) focusItem(index) else selectedPosition = index
        } finally {
            scroll.animated = animated
        }
    }

    /** 用户导航的落点: 排出来了当场给 (leanback 按窗口对齐滚过去), 没排出来 (连按超前) 平滑滚过去, 到位时 leanback 把焦点给它. */
    private fun moveFocusTo(index: Int) {
        val view = findViewHolderForAdapterPosition(index)?.itemView
        if (view == null || !view.requestFocus()) setSelectedPositionSmooth(index)
    }

    /** 卡的淡化: 卡片墙上不淡 (越过网格顶线照常画); 进出 hero 态时按进度过渡到 [heroDim]; 整屏背景对焦时再乘 1 − [pullFade]. */
    private fun cardDim(index: Int, view: View): Float {
        val pull = if (index == pullKeepIndex) 1f else 1f - pullFade
        val p = heroAbove
        if (p <= 0f) return pull
        return (1f + (heroDim(index, view) - 1f) * p) * pull
    }

    /**
     * hero 态里一张卡的淡化: 进出途中聚焦行及以下不淡 (它们的终点在 hero 线上 / 线下, 途中却要从线上方经过, 按位置淡就是整行先暗一下再亮回来)、
     * 上面的整行跟 above 淡 (退场时它们随网格往下挪、从 hero 线上方经过, 按位置淡就在背景图还没淡完时先露出来);
     * 停稳后按位置, 越过 hero 线 [TvNativeGridMetrics.fadeDistancePx] 内淡没.
     *
     * [index] 由适配器给, 不从 [view] 反查: 绑定时新建的卡还没加进网格 (布局参数还是卡自己的), getChildAdapterPosition 会抛异常.
     */
    private fun heroDim(index: Int, view: View): Float {
        val m = metrics
        val cols = m.columns.coerceAtLeast(1)
        val focused = selectedPosition
        return if (heroTransitioning && focused >= 0 && index >= 0) {
            if (index / cols >= focused / cols) 1f else 0f
        } else {
            val aboveLine = m.heroLinePx - (view.top + translationY - m.topBleedPx)
            if (aboveLine <= 0f) 1f else 1f - (aboveLine / m.fadeDistancePx).coerceIn(0f, 1f)
        }
    }
}
