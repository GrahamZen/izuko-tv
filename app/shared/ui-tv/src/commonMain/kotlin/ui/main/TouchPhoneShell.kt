/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.navigation.getText
import me.him188.ani.app.platform.platformPhoneTabBar
import me.him188.ani.app.ui.foundation.avatar.AvatarImage
import me.him188.ani.app.ui.foundation.layout.LocalShellContentStartInset
import me.him188.ani.app.ui.foundation.navigation.BackHandler
import me.him188.ani.app.ui.foundation.playback.LocalPlaybackSessionEntry
import me.him188.ani.app.ui.foundation.session.LocalTvRailEnter
import me.him188.ani.app.ui.foundation.session.TvNavigationRailDefaults
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.foundation.tv.LocalTvPosterWallTone
import me.him188.ani.app.ui.foundation.tv.TV_PAGE_END_PAD
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.tv.rememberTvPosterWallTone
import me.him188.ani.app.ui.foundation.tv.tvPosterWallBackground
import me.him188.ani.app.ui.foundation.tv.tvPosterWallHeroBackground
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.exploration_schedule
import me.him188.ani.app.ui.lang.exploration_search
import me.him188.ani.app.ui.lang.login_sign_in
import me.him188.ani.app.ui.lang.notification_title
import me.him188.ani.app.ui.lang.playback_history_title
import me.him188.ani.app.ui.lang.settings
import me.him188.ani.app.ui.lang.settings_tab_about
import me.him188.ani.app.ui.lang.watch_together_title
import me.him188.ani.app.ui.notice.TvNoticeBubbleHost
import me.him188.ani.app.ui.notice.TvNotices
import me.him188.ani.app.ui.notice.rememberTvNoticesFreshCount
import me.him188.ani.app.ui.subject.details.layout.TvDetailsTheme
import me.him188.ani.app.ui.together.TvTogetherEntry
import me.him188.ani.app.ui.user.SelfInfoUiState
import org.jetbrains.compose.resources.stringResource

/*
 * 手机 (窄屏的触屏设备: iPhone、装了电视包的安卓手机) 的外壳:
 *
 * - 侧边栏换成底部的液态玻璃底栏: 标签栏 首页 (探索) · 追番 · 我的, 上面一条常驻的正在播放 (点了开动作面板); iPhone (iOS 26 起) 是系统的
 *   (见 PlatformPhoneTabBar、TouchPhoneNativeBar.kt), 别处是 Compose 仿的 (见 TouchPhoneGlassBar.kt);
 *   页面从底栏下面透过去, 页面往下滚时底栏收成一行;
 * - 首页顶上一条顶栏: 通知、搜索框、新番时间表。探索页的轮播从屏顶铺下来, 顶栏压在图上、底色透明, 轮播滚出去时变成页底色实色
 *   (见 [TouchPhoneHeaderScrim]); 追番、时间表从安全区下面排起, 不带这条顶栏;
 * - 头像、播放记录、下载、一起看、设置收进「我的」(通知在首页顶栏; 时间表与「我的」不是主页的一页, 外壳自己记着选没选); 下载与播放记录一样,
 *   点了进单独一页 (左上返回);
 * - 动作面板 (见 TouchPhoneActionPanel) 从底栏的常驻条打开; 刷新、换一批、海报墙大小各页自己有入口, 退出交给系统。
 *
 * 平板与电视不走这里 ([isTouchPhone] 为 false)。
 */


/** 电视的页给收起的侧边栏让出的宽 ([TvNavigationRailDefaults.CollapsedWidth]); 手机 ([isTouchPhone]) 没有侧边栏, 为 0. */
@Composable
fun tvRailInset(): Dp = if (isTouchPhone()) 0.dp else TvNavigationRailDefaults.CollapsedWidth

/** 电视的页右边留的白 ([TV_PAGE_END_PAD]); 手机 ([isTouchPhone]) 屏窄, 与左边一样留 16dp. */
@Composable
fun tvPageEndPad(): Dp = if (isTouchPhone()) 16.dp else TV_PAGE_END_PAD

/** 手机底部标签栏的三项: 首页是探索页; 新番时间表在首页顶栏右边 (推进来的整页)。 */
enum class TouchPhoneTab { Home, Collection, Me }

/** 底栏 (展开时的标签栏与常驻条) 连同底下系统区域的高度: 页面铺到屏底, 可滚的内容在底部让开这么多, 末行才滚得出底栏。 */
@Composable
fun touchPhoneTabBarInset(): Dp = touchPhoneBottomBarHeight()

