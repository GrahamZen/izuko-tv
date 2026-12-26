/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.foundation.dialogs.phonePanelDialogProperties
import me.him188.ani.app.ui.foundation.dialogs.phonePanelWindowSlides
import me.him188.ani.app.ui.foundation.theme.LocalAniSurfacePalette
import me.him188.ani.app.ui.foundation.theme.ProvidePanelSurfaces
import me.him188.ani.app.ui.foundation.tv.isTouchPhoneUpright
import me.him188.ani.app.ui.foundation.tv.touchTextSelectionHost

/**
 * 竖着的手机上 ([isTouchPhoneUpright]) 的面板弹窗 ([AniCenteredPanelDialog] 在手机上画成这个): 底部面板 —— 满宽、贴底、上面两角圆,
 * 顶上一条拖动条; 高随内容, 最高 [PHONE_PANEL_MAX_HEIGHT_FRACTION] 屏高. 面板以上那片压暗的地方点一下关 ([dismissOnClickOutside] 时).
 * 面板上哪里往下拉都跟手往下走 (同 iOS 与 Material 的底部面板): 里面能滚的先滚, 滚到顶了接着拉就拖面板, 拖下来一截时往上推先把面板推回去;
 * 松手时拖过 [PHONE_PANEL_DISMISS_DRAG] 或往下甩 ([PHONE_PANEL_DISMISS_VELOCITY]) 就关, 不然弹回去. 底边让开系统导航条; 键盘弹出来时面板跟着垫高,
 * 输入框在键盘上面, 放不下的由内容自己滚 (内容画到底边的面板自己让键盘). 弹窗用 [phonePanelDialogProperties] 开.
 *
 * 进出都是从底下滑: 安卓上滑的是弹窗窗口 ([phonePanelWindowSlides]), 谁关的都一样; 别的平台面板自己滑, 压暗也自己画 ——
 * 点外面、往下拖、[content] 拿到的收起 (如「取消」) 先滑下去再交给 [onDismissRequest], 调用方自己收起的当场消失.
 */
