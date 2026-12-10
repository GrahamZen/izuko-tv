package proto

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 动作面板从常驻条长出来 (照搬 Izuko 的 TouchPhoneMorphPanel, 去掉往下拖): 卡片从常驻条此刻的位置放大成面板, 面板固定开在常驻条展开时的位置
 * (展开时占住它, 收起时从缩在那一行里的常驻条飞过去), 用常驻条那块玻璃
 * (糊开后面的页面 [hazeState]); 卡片盖住常驻条后经 [bar] 把系统画的常驻条藏起来 (标签栏压暗), 缩回去时露出来。点外面、点「关掉」、点标签栏关。
 */
@Composable
internal fun MorphPanel(request: MorphRequest, hazeState: HazeState, bar: NativeBar, dismissSignal: Int, onClosed: () -> Unit) {
    val density = LocalDensity.current
    val anchor = remember(request) {
        val s = density.density
        Rect((request.x * s).toFloat(), (request.y * s).toFloat(), ((request.x + request.width) * s).toFloat(), ((request.y + request.height) * s).toFloat())
    }
    val progress = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val currentOnClosed by rememberUpdatedState(onClosed)
    val dismiss: () -> Unit = remember {
        {
            if (!closing) {
                closing = true
                scope.launch {
                    progress.animateTo(0f, tween(240, easing = FastOutSlowInEasing))
                    currentOnClosed()
                }
            }
        }
    }
    LaunchedEffect(Unit) { progress.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 380f)) }
    // 卡片不透明了 (盖住了常驻条) 就藏起系统画的常驻条, 缩回去、卡片淡回透明之前让它出来
    LaunchedEffect(Unit) { snapshotFlow { progress.value >= CARD_FADE }.collect { bar.setAccessoryHidden(it) } }
    DisposableEffect(Unit) { onDispose { bar.setAccessoryHidden(false) } }
    // 点了标签栏
    val openedAt = remember { dismissSignal }
    LaunchedEffect(dismissSignal) { if (dismissSignal != openedAt) dismiss() }

    val dark = isSystemInDarkTheme()
    val colors = if (dark) GlassColors.Dark else GlassColors.Light
    val shape = RoundedCornerShape(28.dp)
    val safeTop = WindowInsets.safeDrawing.getTop(density)
    // 常驻条展开时底边离屏幕底: 底栏底边 (有主屏指示条时 21, 没有时 8) + 标签栏 62 + 两块玻璃之间 8, 同 Izuko 的 touchPhoneAccessoryBottomInset
    val accessoryBottom = with(density) { ((if (WindowInsets.safeDrawing.getBottom(density) > 0) 21.dp else 8.dp) + 62.dp + 8.dp).toPx() }
    val geometry = remember { Geometry() }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(Color.Black.copy(alpha = 0.35f * progress.value.coerceIn(0f, 1f))) }
            .pointerInput(Unit) { detectTapGestures { dismiss() } },
    )
    Layout(
        content = {
            Box(Modifier.graphicsLayer { alpha = (progress.value / CARD_FADE).coerceIn(0f, 1f) }.glass(hazeState, shape, colors))
            Box(
                Modifier
                    .graphicsLayer { alpha = ((progress.value - 0.4f) / 0.6f).coerceIn(0f, 1f) }
                    .drawWithContent {
                        val card = geometry.current(progress.value)
                        val o = geometry.target.topLeft
                        clipRect(card.left - o.x, card.top - o.y, card.right - o.x, card.bottom - o.y) { this@drawWithContent.drawContent() }
                    }
                    // 吞掉面板上的点按 (不穿到下面的遮罩)
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                PanelContent(colors, onClose = dismiss)
            }
        },
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        // 固定在常驻条展开时的位置 (左右 21、底边同它), 底栏收没收起都一样; 起点照常驻条此刻在哪
        val left = 21.dp.toPx()
        val right = w - left
        val bottom = h - accessoryBottom
        val top = safeTop + 12.dp.toPx()
        val width = max(0, (right - left).toInt())
        val content = measurables[1].measure(Constraints(minWidth = width, maxWidth = width, maxHeight = max(0f, bottom - top).toInt()))
        val target = Rect(Offset(left, bottom - content.height), Size(width.toFloat(), content.height.toFloat()))
        geometry.source = anchor
        geometry.target = target
        val card = geometry.current(progress.value)
        val cardPlaceable = measurables[0].measure(Constraints.fixed(card.width.roundToInt().coerceAtLeast(0), card.height.roundToInt().coerceAtLeast(0)))
        layout(w, h) {
            cardPlaceable.place(card.left.roundToInt(), card.top.roundToInt())
            content.place(target.left.toInt(), target.top.toInt())
        }
    }
}

private const val CARD_FADE = 0.15f

private class Geometry {
    var source: Rect = Rect.Zero
    var target: Rect = Rect.Zero

