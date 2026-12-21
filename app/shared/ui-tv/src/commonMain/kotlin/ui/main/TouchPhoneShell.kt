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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.navigation.getText
import me.him188.ani.app.ui.foundation.layout.LocalShellContentStartInset
import me.him188.ani.app.ui.foundation.navigation.BackHandler
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground
import me.him188.ani.app.ui.foundation.session.LocalTvRailEnter
import me.him188.ani.app.ui.foundation.session.TvNavigationRailDefaults
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.foundation.theme.LocalAppChromeOverlayInsets
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneBarInset
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneDownloadsTabRoot
import me.him188.ani.app.ui.foundation.tv.TouchPhoneDownloadsTab
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneSearchTab
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneTab
import me.him188.ani.app.ui.foundation.tv.LocalTvPosterWallTone
import me.him188.ani.app.ui.foundation.tv.TV_PAGE_END_PAD
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTab
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTabStacks
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.tv.rememberTvPosterWallTone
import me.him188.ani.app.ui.foundation.tv.tvPosterWallBackground
import me.him188.ani.app.ui.foundation.tv.tvPosterWallHeroBackground
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.cache_management_enter_selection_mode
import me.him188.ani.app.ui.lang.exploration_schedule
import me.him188.ani.app.ui.lang.notification_title
import me.him188.ani.app.ui.lang.touch_phone_tab_home
import me.him188.ani.app.ui.notice.TvNoticeBubbleHost
import me.him188.ani.app.ui.notice.TvNotices
import me.him188.ani.app.ui.notice.rememberTvNoticesFreshCount
import me.him188.ani.app.ui.subject.collection.TV_COLLECTION_TOP_PAD
import me.him188.ani.app.ui.user.SelfInfoUiState
import org.jetbrains.compose.resources.stringResource
import me.him188.ani.app.ui.subscription.touch.TouchSubscriptionsPage

/*
 * 手机 (窄屏的触屏设备: iPhone、装了电视包的安卓手机) 的主页外壳:
 *
 * - 侧边栏换成底部的液态玻璃底栏: 标签 首页 (探索) · 追番 · 订阅 · 下载 · 搜索, 上面一条常驻的正在播放; 底栏画在根上
 *   (推进来的页上照样在, 见 TouchPhoneChromeHost), 每个标签各记一叠页面 (见 TouchPhoneTabStacks);
 * - 首页顶上: 左边标题, 右边新番时间表与通知一组、再右边头像; 探索页的轮播从屏顶铺下来, 顶栏压在图上、底色透明, 轮播滚出去时变成页底色实色
 *   (见 [TouchPhoneHeaderScrim]); 追番顶上: 左边标题, 右边头像, 列表滚进它与分类签底下时垫一层渐隐的模糊; 订阅顶上同追番 (没有分类签)
 *   (两页都见 [LocalTouchPhoneCollectionScroll]); 下载标签是下载页本身 (它自己的顶栏); 搜索标签是搜索页本身 (见 LocalTouchPhoneSearchTab);
 * - 头像点开账户面板 (账号、播放记录、电视、Web 控制台、一起看、设置, 见 TouchPhoneAccountPanel);
 * - 动作面板 (见 TouchPhoneActionPanel) 从 Compose 画的常驻条按住打开; 系统画底栏时 (iPhone iOS 26 起) 常驻条按住是系统菜单, 网络与后台任务在头像面板的「网络」;
 *   刷新、换一批、海报墙大小各页自己有入口, 退出交给系统。
 *
 * 平板与电视不走这里 ([isTouchPhone] 为 false)。
 */


/**
 * 主页给里面的页设的让位宽 (iPad 侧边栏展开着时是写着文字的那一列的宽, 见 tvShellRailInset); 不在主页里 (搜索、详情这些推进来的页) 时为 null,
 * 照收起的那列图标让。
 */
internal val LocalTvRailInset = staticCompositionLocalOf<Dp?> { null }

