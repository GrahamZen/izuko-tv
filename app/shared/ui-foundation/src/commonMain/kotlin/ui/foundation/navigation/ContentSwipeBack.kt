/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.navigation

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.math.abs

/**
 * 整页右滑返回 (iOS 26 起系统导航的做法): 不只左边缘, 页面上任意一处往右拖都是返回。拖动换成返回事件送进 Compose 的
 * 返回事件分发器, 与左边缘右滑同一条路 (见 [PlatformBackGesture]): 没有别的处理时页面导航跟着手指走; 多选、看大图这些
 * 「返回前先退出」的处理照样先接到 (它们松手才执行)。返回的 Modifier 挂在页面导航外面, 覆盖所有页面。
 *
 * 什么时候算返回:
 * - [enabled] 为 true (调用方决定哪些页不接, 如播放页、主界面), 且分发器里有启用着的返回处理 (栈里有上一页, 或页面在多选等状态);
 * - 手指落下处不在左边缘 [CONTENT_SWIPE_EDGE_ZONE] 以内: 那一条留给平台自己的边缘右滑, 两边不抢;
 * - 往右拖过触摸阈值, 横向是竖向的 [CONTENT_SWIPE_DIRECTION_RATIO] 倍以上, 并且没有谁先接了这次拖动
 *   (竖滚的列表在竖拖、横排在横滑、滑块、拖进度条都会先接; 先往左、先往上下的都不算);
 * - 横着能滚的东西 (横排、翻页) 在它最左头时往右拖: 它这一下滚不动, 剩下的交上来, 也算返回 —— 只认这次拖动一开头就滚不动的,
 *   先往左滚了一截再拖回到头的不算 (照 iOS 26: 滚动视图在最左头时才让出返回)。
 *
 * 拖动中进度 = 拖过的距离 ÷ 页面宽。松手时拖过页面宽的 [CONTENT_SWIPE_COMPLETE_FRACTION] 或往右甩得够快
 * ([CONTENT_SWIPE_COMPLETE_VELOCITY]) 就返回, 往左甩或拖得不够就退回去 ([contentSwipeShouldComplete])。
 * 退回由这里把进度用动画送回 0 ([CONTENT_SWIPE_SETTLE_MAX_MILLIS] 以内), 到 0 才报取消: 页面导航收到取消时已经在原位, 它自己那段
 * 「从当前进度退回去」没有东西可退 (那段在 navigation3-ui 1.2.0-alpha02 里每帧另起协程 seekTo, 会停在半路, 页面右移一截、下面一页已撤掉露黑底)。
 * 退回途中不起新的返回。横排那条来路在手指抬起时一定收尾 (不只等它报甩动)。
 * 只是挂上这个 Modifier 不会改别的手势: 下面的东西先拿到触摸, 这里只在没人要的拖动上起返回; 起了以后才把这次拖动吃掉。
 */
@Composable
fun rememberContentSwipeBack(enabled: () -> Boolean): Modifier {
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher ?: return Modifier
    val density = LocalDensity.current
    val currentEnabled = rememberUpdatedState(enabled)
    val scope = rememberCoroutineScope()
    val swipe = remember(dispatcher) { ContentSwipeBack(scope) }
    swipe.density = density
    swipe.enabled = { currentEnabled.value() }
    DisposableEffect(dispatcher, swipe) {
        dispatcher.addInput(swipe.input)
        onDispose {
            swipe.cancel()
            dispatcher.removeInput(swipe.input)
        }
    }
    return remember(swipe) {
        Modifier
            .nestedScroll(swipe.nestedScroll)
            .pointerInput(swipe) { with(swipe) { detect() } }
            .pointerInput(swipe) { with(swipe) { watchTouchEnd() } }
    }
}

/** 松手时返回还是退回: 拖过 [CONTENT_SWIPE_COMPLETE_FRACTION], 或往右甩得够快; 往左甩一律退回。[velocityX] 单位 px/s。 */
internal fun contentSwipeShouldComplete(progress: Float, velocityX: Float, density: Density): Boolean {
    val fling = with(density) { CONTENT_SWIPE_COMPLETE_VELOCITY.toPx() }
    if (velocityX < -fling) return false
    return progress >= CONTENT_SWIPE_COMPLETE_FRACTION || velocityX >= fling
}

/** 左边缘这么宽以内落下的手指不管, 留给平台的边缘右滑。 */
internal val CONTENT_SWIPE_EDGE_ZONE = 24.dp

/** 横向至少是竖向的这么多倍才算往右拖 (斜着拖的交给竖滚的列表)。 */
internal const val CONTENT_SWIPE_DIRECTION_RATIO = 1.5f

