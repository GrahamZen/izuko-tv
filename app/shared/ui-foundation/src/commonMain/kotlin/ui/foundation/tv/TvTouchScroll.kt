/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.generateDecayAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sign

/**
 * 触屏上 Compose 列表的甩动: 减速照 iOS, 滑得慢时轻点照常算点击 (见 [TvTouchStoppableFling]). 安卓根部按平板模式给 ([tvTouchScroll]),
 * iPad 与 iPhone 根部给 [tvTouchPlatformScroll]; 电视上为 null.
 */
val LocalTvTouchFlingBehavior = staticCompositionLocalOf<FlingBehavior?> { null }

/** 列表的 flingBehavior: 触屏上照 [LocalTvTouchFlingBehavior], 其余照平台默认. 写在会被手指甩的列表上. */
@Composable
fun tvTouchFlingBehavior(): FlingBehavior = LocalTvTouchFlingBehavior.current ?: ScrollableDefaults.flingBehavior()

/**
 * TV 根部 (安卓) 在平板模式下给的两项, 与 iPad 上的 Compose 列表同一套 (见 [TvTouchScrollPhysics]): 列表甩动照 iOS 减速
 * ([LocalTvTouchFlingBehavior], 各列表经 [tvTouchFlingBehavior] 取用 —— Compose 的默认甩动写死在平台里, 换不掉), 拉过头照 iOS 橡皮筋 + 弹回
 * ([LocalOverscrollFactory], 所有 Compose 列表一起换, 上游页面也算). 不是平板模式时沿用外面的.
 */
@Composable
fun tvTouchScroll(touchInput: Boolean): Array<ProvidedValue<*>> {
    val density = LocalDensity.current.density
    val fling = remember(density) { TvTouchStoppableFling(TvTouchFlingBehavior(TvTouchScrollPhysics.MIN_FLING_VELOCITY_DP * density)) }
    return arrayOf(
        LocalTvTouchFlingBehavior provides if (touchInput) fling else LocalTvTouchFlingBehavior.current,
        LocalOverscrollFactory provides if (touchInput) TvTouchOverscrollFactory else LocalOverscrollFactory.current,
    )
}

/**
 * iPad 与 iPhone 根部给的两项: 甩动仍是平台自带的 (本来就是 iOS 的减速), 只加上「滑得慢时轻点照常算点击」; 拉过头换成 [tvTouchScroll] 同一套
 * (数与平台自带的相同), 快弹回原位时轻点也算.
 */
@Composable
fun tvTouchPlatformScroll(): Array<ProvidedValue<*>> {
    val platform = ScrollableDefaults.flingBehavior()
    val fling = remember(platform) { TvTouchStoppableFling(platform) }
    return arrayOf(
        LocalTvTouchFlingBehavior provides fling,
        LocalOverscrollFactory provides TvTouchOverscrollFactory,
    )
}

/**
 * 照 iOS 减速甩出去 ([TvTouchScrollPhysics.flingDecay]): 松手速度不到 [minVelocity] (px/s) 不甩; 滚不动 (到头) 就停, 剩下的速度交给拉过头的效果.
 * 不随系统的动画速度设置变快变慢 (同平台默认的甩动).
 */
private class TvTouchFlingBehavior(private val minVelocity: Float) : FlingBehavior {
    private val decay = TvTouchScrollPhysics.flingDecay.generateDecayAnimationSpec<Float>()

    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        if (abs(initialVelocity) < minVelocity) return 0f
        return withContext(UnscaledMotion) {
            var velocityLeft = initialVelocity
            var last = 0f
            AnimationState(initialValue = 0f, initialVelocity = initialVelocity).animateDecay(decay) {
                val delta = value - last
                val consumed = scrollBy(delta)
                last = value
                velocityLeft = velocity
                if (abs(delta - consumed) > 0.5f) cancelAnimation()
            }
            velocityLeft
        }
    }
}

/**
 * 横排卡片行 (竖着滚的页面里的 LazyRow, 各卡等宽等距) 的 flingBehavior: 松手按手速落到一张卡的左缘贴着行首 (contentPadding 的起点) 的位置,
 * 1 秒内停稳 ([TvTouchScrollPhysics.rowLanding]、[TvTouchScrollPhysics.rowLandingSpec]; 同原生横排行). 松手没速度也落 (Compose 拖完总会调甩动).
 * 落点预估出了两头照 [tvTouchFlingBehavior] 甩出去, 到头交给拉过头的效果冲出去再弹回.
 */
