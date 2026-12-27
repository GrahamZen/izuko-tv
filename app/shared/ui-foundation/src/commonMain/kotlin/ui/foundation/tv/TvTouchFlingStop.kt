/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext

/**
 * 一个列表上正在甩的那一下, 手指按下时能当场停住它.
 *
 * Compose 的列表只要还在滚 (isScrollInProgress), 按下就当场开始拖动, 里面被点的那一项收不到点击, 不管滑得多慢 —— 减速的尾巴有几秒, 看着早就停了.
 * 列表的拉过头效果先于列表看到按下, 它经协程上下文把这一份交给甩动 ([TvTouchStoppableFling]); 按下时滑得慢
 * ([TvTouchScrollPhysics.tapPassesScroll]) 就让甩动在这次按下的派发里同步结束, 列表随即转为不在滚, 这一下照常算点击.
 */
internal class TvTouchFlingStop : AbstractCoroutineContextElement(TvTouchFlingStop) {
    companion object Key : CoroutineContext.Key<TvTouchFlingStop>

    /** 甩动此刻的速度 (px/s, 带符号). */
    var velocity = 0f

    /** 当场结束正在甩的这一下; null = 没在甩. */
    var stop: (() -> Unit)? = null

    /** 最近一次滚动是鼠标滚轮滚的 (不是手指或触控板). */
    var byWheel = false

    /** 手指按下: 滑得慢就当场停住. [density] = 每 dp 多少像素. */
    fun onPress(density: Float) {
        if (TvTouchScrollPhysics.tapPassesScroll(velocity / density)) stop?.invoke()
    }
}

/**
 * 照 [fling] 甩, 多一条: 滑得慢时手指按下就当场停住 (见 [TvTouchFlingStop]). 滚多远、怎么减速都是 [fling] 的.
 * 滚轮滚完不甩, 同平台默认: 平台只对自己的甩动免去滚轮的惯性, 包了这一层它认不出来.
 */
internal class TvTouchStoppableFling(private val fling: FlingBehavior) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        val context = currentCoroutineContext()
        val press = context[TvTouchFlingStop]
        val dispatcher = context[ContinuationInterceptor] as? CoroutineDispatcher
        val clock = context[MonotonicFrameClock]
        if (press == null || dispatcher == null || clock == null) return with(fling) { performFling(initialVelocity) }
        if (press.byWheel) return 0f

        val frames = FrameTimes(clock)
        val measured = MeasuredScroll(this, frames, press)
        try {
            return suspendCancellableCoroutine { continuation ->
                press.velocity = initialVelocity
                // 甩动另起一个协程, 停住时不等它收尾. 不经派发直接恢复: 停住要在按下的那次派发里就生效
                val running = CoroutineScope(context.minusKey(Job) + frames).launch(start = CoroutineStart.UNDISPATCHED) {
                    val result = runCatching { with(fling) { measured.performFling(initialVelocity) } }
                    if (!continuation.isActive) return@launch
                    with(continuation) {
                        result.fold(
                            onSuccess = { dispatcher.resumeUndispatched(it) },
                            onFailure = { dispatcher.resumeUndispatchedWithException(it) },
                        )
                    }
                }
                continuation.invokeOnCancellation { running.cancel() }
                press.stop = {
                    running.cancel()
                    if (continuation.isActive) with(continuation) { dispatcher.resumeUndispatched(0f) }
                }
            }
        } finally {
            press.stop = null
        }
    }
}

/** 记下最近一帧的时间, 甩动照它算每帧滚多少. */
private class FrameTimes(private val clock: MonotonicFrameClock) : MonotonicFrameClock {
    var nanos = 0L
        private set

    override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = clock.withFrameNanos {
        nanos = it
        onFrame(it)
    }
}

/** 甩动每帧滚的量照样交给列表, 顺带按两帧的间隔算出速度报给 [press]. */
private class MeasuredScroll(
    private val list: ScrollScope,
    private val frames: FrameTimes,
    private val press: TvTouchFlingStop,
) : ScrollScope {
    private var last = 0L

    override fun scrollBy(pixels: Float): Float {
        val now = frames.nanos
        if (last != 0L && now > last) press.velocity = pixels * 1_000_000_000f / (now - last)
        last = now
        return list.scrollBy(pixels)
    }
}
