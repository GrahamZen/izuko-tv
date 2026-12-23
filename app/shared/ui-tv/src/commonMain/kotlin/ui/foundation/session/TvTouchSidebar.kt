/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.session

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewSidebar
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.LocalPlatform
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.tv.wall.CardDropTarget
import me.him188.ani.app.ui.foundation.tv.wall.cardMenuOccluder
import me.him188.ani.app.ui.foundation.tv.wall.rememberCardDropTarget
import me.him188.ani.app.ui.foundation.widgets.ANI_GLASS_PANEL_SHAPE
import me.him188.ani.app.ui.foundation.widgets.aniGlassEdge
import me.him188.ani.app.ui.foundation.widgets.aniGlassPanelColor
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_sidebar_hide
import me.him188.ani.app.ui.lang.tv_sidebar_show
import me.him188.ani.app.ui.user.SelfInfoUiState
import me.him188.ani.utils.platform.isIos
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.pow

/*
 * iPad 的侧边栏: 就是电视版那一列图标 (TvNavigationRailColumn 原样画), 展开时每个图标右边写出文字 (同电视版聚焦时的样子, 但不压遮罩、不垫面板),
 * 页面往右让开这一列 ([TV_SIDEBAR_LABELLED_WIDTH], 见 [tvShellRailInset]); 收起时只有图标。整个应用只有一份, 由外壳画在各页之上、应用级浮层之下
 * ([TvShellSidebarHost], 经 LocalShellNavOverlay): 换页、返回、右滑时它不动, 只有页面在动。各页照旧调 TvNavigationSideRail, iPad 上那里只登记
 * 这一页要它显示什么 ([RegisterTvShellSidebar]), 外壳画前台那一页登记的; 返回是页面的, 留在页面左上角跟着页面走。
 * 主页 (首页 / 追番 / 订阅 / 下载) 与「全部订阅」(见 TvMainSidebarPage) 上能展开: 左上角一颗按钮切换, 记在设置里 (ThemeSettings.tabletSidebarExpanded),
 * 在它们之间进出时侧边栏原样不动; 别的推进来的页 (搜索、详情) 上一律只有图标 (进出这些页时原地收起、展开)。
 * 展开 / 收起照 iOS 的弹簧过渡 ([tvSidebarSpring]): 页面让开的宽跟着过去, 文字淡入、从左边滑进来一点。
 * 拖着海报卡靠近左边 (从左缘起 [TV_SIDEBAR_DRAG_REACH] 以内, 展开着时是这一列) 时侧边栏临时展开 (不写设置, 页面不动: 拖动中重排会让手指下的
 * 卡片跳走), 后面垫一块同宽的玻璃面板 (字压在页面上要有底), 底部写「松手在后台播放「番名」」; 在上面松手就在后台播这一部 (落点见 CardDropTargets)。
 * 拖出去、拖完或作罢就回到原来的样子。面板离屏幕左缘有一截, 不用拖到屏幕边上 (那里是系统的分屏)。
 */

/** 这台设备上侧边栏能不能展开 (iPad); 安卓平板要用时在这里放开。 */
@Composable
internal fun tvTouchSidebarEnabled(): Boolean =
    LocalPlatform.current.isIos() && LocalTvTouchInputEnabled.current && !isTouchPhone()

/**
 * 主页的页面给侧边栏让出的宽: iPad 上侧边栏展开着时是写着文字的那一列, 否则是只有图标的那列 ([TvNavigationRailDefaults.CollapsedWidth]);
 * 展开 / 收起时照 [tvSidebarSpring] 过渡过去。拖着卡片临时展开时不变 (页面不动)。
 */
@Composable
fun tvShellRailInset(): Dp = animateDpAsState(tvShellRailInsetTarget(), tvSidebarSpring(), label = "shellRailInset").value

/** [tvShellRailInset] 过渡到的那个值 (不在过渡中时就是它) */
@Composable
fun tvShellRailInsetTarget(): Dp =
    if (tvTouchSidebarEnabled() && LocalThemeSettings.current.tabletSidebarExpanded) TV_SIDEBAR_LABELLED_WIDTH
    else TvNavigationRailDefaults.CollapsedWidth

/**
 * 侧边栏展开 / 收起的过渡: 照 iOS 默认的平滑弹簧 (SwiftUI `.smooth`: 不回弹, 响应 [TV_SIDEBAR_SPRING_RESPONSE_SECONDS] 秒),
 * 换成 Compose 的写法是阻尼比 1、刚度 (2π / 响应)²。
 */
internal fun <T> tvSidebarSpring(): SpringSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = TV_SIDEBAR_SPRING_STIFFNESS)

