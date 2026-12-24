/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SpaceDashboard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.data.repository.player.EpisodePlayHistoryRepository
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.EpisodeNavigationGuardRegistry
import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.getIcon
import me.him188.ani.app.navigation.getText
import me.him188.ani.app.platform.Context
import me.him188.ani.app.platform.LocalContext
import me.him188.ani.app.ui.foundation.LocalPlatform
import me.him188.ani.app.ui.foundation.playback.BackgroundStart
import me.him188.ani.app.ui.foundation.playback.PlaybackSessionEntry
import me.him188.ani.app.ui.foundation.rememberPlacedInWindow
import me.him188.ani.app.ui.foundation.theme.AppleSystemColor
import me.him188.ani.app.ui.foundation.trackPlacement
import me.him188.ani.app.ui.foundation.tv.LocalTvOpenActionPanel
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTab
import me.him188.ani.app.ui.foundation.tv.tvTmdbSubjectTitleFilled
import me.him188.ani.app.ui.foundation.tv.tvUseOriginalTitle
import me.him188.ani.app.ui.foundation.tv.wall.cardMenuOccluder
import me.him188.ani.app.ui.foundation.tv.wall.rememberCardDropTarget
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.exit_app_back_to_playback
import me.him188.ani.app.ui.lang.exploration_search
import me.him188.ani.app.ui.lang.playback_nothing_to_play
import me.him188.ani.app.ui.lang.playback_up_next_continue
import me.him188.ani.app.ui.lang.playback_up_next_start
import me.him188.ani.app.ui.lang.touch_phone_remote_title
import me.him188.ani.app.ui.lang.touch_phone_tab_home
import me.him188.ani.app.ui.lang.tv_rail_action_panel
import me.him188.ani.app.ui.lang.video_player_pause
import me.him188.ani.app.ui.lang.video_player_play
import me.him188.ani.app.ui.subject.episode.PlaybackSessionStatusSeverity
import me.him188.ani.app.ui.subject.episode.playbackSessionStatusText
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.isIos
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.roundToInt

private val logger = logger("TouchPhoneGlassBar")

/*
 * 手机的底栏, 照 iOS 26 的液态玻璃标签栏 (Apple Music 那种): 浮在页面上的两块玻璃, 页面从底下透过去。
 *
 * - 标签栏: 一块胶囊, 五项 (首页 · 追番 · 订阅 · 下载 · 搜索) 等分, 与常驻条同宽。
 *   选中那项垫一块比玻璃暗的内嵌片 (比一项左右各宽一点);
 *   按住时片变成一块透镜: 比标签栏高出一截、宽出一点, 跟着手指左右走, 松手落在哪项切到哪项, 透镜退回内嵌片;
 * - 常驻条 (标签栏上面, 左右留到屏幕边): 正在播放 —— 手机上的会话 (含遥控着电视的那种), 没有会话时是接下来播放, 两样都没有写没得播。
 *   点它开动作面板; 右边一颗按钮: 有会话时播放 / 暂停, 接下来播放时播放 (进播放页);
 * - 页面往下滚收起 (同 Apple Music): 标签栏缩成左边一颗圆钮 (选中那项的图标; 在搜索时是进搜索前那项), 搜索单独一颗在最右边,
 *   常驻条落到两颗中间同一行; 滚回顶上还往下拉、点左边那颗、换标签时展开 (中途往回滚不展开)。
 *
 * 尺寸照 iOS 26 实机量的 (系统 UITabBarController 带常驻条的录屏, 与「健康」的截图, 3 像素一点): 带常驻条时标签栏与常驻条同宽、
 * 左右各离屏幕边 21, 高 62, 栏内左右各留 7.5、其余各项等分;
 * 内嵌片比一项左右各宽 4、上下各让 4.5; 图标约 24、中心离栏顶 23, 字 10 号、中心离栏顶 45; 栏底离屏幕底 21 (iOS 上压进底部安全区)。
 * 常驻条与收起后的圆钮高 48, 两块之间空 8。
 * 玻璃: 糊开的页面上垫一层很淡的灰 (深色下只抬亮一成多, 后面的东西透过来六成多), 上下两条细高光往里带一点渐亮、左右两侧没有边线,
 * 底下一圈很淡的软影。
 *
 * 页面铺满整屏, 自己在底部让出 [touchPhoneTabBarInset] (展开时的总高), 末行才滚得出底栏。
 */

/**
 * 底栏收没收起 ([collapsed]) 与页面在不在顶上 ([atTop])。外壳持有: 页面的滚动 ([touchPhoneBarScroll]) 写; Compose 画的底栏读 [collapsed]
 * (换标签、点收起的圆钮时展开), iPhone 上原生的底栏只要 [atTop] (收起展开由系统照手指拖动定, 见 PlatformPhoneTabBar)。
 */
@Stable
class TouchPhoneBottomBarState {
    var collapsed by mutableStateOf(false)

    /** 页面滚在最顶上; 换了标签时不知道 (那一页可能滚在中间), 当不在。 */
    var atTop by mutableStateOf(true)

    /** iPhone 上系统画的底栏顶边离屏幕底多远 (pt, 见 PlatformPhoneTabBarListener.onBarHeightChanged); 还没报过为 null。 */
    var nativeHeight: Double? by mutableStateOf(null)
}

/** 标签栏展开时的高。 */
private val TOUCH_PHONE_GLASS_TAB_HEIGHT = 62.dp

/** 标签栏那一排里的标签, 搜索也在里面 (排最后)。 */
private val TOUCH_PHONE_ROW_TABS = listOf(TouchPhoneTab.Home, TouchPhoneTab.Collection, TouchPhoneTab.Subscriptions, TouchPhoneTab.Downloads, TouchPhoneTab.Search)

/** 标签栏里左右各留的空; 其余按项数等分 (每项宽 = (栏宽 - 两边留空) / 项数)。 */
private val TOUCH_PHONE_TAB_PADDING = 7.5.dp

/** 选中项的内嵌片比一项左右各宽这么多, 上下各让这么多。 */
private val TOUCH_PHONE_TAB_INDICATOR_WIDEN = 4.dp
private val TOUCH_PHONE_TAB_INDICATOR_INSET = 4.5.dp

/**
 * 标签的图标框大小 (Material 图标在框里留了边, 字形约 26 宽 24 高, 同 iOS 26 标签栏的 SF Symbols)、图标框离栏顶多远、字号与行高:
 * 照实机量的图标中心离栏顶 22、字中心离栏顶 44 摆 (图标框顶 6 + 32 = 字行顶 38, 字行高 12)。
 */
private val TOUCH_PHONE_TAB_ICON = 32.dp
private val TOUCH_PHONE_TAB_ICON_TOP = 6.dp
private val TOUCH_PHONE_TAB_LABEL_SIZE = 10.sp
private val TOUCH_PHONE_TAB_LABEL_LINE = 12.sp

/** 常驻条的高, 也是收起后两颗圆钮 (标签、搜索) 的直径。 */
private val TOUCH_PHONE_GLASS_COMPACT = 48.dp

