/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.foundation.dialogs.DialogWindowInstant
import me.him188.ani.app.ui.foundation.dialogs.PlatformDialogProperties
import me.him188.ani.app.ui.foundation.navigation.BackHandlerWithGesture
import me.him188.ani.app.ui.foundation.tv.TvTouchDialogSystemBars
import me.him188.ani.app.ui.foundation.widgets.aniGlassPanelColor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 从常驻条「长」出来的面板 (手机的动作面板用, 见 TouchPhoneActionPanel): 照 iOS 长按一个东西时内容从它身上长出来 ——
 * 常驻条自己变成面板: 一块卡片从常驻条的位置与大小用弹簧放大成面板。面板的位置固定, 不看底栏此刻收没收起: 左右与底边同常驻条展开时
 * ([touchPhoneAccessoryBottomInset], [TOUCH_PHONE_ACCESSORY_SIDE]; 展开时就是占住常驻条的位置, 收起时开在同一个地方、从缩在那一行里的常驻条飞过去),
 * 高照内容, 至多到顶上安全区下面, 再高里面滚; 卡片放大过 [TOUCH_PHONE_MORPH_CONTENT_FROM] 后内容淡入; 关掉时反过来 (内容先淡出, 卡片缩回常驻条那一块再消失)。
 * 卡片在开头 [TOUCH_PHONE_MORPH_CARD_FADE] 里淡入 (起点看起来就是常驻条本身), 淡入完 (盖住了) 就把常驻条连同它的玻璃外壳藏起来
 * ([TouchPhoneMorphAnchor.sourceHidden]: Compose 画的照它调透明, iPhone 上系统画的经 PlatformPhoneTabBar.setAccessoryHidden 藏, 标签栏同时压暗),
 * 关的时候卡片淡回透明之前让它出来, 交接不闪。整屏压暗。
 *
 * 外观同常驻条: 手机外壳在屏上时面板画在外壳里 ([TouchPhoneMorphHostSlot], 压在底栏上面), 用常驻条那块玻璃 ([touchPhoneGlass]: 糊开后面的页面、
 * 一层淡色、上下两条细高光、软影); 外壳不在屏上 (别的页面上叫出来的) 时画在全屏透明弹窗里 (iPhone 上系统画的底栏也盖得住), 糊不到后面, 用实底。
 *
 * 起点 ([TouchPhoneMorphAnchor]) 由开面板的地方给: 长按常驻条时记下它在窗口里的位置 (Compose 画的量它自己, iPhone 上系统画的由 Swift 报);
 * 别处叫出来的 (自动更新等) 没有起点, 从面板底边正中一小块长出来。
 * 关掉: 点面板外面、返回键 (iOS 上右滑同)、面板往下拖过 [TOUCH_PHONE_MORPH_DISMISS_DRAG] 或往下甩、iPhone 上点了系统画的标签栏;
 * 内容里要关面板的调 [content] 给的 dismiss。
 */