/** 一页要侧边栏显示什么 (见 [RegisterTvShellSidebar]): 同 TvNavigationSideRail 的那几样; [pinnable] = 这一页上能展开 (主页与「全部订阅」) */
internal class TvShellSidebarSpec(
    val selfInfo: SelfInfoUiState?,
    val onAvatarClick: () -> Unit,
    val items: List<TvNavRailItem>,
    val avatarActions: List<TvRailAvatarAction>,
    val pinnable: Boolean,
)

/** 前台的页登记的侧边栏内容 (最后登记的那份是外壳画的, 见 [TvShellSidebarHost]) */
internal object TvShellSidebar {
    internal class Entry(val spec: State<TvShellSidebarSpec>)

    internal val entries = mutableStateListOf<Entry>()

    /** 主页最后登记的头像: 主页不在场而侧边栏原样留着的页 (见 TvMainSidebarPage) 照它画, 不另取一遍账号信息 */
    internal var selfInfo: SelfInfoUiState? = null
}

/** 这一页在前台时把 [spec] 登记进 [TvShellSidebar], 离开前台或离开组合时撤掉; 重组换了内容 (条目、点了做什么) 外壳照最新的画, 不用重登记。 */
@Composable
internal fun RegisterTvShellSidebar(spec: TvShellSidebarSpec) {
    val foreground by LocalPageIsForeground.current
    val current = rememberUpdatedState(spec)
    SideEffect { if (spec.selfInfo != null) TvShellSidebar.selfInfo = spec.selfInfo }
    DisposableEffect(foreground) {
        if (!foreground) return@DisposableEffect onDispose {}
        val entry = TvShellSidebar.Entry(current)
        TvShellSidebar.entries += entry
        onDispose { TvShellSidebar.entries -= entry }
    }
}

/**
 * iPad 上那一份侧边栏, 外壳经 LocalShellNavOverlay 画在各页之上: 画前台那一页登记的 ([TvShellSidebar]); 前台的页没有侧边栏 (播放页、设置等) 时淡出。
 * 换页那一刻前一页撤了、后一页还没登记上, 中间空着的一两帧照旧画上一份, 不闪。
 * 文字跟着前台那一页 (它的登记, 每次回到前台是新的一条): 换了页不过渡 —— 进推进来的页 (只有图标) 当场撤, 那一页按收起的样子排,
 * 淡出的字会压在滑进来的页面上 (同 iOS 推页时藏起的标签栏跟着页面走, 不在新页上单独淡出); 回到主页从没有文字淡入, 跟着主页回来。
 * 两页都能展开 (主页与「全部订阅」) 时文字原样留着。同一页里展开 / 收起、拖着卡片临时展开照弹簧过渡。
 */
@Composable
fun TvShellSidebarHost() {
    if (!tvTouchSidebarEnabled()) return
    val entry = TvShellSidebar.entries.lastOrNull()
    val current = entry?.spec?.value
    val last = remember { arrayOfNulls<TvShellSidebarSpec>(1) }
    if (current != null) last[0] = current
    val lastEntry = remember { arrayOfNulls<TvShellSidebar.Entry>(1) }
    // 文字的过渡跟着哪一条登记: 两页都能展开时不换, 文字不重新淡入
    val labelsPage = remember { arrayOfNulls<TvShellSidebar.Entry>(1) }
    if (entry != null && entry !== lastEntry[0]) {
        if (lastEntry[0]?.spec?.value?.pinnable != true || !entry.spec.value.pinnable) labelsPage[0] = entry
        lastEntry[0] = entry
    }
    var visible by remember { mutableStateOf(false) }
    val present = current != null
    LaunchedEffect(present) {
        if (present) {
            visible = true
        } else {
            repeat(2) { withFrameNanos { } }
            visible = false
        }
    }
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
        val spec = current ?: last[0] ?: return@AnimatedVisibility
        TvTouchSidebar(spec.pinnable, Modifier.fillMaxHeight()) { labelled ->
            TvNavigationRailColumn(
                spec.selfInfo, spec.onAvatarClick, spec.items,
                // 宽同展开时页面让出的那一列 (收起时文字淡出也在这个宽里), 右边留一截不贴着页面; 放不下的字截成省略号
                Modifier.fillMaxHeight().width(TV_SIDEBAR_LABELLED_WIDTH).padding(end = TV_SIDEBAR_LABEL_GAP),
                avatarActions = spec.avatarActions,
                showLabels = labelled,
                labelsPage = labelsPage[0],
            )
        }
    }
}

/**
 * 侧边栏: [column] 是那一列图标 (参数 = 写不写文字), 展开时写着; 左上角切换的按钮 (只有 [pinnable] 的页有)。
 * 拖着卡片悬在上面时临时展开, 后面垫一块玻璃面板写提示 ([TvSidebarDropPanel]); 不悬了就回到原来的样子。
 */