/** 松手时拖过页面宽的这么多就返回。 */
internal const val CONTENT_SWIPE_COMPLETE_FRACTION = 0.3f

/** 松手时往右甩得比这快就返回 (每秒)。 */
internal val CONTENT_SWIPE_COMPLETE_VELOCITY = 500.dp

/** 没返回时进度退回 0 的动画最长这么久 (拖得越远越久, 至少 [CONTENT_SWIPE_SETTLE_MIN_MILLIS])。 */
internal const val CONTENT_SWIPE_SETTLE_MAX_MILLIS = 250

/** 没返回时进度退回 0 的动画最短这么久。 */
internal const val CONTENT_SWIPE_SETTLE_MIN_MILLIS = 120

/**
 * 一次整页右滑的状态。两条来路, 同一时刻只有一条在推: 手指拖在没人要的地方 ([detect], 从触摸事件直接算),
 * 或拖在最左头的横排上 ([nestedScroll], 从横排交上来的滚动量算)。退回的动画在 [scope] 里跑。
 */
private class ContentSwipeBack(private val scope: CoroutineScope) {
    var density: Density = Density(1f)
    var enabled: () -> Boolean = { false }

    val input = Input()

    /** 页面宽 (px), 进度的分母 */
    private var width = 1f

    /** 正在推的那条来路; null = 没在返回 */
    private var active: Source? = null

    /** 没返回、正把进度送回 0 的那段动画; 跑完才报取消 */
    private var settling: Job? = null
    private var startX = 0f
    private var touchY = 0f
    private var dragged = 0f

    /** 这次触摸是否允许起返回 (落下时判一次: 开着、有处理、不在左边缘) */
    private var allowed = false

    /** 横排那条来路这次触摸判过没有 (第一下滚动量到了就判, 之后不再改) */
    private var nestedDecided = false
    private var nestedReleased = false

    private enum class Source { Pointer, Nested }

    class Input : NavigationEventInput() {
        var hasEnabledHandlers = false
            private set

        override fun onHasEnabledHandlersChanged(hasEnabledHandlers: Boolean) {
            this.hasEnabledHandlers = hasEnabledHandlers
        }

        fun started(event: NavigationEvent) = dispatchOnBackStarted(event)
        fun progressed(event: NavigationEvent) = dispatchOnBackProgressed(event)
        fun completed() = dispatchOnBackCompleted()
        fun cancelled() = dispatchOnBackCancelled()
    }

    private fun event(): NavigationEvent = NavigationEvent(
        touchX = startX + dragged,
        touchY = touchY,
        progress = (dragged / width).coerceIn(0f, 1f),
        swipeEdge = NavigationEvent.EDGE_LEFT,
    )

    private fun start(source: Source, x: Float, y: Float) {
        active = source
        nestedReleased = false
        startX = x
        touchY = y
        dragged = 0f
        logger.info { "Content swipe back started (${source.name})" }
        input.started(event())
    }

    private fun drag(dx: Float) {
        dragged = (dragged + dx).coerceAtLeast(0f)
        input.progressed(event())
    }

    private fun finish(velocityX: Float) {
        val source = active ?: return
        active = null
        val progress = (dragged / width).coerceIn(0f, 1f)
        if (contentSwipeShouldComplete(progress, velocityX, density)) {
            logger.info { "Content swipe back completed (${source.name}, progress $progress)" }
            input.completed()
        } else {
            logger.info { "Content swipe back released at progress $progress (${source.name}), settling back" }
            settleBack(progress)
        }
    }

    /** 没返回: 进度用动画送回 0 再报取消 (见 [rememberContentSwipeBack] 的说明) */
    private fun settleBack(progress: Float) {
        val millis = (CONTENT_SWIPE_SETTLE_MIN_MILLIS + (CONTENT_SWIPE_SETTLE_MAX_MILLIS - CONTENT_SWIPE_SETTLE_MIN_MILLIS) * progress / CONTENT_SWIPE_COMPLETE_FRACTION)
            .toInt().coerceAtMost(CONTENT_SWIPE_SETTLE_MAX_MILLIS)
        settling = scope.launch {
            animate(dragged, 0f, animationSpec = tween(millis, easing = FastOutSlowInEasing)) { value, _ ->
                dragged = value
                input.progressed(event())
            }
            if (settling === coroutineContext[Job]) endSettling()
        }
    }

    private fun endSettling() {
        settling ?: return
        settling = null
        dragged = 0f
        input.cancelled()
    }