@Composable
internal fun TouchPhoneMorphPanel(
    onDismissRequest: () -> Unit,
    content: @Composable (dismiss: () -> Unit) -> Unit,
) {
    val state = remember { MorphPanelState(TouchPhoneMorphAnchor.take()) }
    val scope = rememberCoroutineScope()
    val currentOnDismiss by rememberUpdatedState(onDismissRequest)
    val dismiss: () -> Unit = remember {
        {
            if (!state.closing) {
                state.closing = true
                scope.launch {
                    state.progress.animateTo(0f, tween(TOUCH_PHONE_MORPH_CLOSE_MILLIS, easing = FastOutSlowInEasing))
                    currentOnDismiss()
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        state.progress.animateTo(1f, spring(dampingRatio = TOUCH_PHONE_MORPH_DAMPING, stiffness = TOUCH_PHONE_MORPH_STIFFNESS))
    }
    // 卡片不透明了 (盖住了常驻条) 就藏起常驻条, 缩回去、卡片淡回透明之前让它出来; 不是从常驻条开的不动它
    if (state.anchor != null) {
        LaunchedEffect(Unit) {
            snapshotFlow { state.progress.value >= TOUCH_PHONE_MORPH_CARD_FADE }.collect { TouchPhoneMorphAnchor.sourceHidden = it }
        }
        DisposableEffect(Unit) { onDispose { TouchPhoneMorphAnchor.sourceHidden = false } }
    }
    // 开着时点了 iPhone 系统画的标签栏 (换标签) 也关
    DisposableEffect(dismiss) {
        TouchPhoneMorphAnchor.dismissOpen = dismiss
        onDispose { if (TouchPhoneMorphAnchor.dismissOpen === dismiss) TouchPhoneMorphAnchor.dismissOpen = null }
    }
    val currentContent by rememberUpdatedState(content)
    // 开的那一刻外壳在不在屏上, 定下画在哪 (中途不换)
    val inShell = remember { TouchPhoneMorphHost.hazeState != null }
    if (inShell) {
        BackHandlerWithGesture { dismiss() }
        // 外壳离开了屏幕 (换到了别的页面), 面板跟着没了: 当作关掉
        LaunchedEffect(Unit) {
            snapshotFlow { TouchPhoneMorphHost.hazeState }.first { it == null }
            currentOnDismiss()
        }
        val layer: @Composable (HazeState) -> Unit = remember {
            { haze -> MorphPanelLayer(state, haze, dismiss) { currentContent(dismiss) } }
        }
        DisposableEffect(layer) {
            TouchPhoneMorphHost.layer = layer
            onDispose { if (TouchPhoneMorphHost.layer === layer) TouchPhoneMorphHost.layer = null }
        }
    } else {
        Dialog(
            onDismissRequest = dismiss,
            properties = PlatformDialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
                usePlatformInsets = false,
                scrimColor = Color.Transparent,
                animateTransition = false,
            ),
        ) {
            DialogWindowInstant()
            // 弹窗是独立窗口, 不继承页面藏起状态栏的设置 (铺满整屏时状态栏会冒出来): 在它自己的窗口上藏
            TvTouchDialogSystemBars()
            MorphPanelLayer(state, haze = null, dismiss) { currentContent(dismiss) }
        }
    }
}

/**
 * 手机外壳里画面板的地方 (外壳最上面一层, 压在底栏上面): 外壳在屏上时把它糊页面用的 [hazeState] 登记上, 面板开着时在这里画 (见 [TouchPhoneMorphPanel])。
 */
@Composable
internal fun TouchPhoneMorphHostSlot(hazeState: HazeState) {
    DisposableEffect(hazeState) {
        TouchPhoneMorphHost.hazeState = hazeState
        onDispose { if (TouchPhoneMorphHost.hazeState === hazeState) TouchPhoneMorphHost.hazeState = null }
    }
    TouchPhoneMorphHost.layer?.invoke(hazeState)
}

/** 外壳在屏上时它糊页面用的 HazeState, 与此刻要在外壳里画的面板 */
internal object TouchPhoneMorphHost {
    var hazeState: HazeState? by mutableStateOf(null)
    var layer: (@Composable (HazeState) -> Unit)? by mutableStateOf(null)
}

/**
 * 面板这一层 (铺满整屏): 压暗的遮罩 (点了关掉) + 卡片 + 内容。[haze] 不为 null 时卡片是常驻条那块玻璃 (糊这个 HazeState 的页面), 否则实底。
 * 卡片按进度在起点与目标之间插 (位置与大小, 圆角定值, 矮的时候自然是胶囊); 内容排在目标位置, 只露出卡片此刻盖住的那一块。
 */
@Composable
private fun MorphPanelLayer(state: MorphPanelState, haze: HazeState?, dismiss: () -> Unit, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val safeTop = WindowInsets.safeDrawing.getTop(density)
    val accessoryBottom = with(density) { touchPhoneAccessoryBottomInset().toPx() }
    val shape = RoundedCornerShape(TOUCH_PHONE_MORPH_CORNER)
    val glassColors = touchPhoneGlassColors()
    // 糊不到后面时实底: 半透明的话后面页面上的字会透上来叠在面板的字上
    val solid = aniGlassPanelColor().copy(alpha = 1f)
    val cardModifier = if (haze != null) Modifier.touchPhoneGlass(haze, shape, glassColors) else Modifier.clip(shape).background(solid)
    val contentColor = MaterialTheme.colorScheme.onSurface
    val dragConnection = remember(state, density) { morphDragConnection(state, density, dismiss) }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(Color.Black.copy(alpha = TOUCH_PHONE_MORPH_DIM * state.progress.value.coerceIn(0f, 1f))) }
            .pointerInput(Unit) { detectTapGestures { dismiss() } },
    )
    Layout(
        content = {
            Box(Modifier.graphicsLayer { alpha = cardAlpha(state.progress.value) }.then(cardModifier))
            Box(
                Modifier
                    .graphicsLayer { alpha = contentAlpha(state.progress.value) }
                    .drawWithContent {
                        val card = state.geometry.current(state.progress.value)
                        val origin = state.geometry.target.topLeft
                        clipRect(card.left - origin.x, card.top - origin.y, card.right - origin.x, card.bottom - origin.y) {
                            this@drawWithContent.drawContent()
                        }
                    }
                    .nestedScroll(dragConnection),
            ) {
                CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
            }
        },
    ) { measurables, constraints ->
        val screenWidth = constraints.maxWidth
        val screenHeight = constraints.maxHeight
        val anchor = state.anchor
        // 固定在常驻条展开时的位置 (左右与底边), 底栏收没收起都一样
        val left = TOUCH_PHONE_ACCESSORY_SIDE.toPx()
        val right = screenWidth - left
        val bottom = screenHeight - accessoryBottom
        val top = safeTop + TOUCH_PHONE_MORPH_TOP_MARGIN.toPx()
        val width = max(0, (right - left).toInt())
        val contentPlaceable = measurables[1].measure(Constraints(minWidth = width, maxWidth = width, maxHeight = max(0f, bottom - top).toInt()))
        val target = Rect(Offset(left, bottom - contentPlaceable.height), Size(width.toFloat(), contentPlaceable.height.toFloat()))
        state.geometry.target = target
        // 没有起点: 面板底边正中一小块
        state.geometry.source = anchor ?: Rect(
            left = target.left + target.width * 0.3f,
            top = target.bottom - TOUCH_PHONE_MORPH_FALLBACK_HEIGHT.toPx(),
            right = target.right - target.width * 0.3f,
            bottom = target.bottom,
        )
        val card = state.geometry.current(state.progress.value)
        val cardPlaceable = measurables[0].measure(
            Constraints.fixed(card.width.roundToInt().coerceAtLeast(0), card.height.roundToInt().coerceAtLeast(0)),
        )
        val drag = state.drag.roundToInt()
        layout(screenWidth, screenHeight) {
            cardPlaceable.place(card.left.roundToInt(), card.top.roundToInt() + drag)
            contentPlaceable.place(target.left.toInt(), target.top.toInt() + drag)
        }
    }
}