/** 两块玻璃之间的空 (上下叠着时、收起后左右并排时)。 */
private val TOUCH_PHONE_GLASS_GAP = 8.dp

/** 常驻条、收起后的两颗圆钮左右离屏幕边的距离, 也是 iOS 上栏底离屏幕底的距离。 */
private val TOUCH_PHONE_GLASS_SIDE = 21.dp

/** 按住时的透镜比标签栏上下各高出这么多, 比一项左右各宽出这么多。 */
private val TOUCH_PHONE_TAB_LENS_OVERHANG = 4.5.dp
private val TOUCH_PHONE_TAB_LENS_WIDEN = 8.dp

/**
 * 常驻条里的尺寸, 照 Apple Music 的常驻条 (同 iOS 原生那条 PhoneNowPlayingAccessoryView): 左边空 [TOUCH_PHONE_ACCESSORY_START]、
 * 方图 [TOUCH_PHONE_ACCESSORY_ART]、各块之间空 [TOUCH_PHONE_ACCESSORY_SPACING]; 右边那颗按钮 [TOUCH_PHONE_ACCESSORY_BUTTON] 宽、
 * 离边 [TOUCH_PHONE_ACCESSORY_END] (中心离边 30); 图标框 [TOUCH_PHONE_ACCESSORY_GLYPH] (Material 的播放 / 暂停字形只占框高的六成, 约 15 高)。
 */
private val TOUCH_PHONE_ACCESSORY_START = 16.dp
private val TOUCH_PHONE_ACCESSORY_END = 8.dp
private val TOUCH_PHONE_ACCESSORY_SPACING = 8.dp
private val TOUCH_PHONE_ACCESSORY_ART = 30.dp
private val TOUCH_PHONE_ACCESSORY_BUTTON = 44.dp
private val TOUCH_PHONE_ACCESSORY_GLYPH = 26.dp

/** 投屏开关的图标框 (Material 的投屏字形约占八成, 约 18 宽) */
private val TOUCH_PHONE_ACCESSORY_CAST_GLYPH = 22.dp

/**
 * 底栏底边离屏幕底边多高: iOS 照 iOS 26 压进底部安全区 (留 21, 主屏指示条在底栏下面; 没有安全区时留 [TOUCH_PHONE_GLASS_GAP]);
 * 安卓的手势条画在系统区域正中、会压在底栏上, 整条让开; 三键导航那一条要点得到, 也让开, 再空 [TOUCH_PHONE_GLASS_GAP]。
 */
@Composable
internal fun touchPhoneBarBottom(): Dp {
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    if (LocalPlatform.current.isIos()) return if (nav > 0.dp) TOUCH_PHONE_GLASS_SIDE else TOUCH_PHONE_GLASS_GAP
    val tappable = WindowInsets.tappableElement.asPaddingValues().calculateBottomPadding()
    return if (tappable > 0.dp) tappable + TOUCH_PHONE_GLASS_GAP else maxOf(nav, TOUCH_PHONE_GLASS_GAP)
}

/** 展开时底栏 (标签栏 + 常驻条) 连同底下系统区域的总高。 */
@Composable
internal fun touchPhoneBottomBarHeight(): Dp =
    touchPhoneBarBottom() + TOUCH_PHONE_GLASS_TAB_HEIGHT + TOUCH_PHONE_GLASS_GAP + TOUCH_PHONE_GLASS_COMPACT

/** 收起时底栏 (标签、常驻条、搜索并成一排) 连同底下系统区域的总高。 */
@Composable
internal fun touchPhoneCollapsedBarHeight(): Dp = touchPhoneBarBottom() + TOUCH_PHONE_GLASS_COMPACT

/** 常驻条展开时底边离屏幕底多高 (标签栏连同底下系统区域在它下面), 底栏收没收起都按展开时算: 动作面板固定开在这里 (见 TouchPhoneMorphPanel)。 */
@Composable
internal fun touchPhoneAccessoryBottomInset(): Dp = touchPhoneBarBottom() + TOUCH_PHONE_GLASS_TAB_HEIGHT + TOUCH_PHONE_GLASS_GAP

/** 常驻条展开时左右离屏幕边多远。 */
internal val TOUCH_PHONE_ACCESSORY_SIDE: Dp get() = TOUCH_PHONE_GLASS_SIDE


/** 页面往下滚过这么远才收起底栏 (来回滚时按最近一段往下的算)。 */
private val TOUCH_PHONE_BAR_COLLAPSE_DISTANCE = 24.dp

/**
 * 照页面的滚动收起 / 展开底栏 ([state]), 同 iOS 26 的 Apple Music: 内容往下滚过 [TOUCH_PHONE_BAR_COLLAPSE_DISTANCE] 收起;
 * 展开只在已经滚到顶上还往下拉 (含甩回顶上剩下的那截) 时, 中途往回滚不展开 —— 另外点收起的圆钮、换标签也展开 (见 TouchPhoneBottomBar 与外壳)。
 * 看的是页面实际滚了多少 (嵌套滚动的 post 阶段, 不管页面是哪种列表), 滚不动的页 (内容不满一屏) 不收起。不吃滚动量。
 */
@Composable
internal fun Modifier.touchPhoneBarScroll(state: TouchPhoneBottomBarState): Modifier {
    val distance = with(LocalDensity.current) { TOUCH_PHONE_BAR_COLLAPSE_DISTANCE.toPx() }
    val connection = remember(state, distance) {
        object : NestedScrollConnection {
            /** 这一段往下滚了多远 (px); 往回滚、拉到顶时清零。 */
            var down = 0f

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (consumed.y < 0f) {
                    state.atTop = false
                    down -= consumed.y
                    if (down > distance) state.collapsed = true
                } else if (consumed.y > 0f) {
                    down = 0f
                }
                // 页面已经在顶上、滚不动了还往下拉 (或甩回顶上剩下的那截)
                if (available.y > 1f) {
                    down = 0f
                    state.collapsed = false
                    state.atTop = true
                }
                return Offset.Zero
            }
        }
    }
    return nestedScroll(connection)
}

/** 玻璃的颜色, 深浅两套 (照页面配色)。 */
@Immutable
internal class TouchPhoneGlassColors(
    /** 糊开的页面上垫的一层: 淡, 让后面的东西透过来 (照 iOS 26 的液态玻璃, 后面的颜色几乎原样透过来, 靠上下两条高光显出是玻璃)。 */
    val tint: Color,
    /** 糊不了背景时 (安卓 12 以下) 整块的底色。 */
    val fallback: Color,
    /** 上下两条细高光 (左右两侧没有)。 */
    val edgeTop: Color,
    val edgeBottom: Color,
    val shadow: Color,
    /** 选中项的内嵌片: 比玻璃暗的一块平的。 */
    val indicator: Color,
    /** 按住时的透镜: 底、上下两条亮线、左右两侧贴着边的一道暗。 */
    val lensFill: Color,
    val lensTop: Color,
    val lensBottom: Color,
    val lensSide: Color,
    val content: Color,
    val contentSecondary: Color,
)