    /** 当场取消 (离开组合、触摸被打断): 推着的或退回途中的都马上报取消 */
    fun cancel() {
        if (active != null) {
            active = null
            input.cancelled()
            return
        }
        val job = settling ?: return
        job.cancel()
        endSettling()
    }

    /** 这次触摸抬起 (或被打断) 时横排那条来路还没收尾: 等一帧让横排先报甩动, 还没收尾就按没甩处理 */
    suspend fun PointerInputScope.watchTouchEnd() {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            do {
                // 在子列表处理抬起之前识别系统取消。正常松手在 Final 阶段也可能已经被子列表消费。
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (active == Source.Nested && event.changes.none { it.pressed } && event.changes.any { it.isConsumed }) {
                    cancel()
                    return@awaitEachGesture
                }
            } while (event.changes.any { it.pressed })
            if (active != Source.Nested) return@awaitEachGesture
            nestedReleased = true
            scope.launch {
                withFrameNanos { }
                if (active == Source.Nested && nestedReleased) finish(0f)
            }
        }
    }

    suspend fun PointerInputScope.detect() {
        awaitEachGesture {
            width = size.width.toFloat().coerceAtLeast(1f)
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // 新的一次触摸: 横排那条来路重新判
            nestedDecided = false
            allowed = enabled() && input.hasEnabledHandlers && settling == null && down.position.x >= CONTENT_SWIPE_EDGE_ZONE.toPx()
            if (!allowed) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            val velocity = VelocityTracker()
            velocity.addPointerInputChange(down)
            var total = Offset.Zero
            // 判: 在最后一轮看 (下面的东西都处理过了), 有人接了这次拖动就不管
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                if (event.changes.size > 1) return@awaitEachGesture
                val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                // 按下那一下本身 (这一轮里点按的东西已经把它吃了) 不算有人接了拖动, 只看之后的移动
                if (!change.previousPressed) continue
                if (!change.pressed || change.isConsumed) return@awaitEachGesture
                velocity.addPointerInputChange(change)
                total += change.positionChange()
                val ax = abs(total.x)
                val ay = abs(total.y)
                if (ax <= slop && ay <= slop) continue
                if (total.x > slop && ax >= ay * CONTENT_SWIPE_DIRECTION_RATIO) break
                // 往左、往上下, 或斜着: 不是返回
                return@awaitEachGesture
            }
            // 横排那条来路已经起了 (同一次触摸不会两条都起)
            if (active != null) return@awaitEachGesture
            start(Source.Pointer, down.position.x, down.position.y)
            try {
                // 推: 在第一轮就吃掉, 下面的东西 (竖滚的列表等) 不再起拖动
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null) {
                        cancel()
                        return@awaitEachGesture
                    }
                    velocity.addPointerInputChange(change)
                    if (!change.pressed) {
                        if (change.isConsumed) {
                            cancel()
                            return@awaitEachGesture
                        }
                        change.consume()
                        finish(velocity.calculateVelocity().x)
                        return@awaitEachGesture
                    }
                    drag(change.positionChange().x)
                    change.consume()
                }
            } catch (e: CancellationException) {
                cancel()
                throw e
            }
        }
    }

    /** 横排交上来的滚动量: 这次触摸第一下就滚不动且往右, 起返回; 起了以后横向的量都归返回 (横排不再动)。 */
    val nestedScroll = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (active != Source.Nested || source != NestedScrollSource.UserInput) return Offset.Zero
            drag(available.x)
            return Offset(available.x, 0f)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || nestedDecided || active != null) return Offset.Zero
            // 量是 0 的那一下不算 (拖过阈值那一刻可能先报一个 0); 「滚了」按半个像素判 (滚不动时报的消耗量会带一点浮点误差或 -0)
            if (consumed.isNegligible() && available.isNegligible()) return Offset.Zero
            nestedDecided = true
            if (!allowed || !consumed.isNegligible()) return Offset.Zero
            if (available.x <= 0f || available.x < abs(available.y) * CONTENT_SWIPE_DIRECTION_RATIO) return Offset.Zero
            start(Source.Nested, 0f, 0f)
            drag(available.x)
            return Offset(available.x, 0f)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (active != Source.Nested) return Velocity.Zero
            // 取消触摸时子列表可能先发零速 fling，等确实收到正常抬起才允许提交返回。
            if (nestedReleased) finish(available.x)
            return Velocity(available.x, 0f)
        }
    }
}

/** 半个像素以内算没动 (滚不动时报的消耗量会带一点浮点误差或 -0) */
private fun Offset.isNegligible(): Boolean = abs(x) < 0.5f && abs(y) < 0.5f

private val logger = logger<ContentSwipeBack>()