/** 往下拖: 内容滚到顶以后再往下的量归面板 (跟手往下走), 往回推先收回这一截; 松手拖得够远或往下甩就关, 不然弹回去。 */
private fun morphDragConnection(state: MorphPanelState, density: Density, dismiss: () -> Unit) = object : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (state.drag <= 0f || available.y >= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
        val used = max(available.y, -state.drag)
        state.drag += used
        return Offset(0f, used)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (available.y <= 0f || source != NestedScrollSource.UserInput || state.closing) return Offset.Zero
        state.drag += available.y
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (state.drag <= 0f) return Velocity.Zero
        val far = state.drag > with(density) { TOUCH_PHONE_MORPH_DISMISS_DRAG.toPx() }
        if (far || available.y > with(density) { TOUCH_PHONE_MORPH_DISMISS_VELOCITY.toPx() }) {
            dismiss()
        } else {
            animate(state.drag, 0f, animationSpec = spring(dampingRatio = 0.9f)) { value, _ -> state.drag = value }
        }
        return available
    }
}

/** 一个面板的状态: 起点 (常驻条, 没有为 null)、展开进度 (0 起点 → 1 目标, 弹簧会略冲过 1)、往下拖了多少、是不是在关 */
@Stable
private class MorphPanelState(val anchor: Rect?) {
    val progress = Animatable(0f)
    var drag by mutableFloatStateOf(0f)
    var closing by mutableStateOf(false)
    val geometry = MorphGeometry()
}