/**
 * 手机页面顶上要让开的系统区域: 状态栏与刘海 / 灵动岛 (iOS 的安全区顶边; 安卓全屏时状态栏藏着, 只剩挖孔那一截), 同左上角「返回」(TvTouchBackButton)。
 * 页面里自己从屏顶排起的东西 (首页顶栏、「我的」、搜索页、播放页竖屏的视频) 从这下面开始; 满幅的图 (轮播、详情页封面) 照样铺到屏顶。
 */
val touchPhoneTopInsets: WindowInsets
    @Composable get() = WindowInsets.safeDrawing.only(WindowInsetsSides.Top)

/** [touchPhoneTopInsets] 的高。 */
@Composable
fun touchPhoneTopInset(): Dp = touchPhoneTopInsets.asPaddingValues().calculateTopPadding()

/**
 * 手机外壳里追番页比窗口矮的那一截: 从安全区下面排起, 底下让出底部标签栏 (海报墙按减掉它的高算可见区, 末行才滚得出标签栏)。
 * 不是手机时是 0。
 */
@Composable
fun touchPhoneCollectionHeightInset(): Dp = if (isTouchPhone()) touchPhoneTopInset() + touchPhoneTabBarInset() else 0.dp

/** 手机上追番页的网格往下多画的那截 (底栏的高): 页面铺到屏底, 卡片从底栏下面透过去; 不是手机时是 0。 */
@Composable
fun touchPhoneBarUnderlap(): Dp = if (isTouchPhone()) touchPhoneTabBarInset() else 0.dp

/**
 * 手机上一行标签 (追番页的分类) 照原样排、不挤, 放不下时能左右拖: 滚动区往左出血 [startBleed] 到屏幕左缘 (内容仍从原来的左留白排起),
 * 右边留同样宽, 拖动时标签从屏幕边缘滑出, 不在留白处被硬切; 选中的标签换了就滚到行的正中 (各标签挂 [touchPhoneTabFollow], 见 [follow])。
 * 不是手机时原样返回。
 */
@Composable
fun Modifier.touchPhoneTabRowScroll(startBleed: Dp, follow: TouchPhoneTabRowFollow): Modifier {
    if (!isTouchPhone()) return this
    return this
        .layout { measurable, constraints ->
            val bleedPx = startBleed.roundToPx()
            val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + bleedPx else constraints.maxWidth
            val placeable = measurable.measure(constraints.copy(maxWidth = maxWidth))
            layout((placeable.width - bleedPx).coerceAtLeast(0), placeable.height) { placeable.place(-bleedPx, 0) }
        }
        .onPlaced { follow.viewport = it }
        .horizontalScroll(follow.scroll)
        .padding(horizontal = startBleed)
}

/** 首页顶栏系统区域以下的高: 搜索一行 (上下各 6 + 44)。 */
private val TOUCH_PHONE_HOME_HEADER_HEIGHT: Dp = 56.dp

/** 首页顶栏连同顶上系统区域 ([touchPhoneTopInset]) 的高: 探索页的轮播按它算顶栏什么时候变实色。 */
@Composable
fun touchPhoneHomeHeaderInset(): Dp = TOUCH_PHONE_HOME_HEADER_HEIGHT + touchPhoneTopInset()

/**
 * 首页顶栏底色的不透明度 [solid]: 0 = 透明 (压在探索页的轮播上), 1 = 页底色实色。外壳给出 (见 [LocalTouchPhoneHeaderScrim]),
 * 探索页按轮播滚出去多少写它。
 */
@Stable
class TouchPhoneHeaderScrim {
    var solid by mutableFloatStateOf(0f)
}

/** 手机首页外壳给探索页的 [TouchPhoneHeaderScrim]; 不在手机首页里为 null。 */
val LocalTouchPhoneHeaderScrim = staticCompositionLocalOf<TouchPhoneHeaderScrim?> { null }