@Composable
internal fun touchPhoneGlassColors(): TouchPhoneGlassColors {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return if (dark) {
        TouchPhoneGlassColors(
            tint = Color(0xFF5A5A5E).copy(alpha = 0.22f),
            fallback = Color(0xFF2C2C2E).copy(alpha = 0.94f),
            edgeTop = Color.White.copy(alpha = 0.2f),
            edgeBottom = Color.White.copy(alpha = 0.14f),
            shadow = Color.Black.copy(alpha = 0.2f),
            indicator = Color.Black.copy(alpha = 0.3f),
            lensFill = Color.White.copy(alpha = 0.08f),
            lensTop = Color.White.copy(alpha = 0.36f),
            lensBottom = Color.White.copy(alpha = 0.28f),
            lensSide = Color.Black.copy(alpha = 0.28f),
            content = Color.White,
            contentSecondary = Color.White.copy(alpha = 0.6f),
        )
    } else {
        TouchPhoneGlassColors(
            tint = Color.White.copy(alpha = 0.3f),
            fallback = Color.White.copy(alpha = 0.95f),
            edgeTop = Color.White.copy(alpha = 0.9f),
            edgeBottom = Color.White.copy(alpha = 0.6f),
            shadow = Color.Black.copy(alpha = 0.1f),
            indicator = Color.Black.copy(alpha = 0.07f),
            lensFill = Color.White.copy(alpha = 0.3f),
            lensTop = Color.White,
            lensBottom = Color.White.copy(alpha = 0.8f),
            lensSide = Color.Black.copy(alpha = 0.12f),
            content = Color.Black.copy(alpha = 0.88f),
            contentSecondary = Color.Black.copy(alpha = 0.5f),
        )
    }
}

/** 上下两条细高光: 竖向渐变的描边, 上下两端亮、中段 (左右两侧) 透明。 */
private fun DrawScope.drawGlassEdge(outline: Outline, top: Color, bottom: Color, width: Float, reach: Float = 0.3f) {
    drawOutline(
        outline,
        Brush.verticalGradient(0f to top, reach to Color.Transparent, 1f - reach to Color.Transparent, 1f to bottom),
        style = Stroke(width),
    )
}

/**
 * 一块液态玻璃: 底下一圈很淡的软影; 形状 [shape] 里是糊开的页面垫一层 [TouchPhoneGlassColors.tint], 上下两条细高光。
 * [hazeState] 为 null (没有可糊的页面) 时整块垫 [noHaze]: 默认是半透明实底; 后面只有页面底色的 (顶上的玻璃按钮, 见 [touchPhoneTopGlass]) 给淡色, 看起来同样透。
 */
internal fun Modifier.touchPhoneGlass(hazeState: HazeState?, shape: Shape, colors: TouchPhoneGlassColors, noHaze: Color = colors.fallback): Modifier =
    this
        // 盖在海报卡上面: 长按这里不抬起底下的卡 (见 cardMenuOccluder)
        .cardMenuOccluder()
        .dropShadow(shape, Shadow(radius = 16.dp, color = colors.shadow, offset = DpOffset(0.dp, 4.dp)))
        .clip(shape)
        .then(
            if (hazeState != null) {
                Modifier.hazeEffect(hazeState) {
                    blurRadius = 12.dp
                    tints = listOf(HazeTint(colors.tint))
                    fallbackTint = HazeTint(colors.fallback)
                    noiseFactor = 0f
                }
            } else {
                Modifier.background(noHaze)
            },
        )
        .drawWithContent {
            drawContent()
            val outline = shape.createOutline(size, layoutDirection, this)
            // 细线往里带两三点的渐亮 (宽描边被形状裁掉一半, 露在里面那半)
            drawGlassEdge(outline, colors.edgeTop.copy(alpha = colors.edgeTop.alpha * 0.3f), colors.edgeBottom.copy(alpha = colors.edgeBottom.alpha * 0.3f), 6.dp.toPx(), reach = 0.2f)
            drawGlassEdge(outline, colors.edgeTop, colors.edgeBottom, 1.dp.toPx())
        }

/** 标签栏一排的按压状态, 标签一排 (手势、内嵌片) 与上面的透镜共用。坐标都相对标签一排的左边。 */
@Stable
private class TouchPhoneTabPress {
    /** 按住时手指的横坐标 (px); null = 没按着。 */
    var x by mutableStateOf<Float?>(null)

    /** 内嵌片 / 透镜的中心 (px); NaN = 还没定下来 (第一帧)。 */
    val center = Animatable(Float.NaN)
}

/**
 * 手机底栏: 标签栏 + 上面的常驻条 (见文件头)。[selected] 当前标签, 点别的交给 [onSelect]; [state] 收没收起;
 * [hazeState] 页面那一层 (外壳在页面上挂 hazeSource); 常驻条读 [playback] (同动作面板顶上那张卡), 左右翻到哪页记在 [pager]。
 * 整块高 [touchPhoneBottomBarHeight], 空着的地方 (标签栏两边、收起后常驻条原来那一截) 不接手指, 点到下面的页面。
 * 收起后左边那颗是选中那项; 在搜索时是进搜索前那项 (不亮), 亮的是右边那颗搜索。
 */