@Composable
fun rememberTvRowLandingFlingBehavior(state: LazyListState): FlingBehavior {
    val fallback = tvTouchFlingBehavior()
    val density = LocalDensity.current.density
    return remember(state, fallback, density) {
        TvRowLandingFlingBehavior(state, fallback, TvTouchScrollPhysics.MIN_FLING_VELOCITY_DP * density)
    }
}

private class TvRowLandingFlingBehavior(
    private val state: LazyListState,
    private val fallback: FlingBehavior,
    private val minVelocity: Float,
) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        val distance = state.layoutInfo.rowStops()?.let { TvTouchScrollPhysics.rowLanding(initialVelocity, it, minVelocity) }
            ?: return with(fallback) { performFling(initialVelocity) }
        if (abs(distance) < 0.5f) return 0f
        withContext(UnscaledMotion) {
            var last = 0f
            AnimationState(initialValue = 0f, initialVelocity = initialVelocity).animateTo(distance, TvTouchScrollPhysics.rowLandingSpec) {
                val delta = value - last
                val consumed = scrollBy(delta)
                last = value
                if (abs(delta - consumed) > 0.5f) cancelAnimation()
            }
        }
        return 0f
    }
}

/** 横排卡片行此刻的停位 (见 [TvRowStops]): 卡片间距取第一张露出的卡 + 列距; 一张都没排出来时 null. */
private fun LazyListLayoutInfo.rowStops(): TvRowStops? {
    val first = visibleItemsInfo.firstOrNull() ?: return null
    // 列表的偏移从 contentPadding 的起点算: 卡的偏移为 0 = 左缘贴着行首
    val step = (first.size + mainAxisItemSpacing).toFloat()
    val min = (first.offset - first.index * step).coerceAtMost(0f)
    // 最后一张的右缘贴着行尾 (视口末端减去后面的 contentPadding) 时滚到底
    val lastEnd = first.offset + (totalItemsCount - 1 - first.index) * step + first.size
    val max = (lastEnd - (viewportEndOffset - afterContentPadding)).coerceAtLeast(min)
    return TvRowStops(phase = first.offset.toFloat(), step = step, min = min, max = max)
}

private object UnscaledMotion : MotionDurationScale {
    override val scaleFactor: Float get() = 1f
}

/** 判「停在停靠位上」时拉过头量允许差多少 (px): 停靠位对应的拉过头量是算出来的浮点数. */
private const val RESTING_TOLERANCE = 0.5f

private data object TvTouchOverscrollFactory : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = TvTouchOverscrollEffect()
}

/**
 * 起点那头带一档停靠位的拉过头 (见 [rememberTvTouchDetentOverscroll]). [pullPx] = 内容此刻挪了多少 (px, 橡皮筋之后; 起点那头拉开为正、终点那头为负),
 * 读它的地方跟着重画; [collapse] 收回 (程序化离开停靠位, 如进了 hero 态、换成按键操作).
 */
@Stable
interface TvTouchDetentOverscroll : OverscrollEffect {
    val pullPx: Float

    /** 停在停靠位上 (不在弹). */
    val restingOnDetent: Boolean

    /** 松手时定了吸到停靠位, 正在弹过去 (下拉刷新在这一刻就开始转, 不等落定). */
    val settlingToDetent: Boolean

    suspend fun collapse()

    /**
     * 不经手指拉开到停靠位 (弹过去, 同拉过停靠位松手; 下拉刷新的用法: 点底栏那一格时照拉下来刷新的样子出圈, 见 [settlingToDetent]);
     * 此刻没有停靠位就不动.
     */
    suspend fun expand()

    /** 当场停到停靠位上, 不弹 (返回本页时恢复, 如探索页的大图状态); 此刻没有停靠位就不动, 返回 false. */
    fun restOnDetent(): Boolean

    /**
     * 下拉刷新的用法里挂在列表的 modifier 上 (nestedScroll), 不满一屏也拉得开: 滚不动的列表框架不把拖动交给拉过头 ([applyToScroll] 不会被调),
     * 在这里接列表没用掉的那截, 拉开、收回、松手都同满一屏的. 只管起点那头.
     */
    val shortListPull: NestedScrollConnection
}