/** 手机的主页外壳, 取代 [TvMainScreenLayout] 的侧边栏 (参数同它)。 */
@Composable
internal fun TouchPhoneMainScreen(
    page: MainScreenPage,
    selfInfo: SelfInfoUiState,
    navigator: AniNavigator,
    onNavigateToPage: (MainScreenPage) -> Unit,
    onNavigateToSettings: (tab: SettingsTab?) -> Unit,
    onNavigateToSearch: () -> Unit,
    modifier: Modifier = Modifier,
    pageContent: @Composable () -> Unit,
) {
    // 「我的」不是主页的一页, 外壳自己记着; 去「我的」再回来时停在原来那一页 (探索或追番)
    var showMe by rememberSaveable { mutableStateOf(false) }
    var lastPage by rememberSaveable { mutableStateOf(MainScreenPage.Exploration) }
    LaunchedEffect(page) {
        if (page != MainScreenPage.CacheManagement) {
            lastPage = page
        } else {
            // 手机上下载是「我的」里的一行, 进单独一页; 别处 (控制台、记着的页) 切到下载页时也换成那一页
            onNavigateToPage(lastPage)
            navigator.navigateCaches()
        }
    }
    val tab = when {
        showMe -> TouchPhoneTab.Me
        page == MainScreenPage.Collection -> TouchPhoneTab.Collection
        else -> TouchPhoneTab.Home
    }
    val onSelect: (TouchPhoneTab) -> Unit = { selected ->
        showMe = selected == TouchPhoneTab.Me
        val target = when (selected) {
            TouchPhoneTab.Home -> MainScreenPage.Exploration
            TouchPhoneTab.Collection -> MainScreenPage.Collection
            TouchPhoneTab.Me -> null
        }
        if (target != null && target != page) onNavigateToPage(target)
    }
    // 顶上那一行交给系统画时 (iPhone iOS 26 起, 见 TouchPhoneNativeTopBarHost) 它要知道此刻是不是首页标签
    DisposableEffect(tab) {
        TouchPhoneHomeTab.shown = tab == TouchPhoneTab.Home
        onDispose { TouchPhoneHomeTab.shown = false }
    }
    // 返回: 追番、「我的」回首页, 首页上交给系统 (iOS 没有返回键, 安卓手机退到桌面)
    BackHandler(enabled = tab != TouchPhoneTab.Home) { onSelect(TouchPhoneTab.Home) }
    val wallTone = rememberTvPosterWallTone(
        wall = tvPosterWallBackground(),
        hero = tvPosterWallHeroBackground(AniThemeDefaults.shellBackgroundColor),
        wallPage = tab == TouchPhoneTab.Home || tab == TouchPhoneTab.Collection,
    )
    val railEnter = remember { FocusRequester() }
    val headerScrim = remember { TouchPhoneHeaderScrim() }
    val topInset = touchPhoneTopInset()
    // 底栏的玻璃糊的是页面这一层 (连同页底色); 页面往下滚收起, 滚回顶上还往下拉或换了标签展开
    val hazeState = rememberHazeState()
    val barState = remember { TouchPhoneBottomBarState() }
    // 常驻条左右翻到哪页 (Compose 画的与原生的共用)
    val nowPlayingPager = remember { TouchPhoneNowPlayingPager() }
    var barTab by remember { mutableStateOf(tab) }
    LaunchedEffect(tab) {
        barState.collapsed = false
        // 换过去的那一页可能滚在中间, 不知道在不在顶上
        if (tab != barTab) {
            barState.atTop = false
            barTab = tab
        }
    }
    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(hazeState).touchPhoneBarScroll(barState)) {
            Spacer(Modifier.matchParentSize().drawBehind { wallTone.drawBackground(this) })
            CompositionLocalProvider(
                LocalTvRailEnter provides railEnter,
                LocalTvPosterWallTone provides wallTone,
                LocalShellContentStartInset provides 0.dp,
                LocalTouchPhoneHeaderScrim provides headerScrim,
            ) {
                // 页面铺到屏底 (从底栏下面透过去), 各页自己在底部让出 touchPhoneTabBarInset
                when (tab) {
                    TouchPhoneTab.Me -> TouchPhoneMePage(selfInfo, navigator, onNavigateToSettings, Modifier.fillMaxSize())
                    TouchPhoneTab.Collection -> Box(Modifier.fillMaxSize().padding(top = topInset)) { pageContent() }
                    // 探索页的轮播铺到屏顶, 顶栏压在上面
                    TouchPhoneTab.Home -> pageContent()
                }
            }
        }
        // 顶栏画在页面那一层外面: 它的玻璃按钮与往下滚后的渐隐模糊都糊页面那一层 (同底栏)
        if (tab == TouchPhoneTab.Home) {
            CompositionLocalProvider(LocalTouchPhoneGlassHaze provides hazeState) {
                TouchPhoneHomeHeader(
                    onNavigateToSearch,
                    onSchedule = { navigator.navigateSchedule() },
                    solid = { headerScrim.solid },
                    // 往下滚后垫的那层与下面的海报墙同色
                    background = tvPosterWallBackground(),
                    hazeState = hazeState,
                    Modifier.align(Alignment.TopCenter),
                )
            }
        }
        Box(Modifier.fillMaxSize().padding(bottom = touchPhoneTabBarInset())) { TvNoticeBubbleHost() }
        TouchPhoneLaunchQrBanner(Modifier.align(Alignment.BottomCenter).padding(bottom = touchPhoneTabBarInset() + 8.dp))
        TouchPhoneTvFrontFollowedToast()
        // iPhone (iOS 26 起) 底栏交给系统画 (液态玻璃标签栏 + 常驻条, 见 PlatformPhoneTabBar), 别处画 Compose 的
        val nativeBar = platformPhoneTabBar
        if (nativeBar != null) {
            TouchPhoneNativeBarSync(nativeBar, tab, onSelect, barState, nowPlayingPager, navigator, LocalPlaybackSessionEntry.current)
        } else {
            TouchPhoneBottomBar(
                tab, onSelect, barState, hazeState, navigator,
                playback = LocalPlaybackSessionEntry.current,
                pager = nowPlayingPager,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        // 从常驻条长出来的动作面板画在这里 (压在底栏上面, 同常驻条一样糊页面), 见 TouchPhoneMorphPanel
        TouchPhoneMorphHostSlot(hazeState)
    }
}