/** 电视的页给侧边栏让出的宽: 收起的那列图标 ([TvNavigationRailDefaults.CollapsedWidth]), 主页里照 [LocalTvRailInset]; 手机 ([isTouchPhone]) 没有侧边栏, 为 0. */
@Composable
fun tvRailInset(): Dp = if (isTouchPhone()) 0.dp else LocalTvRailInset.current ?: TvNavigationRailDefaults.CollapsedWidth

/** [LocalTvRailInset] 过渡到的那个值 (iPad 侧边栏展开 / 收起途中, 见 tvShellRailInsetTarget); 不在主页里时为 null */
internal val LocalTvRailInsetTarget = staticCompositionLocalOf<Dp?> { null }

/**
 * iPad 侧边栏展开 / 收起途中, 页面左边还要再挪多少 (过渡完的让位宽 − 此刻的 [tvRailInset]); 不在过渡中、不在主页里、手机上都是 0。
 * 照最终样子排的东西 (如轮播的文字, 见 TvPadHeroLayer) 用它算出终点, 一开始就照终点排, 过渡中只跟着挪位置。
 */
@Composable
fun tvRailInsetPending(): Dp {
    if (isTouchPhone()) return 0.dp
    val target = LocalTvRailInsetTarget.current ?: return 0.dp
    return target - tvRailInset()
}

/** 电视的页右边留的白 ([TV_PAGE_END_PAD]); 手机 ([isTouchPhone]) 屏窄, 与左边一样留 16dp. */
@Composable
fun tvPageEndPad(): Dp = if (isTouchPhone()) 16.dp else TV_PAGE_END_PAD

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
 * 手机外壳里追番页比窗口矮的那一截: 从安全区与顶上一行 (标题、头像) 下面排起, 底下让出底部标签栏 (海报墙按减掉它的高算可见区, 末行才滚得出标签栏)。
 * 不是手机时是 0。
 */
@Composable
fun touchPhoneCollectionHeightInset(): Dp =
    if (isTouchPhone()) touchPhoneCollectionTop() + touchPhoneTabBarInset() else 0.dp

/**
 * 手机外壳里追番页从哪排起: 顶上一行下面再往上提 [TOUCH_PHONE_COLLECTION_LIFT]。页面自己顶上留 24 (电视那一版的留白) 再排分类签,
 * 提这一截后顶上一行到分类签只隔 12 (同 iOS 大标题下面接控件的距离)。
 */
@Composable
private fun touchPhoneCollectionTop(): Dp = touchPhoneTopInset() + TOUCH_PHONE_HOME_HEADER_HEIGHT - TOUCH_PHONE_COLLECTION_LIFT

private val TOUCH_PHONE_COLLECTION_LIFT: Dp = 12.dp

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

/** 首页、追番顶上那一行在系统区域以下的高 (上下各 6 + 44)。 */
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

    /** 探索页往上滚了多少 (px): 左上的大标题跟着内容一起往上走、淡掉 (同 iOS 的大标题, 不停在原处跟滚上来的内容叠着)。 */
    var scrolledPx by mutableIntStateOf(0)
}

/** 手机首页外壳给探索页的 [TouchPhoneHeaderScrim]; 不在手机首页里为 null。 */
val LocalTouchPhoneHeaderScrim = staticCompositionLocalOf<TouchPhoneHeaderScrim?> { null }

/**
 * 手机外壳给追番页与订阅页的 [TouchPhoneHeaderScrim] (各一份): 追番页的主列表 (追更的行、各分类的网格)、订阅页的动态往上滚了多少写这里 (见 [TouchPhoneCollectionScrollReport]),
 * 顶上一行后面那层模糊照它淡入。只有这两格给; 别处为 null, 列表不写。
 */
internal val LocalTouchPhoneCollectionScroll = staticCompositionLocalOf<TouchPhoneHeaderScrim?> { null }

/**
 * 在追番页或订阅页里 ([LocalTouchPhoneCollectionScroll]) 时把主列表往上滚了多少 ([scrolledPx], 在顶上为 0) 写给外壳: 滚过 [TOUCH_PHONE_COLLECTION_SCRIM_FADE]
 * 模糊全出来。只挂在当前那一份列表上 (换了分类由新的那份接着写)。
 */