/**
 * 同 [tvTouchScroll] 那套 iOS 拉过头, 起点那头多一档停靠位 ([startDetent], px, 内容挪的量; 0 = 没有, 随时可变): 停靠位以内跟手, 过了停靠位照橡皮筋接着拉得动
 * ([TvTouchScrollPhysics.detentOffset]); 松手按落点预估吸到停靠位或回 0 ([TvTouchScrollPhysics.detentSettle]); 停在停靠位时往回拖先收回它,
 * 收完再滚内容. 甩到头冲出去不进停靠位. 给列表的 overscrollEffect 用 (iPad 探索页拉出大图).
 *
 * 下拉刷新的用法给 [refreshTrigger] (px, 内容挪的量; 0 = 不是这种用法): 从第一下就照橡皮筋越拉越沉, 不在停靠位以内跟手; 松手时内容挪过
 * [refreshTrigger] 才停在停靠位 (刷新中转圈的那一截), 不看甩的速度, 否则回 0 (下拉刷新的常见做法: 只看拉开到了哪).
 */
@Composable
fun rememberTvTouchDetentOverscroll(
    orientation: Orientation = Orientation.Vertical,
    refreshTrigger: () -> Float = { 0f },
    startDetent: () -> Float,
): TvTouchDetentOverscroll {
    val detent by rememberUpdatedState(startDetent)
    val trigger by rememberUpdatedState(refreshTrigger)
    return remember(orientation) { TvTouchOverscrollEffect(orientation, startDetent = { detent() }, refreshTrigger = { trigger() }) }
}

/**
 * iOS 的拉过头 (同 Compose Multiplatform 的 CupertinoOverscrollEffect, 数见 [TvTouchScrollPhysics]):
 * - 手指拖到头再往外拉: 记下拉过头多少 ([overscroll]), 内容照橡皮筋挪 ([visibleOffset]); 往回拖先收这一截, 收完再滚内容.
 * - 松手时拉着: 速度朝里或不动 → [TvTouchScrollPhysics.RELEASE_STIFFNESS] 弹回, 越过边界就停、剩下的速度接着甩内容; 往外甩 → 内容甩不动,
 *   [TvTouchScrollPhysics.BOUNCE_STIFFNESS] 带着速度冲出去再回来.
 * - 甩到头: 惯性不进拉过头; 到头那一帧没滚完的那截 + 剩下的速度起一个 [TvTouchScrollPhysics.BOUNCE_STIFFNESS] 弹簧, 冲出去再回来.
 * - 弹的途中手指按下拖动: 当场停住, 从停住的地方接着拉 (甩到头冲出去的那下接住后照拉开算: 起点那头能停靠就有停靠位).
 * - 列表还在动时轻点: 快弹回原位了 ([TvTouchScrollPhysics.tapPassesBounce]) 或甩得慢 (见 [TvTouchFlingStop]) 时照常算点里面的那一项; 否则只停住.
 * - 起点那头有停靠位 ([startDetent], 见 [rememberTvTouchDetentOverscroll]) 时: 停靠位以内跟手, 过了停靠位照橡皮筋; 拉着松手按落点预估吸到停靠位 (就停在那里) 或照上面回 0.
 *   下拉刷新的用法 ([refreshTrigger] > 0) 照橡皮筋不跟手, 松手时内容挪过它才停在停靠位.
 *
 * 只按一个方向算 (最近一次拖动的方向): 列表都只往一个方向滚.
 */