/**
 * 首页顶栏一行: 左边通知 (挂没看过的条数; 动作面板从底栏的常驻条打开), 中间搜索框 (点了进搜索页), 右边新番时间表
 * ([onSchedule], 推进来的整页)。搜索页的搜索框一行照同一套尺寸排 (见 [TouchPhoneHeaderRow]), 点进去时那一行看起来不变。
 * 三样都是同底栏的玻璃 (糊页面那一层 [hazeState], 见 [touchPhoneTopGlass]), 字形用玻璃上的内容色。往下滚后 ([solid] 到 1, 绘制前读)
 * 状态栏后面垫一层渐隐的模糊 (照 Apple Music 的滚动边缘: 屏顶糊得最重、垫 [background], 到状态栏底边没了; 按钮那一行后面不垫)。
 * 点在顶栏的空白处不往下穿 (不点开轮播)。
 */
@Composable
private fun TouchPhoneHomeHeader(
    onSearch: () -> Unit,
    onSchedule: () -> Unit,
    solid: () -> Float,
    background: Color,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
) {
    val fresh = rememberTvNoticesFreshCount()
    val glass = touchPhoneGlassColors()
    Box(
        modifier.fillMaxWidth()
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        // 往下滚后状态栏后面的渐隐模糊 (同 Apple Music: 只盖状态栏, 按钮那一行后面没有, 按钮自己是玻璃): Haze 只管糊与垫色,
        // 往下渐渐没了由这一层自己擦 (单独一层画完再用渐变 DstIn)。
        // 不用 Haze 的 mask: Haze 1.7.2 与现在的 Compose 在 iOS 上不兼容, 它把渐变交给 Skia 时拿错了对象, 一画就崩
        Box(
            Modifier.fillMaxWidth()
                .windowInsetsTopHeight(touchPhoneTopInsets)
                .graphicsLayer {
                    alpha = solid().coerceIn(0f, 1f)
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    drawRect(TOUCH_PHONE_HEADER_EDGE_FADE, blendMode = BlendMode.DstIn)
                }
                .hazeEffect(hazeState) {
                    blurRadius = TOUCH_PHONE_HEADER_EDGE_BLUR
                    tints = listOf(HazeTint(background.copy(alpha = TOUCH_PHONE_HEADER_EDGE_TINT)))
                    noiseFactor = 0f
                },
        )
        TouchPhoneHeaderRow(Modifier.windowInsetsPadding(touchPhoneTopInsets)) {
            if (touchPhoneNativeTopBar()) {
                // 这一行交给系统画时 (iPhone iOS 26 起, 见 TouchPhoneNativeTopBarHost) 只留位置
                Spacer(Modifier.height(TOUCH_PHONE_HEADER_ITEM))
            } else {
                // 通知 (红底数字 = 没看过的条数); 动作面板从底栏上面的常驻条打开
                TouchPhoneGlassCircle(onClick = { TvNotices.open() }) {
                    BadgedBox(badge = { if (fresh > 0) Badge { Text(fresh.toString()) } }) {
                        Icon(Icons.Rounded.Notifications, contentDescription = stringResource(Lang.notification_title))
                    }
                }
                // 搜索框: 同一块玻璃的胶囊, 放大镜与「搜索」用次一级的内容色 (同 iOS 搜索框的占位字)
                Row(
                    Modifier.weight(1f).height(TOUCH_PHONE_HEADER_ITEM)
                        .touchPhoneTopGlass(RoundedCornerShape(percent = 50), glass)
                        .clickable(role = Role.Button, onClick = onSearch)
                        .padding(horizontal = TOUCH_PHONE_HEADER_PILL_PADDING),
                    horizontalArrangement = Arrangement.spacedBy(TOUCH_PHONE_HEADER_PILL_ICON_GAP),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, Modifier.size(TOUCH_PHONE_HEADER_PILL_ICON), tint = glass.contentSecondary)
                    Text(stringResource(Lang.exploration_search), style = MaterialTheme.typography.bodyLarge, color = glass.contentSecondary)
                }
                TouchPhoneGlassCircle(onClick = onSchedule) {
                    Icon(Icons.Rounded.CalendarMonth, contentDescription = stringResource(Lang.exploration_schedule))
                }
            }
        }
    }
}