@Composable
internal fun AniPhoneBottomPanel(
    onDismissRequest: () -> Unit,
    title: (@Composable () -> Unit)?,
    background: (@Composable BoxScope.() -> Unit)?,
    dismissOnClickOutside: Boolean,
    /** 面板最宽 (横过来时居中, 不铺满); Unspecified = 铺满宽 */
    maxWidth: Dp = Dp.Unspecified,
    /** true = 面板高到状态栏下面 (整页盖住, 不露出下面页面的一截); false = 跟着内容, 最高屏高的 [PHONE_PANEL_MAX_HEIGHT_FRACTION] */
    coverPage: Boolean = false,
    /** true = 内容画到屏幕底边, 底边的留白交给内容 ([LocalAniPanelBottomPadding]); false = 内容停在留白上方 */
    contentToEdge: Boolean = false,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    val density = LocalDensity.current
    val panelColor = LocalAniSurfacePalette.current.tones(dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f).panel
    val dismissPx = with(density) { PHONE_PANEL_DISMISS_DRAG.toPx() }
    val dismissVelocity = with(density) { PHONE_PANEL_DISMISS_VELOCITY.toPx() }
    // 面板被往下拖了多少 (px)
    var dragPx by remember { mutableFloatStateOf(0f) }
    val windowSlides = phonePanelWindowSlides()
    // 面板往下藏了多少 (面板高的几成): 1 = 整个在屏幕下面. 窗口自己滑的平台一直是 0
    val hidden = remember { Animatable(if (windowSlides) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (!windowSlides) hidden.animateTo(0f, tween(PHONE_PANEL_SLIDE_MILLIS, easing = LinearOutSlowInEasing))
    }
    val scope = rememberCoroutineScope()
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)
    var closing by remember { mutableStateOf(false) }
    val dismiss: () -> Unit = {
        if (windowSlides) {
            currentOnDismissRequest()
        } else if (!closing) {
            closing = true
            scope.launch {
                hidden.animateTo(1f, tween(PHONE_PANEL_SLIDE_MILLIS, easing = FastOutLinearInEasing))
                currentOnDismissRequest()
            }
        }
    }
    val drag: (Float) -> Unit = { delta -> if (!closing) dragPx = (dragPx + delta).coerceAtLeast(0f) }
    // 松手: 拖过一段或往下甩就关 (从拖到的地方接着滑下去), 不然弹回去
    val settle: suspend (Float) -> Unit = { velocity ->
        if (dragPx > dismissPx || velocity > dismissVelocity) dismiss() else animate(dragPx, 0f) { value, _ -> dragPx = value }
    }
    val currentDrag by rememberUpdatedState(drag)
    val currentSettle by rememberUpdatedState(settle)
    // 里面能滚的 (列表、长正文) 与面板之间接力
    val nestedScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // 面板拖下来了一截时往上推: 先把面板推回去, 再滚内容
                if (available.y >= 0f || dragPx <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                val before = dragPx
                currentDrag(available.y)
                return Offset(0f, dragPx - before)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // 内容滚到顶了还在往下拉: 拖面板
                if (available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                val before = dragPx
                currentDrag(available.y)
                return Offset(0f, dragPx - before)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (dragPx <= 0f) return Velocity.Zero
                currentSettle(available.y)
                return available
            }
        }
    }
    // 停在最上面时才算盖严了整页: 滑进滑出、往下拖着时下面的页面露着
    val covering by remember(coverPage, maxWidth) {
        derivedStateOf { coverPage && maxWidth == Dp.Unspecified && !closing && hidden.value == 0f && dragPx == 0f }
    }
    PhonePanels.Track(covering)
    Box(Modifier.fillMaxSize().touchTextSelectionHost(), contentAlignment = Alignment.BottomCenter) {
        // 面板以上那片: 点了关. 与面板是兄弟 (面板盖在上面先接到点按), 点面板里的空白不会穿到这里.
        // 窗口不压暗的平台在这里画压暗, 跟着面板淡入淡出
        Box(
            Modifier.fillMaxSize()
                .then(
                    if (windowSlides) {
                        Modifier
                    } else {
                        Modifier.drawBehind { drawRect(Color.Black, alpha = CENTERED_PANEL_WINDOW_DIM * (1f - hidden.value)) }
                    },
                )
                .then(if (dismissOnClickOutside) Modifier.pointerInput(Unit) { detectTapGestures { dismiss() } } else Modifier),
        )
        Surface(
            Modifier
                .windowSizeCap()
                .then(if (maxWidth != Dp.Unspecified) Modifier.widthIn(max = maxWidth) else Modifier)
                .fillMaxWidth()
                .then(
                    if (coverPage) {
                        Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).fillMaxHeight()
                    } else {
                        Modifier.fillMaxHeightAtMost(PHONE_PANEL_MAX_HEIGHT_FRACTION)
                    },
                )
                .graphicsLayer { translationY = dragPx + hidden.value * size.height }
                .nestedScroll(nestedScroll)
                // 不能滚的地方 (拖动条、标题、按钮之间) 直接拖面板
                .draggable(
                    rememberDraggableState { delta -> currentDrag(delta) },
                    Orientation.Vertical,
                    onDragStopped = { velocity -> currentSettle(velocity) },
                ),
            shape = PHONE_PANEL_SHAPE,
            // 不透明: 贴底的面板压在页面的内容上, 透出来的海报与字会跟面板里的混在一起 (居中面板四周有压暗, 这里只有上面一截)。
            // 颜色是这一处配色里的面板底 (手机照 iOS: 浅色白、分组列表那一类 #F2F2F7, 深色 #1C1C1E; 见 AniSurfacePalette)
            color = if (background != null) Color.Transparent else panelColor,
            // 同 CenteredPanel: 带 alpha 的底色查不到 "on" 色, 显式给
            contentColor = if (background != null) Color.White else MaterialTheme.colorScheme.onSurface,
        ) {
            ProvideAniGlassPanelContent {
                val innerPages = rememberAniPanelInnerPages()
                Box(innerPages.swipeBack()) {
                    if (background != null) {
                        background()
                        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = PHONE_PANEL_SCRIM_ALPHA)))
                    }
                    val navigationBars = WindowInsets.navigationBars
                    val bottomPadding = if (contentToEdge) navigationBars.asPaddingValues().calculateBottomPadding() + PHONE_PANEL_BOTTOM_GAP else 0.dp
                    Column(Modifier.windowInsetsPadding(if (contentToEdge) navigationBars.only(WindowInsetsSides.Horizontal) else navigationBars.union(WindowInsets.ime))) {
                        // 拖动条: 只是个样子, 整块面板都能拖
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(PHONE_PANEL_HANDLE_AREA),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(width = 36.dp, height = 4.dp)
                                    .background(LocalContentColor.current.copy(alpha = 0.3f), CircleShape),
                            )
                        }
                        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = if (contentToEdge) 0.dp else PHONE_PANEL_BOTTOM_GAP)) {
                            title?.let {
                                ProvideTextStyle(aniPanelTitleStyle) {
                                    Row(Modifier.fillMaxWidth().padding(bottom = CENTERED_PANEL_TITLE_GAP)) { it() }
                                }
                            }
                            // 面板里的小块与行换成面板那一档 (深色下比面板底亮一档), 见 ProvidePanelSurfaces
                            CompositionLocalProvider(LocalAniPanelBottomPadding provides bottomPadding, LocalAniPanelInnerPages provides innerPages) {
                                ProvidePanelSurfaces { content(dismiss) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 面板内容末尾要留的空: 手机上内容画到屏幕底边的面板 (`phoneContentToEdge`) 里是系统导航条加底边留白, 放在滚动区里面 (滚到底时最后一行不压在导航条上);
 * 别的面板自己留好了, 是 0.
 */
val LocalAniPanelBottomPadding = compositionLocalOf { 0.dp }

/** 内容到面板底边 (让开系统导航条之后) 的留白. */
private val PHONE_PANEL_BOTTOM_GAP = 16.dp

/** 底部面板最高占屏高的比例: 顶上留一截露出下面的页面, 看得出是从底下升起来的面板. */
private const val PHONE_PANEL_MAX_HEIGHT_FRACTION = 0.9f

/** 往下拖过这么多松手就关. */
private val PHONE_PANEL_DISMISS_DRAG = 96.dp

/** 松手时往下甩得比这快 (每秒) 也关, 拖得不远也算. */
private val PHONE_PANEL_DISMISS_VELOCITY = 1000.dp

/** 拖动条那一行的高. */
private val PHONE_PANEL_HANDLE_AREA = 24.dp

private val PHONE_PANEL_SHAPE = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)

/** 满幅背景图上的遮罩, 同居中面板. */
private const val PHONE_PANEL_SCRIM_ALPHA = 0.45f

/** 面板自己滑 (不是安卓) 时滑进滑出一趟的时长. */
private const val PHONE_PANEL_SLIDE_MILLIS = 250