private class TvTouchOverscrollEffect(
    orientation: Orientation? = null,
    private val startDetent: () -> Float = { 0f },
    private val refreshTrigger: () -> Float = { 0f },
) : TvTouchDetentOverscroll {
    private enum class Axis { UNKNOWN, VERTICAL, HORIZONTAL }

    /** 拉过头的方向: 给了列表方向的 (带停靠位的) 一开始就定了, 否则按最近一次拖动的方向. */
    private var axis = when (orientation) {
        Orientation.Vertical -> Axis.VERTICAL
        Orientation.Horizontal -> Axis.HORIZONTAL
        null -> Axis.UNKNOWN
    }

    private var size = Size.Zero

    /** 手指拉过头了多少 (px, 未经橡皮筋): 拉开起点那头 (上 / 左) 为正, 终点那头为负; 在内容范围里为 0. */
    private val overscrollState = mutableStateOf(Offset.Zero)
    private var overscroll: Offset
        get() = overscrollState.value
        set(value) {
            overscrollState.value = value
            changedSinceDraw = true
        }

    /** 上次画之后 [overscroll] 改过 (弹簧或手指在推它). */
    private var changedSinceDraw = true

    /** 甩出去的那一帧没滚完的量 (到头了). */
    private var lastFlingUnconsumed = Offset.Zero

    /** 滚动方向上起点那头的停靠位 (px), 0 = 没有. */
    private val detent: Float
        get() = when {
            axis == Axis.UNKNOWN -> 0f
            overscroll.along() > 0f -> latchedDetent
            else -> startDetent().coerceAtLeast(0f)
        }

    /**
     * 起点那头这一下拉开时定下的停靠位 (px): 手指从 0 拉开的那一刻取 [startDetent], 回到 0 之前不变 —— 拉着的途中页面换了能不能停靠
     * (如 hero 态退回轮播的那段过渡刚走完), 同一截拉开的量不会突然换一种算法 (内容当场跳一下). 甩到头冲出去的那一下为 0 (照橡皮筋),
     * 手指接住它时重取 (见 [latchStartDetent]).
     */
    private var latchedDetent = 0f

    /** 这一下拉开时定下的下拉刷新触发距离 (px, 同 [latchedDetent] 一起定); 0 = 停靠位以内跟手的那种用法. */
    private var latchedTrigger = 0f

    /** 拉的方向上的视口长 (橡皮筋按它算). */
    private val dimension: Float get() = if (axis == Axis.HORIZONTAL) size.width else size.height

    /** 拉过头 [o] (手指的量) 时内容挪多少: 下拉刷新的用法照橡皮筋, 否则停靠位 [d] 以内跟手. */
    private fun offsetOf(o: Float, d: Float, dimension: Float): Float =
        if (latchedTrigger > 0f) TvTouchScrollPhysics.rubberBand(o, dimension) else TvTouchScrollPhysics.detentOffset(o, d, dimension)

    /** [offsetOf] 反过来: 内容挪了 [v] 时手指拉过头了多少. */
    private fun overscrollOf(v: Float, d: Float, dimension: Float): Float =
        if (latchedTrigger > 0f) TvTouchScrollPhysics.rubberBandInverse(v, dimension) else TvTouchScrollPhysics.detentOverscroll(v, d, dimension)

    /** 停在停靠位 [d] 上时的拉过头量 (手指的量). */
    private fun restOverscroll(d: Float): Float = overscrollOf(d, d, dimension)

    /** 内容此刻挪了多少 (px): [overscroll] 过橡皮筋 (起点那头有停靠位时停靠位以内跟手). */
    private val visible: Offset
        get() {
            val o = overscrollState.value
            if (size.width == 0f || size.height == 0f) return Offset.Zero
            val d = detent
            return Offset(
                if (axis == Axis.HORIZONTAL) offsetOf(o.x, d, size.width) else TvTouchScrollPhysics.rubberBand(o.x, size.width),
                if (axis == Axis.VERTICAL) offsetOf(o.y, d, size.height) else TvTouchScrollPhysics.rubberBand(o.y, size.height),
            )
        }

    private val visibleOffset: IntOffset get() = visible.round()

    override val pullPx: Float get() = visible.along()

    /** 停在停靠位上 (不在弹, 拉开的量正好是停靠位). */
    override val restingOnDetent: Boolean
        get() = springScope == null && detent > 0f && abs(overscroll.along() - restOverscroll(detent)) < RESTING_TOLERANCE

    /** 正在弹的弹簧的目标是停靠位 (见 [settleTo]); 快照状态 */
    private var settleTarget by mutableStateOf(0f)

    /** 正在弹的弹簧此刻的速度 (px/s, 推的是 [overscroll]). */
    private var springVelocity = 0f

    override val settlingToDetent: Boolean get() = springScope != null && settleTarget > 0f

    override fun restOnDetent(): Boolean {
        val d = startDetent().coerceAtLeast(0f)
        if (d <= 0f || axis == Axis.UNKNOWN) return false
        springScope?.cancel()
        springScope = null
        latchedDetent = d
        latchedTrigger = refreshTrigger().coerceAtLeast(0f)
        overscroll = offsetAlong(restOverscroll(d))
        return true
    }

    /**
     * 拉开着、在弹. 停在停靠位上不算: 列表按下时看这个, 是的话这一下当成接住 (当场开始拖, 不等触摸阈值), 里面的点击收不到 ——
     * 停在大图状态时点下面的卡片会没反应. 停着时照常, 拖过阈值才开始拖 (往回拖照样先收停靠位).
     */
    override val isInProgress: Boolean get() = !pressPassesBounce && awayFromRest

    /** 拉开着或在弹 (停在停靠位上不算). */
    private val awayFromRest: Boolean get() = !restingOnDetent && visibleOffset.toOffset().getDistance() > 0.5f

    /** 手指这一下是在快弹到位时按下的: 列表不当成接住, 点击交给里面 (弹簧接着走完; 手指真的拖起来时照常当场停住). */
    private var pressPassesBounce = false

    /** 这个列表正在甩的那一下 (见 [TvTouchFlingStop]). */
    private val flingStop = TvTouchFlingStop()

    /** 手指按下 (先于列表判断这一下要不要当成接住). [density] = 每 dp 多少像素. */
    private fun onPress(density: Float) {
        flingStop.onPress(density)
        val remaining = visible.along() - offsetOf(settleTarget, detent, dimension)
        pressPassesBounce = springScope != null && TvTouchScrollPhysics.tapPassesBounce(remaining / density, springVelocity / density)
    }

    /**
     * 正在弹的弹簧所在的协程 (甩动那一段的); 手指拖动时取消它. 是快照状态: [restingOnDetent] 读它, 弹到停靠位停住的那一刻 (拉开的量
     * 在最后一帧已经到位、不再变) 要让读的地方知道.
     */
    private var springScope: CoroutineScope? by mutableStateOf(null)

    override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset {
        val caughtSpring = springScope != null
        springScope?.cancel()
        springScope = null
        axis = when {
            delta.x != 0f && delta.y == 0f -> Axis.HORIZONTAL
            delta.y != 0f && delta.x == 0f -> Axis.VERTICAL
            else -> axis
        }
        return when (source) {
            NestedScrollSource.UserInput -> {
                latchStartDetent(caughtSpring)
                // 往回拖先收拉过头的那截, 剩下的给内容滚; 内容滚不动的进拉过头
                val (x, newX) = dragAvailable(delta.x, overscroll.x)
                val (y, newY) = dragAvailable(delta.y, overscroll.y)
                overscroll = Offset(newX, newY)
                val available = Offset(x, y)
                val unconsumed = available - fromList { performScroll(available) }
                overscroll += unconsumed
                lastFlingUnconsumed = Offset.Zero
                delta - unconsumed
            }

            NestedScrollSource.SideEffect -> {
                // 惯性不进拉过头: 到头时记下没滚完的量, 甩动停下后由 applyToFling 起弹簧
                val unconsumed = delta - fromList { performScroll(delta) }
                lastFlingUnconsumed = unconsumed
                delta - unconsumed
            }

            else -> fromList { performScroll(delta) }
        }
    }

    /**
     * 手指拖动时定起点那头的停靠位 (见 [latchedDetent]): 从 0 拉开时取 [startDetent]; 手指接住正在弹的那一下 ([caughtSpring]) 时, 甩到头冲出去的那下
     * 没有停靠位, 接住后照拉开算 —— 页面能停靠就换成停靠位, 拉开的量换成此刻看到的位置对应的量 (内容不跳), 拉过一半松手照样停在那里.
     */
    private fun latchStartDetent(caughtSpring: Boolean) {
        val d = startDetent().coerceAtLeast(0f)
        when {
            overscroll.along() <= 0f -> {
                latchedDetent = d
                latchedTrigger = refreshTrigger().coerceAtLeast(0f)
            }
            caughtSpring && latchedDetent == 0f && d > 0f -> {
                val seen = visible.along()
                latchedDetent = d
                latchedTrigger = refreshTrigger().coerceAtLeast(0f)
                overscroll = offsetAlong(overscrollOf(seen, d, dimension))
            }
        }
    }

    /** 正在经 [applyToScroll] / [applyToFling] 滚列表: 这时 [shortListPull] 听到的是同一下, 不再接一遍 */
    private var listScrolling = false

    private inline fun <T> fromList(scroll: () -> T): T {
        val outer = listScrolling
        listScrolling = true
        try {
            return scroll()
        } finally {
            listScrolling = outer
        }
    }

    override val shortListPull: NestedScrollConnection = object : NestedScrollConnection {
        private fun pull(available: Offset): Offset {
            val delta = offsetAlong(available.along())
            applyToScroll(delta, NestedScrollSource.UserInput) { if (it.along() < 0f) it else Offset.Zero }
            return delta
        }

        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
            if (!listScrolling && source == NestedScrollSource.UserInput && latchedTrigger > 0f && overscroll.along() > 0f) pull(available) else Offset.Zero

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
            if (!listScrolling && source == NestedScrollSource.UserInput && available.along() > 0f && refreshTrigger() > 0f) pull(available) else Offset.Zero

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (listScrolling || latchedTrigger <= 0f || overscroll.along() <= 0f) return Velocity.Zero
            applyToFling(available) { Velocity.Zero }
            return available
        }
    }

    /** 手指拖了 [delta] 时: 给内容滚多少, 拉过头变成多少. */
    private fun dragAvailable(delta: Float, pulled: Float): Pair<Float, Float> {
        val after = pulled + delta
        return when {
            delta >= 0f && pulled <= 0f -> if (after > 0f) after to 0f else 0f to after
            delta <= 0f && pulled >= 0f -> if (after < 0f) after to 0f else 0f to after
            else -> 0f to after
        }
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        // 起点那头拉着松手、落点过了停靠位的一半 (下拉刷新的用法: 内容挪过触发距离): 带着手指的速度吸到停靠位, 不甩内容
        val d = detent
        val o = overscroll.along()
        val settle = d > 0f && o > 0f && if (latchedTrigger > 0f) {
            visible.along() >= latchedTrigger
        } else {
            TvTouchScrollPhysics.detentSettle(visible.along(), velocity.along(), d) > 0f
        }
        if (settle) {
            settleTo(restOverscroll(d), velocity.along())
            return
        }
        val available = releaseFromOverscroll(velocity)
        val left = available - fromList { withContext(flingStop) { performFling(available) } }
        val unconsumed = lastFlingUnconsumed.along()
        if (unconsumed == 0f && overscroll == Offset.Zero) return
        // 甩到头冲出去 (不是拉着松手的那截): 不进停靠位, 照橡皮筋
        if (overscroll == Offset.Zero) latchedDetent = 0f
        playSpring(unconsumed, left.along(), TvTouchScrollPhysics.BOUNCE_STIFFNESS)
    }

    /** 拉着松手、速度朝里或不动: 先弹回, 越过边界时剩下的速度返回给内容甩; 否则原样返回. */
    private suspend fun releaseFromOverscroll(velocity: Velocity): Velocity {
        val v = velocity.along()
        val o = overscroll.along()
        if (!(v <= 0f && o > 0f || v >= 0f && o < 0f)) return velocity
        return velocityAlong(playSpring(0f, v, TvTouchScrollPhysics.RELEASE_STIFFNESS))
    }

    /**
     * 从拉过头 + [unconsumed] 起, 带着 [velocity] 弹回 0. [TvTouchScrollPhysics.RELEASE_STIFFNESS] 那种越过边界就停, 返回那一刻的速度;
     * 另一种弹完返回 0. 被手指拖动取消时拉过头停在那里.
     */
    private suspend fun playSpring(unconsumed: Float, velocity: Float, stiffness: Float): Float {
        val releasing = stiffness == TvTouchScrollPhysics.RELEASE_STIFFNESS
        val initial = overscroll.along() + unconsumed
        val initialSign = sign(initial)
        springVelocity = velocity
        springScope?.cancel()
        settleTarget = 0f
        springScope = CoroutineScope(currentCoroutineContext())
        springScope?.run {
            AnimationState(initialValue = initial, initialVelocity = velocity).animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 1f,
                    stiffness = stiffness,
                    visibilityThreshold = TvTouchScrollPhysics.SPRING_VISIBILITY_THRESHOLD,
                ),
            ) {
                overscroll = offsetAlong(value)
                springVelocity = this.velocity
                if (releasing && initialSign != 0f && sign(value) != initialSign) cancelAnimation()
            }
            springScope = null
        }
        if (currentCoroutineContext().isActive) overscroll = Offset.Zero
        return if (releasing) springVelocity else 0f
    }

    /** 拉过头的量 (未经橡皮筋) 带着速度 [velocity] 弹到 [target] (停靠位或 0) 停住, 不越过去接着甩. 被手指拖动取消时停在那里. */
    private suspend fun settleTo(target: Float, velocity: Float) {
        springVelocity = velocity
        springScope?.cancel()
        settleTarget = target
        springScope = CoroutineScope(currentCoroutineContext())
        springScope?.run {
            AnimationState(initialValue = overscroll.along(), initialVelocity = velocity).animateTo(
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = 1f,
                    stiffness = TvTouchScrollPhysics.RELEASE_STIFFNESS,
                    visibilityThreshold = TvTouchScrollPhysics.SPRING_VISIBILITY_THRESHOLD,
                ),
            ) {
                overscroll = offsetAlong(value)
                springVelocity = this.velocity
            }
            springScope = null
        }
        if (currentCoroutineContext().isActive) overscroll = offsetAlong(target)
    }

    override suspend fun collapse() {
        if (overscroll == Offset.Zero) return
        settleTo(0f, 0f)
    }

    override suspend fun expand() {
        val d = startDetent().coerceAtLeast(0f)
        if (d <= 0f || axis == Axis.UNKNOWN || dimension <= 0f) return
        latchedDetent = d
        latchedTrigger = refreshTrigger().coerceAtLeast(0f)
        settleTo(restOverscroll(d), 0f)
    }

    private fun Offset.along(): Float = when (axis) {
        Axis.UNKNOWN -> 0f
        Axis.VERTICAL -> y
        Axis.HORIZONTAL -> x
    }

    private fun Velocity.along(): Float = Offset(x, y).along()

    private fun offsetAlong(value: Float): Offset = when (axis) {
        Axis.UNKNOWN -> Offset.Zero
        Axis.VERTICAL -> Offset(0f, value)
        Axis.HORIZONTAL -> Offset(value, 0f)
    }

    private fun velocityAlong(value: Float): Velocity = offsetAlong(value).let { Velocity(it.x, it.y) }

    /**
     * 滚动被打断 (没走到 applyToFling) 时拉过头会停在半路: 画的时候没有手指按着、也没在弹、也不是停在停靠位上, 就收回.
     */
    private fun onDraw(pointersDown: Int) {
        if (!changedSinceDraw && awayFromRest && pointersDown == 0) overscrollState.value = Offset.Zero
        changedSinceDraw = false
    }

    /** 内容按 [visibleOffset] 挪 (只改摆放, 不重新测量); 记下视口大小给橡皮筋用, 数着按下的手指. */
    override val node: DelegatableNode = object : Modifier.Node(), LayoutModifierNode, LayoutAwareModifierNode, DrawModifierNode,
        PointerInputModifierNode {
        private var pointersDown = 0

        override fun onRemeasured(size: IntSize) {
            this@TvTouchOverscrollEffect.size = size.toSize()
        }

        override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
            val placeable = measurable.measure(constraints)
            return layout(placeable.width, placeable.height) {
                placeable.placeWithLayer(visibleOffset)
            }
        }

        override fun ContentDrawScope.draw() {
            onDraw(pointersDown)
            drawContent()
        }

        override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
            if (pass != PointerEventPass.Initial) return
            when (pointerEvent.type) {
                PointerEventType.Scroll -> flingStop.byWheel = true
                PointerEventType.Press, PointerEventType.PanStart -> flingStop.byWheel = false
            }
            for (change in pointerEvent.changes) {
                if (change.changedToDownIgnoreConsumed()) {
                    if (pointersDown++ == 0) onPress(requireDensity().density)
                } else if (change.changedToUpIgnoreConsumed()) {
                    pointersDown = (pointersDown - 1).coerceAtLeast(0)
                }
            }
            if (pointersDown == 0) pressPassesBounce = false
        }

        override fun onCancelPointerInput() {
            pointersDown = 0
            pressPassesBounce = false
        }
    }
}