/**
 * 往下滚后状态栏后面那层渐隐模糊的糊开半径、垫色的不透明度 (屏顶那一端), 与往下淡掉的渐变 (上三成满, 到状态栏底边没了);
 * 照 Apple Music 量的: 屏顶到约 17pt 最浓 (白底压到约 45% 亮), 到状态栏底边 (约 57pt) 没了。
 */
private val TOUCH_PHONE_HEADER_EDGE_BLUR = 16.dp
private const val TOUCH_PHONE_HEADER_EDGE_TINT = 0.55f
private val TOUCH_PHONE_HEADER_EDGE_FADE = Brush.verticalGradient(0.3f to Color.Black, 1f to Color.Transparent)

/** 首页顶栏与搜索页搜索框那一行的尺寸: 圆钮与搜索框的高、行的左右留白与上下留白、圆钮与搜索框的间距, 框里的左右留白、放大镜与字的间距、放大镜大小。 */
internal val TOUCH_PHONE_HEADER_ITEM = 44.dp
internal val TOUCH_PHONE_HEADER_SIDE_PADDING = 16.dp
internal val TOUCH_PHONE_HEADER_VERTICAL_PADDING = 6.dp
internal val TOUCH_PHONE_HEADER_GAP = 10.dp
internal val TOUCH_PHONE_HEADER_PILL_PADDING = 14.dp
internal val TOUCH_PHONE_HEADER_PILL_ICON_GAP = 8.dp
internal val TOUCH_PHONE_HEADER_PILL_ICON = 20.dp

/**
 * 首页顶栏与搜索页搜索框共用的那一行 (左右 [TOUCH_PHONE_HEADER_SIDE_PADDING], 上下 [TOUCH_PHONE_HEADER_VERTICAL_PADDING], 间距
 * [TOUCH_PHONE_HEADER_GAP]): 左边一颗圆钮, 中间搜索框 (weight 1), 右边一颗圆钮; 两页同一位置同一尺寸, 点搜索进搜索页时这一行不动。
 */
@Composable
internal fun TouchPhoneHeaderRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = TOUCH_PHONE_HEADER_SIDE_PADDING, vertical = TOUCH_PHONE_HEADER_VERTICAL_PADDING),
        horizontalArrangement = Arrangement.spacedBy(TOUCH_PHONE_HEADER_GAP),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 顶栏那一行两端的圆钮 ([TOUCH_PHONE_HEADER_ITEM] 见方), 底色 [color]、字形色 [contentColor]。 */
