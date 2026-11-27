/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.foundation.tv.TvTouchScrollPhysics
import kotlin.math.abs

/**
 * 触屏上横幅照手机的通知横幅划走: 往右 (屏幕边那头) 或往上划, 横幅跟着手指走、越远越淡; 划过一段 (宽的 [TV_NOTICE_BANNER_SWIPE_X]、
 * 高的 [TV_NOTICE_BANNER_SWIPE_Y]) 或甩得够快 ([TV_NOTICE_BANNER_SWIPE_FLING]) 就飞出去, 然后 [onDismiss] (同按返回, 不算看过);
 * 不够松手弹回原处. 往左、往下拉得动一点但很沉, 松手弹回. 换了一个横幅 ([key]) 从原处起.
 *
 * 手指过了触摸阈值才算划 (之前还是点按、长按), 从那一下起横幅照手指按下时的位置算, 紧贴着手指 (同系统通知的划走, 不落后一个阈值).
 * 手势量在横幅挪动之外的那一层 (这个修饰符的手势在挪动之前): 横幅跟着手指挪, 手指在手势里的坐标不跟着变. 划起来以后里面的点按、
 * 长按作废 (手势吃掉了移动).
 */
@Composable
internal fun Modifier.tvNoticeBannerSwipe(key: Any, onDismiss: () -> Unit): Modifier {
    val offset = remember(key) { Animatable(Offset.Zero, Offset.VectorConverter) }
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    return this
        .pointerInput(key) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val tracker = VelocityTracker()
                tracker.addPointerInputChange(down)
                // 接住还在飞回原处的横幅: 从它现在的位置接着拖
                val start = offset.value
                fun follow(position: Offset) {
                    val finger = start + (position - down.position)
                    val target = Offset(
                        if (finger.x >= 0f) finger.x else finger.x * TV_NOTICE_BANNER_SWIPE_RESIST,
                        if (finger.y <= 0f) finger.y else finger.y * TV_NOTICE_BANNER_SWIPE_RESIST,
                    )
                    scope.launch { offset.snapTo(target) }
                }

                val slop = awaitTouchSlopOrCancellation(down.id) { change, _ ->
                    change.consume()
                    tracker.addPointerInputChange(change)
                } ?: return@awaitEachGesture
                follow(slop.position)
                val ended = drag(slop.id) { change ->
                    change.consume()
                    tracker.addPointerInputChange(change)
                    follow(change.position)
                }
                val velocity = if (ended) tracker.calculateVelocity() else Velocity.Zero
                scope.release(offset, size, velocity, TV_NOTICE_BANNER_SWIPE_FLING.toPx(), TV_NOTICE_BANNER_SWIPE_OVERSHOOT.toPx()) { dismiss() }
            }
        }
        .graphicsLayer {
            val o = offset.value
            translationX = o.x
            translationY = o.y
            val far = maxOf(abs(o.x) / size.width.coerceAtLeast(1f), abs(o.y) / size.height.coerceAtLeast(1f))
            alpha = 1f - far.coerceIn(0f, 1f) * TV_NOTICE_BANNER_SWIPE_FADE
            // 淡的时候不进离屏层: 进的话超出横幅框的阴影被裁掉
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
}

/** 松手: 往右 / 往上够了 (挪得够远, 或往那头甩得够快) 就飞出去再 [dismiss]; 两头都够按挪得多的那头; 不够弹回原处 */
private fun CoroutineScope.release(
    offset: Animatable<Offset, *>,
    size: IntSize,
    velocity: Velocity,
    flingPx: Float,
    overshootPx: Float,
    dismiss: () -> Unit,
) {
    val o = offset.value
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    val right = o.x > w * TV_NOTICE_BANNER_SWIPE_X || velocity.x > flingPx
    val up = -o.y > h * TV_NOTICE_BANNER_SWIPE_Y || -velocity.y > flingPx
    val away = tween<Offset>(TV_NOTICE_BANNER_SWIPE_AWAY_MILLIS, easing = FastOutLinearInEasing)
    launch {
        when {
            right && (!up || o.x >= -o.y) -> {
                offset.animateTo(Offset(w + overshootPx, o.y), away)
                dismiss()
            }

            up -> {
                offset.animateTo(Offset(o.x, -(h + overshootPx * 2)), away)
                dismiss()
            }

            else -> offset.animateTo(Offset.Zero, spring(dampingRatio = 1f, stiffness = TvTouchScrollPhysics.RELEASE_STIFFNESS))
        }
    }
}

/** 往右划过横幅宽的这一截 / 往上划过高的这一截, 松手就划走. */
private const val TV_NOTICE_BANNER_SWIPE_X = 0.35f
private const val TV_NOTICE_BANNER_SWIPE_Y = 0.5f

/** 往右 / 往上甩得比这快 (每秒), 没划够也划走. */
private val TV_NOTICE_BANNER_SWIPE_FLING = 500.dp

/** 往左、往下拉: 横幅只挪手指的这么多. */
private const val TV_NOTICE_BANNER_SWIPE_RESIST = 0.2f

/** 划走时飞出去的时长, 飞过边再多出去的一截. */
private const val TV_NOTICE_BANNER_SWIPE_AWAY_MILLIS = 180
private val TV_NOTICE_BANNER_SWIPE_OVERSHOOT = 40.dp

/** 挪开一整个宽 (或高) 时淡掉多少. */
private const val TV_NOTICE_BANNER_SWIPE_FADE = 0.6f