@Composable
internal fun TouchPhoneBottomBar(
    selected: TouchPhoneTab,
    onSelect: (TouchPhoneTab) -> Unit,
    state: TouchPhoneBottomBarState,
    hazeState: HazeState?,
    navigator: AniNavigator,
    playback: PlaybackSessionEntry,
    pager: TouchPhoneNowPlayingPager,
    modifier: Modifier = Modifier,
    /** 各标签角上的数字 (见 rememberTouchPhoneTabBadges) */
    badges: Map<TouchPhoneTab, String> = emptyMap(),
) {
    val colors = touchPhoneGlassColors()
    val progress by animateFloatAsState(
        if (state.collapsed) 1f else 0f,
        spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
    )
    val press = remember { TouchPhoneTabPress() }
    // 透镜: 按下 70ms 内成形, 松手 400ms 退回内嵌片
    val pressed by animateFloatAsState(
        if (press.x != null) 1f else 0f,
        if (press.x != null) tween(70) else tween(400, easing = FastOutSlowInEasing),
    )
    val tabs = TOUCH_PHONE_ROW_TABS
    val density = LocalDensity.current
    // 标签栏与常驻条同宽 (左右各离屏幕边 TOUCH_PHONE_GLASS_SIDE), 栏里各项等分
    val windowWidth = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    val tabBarWidth = (windowWidth - TOUCH_PHONE_GLASS_SIDE * 2).coerceAtLeast(0.dp)
    val itemWidth = ((tabBarWidth - TOUCH_PHONE_TAB_PADDING * 2) / tabs.size).coerceAtLeast(0.dp)
    val padPx = with(density) { TOUCH_PHONE_TAB_PADDING.toPx() }
    val itemPx = with(density) { itemWidth.toPx() }
    val currentSelected by rememberUpdatedState(selected)
    // 收起后左边那颗: 选中那项, 在搜索时是进搜索前那项
    val beforeSearch = remember { arrayOf(TouchPhoneTab.Home) }
    if (selected != TouchPhoneTab.Search) beforeSearch[0] = selected
    val roundTab = if (selected == TouchPhoneTab.Search) beforeSearch[0] else selected
    // 片的中心 (相对标签一排的左边): 按着跟手指 (夹在两头那项的中心之间), 松开回到选中那项
    LaunchedEffect(press, padPx, itemPx) {
        snapshotFlow {
            val x = press.x
            if (x != null) {
                x.coerceIn(padPx + itemPx / 2, padPx + itemPx * (tabs.size - 0.5f)) to true
            } else {
                padPx + itemPx * (tabs.indexOf(currentSelected).coerceAtLeast(0) + 0.5f) to false
            }
        }.collectLatest { (x, following) ->
            if (press.center.value.isNaN()) {
                press.center.snapTo(x)
            } else {
                press.center.animateTo(x, spring(dampingRatio = if (following) 0.9f else 0.75f, stiffness = if (following) 1400f else 500f))
            }
        }
    }
    val bottom = touchPhoneBarBottom()
    Layout(
        content = {
            // 标签栏: 展开的一排 (按展开时的宽排, 缩的时候被胶囊裁掉、淡没) 与收起后的圆钮叠着, 按收起的程度互相淡入淡出
            Box(Modifier.touchPhoneGlass(hazeState, CircleShape, colors)) {
                TouchPhoneTabRow(
                    selected, onSelect, colors, press, itemWidth,
                    indicatorAlpha = { 1f - pressed },
                    enabled = !state.collapsed,
                    badges = badges,
                    modifier = Modifier
                        .wrapContentWidth(Alignment.Start, unbounded = true)
                        .width(tabBarWidth)
                        .graphicsLayer { alpha = (1f - progress * 2f).coerceIn(0f, 1f) },
                )
                TouchPhoneRoundTab(
                    roundTab,
                    highlighted = roundTab == selected,
                    enabled = state.collapsed,
                    badge = badges[roundTab],
                    onClick = { state.collapsed = false },
                    modifier = Modifier.graphicsLayer { alpha = (progress * 2f - 1f).coerceIn(0f, 1f) },
                )
            }
            // 动作面板从常驻条长出来、盖住它时连同玻璃一起藏起来 (见 TouchPhoneMorphPanel)
            Box(
                Modifier
                    .graphicsLayer { alpha = if (TouchPhoneMorphAnchor.sourceHidden) 0f else 1f }
                    .touchPhoneGlass(hazeState, CircleShape, colors),
            ) {
                TouchPhoneNowPlayingAccessory(navigator, playback, pager, colors, collapsed = state.collapsed)
            }
            // 透镜画在标签栏外面 (不被胶囊裁), 上下探出标签栏
            TouchPhoneTabLens(press, colors, itemWidth, amount = { pressed * (1f - progress) })
            // 收起后最右边单独一颗搜索 (展开时搜索在标签一排里, 这颗不摆)
            Box(
                Modifier
                    .graphicsLayer { alpha = (progress * 2f - 1f).coerceIn(0f, 1f) }
                    .touchPhoneGlass(hazeState, CircleShape, colors),
            ) {
                TouchPhoneRoundTab(
                    TouchPhoneTab.Search,
                    highlighted = selected == TouchPhoneTab.Search,
                    enabled = state.collapsed,
                    onClick = {
                        onSelect(TouchPhoneTab.Search)
                        state.collapsed = false
                    },
                )
            }
        },
        modifier = modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val rects = touchPhoneBarRects(
            width = constraints.maxWidth,
            side = TOUCH_PHONE_GLASS_SIDE.roundToPx(),
            gap = TOUCH_PHONE_GLASS_GAP.roundToPx(),
            tabHeight = TOUCH_PHONE_GLASS_TAB_HEIGHT.roundToPx(),
            compact = TOUCH_PHONE_GLASS_COMPACT.roundToPx(),
            bottom = bottom.roundToPx(),
            progress = progress,
        )
        val overhang = TOUCH_PHONE_TAB_LENS_OVERHANG.roundToPx()
        val widen = TOUCH_PHONE_TAB_LENS_WIDEN.roundToPx()
        val tab = measurables[0].measure(Constraints.fixed(rects.tab.width, rects.tab.height))
        val acc = measurables[1].measure(Constraints.fixed(rects.accessory.width, rects.accessory.height))
        val lens = measurables[2].measure(Constraints.fixed(rects.tab.width + widen * 2, rects.tab.height + overhang * 2))
        val search = measurables[3].measure(Constraints.fixed(rects.search.width, rects.search.height))
        layout(constraints.maxWidth, rects.height) {
            acc.place(rects.accessory.left, rects.accessory.top)
            tab.place(rects.tab.left, rects.tab.top)
            lens.place(rects.tab.left - widen, rects.tab.top - overhang)
            // 展开时不摆, 不挡标签一排里的搜索那项
            if (progress > 0f) search.place(rects.search.left, rects.search.top)
        }
    }
}

/** 底栏几块玻璃的位置与大小 (px, 相对底栏顶边): 标签栏 [tab]、常驻条 [accessory]、收起后的搜索圆钮 [search]; 整块高 [height]。 */
@Immutable
internal data class TouchPhoneBarRects(val tab: IntRect, val accessory: IntRect, val search: IntRect, val height: Int)

/**
 * 收起程度 [progress] (0 展开 ~ 1 收起, 弹簧会略冲过头) 时两块玻璃在哪, 整块宽 [width]、底下留 [bottom]、左右离边 [side]:
 * 展开时下面一行是满宽的标签栏 (高 [tabHeight]), 常驻条 (高 [compact]) 在它上面隔 [gap], 也满宽。
 * 收起时标签栏缩成贴左的 [compact] 见方圆钮, 搜索圆钮 (同样大小) 贴右, 常驻条落到两颗中间同一行 (两边各隔 [gap])。
 * 中间按 [progress] 线性插, 大小不小于 [compact]; 搜索圆钮一直在收起时的位置 (只是展开时不摆)。
 */
internal fun touchPhoneBarRects(
    width: Int,
    side: Int,
    gap: Int,
    tabHeight: Int,
    compact: Int,
    bottom: Int,
    progress: Float,
): TouchPhoneBarRects {
    val full = width - side * 2
    val height = bottom + tabHeight + gap + compact
    val rowBottom = height - bottom
    val tabH = lerp(tabHeight.toFloat(), compact.toFloat(), progress).roundToInt().coerceAtLeast(compact)
    val tabW = lerp(full.toFloat(), compact.toFloat(), progress).roundToInt().coerceAtLeast(compact)
    val accLeft = lerp(side.toFloat(), (side + compact + gap).toFloat(), progress).roundToInt()
    val accRight = lerp((width - side).toFloat(), (width - side - compact - gap).toFloat(), progress).roundToInt()
    val accTop = lerp(0f, (tabHeight + gap).toFloat(), progress).roundToInt()
    return TouchPhoneBarRects(
        tab = IntRect(side, rowBottom - tabH, side + tabW, rowBottom),
        accessory = IntRect(accLeft, accTop, accLeft + (accRight - accLeft).coerceAtLeast(compact), accTop + compact),
        search = IntRect(width - side - compact, rowBottom - compact, width - side, rowBottom),
        height = height,
    )
}