@Composable
internal fun TouchPhoneHeaderCircle(
    onClick: () -> Unit,
    color: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(onClick = onClick, shape = CircleShape, color = color, contentColor = contentColor, modifier = modifier.size(TOUCH_PHONE_HEADER_ITEM)) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

/**
 * 「我的」: 最上面靠右一排图标 —— 播放记录、电视 (见 TouchPhoneTvPage), 与首页顶栏同一行; 下面账号 (点了进设置的账号页,
 * 没登录时那里就是登录), 再是下载、一起看与设置、关于两组。
 */
@Composable
fun TouchPhoneMePage(
    selfInfo: SelfInfoUiState,
    navigator: AniNavigator,
    onNavigateToSettings: (tab: SettingsTab?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val loggedIn = selfInfo.selfInfo != null && selfInfo.isSessionValid != false
    // 配色同设置页: 浅色下各档底板换成海报墙那套灰阶, 与外壳的页底同一系 (Material 浅色的 surfaceContainer 偏紫)
    TvDetailsTheme {
        // 外壳里没有 Surface 垫底: 字色照页面底色给 (不给的话是 LocalContentColor 的默认黑)
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            TouchPhoneMeContent(selfInfo, loggedIn, navigator, onNavigateToSettings, modifier)
        }
    }
}

@Composable
private fun TouchPhoneMeContent(
    selfInfo: SelfInfoUiState,
    loggedIn: Boolean,
    navigator: AniNavigator,
    onNavigateToSettings: (tab: SettingsTab?) -> Unit,
    modifier: Modifier,
) {
    // 底下让出底栏: 页面铺到屏底, 最后几行滚得出底栏
    Column(modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(touchPhoneTopInsets).padding(bottom = touchPhoneTabBarInset())) {
        // 顶上一排: 同首页顶栏那一行的高与上下留白, 靠右, 图标不加底色
        Row(
            Modifier.fillMaxWidth().padding(horizontal = TOUCH_PHONE_ME_ICONS_SIDE_PADDING, vertical = TOUCH_PHONE_HEADER_VERTICAL_PADDING),
            horizontalArrangement = Arrangement.spacedBy(TOUCH_PHONE_ME_ICONS_GAP, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TouchPhoneMeIcon(onClick = { navigator.navigatePlaybackHistory() }) {
                Icon(Icons.Rounded.History, contentDescription = stringResource(Lang.playback_history_title))
            }
            TouchPhoneTvIconButton()
        }
        Column(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .clickable { onNavigateToSettings(SettingsTab.PROFILE) }
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val avatarUrl = selfInfo.selfInfo?.avatarUrl?.takeIf { loggedIn && it.isNotBlank() }
                AvatarImage(
                    url = avatarUrl,
                    modifier = Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    // 没有头像时画的人形图标默认是黑的, 照字色着色
                    colorFilter = if (avatarUrl == null) ColorFilter.tint(MaterialTheme.colorScheme.onSurfaceVariant) else null,
                )
                Text(
                    if (loggedIn) selfInfo.selfInfo?.nickname.orEmpty() else stringResource(Lang.login_sign_in),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
            }
            TouchPhoneRowGroup {
                TouchPhoneRow(MainScreenPage.CacheManagement.getText()) { navigator.navigateCaches() }
                TouchPhoneRowDivider()
                TouchPhoneRow(stringResource(Lang.watch_together_title)) { TvTogetherEntry.open() }
            }
            TouchPhoneRowGroup {
                TouchPhoneRow(stringResource(Lang.settings)) { onNavigateToSettings(null) }
                TouchPhoneRowDivider()
                TouchPhoneRow(stringResource(Lang.settings_tab_about)) { onNavigateToSettings(SettingsTab.ABOUT) }
            }
        }
    }
}

/** 「我的」顶上那一排的一颗: [TOUCH_PHONE_HEADER_ITEM] 见方的圆, 不加底色 (按下时有水波), 图标照字色。 */
@Composable
internal fun TouchPhoneMeIcon(onClick: () -> Unit, content: @Composable () -> Unit) {
    TouchPhoneHeaderCircle(onClick, color = Color.Transparent, contentColor = LocalContentColor.current, content = content)
}

/** 「我的」顶上那一排: 离屏幕右边 (圆钮边缘到屏边) 与两颗之间的距离; 图标离屏边约 20, 同首页顶栏右边那颗。 */
private val TOUCH_PHONE_ME_ICONS_SIDE_PADDING = 6.dp
private val TOUCH_PHONE_ME_ICONS_GAP = 2.dp

@Composable
private fun TouchPhoneRowGroup(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        // 显式给: 不然按底色推内容色, 推不出时退回 LocalContentColor
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
private fun TouchPhoneRow(label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TouchPhoneRowDivider() {
    HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}