    fun current(progress: Float): Rect {
        val p = progress.coerceAtLeast(0f)
        return Rect(lerp(source.left, target.left, p), lerp(source.top, target.top, p), lerp(source.right, target.right, p), lerp(source.bottom, target.bottom, p))
    }
}

/** 动作面板里几样东西的替身 (尺寸照 Izuko 的动作面板): 播放到电视、播放卡片、网络、说明文字。 */
@Composable
private fun PanelContent(colors: GlassColors, onClose: () -> Unit) {
    val text = TextStyle(color = colors.content)
    val secondary = TextStyle(color = colors.contentSecondary)
    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText("播放到电视", style = text.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium))
                BasicText("已连接 192.168.1.20:41992", style = secondary.copy(fontSize = 14.sp))
            }
            Box(Modifier.size(52.dp, 32.dp).clip(CircleShape).background(colors.chip))
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.chip).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(112.dp, 63.dp).clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(listOf(Color(0xFFFF5F6D), Color(0xFFFFC371)))))
            Column(Modifier.weight(1f)) {
                BasicText("继续播放", style = secondary.copy(fontSize = 13.sp))
                BasicText("示例番名", style = text.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold))
                BasicText("第 10 集 · 13:34 / 23:40", style = secondary.copy(fontSize = 13.sp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf("✓ 条目与收藏", "✓ 搜索与分集", "✓ 背景图").forEach { BasicText(it, style = secondary.copy(fontSize = 14.sp)) }
        }
        BasicText(
            "面板是常驻条那块玻璃: 后面的彩色卡片糊开透上来。看起点是否对准常驻条、常驻条与它的玻璃外壳有没有藏干净、标签栏有没有压暗。",
            style = secondary.copy(fontSize = 14.sp),
        )
        Box(Modifier.clip(CircleShape).background(colors.chip).pointerInput(Unit) { detectTapGestures { onClose() } }.padding(horizontal = 16.dp, vertical = 9.dp)) {
            BasicText("关掉", style = text.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium))
        }
    }
}

/** 玻璃的颜色 (同 Izuko 的 TouchPhoneGlassColors 那几项), 深浅两套。 */
internal class GlassColors(
    val tint: Color,
    val fallback: Color,
    val edgeTop: Color,
    val edgeBottom: Color,
    val shadow: Color,
    val content: Color,
    val contentSecondary: Color,
    val chip: Color,
) {
    companion object {
        val Dark = GlassColors(
            tint = Color(0xFF5A5A5E).copy(alpha = 0.32f),
            fallback = Color(0xFF2C2C2E).copy(alpha = 0.94f),
            edgeTop = Color.White.copy(alpha = 0.2f),
            edgeBottom = Color.White.copy(alpha = 0.14f),
            shadow = Color.Black.copy(alpha = 0.2f),
            content = Color.White,
            contentSecondary = Color.White.copy(alpha = 0.6f),
            chip = Color.White.copy(alpha = 0.12f),
        )
        val Light = GlassColors(
            tint = Color.White.copy(alpha = 0.5f),
            fallback = Color.White.copy(alpha = 0.95f),
            edgeTop = Color.White.copy(alpha = 0.9f),
            edgeBottom = Color.White.copy(alpha = 0.6f),
            shadow = Color.Black.copy(alpha = 0.1f),
            content = Color.Black.copy(alpha = 0.88f),
            contentSecondary = Color.Black.copy(alpha = 0.5f),
            chip = Color.Black.copy(alpha = 0.06f),
        )
    }
}

/** 同 Izuko 的 touchPhoneGlass: 软影、糊开的页面垫一层淡色、上下两条细高光。 */
internal fun Modifier.glass(hazeState: HazeState, shape: Shape, colors: GlassColors): Modifier =
    this
        .dropShadow(shape, Shadow(radius = 16.dp, color = colors.shadow, offset = DpOffset(0.dp, 4.dp)))
        .clip(shape)
        .hazeEffect(hazeState) {
            blurRadius = 12.dp
            tints = listOf(HazeTint(colors.tint))
            fallbackTint = HazeTint(colors.fallback)
            noiseFactor = 0f
        }
        .drawWithContent {
            drawContent()
            val outline = shape.createOutline(size, layoutDirection, this)
            drawEdge(outline, colors.edgeTop.copy(alpha = colors.edgeTop.alpha * 0.3f), colors.edgeBottom.copy(alpha = colors.edgeBottom.alpha * 0.3f), 6.dp.toPx(), reach = 0.2f)
            drawEdge(outline, colors.edgeTop, colors.edgeBottom, 1.dp.toPx())
        }

private fun DrawScope.drawEdge(outline: Outline, top: Color, bottom: Color, width: Float, reach: Float = 0.3f) {
    drawOutline(outline, Brush.verticalGradient(0f to top, reach to Color.Transparent, 1f - reach to Color.Transparent, 1f to bottom), style = Stroke(width))
}

private fun lerp(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction
