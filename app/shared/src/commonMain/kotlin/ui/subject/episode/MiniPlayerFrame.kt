/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 应用内小窗的框 (见 [TouchMiniPlayerHost]): 只管摆在哪、多大, 不管里面放什么. 铺满 [modifier] 给的整块, 小窗停在里面让开 [padding] 的区域里, 16:9.
 * - 位置: 停在四个角之一 ([corner], 0 左上 1 右上 2 左下 3 右下); 拖动时跟手, 松手按位置加手速推出的落点吸到最近的角.
 * - 收到边上 ([stashed], 同 iPhone 的画中画): 松手时有四成以上拖出了区域左右边 (或横着往那边甩, 推出的落点出去四成), 就收到整块的那一边, 只露 [MINI_PLAYER_STASH_PEEK] 宽的一条
 *   (压暗加一个朝里的箭头, 视频接着放); 点一下或往里拖回到那一侧的角. 拖动时左右可以拖出区域, 直到只露这一条.
 * - 大小: 宽 = 区域宽 × [widthFraction], 限在 [sizes] 的上下限之间 (且不窄于它的最窄宽度、不高过区域);
 *   双指捏合绕窗口中心缩放, 双击在 [sizes] 的小档与大档之间切换 (贴着所在的角变). 平板与手机各一套 ([MiniPlayerSizes]).
 * [corner]、[widthFraction]、[stashed] 由调用方存着, 收起再出来还是原来的角和大小.
 *
 * 手势挂在 [video] 与 [controls] 之间的一层上: iOS 的视频是 UIKit 原生视图, 手势挂在它的父级上收不到触摸; [controls] 里的按钮在最上面, 点按钮不算点小窗.
 */