@Composable
internal fun TvTouchSidebar(
    pinnable: Boolean,
    modifier: Modifier,
    column: @Composable (labelled: Boolean) -> Unit,
) {
    val pinned = pinnable && LocalThemeSettings.current.tabletSidebarExpanded
    val drop = rememberTvSidebarDrop(pinned)
    val hint = drop.hint
    // 面板淡出时还写着刚才那句
    val lastHint = remember { arrayOfNulls<String>(1) }
    if (hint != null) lastHint[0] = hint
    Box(modifier.fillMaxHeight().then(drop.modifier)) {
        AnimatedVisibility(
            hint != null,
            enter = fadeIn(tvSidebarSpring()),
            exit = fadeOut(tvSidebarSpring()),
        ) {
            TvSidebarDropPanel(hint ?: lastHint[0].orEmpty())
        }
        column(pinned || hint != null)
        // 切换按钮在两种样子里都在同一个地方 (左上角, 同返回); 推进来的页那里是返回 (在页面里), 拖着卡片时不画
        if (pinnable && hint == null) TvSidebarToggle(expanded = pinned)
    }
}

/**
 * 把这条侧边栏登记成落点 (见 [CardDropTargets]): 收起时是从左缘起 [TV_SIDEBAR_DRAG_REACH] 那一段 (比图标列宽: 拖到附近就接住, 不用贴到屏幕边),
 * 展开着或卡片悬在上面 (临时展开) 时是写着文字的那一列 ([TV_SIDEBAR_LABELLED_WIDTH], 比收起时接住的那一段宽: 手指还在里面就一直展开着)。
 * 松手后卡片缩到这一列的中线、手指那一高度。
 */
@Composable
private fun rememberTvSidebarDrop(pinned: Boolean): CardDropTarget {
    val density = LocalDensity.current
    val labelledPx = with(density) { TV_SIDEBAR_LABELLED_WIDTH.toPx() }
    val reachPx = with(density) { TV_SIDEBAR_DRAG_REACH.toPx() }
    return rememberCardDropTarget(
        area = { bounds, hovering ->
            Rect(bounds.left, bounds.top, bounds.left + if (pinned || hovering) labelledPx else reachPx, bounds.bottom)
        },
        anchor = { area, finger -> Offset(area.center.x, finger.y) },
    )
}

/** 主页那一层的 HazeState (主页挂着 [rememberTvSidebarBackdropSource] 时): 拖放面板 ([TvSidebarDropPanel]) 糊它 */
internal object TvSidebarBackdrop {
    var hazeState: HazeState? by mutableStateOf(null)
}

/**
 * 主页 (首页 / 追番 / 下载, 见 TvMainScreenLayout) 整页挂上这个: 拖着卡片悬在侧边栏上时, 侧边栏后面那块玻璃面板糊的就是它。
 * 侧边栏在各页之上另起一层 (见 [TvShellSidebarHost]), 不在这一页里面, 糊得到这一页又不会糊到自己。侧边栏用不上的设备 (电视、手机) 上什么也不挂。
 */
@Composable
internal fun rememberTvSidebarBackdropSource(): Modifier {
    if (!tvTouchSidebarEnabled()) return Modifier
    val state = rememberHazeState()
    DisposableEffect(state) {
        TvSidebarBackdrop.hazeState = state
        onDispose { if (TvSidebarBackdrop.hazeState === state) TvSidebarBackdrop.hazeState = null }
    }
    return Modifier.hazeSource(state)
}

/**
 * 卡片悬在侧边栏上时垫在临时展开的那一列后面的玻璃面板, 宽同那一列 ([TV_SIDEBAR_LABELLED_WIDTH]): 页面没让开, 字压在页面上要有这层底才读得清。
 * 底下是糊开的主页 (主页挂着 [rememberTvSidebarBackdropSource]) 垫一层同 tvOS 中档材质的半透明底 ([TV_SIDEBAR_DROP_TINT_ALPHA]), 一圈细描边;
 * 没有可糊的 (推进来的页上) 时同应用的玻璃弹窗 (接近实底的中性底色)。底部写主题色的 ▶ 与「松手在后台播放「番名」」。
 * 不投影: 半透明的底下垫着影子会透出一片脏灰。
 */