/** 标签的图标与名字: 首页是探索页; 追番、订阅、下载同电视的侧边栏那一项 (下载换成往下的箭头, 同 iOS 的系统图标)。 */
@Composable
internal fun TouchPhoneTab.iconAndLabel(): Pair<ImageVector, String> = when (this) {
    TouchPhoneTab.Home -> Icons.Rounded.Home to stringResource(Lang.touch_phone_tab_home)
    TouchPhoneTab.Collection -> MainScreenPage.Collection.getIcon() to MainScreenPage.Collection.getText()
    TouchPhoneTab.Subscriptions -> MainScreenPage.Subscriptions.getIcon() to MainScreenPage.Subscriptions.getText()
    TouchPhoneTab.Downloads -> Icons.Rounded.Download to MainScreenPage.CacheManagement.getText()
    TouchPhoneTab.Search -> Icons.Rounded.Search to stringResource(Lang.exploration_search)
}

/** 标签的图标; [badge] 有时右上角压一个红色角标 (同 iOS 标签栏的角标)。 */
@Composable
private fun TouchPhoneTabIcon(icon: ImageVector, tint: Color, badge: String? = null) {
    Box {
        Icon(icon, contentDescription = null, Modifier.size(TOUCH_PHONE_TAB_ICON), tint = tint)
        if (badge != null) TouchPhoneTabBadge(badge, Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-1).dp))
    }
}

/** 标签上的红色角标: 胶囊, 白字 (一位数时是圆) */
@Composable
private fun TouchPhoneTabBadge(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier
            .defaultMinSize(minWidth = TOUCH_PHONE_TAB_BADGE, minHeight = TOUCH_PHONE_TAB_BADGE)
            .background(AppleSystemColor.Red.current, CircleShape)
            .padding(horizontal = 4.dp),
        color = Color.White,
        fontSize = 11.sp,
        lineHeight = TOUCH_PHONE_TAB_BADGE_LINE,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        maxLines = 1,
    )
}

/** 角标的高 (也是一位数时的宽) 与字的行高 (字在角标里竖着居中) */
private val TOUCH_PHONE_TAB_BADGE = 17.dp
private val TOUCH_PHONE_TAB_BADGE_LINE = 17.sp

/**
 * 展开的标签一排: 每项 [itemWidth] 宽 (栏宽减去两边各 [TOUCH_PHONE_TAB_PADDING] 后等分); 选中那项垫一块内嵌片 (不透明度 [indicatorAlpha],
 * 按住时让给透镜)。按住时 [press] 记着手指, 松手落在哪项交给 [onSelect] (落在已选中的那项也交, 那一叠退回最上面)。[enabled] = 底栏展开着。
 */