@Composable
internal fun TouchPhoneCollectionScrollReport(scrolledPx: () -> Int) {
    val scrim = LocalTouchPhoneCollectionScroll.current ?: return
    val fadePx = with(LocalDensity.current) { TOUCH_PHONE_COLLECTION_SCRIM_FADE.toPx() }
    val current by rememberUpdatedState(scrolledPx)
    LaunchedEffect(scrim, fadePx) {
        snapshotFlow { current() }.collect { px ->
            scrim.scrolledPx = px.coerceAtLeast(0)
            scrim.solid = (px / fadePx).coerceIn(0f, 1f)
        }
    }
}

/** 追番页的列表往上滚多少时顶上的模糊全出来 */
private val TOUCH_PHONE_COLLECTION_SCRIM_FADE = 24.dp

/**
 * 头像点开的账户面板开没开 (见 TouchPhoneAccountPanel): 外壳画它; 头像在 Compose 画的顶栏上, 也可能在系统画的那一行上 (iPhone iOS 26 起,
 * 见 TouchPhoneNativeTopBarHost), 两边都写这里。
 */
internal object TouchPhoneAccount {
    var open by mutableStateOf(false)
}

/**
 * 手机的主页外壳, 取代 [TvMainScreenLayout] 的侧边栏 (底栏画在根上, 见 TouchPhoneChromeHost)。画哪一页照选中的标签 (见 [TouchPhoneTabStacks]),
 * 主页自己记着的页由 touchPhoneMainPage 换成标签。
 */