@Composable
private fun TvSidebarDropPanel(hint: String) {
    val haze = TvSidebarBackdrop.hazeState
    val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val material = (if (light) TV_SIDEBAR_DROP_MATERIAL_LIGHT else TV_SIDEBAR_DROP_MATERIAL_DARK).copy(alpha = TV_SIDEBAR_DROP_TINT_ALPHA)
    val fallback = aniGlassPanelColor()
    Surface(
        Modifier.fillMaxHeight().width(TV_SIDEBAR_LABELLED_WIDTH).padding(TV_SIDEBAR_DROP_MARGIN)
            .clip(ANI_GLASS_PANEL_SHAPE)
            .then(
                if (haze != null) {
                    Modifier.hazeEffect(haze) {
                        blurRadius = TV_SIDEBAR_DROP_BLUR
                        tints = listOf(HazeTint(material))
                        fallbackTint = HazeTint(fallback)
                        noiseFactor = 0f
                    }
                } else {
                    Modifier
                },
            ),
        shape = ANI_GLASS_PANEL_SHAPE,
        color = if (haze != null) Color.Transparent else fallback,
        // 半透明底在配色表里查不到 "on" 色, 必须显式给
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = aniGlassEdge(),
    ) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)), contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(8.dp))
                Text(
                    hint,
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 左上角那颗展开 / 收起的按钮 (同 iPadOS 边栏左上角那颗): 样子同 iOS 的返回 (圆形半透明底, 见 TvIosBackButton), 位置也同返回,
 * 展开收起时不动。字形是边栏的符号 (竖条在左)。
 */
@Composable
private fun TvSidebarToggle(expanded: Boolean) {
    val scope = rememberCoroutineScope()
    val settings = remember { GlobalKoin.get<SettingsRepository>() }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val inset = (TV_IOS_BACK_TOUCH - TV_RAIL_ITEM_SIZE) / 2
    Box(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .padding(start = TV_TOUCH_BACK_START - inset, top = TV_RAIL_BACK_TOP - inset)
            .size(TV_IOS_BACK_TOUCH)
            .cardMenuOccluder()
            .focusProperties { canFocus = false }
            .clickable(
                interaction,
                indication = null,
                onClickLabel = stringResource(if (expanded) Lang.tv_sidebar_hide else Lang.tv_sidebar_show),
            ) {
                scope.launch(NonCancellable) { settings.themeSettings.update { copy(tabletSidebarExpanded = !expanded) } }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(TV_IOS_BACK_CIRCLE)
                .graphicsLayer { alpha = if (pressed) TV_IOS_BACK_PRESSED_ALPHA else 1f }
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = TV_IOS_BACK_MATERIAL_ALPHA)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.ViewSidebar,
                contentDescription = null,
                // 图标的竖条在右边, 翻过来同 iPadOS 的边栏符号 (竖条在左)
                Modifier.size(TV_SIDEBAR_TOGGLE_GLYPH).graphicsLayer { scaleX = -1f },
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/**
 * 展开 (写着文字) 的侧边栏的宽, 展开时页面让开这么多: 图标列左边的空 (16) + 图标 (32) + 图标与字之间 (16) + 字 (至多 96, 再长截成省略号)
 * + 字与页面之间 ([TV_SIDEBAR_LABEL_GAP])。
 */
internal val TV_SIDEBAR_LABELLED_WIDTH = 176.dp

/** 展开时字的右边离页面留的空。 */
private val TV_SIDEBAR_LABEL_GAP = 16.dp

/** 收起时拖着卡片离左缘多近就临时展开 (比图标列宽, 比展开的那一列窄: 展开后手指一直在里面)。 */
internal val TV_SIDEBAR_DRAG_REACH = 160.dp

/** 玻璃面板四周离屏幕边与页面留的空 (面板浮着)。 */
private val TV_SIDEBAR_DROP_MARGIN = 8.dp

/** 拖放面板糊开主页的半径: 同系统侧边栏那种厚材质, 后面的海报只剩色块, 压在上面的字读得清 */
private val TV_SIDEBAR_DROP_BLUR = 30.dp

/** 拖放面板糊开的主页上垫的那一层: tvOS 中档材质的颜色 (同应用的玻璃面板, 见 aniGlassPanelColor), 透出一部分后面的颜色 */
private val TV_SIDEBAR_DROP_MATERIAL_LIGHT = Color(0xFFFEFDFF)
private val TV_SIDEBAR_DROP_MATERIAL_DARK = Color(0xFF1E1E1E)
private const val TV_SIDEBAR_DROP_TINT_ALPHA = 0.6f

private val TV_SIDEBAR_TOGGLE_GLYPH = 20.dp

/** 展开 / 收起的弹簧响应 (秒), 见 [tvSidebarSpring] */
private const val TV_SIDEBAR_SPRING_RESPONSE_SECONDS = 0.4f

/** 弹簧刚度 = (2π / 响应)², 0.4 秒约 247 */
private val TV_SIDEBAR_SPRING_STIFFNESS = (2 * PI / TV_SIDEBAR_SPRING_RESPONSE_SECONDS).pow(2).toFloat()