@Composable
private fun TouchPhoneTabRow(
    selected: TouchPhoneTab,
    onSelect: (TouchPhoneTab) -> Unit,
    colors: TouchPhoneGlassColors,
    press: TouchPhoneTabPress,
    itemWidth: Dp,
    indicatorAlpha: () -> Float,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    badges: Map<TouchPhoneTab, String> = emptyMap(),
) {
    val tabs = TOUCH_PHONE_ROW_TABS
    val currentOnSelect by rememberUpdatedState(onSelect)
    Box(
        modifier
            .fillMaxHeight()
            .pointerInput(enabled, itemWidth) {
                if (!enabled) return@pointerInput
                val padPx = TOUCH_PHONE_TAB_PADDING.toPx()
                val itemPx = itemWidth.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    // 认下这一下: 不然根上当成点了空白处, 把正在打字的输入框的焦点清掉 (见 clearFocusOnUnhandledTap)
                    down.consume()
                    press.x = down.position.x
                    var lastX = down.position.x
                    var inside = true
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        lastX = change.position.x
                        inside = change.position.y in -size.height.toFloat()..size.height * 2f
                        press.x = lastX
                        change.consume()
                    }
                    press.x = null
                    if (inside) {
                        // 点已选中的那项也交出去 (那一叠退回最上面, 见 TouchPhoneTabStacks.select)
                        currentOnSelect(tabs[((lastX - padPx) / itemPx).toInt().coerceIn(0, tabs.lastIndex)])
                    }
                }
            }
            // 选中项的内嵌片: 比一项左右各宽 TOUCH_PHONE_TAB_INDICATOR_WIDEN、上下各让 TOUCH_PHONE_TAB_INDICATOR_INSET, 平的一块
            .drawBehind {
                val center = press.center.value
                val alpha = indicatorAlpha()
                if (center.isNaN() || alpha <= 0f) return@drawBehind
                val inset = TOUCH_PHONE_TAB_INDICATOR_INSET.toPx()
                val width = itemWidth.toPx() + TOUCH_PHONE_TAB_INDICATOR_WIDEN.toPx() * 2
                val outline = CircleShape.createOutline(Size(width, size.height - inset * 2), layoutDirection, this)
                translate(center - width / 2, inset) {
                    drawOutline(outline, colors.indicator, alpha = alpha)
                }
            },
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = TOUCH_PHONE_TAB_PADDING)) {
            for (tab in tabs) {
                val (icon, label) = tab.iconAndLabel()
                val isSelected = tab == selected
                Column(
                    Modifier
                        .width(itemWidth)
                        .fillMaxHeight()
                        .padding(top = TOUCH_PHONE_TAB_ICON_TOP)
                        .semantics(mergeDescendants = true) {
                            role = Role.Tab
                            this.selected = isSelected
                            if (enabled) {
                                onClick(label) {
                                    currentOnSelect(tab)
                                    true
                                }
                            }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Top,
                ) {
                    val tint = if (isSelected) MaterialTheme.colorScheme.primary else colors.content
                    TouchPhoneTabIcon(icon, tint, badges[tab])
                    Text(
                        label,
                        color = tint,
                        fontSize = TOUCH_PHONE_TAB_LABEL_SIZE,
                        lineHeight = TOUCH_PHONE_TAB_LABEL_LINE,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * 按住标签栏时的透镜, 画在标签栏外面 (这一块比标签栏左右各宽 [TOUCH_PHONE_TAB_LENS_WIDEN]、上下各高 [TOUCH_PHONE_TAB_LENS_OVERHANG])。
 * [amount] 0 = 内嵌片那么大并且看不见, 1 = 成形: 一项宽再加两边各 [TOUCH_PHONE_TAB_LENS_WIDEN], 上下探出标签栏;
 * 底下是标签栏透过来的样子加一点亮, 上下两条亮线, 左右两侧贴着边一道暗。
 */
@Composable
private fun TouchPhoneTabLens(press: TouchPhoneTabPress, colors: TouchPhoneGlassColors, itemWidth: Dp, amount: () -> Float) {
    Box(
        Modifier.fillMaxSize().drawBehind {
            val a = amount()
            val center = press.center.value
            if (a <= 0f || center.isNaN()) return@drawBehind
            val item = itemWidth.toPx()
            val widen = TOUCH_PHONE_TAB_LENS_WIDEN.toPx()
            val overhang = TOUCH_PHONE_TAB_LENS_OVERHANG.toPx()
            // 这块比标签栏上下各多 overhang、左右各多 widen
            val barHeight = size.height - overhang * 2
            val width = lerp(item + TOUCH_PHONE_TAB_INDICATOR_WIDEN.toPx() * 2, item + widen * 2, a)
            val height = lerp(barHeight - TOUCH_PHONE_TAB_INDICATOR_INSET.toPx() * 2, size.height, a)
            val outline = CircleShape.createOutline(Size(width, height), layoutDirection, this)
            translate(widen + center - width / 2, (size.height - height) / 2) {
                drawOutline(outline, colors.lensFill, alpha = a)
                drawGlassEdge(
                    outline,
                    colors.lensTop.copy(alpha = colors.lensTop.alpha * a),
                    colors.lensBottom.copy(alpha = colors.lensBottom.alpha * a),
                    1.5.dp.toPx(),
                    reach = 0.15f,
                )
                drawOutline(
                    outline,
                    Brush.horizontalGradient(
                        0f to colors.lensSide.copy(alpha = colors.lensSide.alpha * a),
                        0.06f to Color.Transparent,
                        0.94f to Color.Transparent,
                        1f to colors.lensSide.copy(alpha = colors.lensSide.alpha * a),
                    ),
                    style = Stroke(2.dp.toPx()),
                )
            }
        },
    )
}

/** 收起后的一颗圆钮: [tab] 的图标, [highlighted] (是选中那项) 时亮; 点了交给 [onClick]。[enabled] = 底栏收起着。 */
@Composable
private fun TouchPhoneRoundTab(
    tab: TouchPhoneTab,
    highlighted: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
) {
    val (icon, label) = tab.iconAndLabel()
    Box(
        modifier
            .fillMaxSize()
            .then(
                if (enabled) {
                    Modifier
                        .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)
                        .semantics {
                            contentDescription = label
                            selected = highlighted
                        }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        TouchPhoneTabIcon(icon, if (highlighted) MaterialTheme.colorScheme.primary else touchPhoneGlassColors().content, badge)
    }
}

/**
 * 常驻条上写的东西 (Compose 画的常驻条与 iPhone 上原生的常驻条共用, 见 [rememberTouchPhoneNowPlaying]): 番 [subjectId] 第 [episodeId] 集,
 * 番名 [title]、「第 N 集 · 状态」[subtitle] (状态要用户处理 / 出错时 [severity] 给颜色); [hasSession] = 有会话 (右边是播放 / 暂停,
 * [playing] 播着), 否则是接下来播放 (右边是播放, 点了在后台起播)。点按: 见 [open]、[onButton]; 按住开动作面板。
 * [subtitle] 的两半另外各给一份 ([episodeLabel]、[status]), 连同 [episodeName]、[positionMillis] 给按住出的菜单上那张预览卡 (见 TouchPhoneAccessoryMenu)。
 */
@Immutable
internal data class TouchPhoneNowPlaying(
    val subjectId: Int,
    val episodeId: Int,
    val episodeSort: String,
    val title: String,
    val subtitle: String,
    val severity: PlaybackSessionStatusSeverity?,
    val hasSession: Boolean,
    val playing: Boolean,
    /** 番的海报 (图片地址); 空 = 不知道。剧照、背景图都取不到时用 (见 rememberTouchPhoneArtworkFallback)。 */
    val posterUrl: String = "",
    /** 「第 N 集」; 空 = 集号不知道。 */
    val episodeLabel: String = "",
    /** 状态那半句: 会话此刻的状态, 没有会话时「继续播放」/「开始播放」。 */
    val status: String = "",
    /** 播放记录里存的这一集的名字; 空 = 没存 (没看过的下一集)。 */
    val episodeName: String = "",
    /** 没有会话时上次看到哪 (毫秒); 0 = 没看过。有会话时进度看会话的 ([PlaybackSessionEntry.progress])。 */
    val positionMillis: Long = 0,
    /** 与 [positionMillis] 同一份记录里的总时长 (毫秒); 0 = 不知道。 */
    val durationMillis: Long = 0,
)

/**
 * 常驻条此刻写什么: 动作面板顶上那张卡的同一套三态 (见 TvActionPanelPlaybackCard) —— 有会话写它 (番名、集号与会话此刻的状态),
 * 没有会话写接下来播放, 两样都没有是 null (写没得播)。
 */
@Composable
internal fun rememberTouchPhoneNowPlaying(playback: PlaybackSessionEntry, records: List<EpisodeHistory> = emptyList()): TouchPhoneNowPlaying? {
    val session = playback.session
    val upNext = if (session == null) TvUpNextStore.target else null
    val subjectId = session?.subjectId ?: upNext?.subjectId ?: return null
    val episodeId = session?.episodeId ?: upNext?.episodeId ?: return null
    // 会话刚建起来那几秒番名、集号还没取到 (空的): 先借播放记录里同一集那条的, 不然常驻条从点下去的那一集闪成一条空的
    val record = records.firstOrNull { it.episodeId == episodeId }
    val episodeSort = (session?.episodeSort ?: upNext?.episodeSort.orEmpty()).ifBlank { record?.episodeSort?.renderHistorySort().orEmpty() }
    val subjectTitle = (session?.subjectTitle ?: upNext?.subjectTitle.orEmpty()).ifBlank { record?.subjectName.orEmpty() }
    val originalTitle = session?.subjectOriginalTitle ?: upNext?.subjectOriginalTitle.orEmpty()
    // 番名跟着「显示原名」与界面语言走 (同面板上那张卡)
    val title = tvTmdbSubjectTitleFilled(subjectId)
        ?: if (tvUseOriginalTitle()) originalTitle.ifBlank { subjectTitle } else subjectTitle
    val status = if (session != null) playbackSessionStatusText(playback.status) else null
    val statusLabel = status?.text ?: stringResource(
        if (upNext?.continuing == true) Lang.playback_up_next_continue else Lang.playback_up_next_start,
    )
    val episodeLabel = episodeSort.takeIf { it.isNotBlank() }?.let { renderEpisodeLabel(it) }
    return TouchPhoneNowPlaying(
        subjectId = subjectId,
        episodeId = episodeId,
        episodeSort = episodeSort,
        title = title,
        subtitle = listOfNotNull(episodeLabel, statusLabel.takeIf { it.isNotBlank() }).joinToString(" · "),
        severity = status?.severity,
        hasSession = session != null,
        playing = session != null && playback.playing == true,
        posterUrl = session?.coverUrl.orEmpty().ifBlank { record?.subjectImageUrl.orEmpty() },
        episodeLabel = episodeLabel.orEmpty(),
        status = statusLabel,
        episodeName = record?.episodeName.orEmpty(),
        positionMillis = upNext?.positionMillis ?: 0L,
        durationMillis = upNext?.durationMillis ?: 0L,
    )
}

/**
 * 常驻条左右翻到了哪: [anchorEpisodeId] = 翻到的那条播放记录 (那一集), null = 第一页 (此刻的: 会话 / 接下来播放 / 没得播; 见
 * [rememberTouchPhoneNowPlayingView])。记的是哪一条而不是第几页: 播着的时候播放记录会重排 (刚播的挪到最前), 记序号会翻到别的记录上。外壳持有。
 */
@Stable
internal class TouchPhoneNowPlayingPager {
    var anchorEpisodeId by mutableStateOf<Int?>(null)

    /** 往左翻 ([older]) 是更早的那条播放记录, 往右翻回到新的 (翻过第一条回到第一页); 到头了不动。 */
    fun swipe(view: TouchPhoneNowPlayingView, older: Boolean) {
        val index = view.index
        if (older && view.canOlder) {
            anchorEpisodeId = view.olderEpisodeIds[(index ?: -1) + 1]
        } else if (!older && index != null) {
            anchorEpisodeId = if (index == 0) null else view.olderEpisodeIds[index - 1]
        }
    }

    /**
     * 回到第一页 (会话换了时)。点了某页进播放页 / 在后台起播不用调: 那一集成了此刻的, 不在往后那些里了, 自然落回第一页 (显示的还是它);
     * 先拨回去的话, 新会话建起来之前那一下第一页还是原来的, 会闪成别的。
     */
    fun reset() {
        anchorEpisodeId = null
    }
}

/**
 * 常驻条此刻显示的那一页 [item] (null = 没得播); [olderEpisodeIds] 第一页之后的那些播放记录 (各是哪一集, 新的在前), 翻到了其中第 [index] 条
 * (null = 在第一页); 能不能往右 ([canNewer]) / 往左 ([canOlder]) 翻。
 */
@Immutable
internal data class TouchPhoneNowPlayingView(
    val item: TouchPhoneNowPlaying?,
    val olderEpisodeIds: List<Int>,
    val index: Int?,
) {
    val canNewer: Boolean get() = index != null
    val canOlder: Boolean get() = (index ?: -1) < olderEpisodeIds.lastIndex
}

/**
 * 常驻条翻到的那一页 (照 Apple Music 的迷你播放器左右滑): 第一页是 [rememberTouchPhoneNowPlaying] (此刻的), 往后每页是播放记录
 * (播放记录页列的那些, 即没看完的各集, 新的在前) 里的一条, 跳过与第一页同一集的那条: 写「第 N 集 · 继续播放」, 点了从上次看到的地方接着看。
 * 翻到的那条不在了 (看完了、成了此刻在播的) 或会话换了 (别处开播了) 回到第一页。
 */
@Composable
internal fun rememberTouchPhoneNowPlayingView(playback: PlaybackSessionEntry, pager: TouchPhoneNowPlayingPager): TouchPhoneNowPlayingView {
    val records by remember { GlobalKoin.get<EpisodePlayHistoryRepository>().flow }.collectAsState(emptyList())
    val current = rememberTouchPhoneNowPlaying(playback, records)
    val older = records.filter { it.subjectId != null && !it.isFinished && !(it.subjectId == current?.subjectId && it.episodeId == current?.episodeId) }
    LaunchedEffect(playback.session?.subjectId, playback.session?.episodeId) { pager.reset() }
    val index = pager.anchorEpisodeId?.let { id -> older.indexOfFirst { it.episodeId == id }.takeIf { it >= 0 } }
    val item = if (index == null) current else touchPhoneHistoryPage(older[index])
    return TouchPhoneNowPlayingView(item, older.map { it.episodeId }, index)
}

/** 播放记录里的一条 (没看完的一集) 在常驻条上写什么: 番名、「第 N 集 · 继续播放」。 */
@Composable
private fun touchPhoneHistoryPage(record: EpisodeHistory): TouchPhoneNowPlaying? {
    val subjectId = record.subjectId ?: return null
    val episodeSort = record.episodeSort?.renderHistorySort().orEmpty()
    val episodeLabel = episodeSort.takeIf { it.isNotBlank() }?.let { renderEpisodeLabel(it) }
    val status = stringResource(Lang.playback_up_next_continue)
    return TouchPhoneNowPlaying(
        subjectId = subjectId,
        episodeId = record.episodeId,
        episodeSort = episodeSort,
        title = tvTmdbSubjectTitleFilled(subjectId) ?: record.subjectName.orEmpty(),
        subtitle = listOfNotNull(episodeLabel, status).joinToString(" · "),
        severity = null,
        hasSession = false,
        playing = false,
        posterUrl = record.subjectImageUrl.orEmpty(),
        episodeLabel = episodeLabel.orEmpty(),
        status = status,
        episodeName = record.episodeName.orEmpty(),
        positionMillis = record.positionMillis,
        durationMillis = record.durationMillis ?: 0L,
    )
}

/**
 * 点常驻条: 进这一集的播放页 (同动作面板那张卡的主体)。正在播的那个会话跳过一起看跟随时的导航守卫 —— 回去接着看不该被挡
 * (见 TvActionPanelPlaybackCard); 翻到的播放记录与接下来播放是别的集, 跟随房主时照常被挡。
 */
internal fun TouchPhoneNowPlaying.open(navigator: AniNavigator) {
    navigator.navigateEpisodeDetails(subjectId, episodeId, force = hasSession)
}

/**
 * 常驻条右边那颗按钮: 有会话时播放 / 暂停; 接下来播放时在后台把这一集起起来并播 (不进播放页; 收起过的小窗回来, 接电视的电视停在这一集上时也叫它播,
 * 见 [BackgroundStart.Play]); 不保留会话的形态 (没有后台会话) 进播放页播。
 */
internal fun TouchPhoneNowPlaying.onButton(playback: PlaybackSessionEntry, context: Context, navigator: AniNavigator) {
    logger.info { "Accessory play button: subject $subjectId episode $episodeId, session=$hasSession playing=$playing" }
    if (hasSession) return playback.togglePause()
    // 起的是别的集: 一起看跟随房主时同进播放页一样被挡
    if (!EpisodeNavigationGuardRegistry.checkOrNotifyDenied(subjectId, episodeId)) return
    // 不保留会话的形态没有后台会话: 进播放页播
    if (!playback.startInBackground(subjectId, episodeId, context, BackgroundStart.Play)) open(navigator)
}

/**
 * Compose 画的常驻条 (翻到哪页见 [rememberTouchPhoneNowPlayingView]): 左边一张方图 (剧照居中裁), 中间番名与「第 N 集 · 状态」,
 * 右边播放键 (见 [onButton]), 连着电视时它左边还有投屏开关 ([TouchPhoneAccessoryCastButton], 收起时不画)。点别处进播放页 (见 [open]), 按住开动作面板; 左右滑翻到更早看过的番 / 翻回来 (内容跟着手指在玻璃里滑,
 * 松手过了四分之一宽或甩得快就翻过去, 到头了拉不动); 两样都没有时左边是动作面板的图标、写一句没得播, 点了也开动作面板。
 */
@Composable
private fun TouchPhoneNowPlayingAccessory(
    navigator: AniNavigator,
    playback: PlaybackSessionEntry,
    pager: TouchPhoneNowPlayingPager,
    colors: TouchPhoneGlassColors,
    collapsed: Boolean,
    modifier: Modifier = Modifier,
) {
    val openActionPanel = LocalTvOpenActionPanel.current
    val view = rememberTouchPhoneNowPlayingView(playback, pager)
    val nowPlaying = view.item
    val currentView by rememberUpdatedState(view)
    val context = LocalContext.current
    val panelLabel = stringResource(Lang.tv_rail_action_panel)
    val openLabel = stringResource(Lang.exit_app_back_to_playback)
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    // 翻到另一条时轻震一下 (同系统画的常驻条, 见 ContentView.swift 的 PhoneNowPlayingAccessoryView)
    val haptic = LocalHapticFeedback.current
    // 动作面板从常驻条长出来: 开之前记下它在窗口里的位置 (见 TouchPhoneMorphPanel)
    val placed = rememberPlacedInWindow()
    val openPanel = {
        TouchPhoneMorphAnchor.set(placed.bounds.takeIf { !it.isEmpty })
        openActionPanel?.invoke()
    }
    // 海报卡拖到这上面松手 = 在后台播这一部 (落点见 CardDropTargets; 同系统画的常驻条): 悬着时垫一层淡主题色、这一行放大一点,
    // 标题换成「松手在后台播放「番名」」; 松手后卡片缩进左边那张图
    val artCenterPx = with(LocalDensity.current) { (TOUCH_PHONE_ACCESSORY_START + TOUCH_PHONE_ACCESSORY_ART / 2).toPx() }
    val drop = rememberCardDropTarget(anchor = { area, _ -> Offset(area.left + artCenterPx, area.center.y) })
    val dropHint = drop.hint
    val dropTint by animateColorAsState(if (dropHint != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent)
    val dropScale by animateFloatAsState(if (dropHint != null) 1.05f else 1f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium))
    Box(
        modifier
            .fillMaxSize()
            .then(drop.modifier)
            .background(dropTint, CircleShape)
            .trackPlacement(placed)
            .pointerInput(pager) {
                val velocity = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = { velocity.resetTracking() },
                    onDragEnd = {
                        val width = size.width.toFloat()
                        val vx = velocity.calculateVelocity().x
                        val older = offset.value < 0
                        val far = abs(offset.value) > width / 4 || abs(vx) > 1200f
                        val allowed = if (older) currentView.canOlder else currentView.canNewer
                        scope.launch {
                            if (far && allowed && (vx == 0f || (vx < 0) == older)) {
                                offset.animateTo(if (older) -width else width, tween(160))
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                pager.swipe(currentView, older)
                                offset.snapTo(if (older) width else -width)
                            }
                            offset.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow))
                        }
                    },
                    onDragCancel = { scope.launch { offset.animateTo(0f) } },
                ) { change, dx ->
                    change.consume()
                    velocity.addPosition(change.uptimeMillis, change.position)
                    val next = offset.value + dx
                    val blocked = (next < 0 && !currentView.canOlder) || (next > 0 && !currentView.canNewer)
                    scope.launch { offset.snapTo(offset.value + if (blocked) dx * 0.3f else dx) }
                }
            }
            .combinedClickable(
                remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = if (nowPlaying != null) openLabel else panelLabel,
                onLongClickLabel = panelLabel,
                onLongClick = { openPanel() },
            ) {
                if (nowPlaying != null) nowPlaying.open(navigator) else openPanel()
            },
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = offset.value
                    alpha = 1f - (abs(offset.value) / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f) * 0.6f
                    scaleX = dropScale
                    scaleY = dropScale
                }
                .padding(start = TOUCH_PHONE_ACCESSORY_START, end = TOUCH_PHONE_ACCESSORY_END),
            horizontalArrangement = Arrangement.spacedBy(TOUCH_PHONE_ACCESSORY_SPACING),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (nowPlaying == null) {
                Box(Modifier.size(TOUCH_PHONE_ACCESSORY_ART), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SpaceDashboard, contentDescription = null, Modifier.size(20.dp), tint = colors.contentSecondary)
                }
                Text(
                    dropHint ?: stringResource(Lang.playback_nothing_to_play),
                    Modifier.weight(1f),
                    color = if (dropHint != null) colors.content else colors.contentSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                return@Row
            }
            TvNowPlayingThumbnail(
                nowPlaying.subjectId, nowPlaying.episodeId, nowPlaying.episodeSort,
                width = TOUCH_PHONE_ACCESSORY_ART, height = TOUCH_PHONE_ACCESSORY_ART,
                fallbackUrl = rememberTouchPhoneArtworkFallback(nowPlaying.subjectId, nowPlaying.posterUrl),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    dropHint ?: nowPlaying.title,
                    color = colors.content,
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 拖着卡片悬在上面时只写提示 (同系统画的常驻条)
                if (dropHint == null) Text(
                    nowPlaying.subtitle,
                    color = when (nowPlaying.severity) {
                        PlaybackSessionStatusSeverity.Attention -> MaterialTheme.colorScheme.tertiary
                        PlaybackSessionStatusSeverity.Error -> MaterialTheme.colorScheme.error
                        else -> colors.content
                    },
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val buttonLabel = stringResource(if (nowPlaying.playing) Lang.video_player_pause else Lang.video_player_play)
            // 投屏开关与播放键挨着 (同 Apple Music 的播放与快进), 播放键一直在最右; 收起时 (同一行里挤着圆钮) 只留播放键
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!collapsed) TouchPhoneAccessoryCastButton(colors)
                Box(
                    Modifier
                        .size(TOUCH_PHONE_ACCESSORY_BUTTON)
                        .clip(CircleShape)
                        .clickable(onClickLabel = buttonLabel) { nowPlaying.onButton(playback, context, navigator) }
                        .semantics { contentDescription = buttonLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (nowPlaying.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        Modifier.size(TOUCH_PHONE_ACCESSORY_GLYPH),
                        tint = colors.content,
                    )
                }
            }
        }
    }
}

/**
 * 常驻条上的投屏开关 (同 iPhone 原生常驻条那颗, 见 [rememberTouchPhoneAccessoryMenu]): 连着电视才有, 点了开 / 关「播放到电视」
 * ([TvRemoteLink.setEnabled], 同动作面板「播放到电视」那一行的开关); 开着时图标换成已投屏、强调色。
 */
@Composable
private fun TouchPhoneAccessoryCastButton(colors: TouchPhoneGlassColors) {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val target by link.target.collectAsState()
    val t = target ?: return
    val scope = rememberCoroutineScope()
    val label = stringResource(Lang.touch_phone_remote_title)
    Box(
        Modifier
            .size(TOUCH_PHONE_ACCESSORY_BUTTON)
            .clip(CircleShape)
            .clickable(onClickLabel = label) { scope.launch { link.toggleEnabled() } }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (t.enabled) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
            contentDescription = null,
            Modifier.size(TOUCH_PHONE_ACCESSORY_CAST_GLYPH),
            tint = if (t.enabled) MaterialTheme.colorScheme.primary else colors.content,
        )
    }
}

/** 播放记录里的集号 (12.0 写 12, 20.5 照写)。 */
internal fun Float.renderHistorySort(): String = if (this == toInt().toFloat()) toInt().toString() else toString()