@Composable
internal fun MiniPlayerFrame(
    corner: MutableIntState,
    widthFraction: MutableFloatState,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    sizes: MiniPlayerSizes = MiniPlayerSizes.Tablet,
    stashed: MutableState<Boolean> = remember { mutableStateOf(false) },
    /** 能停的区域离整块四边多远 (安全区、边距、让开的顶栏与标签栏); 收到边上时贴的是整块的左右边 */
    padding: PaddingValues = PaddingValues(),
    /**
     * 铺满整块 (系统小窗点「还原」时接住, 见 TouchMiniPlayer.takeover): 不圆角、不投影、不接手势. 视频还是同一个节点,
     * 原生的视频视图不重建, 只是变大.
     */
    fullscreen: Boolean = false,
    video: @Composable BoxScope.() -> Unit,
    controls: @Composable BoxScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val fullWidth = with(density) { maxWidth.toPx() }
        val fullHeight = with(density) { maxHeight.toPx() }
        val areaLeft = with(density) { padding.calculateLeftPadding(direction).toPx() }
        val areaTop = with(density) { padding.calculateTopPadding().toPx() }
        val areaWidth = (fullWidth - areaLeft - with(density) { padding.calculateRightPadding(direction).toPx() }).coerceAtLeast(1f)
        val areaHeight = (fullHeight - areaTop - with(density) { padding.calculateBottomPadding().toPx() }).coerceAtLeast(1f)
        val peek = with(density) { MINI_PLAYER_STASH_PEEK.toPx() }
        val stashFling = with(density) { MINI_PLAYER_STASH_FLING.toPx() }
        val maxWidthPx = minOf(areaWidth * sizes.max, areaHeight * 16f / 9f)
        val minWidthPx = maxOf(with(density) { sizes.minWidth.toPx() }, areaWidth * sizes.min).coerceAtMost(maxWidthPx)
        fun widthOf(fraction: Float) = (areaWidth * fraction).coerceIn(minWidthPx, maxWidthPx)
        fun cornerOffset(corner: Int, width: Float) = Offset(
            areaLeft + if (corner % 2 == 1) (areaWidth - width).coerceAtLeast(0f) else 0f,
            areaTop + if (corner >= 2) (areaHeight - width * 9f / 16f).coerceAtLeast(0f) else 0f,
        )

        // 收在左 / 右边上: 只露 peek 宽的一条, 高度同那个角
        fun stashOffset(corner: Int, width: Float) = Offset(
            if (corner % 2 == 1) fullWidth - peek else peek - width,
            cornerOffset(corner, width).y,
        )

        var cornerIndex by corner
        var isStashed by stashed
        fun restingOffset(width: Float) = if (isStashed) stashOffset(cornerIndex, width) else cornerOffset(cornerIndex, width)

        // 正在显示的宽度比例: 捏合时跟手, 双击时动画过去; 停下来才写回 widthFraction
        var fraction by remember { mutableFloatStateOf(widthFraction.floatValue) }
        // 手指拖着 / 松手吸角途中的位置; null = 停在 cornerIndex 那个角或那一边 (转屏、换大小都跟着走)
        var dragged by remember { mutableStateOf<Offset?>(null) }
        val settle = remember { mutableStateOf<Job?>(null) }
        val scope = rememberCoroutineScope()
        val currentOnTap by rememberUpdatedState(onTap)
        // 收在边上时点一下 / 双击: 回到那一侧的角
        val unstash by rememberUpdatedState {
            val width = widthOf(fraction)
            val from = dragged ?: stashOffset(cornerIndex, width)
            isStashed = false
            settle.value?.cancel()
            settle.value = scope.launch {
                animate(Offset.VectorConverter, from, cornerOffset(cornerIndex, width)) { value, _ -> dragged = value }
                dragged = null
            }
        }

        val width = widthOf(fraction)
        val position = if (fullscreen) Offset.Zero else dragged ?: restingOffset(width)
        val shape = if (fullscreen) RectangleShape else MINI_PLAYER_SHAPE
        val stashedLook by animateFloatAsState(if (isStashed && !fullscreen) 1f else 0f, label = "miniPlayerStashed")
        Box(
            Modifier
                .offset { IntOffset(position.x.roundToInt(), position.y.roundToInt()) }
                .size(
                    with(density) { (if (fullscreen) fullWidth else width).toDp() },
                    with(density) { (if (fullscreen) fullHeight else width * 9f / 16f).toDp() },
                )
                .shadow(if (fullscreen) 0.dp else MINI_PLAYER_ELEVATION, shape)
                .clip(shape)
                .background(Color.Black)
                .testTag(TOUCH_MINI_PLAYER_TAG),
        ) {
            video()
            if (stashedLook > 0f) {
                // 收在边上: 压暗, 露出来那一条正中一个朝里的箭头
                val right = cornerIndex % 2 == 1
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = stashedLook }.background(Color.Black.copy(alpha = MINI_PLAYER_STASH_SCRIM))) {
                    Icon(
                        if (right) Icons.AutoMirrored.Rounded.KeyboardArrowLeft else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        Modifier.align(if (right) Alignment.CenterStart else Alignment.CenterEnd).width(MINI_PLAYER_STASH_PEEK).fillMaxHeight(),
                        tint = Color.White,
                    )
                }
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(fullWidth, fullHeight, areaLeft, areaTop, areaWidth, areaHeight, minWidthPx, maxWidthPx, stashFling, fullscreen) {
                        if (fullscreen) return@pointerInput
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var moving = false
                            var zoomSum = 1f
                            var panSum = Offset.Zero
                            // 手速按手指累计的位移量 (手指在小窗里的坐标随小窗一起动; 小窗的位置又会被区域挡住, 都量不出真的手速)
                            val velocity = VelocityTracker()
                            var finger = Offset.Zero
                            do {
                                val event = awaitPointerEvent()
                                if (event.changes.any { it.isConsumed }) break
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                if (!moving) {
                                    zoomSum *= zoom
                                    panSum += pan
                                    val zoomMotion = abs(1 - zoomSum) * event.calculateCentroidSize(useCurrent = false)
                                    if (zoomMotion > viewConfiguration.touchSlop || panSum.getDistance() > viewConfiguration.touchSlop) {
                                        moving = true
                                        settle.value?.cancel()
                                    }
                                }
                                if (moving) {
                                    val oldWidth = widthOf(fraction)
                                    val newWidth = widthOf(fraction * zoom)
                                    // 绕窗口中心缩放, 再跟着手指平移; 上下不出区域, 左右可以拖出去直到只露一条
                                    val from = dragged ?: restingOffset(oldWidth)
                                    val grow = Offset((newWidth - oldWidth) / 2, (newWidth - oldWidth) * 9f / 16f / 2)
                                    val next = from - grow + pan
                                    fraction = newWidth / areaWidth
                                    val moved = Offset(
                                        next.x.coerceIn(peek - newWidth, fullWidth - peek),
                                        next.y.coerceIn(areaTop, areaTop + (areaHeight - newWidth * 9f / 16f).coerceAtLeast(0f)),
                                    )
                                    dragged = moved
                                    finger += pan
                                    event.changes.firstOrNull()?.let { velocity.addPosition(it.uptimeMillis, finger) }
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                            if (moving) {
                                val endWidth = widthOf(fraction)
                                val endHeight = endWidth * 9f / 16f
                                val start = dragged ?: restingOffset(endWidth)
                                // 按手速往前推一小段作落点 (同 iOS 画中画: 甩一下就到那个角 / 那一边)
                                val v = velocity.calculateVelocity()
                                val landing = start + Offset(v.x, v.y) * MINI_PLAYER_PROJECTION_SECONDS
                                val right = landing.x + endWidth / 2 > areaLeft + areaWidth / 2
                                val bottom = landing.y + endHeight / 2 > areaTop + areaHeight / 2
                                cornerIndex = (if (right) 1 else 0) + (if (bottom) 2 else 0)
                                // 收到边上: 松手时已经拖出去四成, 或者横着往那一边甩 (横向够快、比竖向快得多), 推出的落点出去四成;
                                // 斜着甩向角的不算 (那是要去那个角)
                                fun outside(x: Float) = if (right) x + endWidth - (areaLeft + areaWidth) else areaLeft - x
                                val sideways = abs(v.x) > stashFling && abs(v.x) > abs(v.y) * 2
                                isStashed = outside(start.x) > endWidth * MINI_PLAYER_STASH_THRESHOLD ||
                                        sideways && outside(landing.x) > endWidth * MINI_PLAYER_STASH_THRESHOLD
                                widthFraction.floatValue = fraction
                                val target = restingOffset(endWidth)
                                settle.value = scope.launch {
                                    animate(Offset.VectorConverter, start, target) { value, _ -> dragged = value }
                                    dragged = null
                                }
                            }
                        }
                    }
                    .pointerInput(fullscreen, sizes) {
                        if (fullscreen) return@pointerInput
                        detectTapGestures(
                            onTap = { if (isStashed) unstash() else currentOnTap() },
                            onDoubleTap = {
                                if (isStashed) {
                                    unstash()
                                    return@detectTapGestures
                                }
                                val target = if (fraction < (sizes.small + sizes.large) / 2) sizes.large else sizes.small
                                widthFraction.floatValue = target
                                settle.value?.cancel()
                                dragged = null
                                settle.value = scope.launch { animate(fraction, target) { value, _ -> fraction = value } }
                            },
                        )
                    },
            )
            controls()
        }
    }
}