/** 卡片在开头这一段里淡入 (起点看起来就是常驻条本身), 收尾时同样淡回去。 */
private fun cardAlpha(progress: Float): Float = (progress / TOUCH_PHONE_MORPH_CARD_FADE).coerceIn(0f, 1f)

/** 卡片放大到这个进度以后内容才淡入 (关的时候反过来先淡出)。 */
private fun contentAlpha(progress: Float): Float =
    ((progress - TOUCH_PHONE_MORPH_CONTENT_FROM) / (1f - TOUCH_PHONE_MORPH_CONTENT_FROM)).coerceIn(0f, 1f)

/** 起点 (常驻条) 与目标 (面板) 在窗口里的位置, 量完写进来, 排与画的时候按进度插。 */
private class MorphGeometry {
    var source: Rect = Rect.Zero
    var target: Rect = Rect.Zero

    fun current(progress: Float): Rect {
        val p = progress.coerceAtLeast(0f)
        return Rect(
            lerp(source.left, target.left, p),
            lerp(source.top, target.top, p),
            lerp(source.right, target.right, p),
            lerp(source.bottom, target.bottom, p),
        )
    }
}

/**
 * 下一次开面板从哪里长出来 (窗口坐标, 像素): 长按常驻条的地方在叫开面板之前写进来, 面板开的那一刻取走 (只用一次);
 * 别处叫出来的没写, 面板按没有起点画。另记着面板此刻盖没盖住常驻条、开着的面板怎么关 (给外面用)。
 */
internal object TouchPhoneMorphAnchor {
    private var next: Rect? = null

    /** 面板此刻盖住了常驻条: 常驻条 (连同玻璃外壳) 藏起来。Compose 画的照它调透明, iPhone 上系统画的由 TouchPhoneNativeBarSync 转给 Swift。 */
    var sourceHidden by mutableStateOf(false)

    /** 开着的面板的关法 (带收回动画); 没开着为 null。iPhone 上点了系统画的标签栏时调。 */
    var dismissOpen: (() -> Unit)? = null

    fun set(rect: Rect?) {
        next = rect?.takeIf { it.width > 0f && it.height > 0f }
    }

    fun take(): Rect? = next.also { next = null }
}

private val TOUCH_PHONE_MORPH_TOP_MARGIN = 12.dp

/** 卡片的圆角: 定值, 矮的时候 (刚从常驻条长出来) 自然收成胶囊。 */
private val TOUCH_PHONE_MORPH_CORNER = 28.dp

/** 没有起点时从多高的一小块长出来。 */
private val TOUCH_PHONE_MORPH_FALLBACK_HEIGHT = 56.dp

private const val TOUCH_PHONE_MORPH_CONTENT_FROM = 0.4f
private const val TOUCH_PHONE_MORPH_CARD_FADE = 0.15f
private const val TOUCH_PHONE_MORPH_DIM = 0.35f
private const val TOUCH_PHONE_MORPH_DAMPING = 0.82f
private const val TOUCH_PHONE_MORPH_STIFFNESS = 380f
private const val TOUCH_PHONE_MORPH_CLOSE_MILLIS = 240
private val TOUCH_PHONE_MORPH_DISMISS_DRAG = 80.dp

/** 往下甩得比这快就关 (每秒)。 */
private val TOUCH_PHONE_MORPH_DISMISS_VELOCITY = 1000.dp