@Composable
internal fun TouchPhoneMainScreen(
    selfInfo: SelfInfoUiState,
    navigator: AniNavigator,
    onNavigateToSettings: (tab: SettingsTab?) -> Unit,
    modifier: Modifier = Modifier,
    pageContent: @Composable () -> Unit,
) {
    val tab = TouchPhoneTabStacks.current
    // 返回: 追番、下载、搜索回首页, 首页上交给系统 (iOS 没有返回键, 安卓手机退到桌面)
    BackHandler(enabled = tab != TouchPhoneTab.Home) { TouchPhoneTabStacks.select(TouchPhoneTab.Home, navigator) }
    // 再点已选中的标签、页面滚回顶上时轻震一下 (只在这里收一份, 各列表自己滚, 见 TouchPhoneScrollToTopEffect)
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(Unit) { TouchPhoneTabStacks.scrollToTop.collect { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) } }
    if (TouchPhoneAccount.open) {
        TouchPhoneAccountPanel(selfInfo, navigator, onNavigateToSettings, onDismiss = { TouchPhoneAccount.open = false })
    }
    val wallTone = rememberTvPosterWallTone(
        wall = tvPosterWallBackground(),
        hero = tvPosterWallHeroBackground(AniThemeDefaults.shellBackgroundColor),
        wallPage = tab != TouchPhoneTab.Search,
    )
    val railEnter = remember { FocusRequester() }
    val headerScrim = remember { TouchPhoneHeaderScrim() }
    val collectionScroll = remember { TouchPhoneHeaderScrim() }
    val subscriptionsScroll = remember { TouchPhoneHeaderScrim() }
    // 顶栏的玻璃按钮与往下滚后的渐隐模糊糊页面这一层 (底栏糊整个应用那一层, 见 TouchPhoneChromeHost)
    val hazeState = rememberHazeState()
    // 各标签自己的 rememberSaveable (换过去再换回来照原样)
    val tabStates = rememberSaveableStateHolder()
    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
            Spacer(Modifier.matchParentSize().drawBehind { wallTone.drawBackground(this) })
            CompositionLocalProvider(
                LocalTvRailEnter provides railEnter,
                LocalTvPosterWallTone provides wallTone,
                LocalShellContentStartInset provides 0.dp,
                LocalTouchPhoneHeaderScrim provides headerScrim,
            ) {
                // 去过的标签都留在组合里 (照 iOS 的标签栏: 各标签的页面一直在, 换回来不重建, 不先闪一下骨架再跳回滚到的位置);
                // 只有当前这个排版、画出来、接触摸, 别的不排版 (懒加载的列表也不量)、算不在前台 (返回键、返回手势、轮播自动翻页都停, 见 LocalPageIsForeground)
                var visited by remember { mutableStateOf(setOf(tab)) }
                SideEffect { if (tab !in visited) visited = visited + tab }
                val outerForeground = LocalPageIsForeground.current
                for (slot in TouchPhoneTab.entries) {
                    if (slot != tab && slot !in visited) continue
                    key(slot) {
                        val foreground = remember(outerForeground) { derivedStateOf { outerForeground.value && TouchPhoneTabStacks.current == slot } }
                        Box(Modifier.fillMaxSize().touchPhoneTabSlot(shown = slot == tab)) {
                            CompositionLocalProvider(LocalTouchPhoneTab provides slot, LocalPageIsForeground provides foreground) {
                                // 页面铺到屏底 (从底栏下面透过去), 各页自己在底部让出 touchPhoneTabBarInset
                                tabStates.SaveableStateProvider(slot.name) {
                                    when (slot) {
                                        TouchPhoneTab.Search -> LocalTouchPhoneSearchTab.current?.invoke(Modifier.fillMaxSize())
                                        // 追番页的列表往上滚了多少写给 collectionScroll (顶上一行后面的模糊照它淡入)
                                        TouchPhoneTab.Collection -> Box(Modifier.fillMaxSize().padding(top = touchPhoneCollectionTop())) {
                                            CompositionLocalProvider(
                                                LocalMainScreenPageOverride provides MainScreenPage.Collection,
                                                LocalTouchPhoneCollectionScroll provides collectionScroll,
                                            ) { pageContent() }
                                        }
                                        // 探索页的轮播铺到屏顶, 顶栏压在上面
                                        TouchPhoneTab.Home ->
                                            CompositionLocalProvider(LocalMainScreenPageOverride provides MainScreenPage.Exploration) { pageContent() }
                                        // 订阅: 基础订阅的动态 (见 TouchSubscriptionsPage). 顶上那一行由外壳画 (同追番, 列表滚进去时垫模糊),
                                        // 列表从它下面排起、底部让开底栏; 滚了多少写给 subscriptionsScroll
                                        TouchPhoneTab.Subscriptions -> CompositionLocalProvider(LocalTouchPhoneCollectionScroll provides subscriptionsScroll) {
                                            TouchSubscriptionsPage(
                                                contentPadding = PaddingValues(top = touchPhoneHomeHeaderInset() + 8.dp, bottom = touchPhoneTabBarInset() + 16.dp),
                                            )
                                        }
                                        // 平常顶上那一行由外壳画 (同追番, 见 TouchPhoneDownloadsHeader), 下载页从它下面排起; 多选、看着某一部的分集时下载页画自己的顶栏、从屏顶排起。
                                        // 列表在底部让开底栏 (同推进来的下载页)
                                        TouchPhoneTab.Downloads -> Box(
                                            Modifier.fillMaxSize().padding(top = if (TouchPhoneDownloadsTab.ownTopBar) 0.dp else touchPhoneHomeHeaderInset()),
                                        ) {
                                            CompositionLocalProvider(
                                                LocalMainScreenPageOverride provides MainScreenPage.CacheManagement,
                                                LocalAppChromeOverlayInsets provides WindowInsets(bottom = LocalTouchPhoneBarInset.current),
                                                LocalTouchPhoneDownloadsTabRoot provides true,
                                            ) { pageContent() }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // 顶栏画在页面那一层外面: 它的玻璃按钮与往下滚后的渐隐模糊都糊页面那一层
        CompositionLocalProvider(LocalTouchPhoneGlassHaze provides hazeState) {
            when (tab) {
                TouchPhoneTab.Home -> TouchPhoneHomeHeader(
                    selfInfo,
                    onSchedule = { navigator.navigateSchedule() },
                    solid = { headerScrim.solid },
                    scrolled = { headerScrim.scrolledPx },
                    // 往下滚后垫的那层与下面的海报墙同色
                    background = tvPosterWallBackground(),
                    hazeState = hazeState,
                    Modifier.align(Alignment.TopCenter),
                )

                TouchPhoneTab.Collection -> TouchPhoneCollectionHeader(
                    selfInfo,
                    solid = { collectionScroll.solid },
                    background = tvPosterWallBackground(),
                    hazeState = hazeState,
                    Modifier.align(Alignment.TopCenter),
                )
                TouchPhoneTab.Downloads -> if (!TouchPhoneDownloadsTab.ownTopBar) TouchPhoneDownloadsHeader(selfInfo, Modifier.align(Alignment.TopCenter))
                TouchPhoneTab.Subscriptions -> TouchPhoneSubscriptionsHeader(
                    selfInfo,
                    solid = { subscriptionsScroll.solid },
                    background = tvPosterWallBackground(),
                    hazeState = hazeState,
                    Modifier.align(Alignment.TopCenter),
                )
                // 搜索页顶上是真的输入框
                TouchPhoneTab.Search -> Unit
            }
        }
        Box(Modifier.fillMaxSize().padding(bottom = touchPhoneTabBarInset())) { TvNoticeBubbleHost() }
        TouchPhoneLaunchQrBanner(Modifier.align(Alignment.BottomCenter).padding(bottom = touchPhoneTabBarInset() + 8.dp))
        TouchPhoneTvFrontFollowedToast()
    }
}

/**
 * 首页顶栏一行, 靠右: 新番时间表 ([onSchedule], 推进来的整页) 与通知 (挂没看过的条数) 一组玻璃, 再右边头像 (账户面板)。
 * 同底栏的玻璃 (糊页面那一层 [hazeState], 见 [touchPhoneTopGlass]), 字形用玻璃上的内容色; 左边大标题跟着页面往上滚走 ([scrolled], px)。往下滚后 ([solid] 到 1, 绘制前读)
 * 状态栏后面垫一层渐隐的模糊 (照 Apple Music 的滚动边缘: 屏顶糊得最重、垫 [background], 到状态栏底边没了; 按钮那一行后面不垫)。
 * 点在顶栏的空白处不往下穿 (不点开轮播)。
 */
@Composable
private fun TouchPhoneHomeHeader(
    selfInfo: SelfInfoUiState,
    onSchedule: () -> Unit,
    solid: () -> Float,
    scrolled: () -> Int,
    background: Color,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
) {
    val fresh = rememberTvNoticesFreshCount()
    Box(
        modifier.fillMaxWidth()
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        // 往下滚后状态栏后面的渐隐模糊 (同 Apple Music: 只盖状态栏, 按钮那一行后面没有, 按钮自己是玻璃)
        TouchPhoneHeaderEdgeBlur(
            Modifier.fillMaxWidth().windowInsetsTopHeight(touchPhoneTopInsets),
            solid, background, hazeState, TOUCH_PHONE_HEADER_EDGE_FADE,
        )
        TouchPhoneHeaderRow(Modifier.windowInsetsPadding(touchPhoneTopInsets)) {
            // 左边标题同底栏上这个标签的名字 (同追番那一页); 跟着页面往上滚走、滚过一个标题高就看不见了 (同 iOS 的大标题)
            val titleTravel = with(LocalDensity.current) { TOUCH_PHONE_HEADER_ITEM.toPx() }
            Text(
                stringResource(Lang.touch_phone_tab_home),
                Modifier.weight(1f).graphicsLayer {
                    val by = scrolled().toFloat()
                    translationY = -by
                    alpha = (1f - by / titleTravel).coerceIn(0f, 1f)
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (touchPhoneNativeTopBar()) {
                // 这一行交给系统画时 (iPhone iOS 26 起, 见 TouchPhoneNativeTopBarHost) 只留位置
                Spacer(Modifier.height(TOUCH_PHONE_HEADER_ITEM))
            } else {
                TouchPhoneGlassGroup {
                    TouchPhoneGlassGroupButton(onClick = onSchedule, label = stringResource(Lang.exploration_schedule)) {
                        Icon(Icons.Rounded.CalendarMonth, contentDescription = null)
                    }
                    // 红底数字 = 没看过的条数
                    TouchPhoneGlassGroupButton(onClick = { TvNotices.open() }, label = stringResource(Lang.notification_title)) {
                        BadgedBox(badge = { if (fresh > 0) Badge { Text(fresh.toString()) } }) {
                            Icon(Icons.Rounded.Notifications, contentDescription = null)
                        }
                    }
                }
                TouchPhoneAvatarButton(selfInfo, onClick = { TouchPhoneAccount.open = true })
            }
        }
    }
}

/**
 * 追番顶上那一行 (标题与分类签不随列表滚, 列表从它们底下滚过): 左边标题, 右边头像 (账户面板)。
 * 头像交给系统画时 (iPhone iOS 26 起) 只留标题。
 * 列表往上滚进来后 ([solid] 到 1, 绘制前读) 屏顶到分类签上沿垫一层渐隐的模糊 (同首页顶上那层: 糊页面那一层 [hazeState]、垫 [background]),
 * 标题行后面糊满, 到分类签上沿没了; 分类签在页面那一层里, 不盖它们 (它们自己是玻璃胶囊)。
 */
@Composable
private fun TouchPhoneCollectionHeader(
    selfInfo: SelfInfoUiState,
    solid: () -> Float,
    background: Color,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth()) {
        TouchPhoneHeaderEdgeBlur(
            Modifier.fillMaxWidth().height(touchPhoneCollectionTop() + TV_COLLECTION_TOP_PAD),
            solid, background, hazeState, TOUCH_PHONE_TITLE_ROW_EDGE_FADE,
        )
        TouchPhoneHeaderRow(Modifier.windowInsetsPadding(touchPhoneTopInsets)) {
            Text(
                MainScreenPage.Collection.getText(),
                Modifier.weight(1f),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (touchPhoneNativeTopBar()) {
                Spacer(Modifier.height(TOUCH_PHONE_HEADER_ITEM))
            } else {
                TouchPhoneAvatarButton(selfInfo, onClick = { TouchPhoneAccount.open = true })
            }
        }
    }
}

/**
 * 订阅标签顶上那一行 (同追番那一行): 左边大标题「订阅」, 右边头像 (账户面板); 全部订阅的入口在动态里头像那一排的右上角。
 * 头像交给系统画时 (iPhone iOS 26 起) 只留标题。动态往上滚进来后 ([solid] 到 1, 绘制前读) 屏顶到这一行下沿垫一层渐隐的模糊
 * (同追番顶上那层: 糊页面那一层 [hazeState]、垫 [background])。
 */
@Composable
private fun TouchPhoneSubscriptionsHeader(
    selfInfo: SelfInfoUiState,
    solid: () -> Float,
    background: Color,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth()) {
        TouchPhoneHeaderEdgeBlur(
            Modifier.fillMaxWidth().height(touchPhoneHomeHeaderInset() + TOUCH_PHONE_SUBSCRIPTIONS_BLUR_EXTRA),
            solid, background, hazeState, TOUCH_PHONE_TITLE_ROW_EDGE_FADE,
        )
        TouchPhoneHeaderRow(Modifier.windowInsetsPadding(touchPhoneTopInsets)) {
            Text(
                MainScreenPage.Subscriptions.getText(),
                Modifier.weight(1f),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (touchPhoneNativeTopBar()) {
                Spacer(Modifier.height(TOUCH_PHONE_HEADER_ITEM))
            } else {
                TouchPhoneAvatarButton(selfInfo, onClick = { TouchPhoneAccount.open = true })
            }
        }
    }
}

/** 订阅顶上那层模糊比这一行多往下伸的那一截 (在这里淡没) */
private val TOUCH_PHONE_SUBSCRIPTIONS_BLUR_EXTRA = 16.dp

/**
 * 「下载」标签最上面一页顶上那一行 (同追番那一行): 左边大标题, 右边「选择」(进多选; 一份下载都没有时灰着) 一颗玻璃, 再右边头像 (账户面板);
 * 底色同下载页, 跟下面的列表连成一片。下载页多选、看着某一部的分集时它让开 (下载页画自己的那一行, 见 TouchPhoneDownloadsTab)。
 * 按钮交给系统画时 (iPhone iOS 26 起) 只留标题。
 */
@Composable
private fun TouchPhoneDownloadsHeader(selfInfo: SelfInfoUiState, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().background(AniThemeDefaults.pageContentBackgroundColor)) {
        TouchPhoneHeaderRow(Modifier.windowInsetsPadding(touchPhoneTopInsets)) {
            Text(
                MainScreenPage.CacheManagement.getText(),
                Modifier.weight(1f),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (touchPhoneNativeTopBar()) {
                Spacer(Modifier.height(TOUCH_PHONE_HEADER_ITEM))
            } else {
                val select = TouchPhoneDownloadsTab.enterSelection
                TouchPhoneGlassGroup {
                    TouchPhoneGlassGroupButton(
                        onClick = { select?.invoke() },
                        label = stringResource(Lang.cache_management_enter_selection_mode),
                        enabled = select != null,
                    ) {
                        Icon(
                            Icons.Rounded.Checklist,
                            contentDescription = null,
                            tint = LocalContentColor.current.copy(alpha = if (select == null) 0.38f else 1f),
                        )
                    }
                }
                TouchPhoneAvatarButton(selfInfo, onClick = { TouchPhoneAccount.open = true })
            }
        }
    }
}

/**
 * 顶栏后面那层渐隐的模糊 (首页、追番、订阅与全部订阅共用): 糊页面那一层 ([hazeState]) 并垫 [background], 往下照 [fade] 渐渐没了; 不透明度跟着 [solid] (绘制前读)。
 * Haze 只管糊与垫色, 往下没了由这一层自己擦 (单独一层画完再用渐变 DstIn)。
 * 不用 Haze 的 mask: Haze 1.7.2 与现在的 Compose 在 iOS 上不兼容, 它把渐变交给 Skia 时拿错了对象, 一画就崩。
 */
@Composable
internal fun TouchPhoneHeaderEdgeBlur(modifier: Modifier, solid: () -> Float, background: Color, hazeState: HazeState, fade: Brush) {
    Box(
        modifier
            .graphicsLayer {
                alpha = solid().coerceIn(0f, 1f)
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                drawRect(fade, blendMode = BlendMode.DstIn)
            }
            .hazeEffect(hazeState) {
                blurRadius = TOUCH_PHONE_HEADER_EDGE_BLUR
                tints = listOf(HazeTint(background.copy(alpha = TOUCH_PHONE_HEADER_EDGE_TINT)))
                noiseFactor = 0f
            },
    )
}

/** 标题行后面那层模糊往下淡掉的渐变 (追番、订阅、全部订阅): 标题行后面满 (上七成五), 到下沿 (追番是分类签上沿) 没了 */
internal val TOUCH_PHONE_TITLE_ROW_EDGE_FADE = Brush.verticalGradient(0.75f to Color.Black, 1f to Color.Transparent)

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
 * 首页、追番顶上那一行与搜索页搜索框那一行共用的排法 (左右 [TOUCH_PHONE_HEADER_SIDE_PADDING], 上下 [TOUCH_PHONE_HEADER_VERTICAL_PADDING],
 * 间距 [TOUCH_PHONE_HEADER_GAP]): 几页同一高度、同一位置。
 */
@Composable
internal fun TouchPhoneHeaderRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    // 标题等文字用页面的正文色 (浅色黑、深色与纯黑白): 这一行不在哪个 Surface 里, 不给的话一直是默认的黑
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Row(
            modifier.fillMaxWidth().padding(horizontal = TOUCH_PHONE_HEADER_SIDE_PADDING, vertical = TOUCH_PHONE_HEADER_VERTICAL_PADDING),
            horizontalArrangement = Arrangement.spacedBy(TOUCH_PHONE_HEADER_GAP),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/**
 * 手机外壳里一个标签的那一格: [shown] 的照常量、照常摆; 收着的不量也不摆 —— 不画、不接触摸、不进无障碍树, 懒加载的列表也不跟着排,
 * 组合、状态与滚到的位置都留着, 换回来当场原样。
 */
private fun Modifier.touchPhoneTabSlot(shown: Boolean): Modifier =
    if (shown) this else this.clearAndSetSemantics {}.layout { _, constraints -> layout(constraints.maxWidth, constraints.maxHeight) {} }