/**
 * 小窗的几档大小: 宽占区域宽的比例 —— 默认 (= 双击的小档) [small]、双击的大档 [large]、捏合的上下限 [min]~[max], 再窄也不窄于 [minWidth];
 * 以及区域上下再让开的距离 ([avoidTop] / [avoidBottom]).
 */
@Immutable
internal class MiniPlayerSizes(
    val small: Float,
    val large: Float,
    val min: Float,
    val max: Float,
    val minWidth: Dp,
    val avoidTop: Dp = 0.dp,
    val avoidBottom: Dp = 0.dp,
) {
    companion object {
        /** 平板 (与手机横屏): 屏幕宽, 小窗占小比例 */
        val Tablet = MiniPlayerSizes(MINI_PLAYER_SMALL_FRACTION, MINI_PLAYER_LARGE_FRACTION, 0.2f, 0.5f, 200.dp)

        /**
         * 手机竖屏 (isTouchPhone, 四百 dp 上下宽): 小档约半屏、大档四分之三屏、捏合到接近整宽 (同 iPhone 画中画的几档);
         * 按平板的比例算出来比最窄宽度还窄, 捏合与双击都没有余地. 上面让开顶栏那一行 (44dp 高 + 上边 6dp), 下面让开底栏 (玻璃标签栏 62dp + 常驻条 48dp + 间隔 8dp; 按安卓那种不压进系统区域的算, 见 TouchPhoneGlassBar.kt),
         * 吸角时不压着搜索框、标签与正在播放.
         */
        val Phone = MiniPlayerSizes(0.45f, 0.75f, 0.38f, 0.95f, 140.dp, avoidTop = 50.dp, avoidBottom = 120.dp)
    }
}

/** 平板的默认 (= 双击的小档) 与双击的大档, 见 [MiniPlayerSizes.Tablet]. */
internal const val MINI_PLAYER_SMALL_FRACTION = 0.28f
internal const val MINI_PLAYER_LARGE_FRACTION = 0.45f

internal const val MINI_PLAYER_DEFAULT_CORNER = 3

/** 收在边上时露出来的那一条有多宽、压暗多少; 出了区域多少 (占窗宽) 算收到边上; 横着甩多快 (每秒) 算往边上甩; 按手速往前推多久作落点. */
internal val MINI_PLAYER_STASH_PEEK = 24.dp
private val MINI_PLAYER_STASH_FLING = 1200.dp
private const val MINI_PLAYER_STASH_SCRIM = 0.45f
private const val MINI_PLAYER_STASH_THRESHOLD = 0.4f
private const val MINI_PLAYER_PROJECTION_SECONDS = 0.15f

/** 圆角、投影. */
private val MINI_PLAYER_SHAPE = RoundedCornerShape(12.dp)
private val MINI_PLAYER_ELEVATION = 12.dp

const val TOUCH_MINI_PLAYER_TAG = "touch-mini-player"
