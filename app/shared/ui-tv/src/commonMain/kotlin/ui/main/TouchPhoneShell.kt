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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.navigation.getIcon
import me.him188.ani.app.navigation.getText
import me.him188.ani.app.ui.foundation.avatar.AvatarImage
import me.him188.ani.app.ui.foundation.layout.LocalShellContentStartInset
import me.him188.ani.app.ui.foundation.navigation.BackHandler
import me.him188.ani.app.ui.foundation.session.LocalTvRailEnter
import me.him188.ani.app.ui.foundation.session.TvNavigationRailDefaults
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.foundation.tv.LocalTvPosterWallTone
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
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
import me.him188.ani.app.ui.lang.touch_phone_tab_me
import me.him188.ani.app.ui.lang.watch_together_title
import me.him188.ani.app.ui.notice.TvNoticeBubbleHost
import me.him188.ani.app.ui.notice.TvNotices
import me.him188.ani.app.ui.notice.rememberTvNoticesFreshCount
import me.him188.ani.app.ui.together.TvTogetherEntry
import me.him188.ani.app.ui.user.SelfInfoUiState
import org.jetbrains.compose.resources.stringResource

/*
 * 手机 (窄屏的触屏设备: iPhone、装了电视包的安卓手机) 的外壳:
 *
 * - 侧边栏换成底部标签栏: 探索 · 新番时间表 · 追番 · 下载 · 我的;
 * - 搜索与通知在探索页顶栏, 头像、播放记录、一起看、设置收进「我的」(不是主页的一个 tab, 外壳自己记着选没选);
 * - 动作面板在手机上不要: 刷新、换一批、海报墙大小各页自己有入口, 退出交给系统。
 *
 * 平板与电视不走这里 ([isTouchPhone] 为 false)。
 */


/** 电视的页给收起的侧边栏让出的宽 ([TvNavigationRailDefaults.CollapsedWidth]); 手机 ([isTouchPhone]) 没有侧边栏, 为 0. */
@Composable
fun tvRailInset(): Dp = if (isTouchPhone()) 0.dp else TvNavigationRailDefaults.CollapsedWidth

/** 电视的页右边留的白 ([TV_PAGE_END_PAD]); 手机 ([isTouchPhone]) 屏窄, 与左边一样留 16dp. */
@Composable
fun tvPageEndPad(): Dp = if (isTouchPhone()) 16.dp else TV_PAGE_END_PAD

/** 手机底部标签栏的五项。 */
enum class TouchPhoneTab { Exploration, Schedule, Collection, Downloads, Me }

private fun MainScreenPage.toPhoneTab(): TouchPhoneTab = when (this) {
    MainScreenPage.Exploration -> TouchPhoneTab.Exploration
    MainScreenPage.Collection -> TouchPhoneTab.Collection
    MainScreenPage.CacheManagement -> TouchPhoneTab.Downloads
}

private fun TouchPhoneTab.toMainPage(): MainScreenPage? = when (this) {
    TouchPhoneTab.Exploration -> MainScreenPage.Exploration
    TouchPhoneTab.Collection -> MainScreenPage.Collection
    TouchPhoneTab.Downloads -> MainScreenPage.CacheManagement
    TouchPhoneTab.Schedule, TouchPhoneTab.Me -> null
}

/**
 * 在主页以外带标签栏的页 (新番时间表) 上点别的标签: 先退回主页, 再由主页外壳照这里记下的切过去
 * (退回主页时停在离开时的那一项, 光退回切不了)。
 */
object TouchPhoneTabs {
    private val _pending = MutableStateFlow<TouchPhoneTab?>(null)
    internal val pending: StateFlow<TouchPhoneTab?> = _pending.asStateFlow()

    fun request(tab: TouchPhoneTab) {
        _pending.value = tab
    }

    internal fun consume() {
        _pending.value = null
    }
}

/** 底部标签栏除去系统手势条之外的高度 (M3 NavigationBar)。 */
val TOUCH_PHONE_TAB_BAR_HEIGHT: Dp = 80.dp

/** 底部标签栏连同系统手势条的高度: 带标签栏的页把内容底部让开这么多。 */
@Composable
fun touchPhoneTabBarInset(): Dp = TOUCH_PHONE_TAB_BAR_HEIGHT + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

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
    var showMe by rememberSaveable { mutableStateOf(false) }
    val selected = if (showMe) TouchPhoneTab.Me else page.toPhoneTab()
    val onSelect: (TouchPhoneTab) -> Unit = { tab ->
        when (tab) {
            TouchPhoneTab.Me -> showMe = true
            TouchPhoneTab.Schedule -> navigator.navigateSchedule()
            else -> {
                showMe = false
                tab.toMainPage()?.let(onNavigateToPage)
            }
        }
    }
    val pending by TouchPhoneTabs.pending.collectAsState()
    LaunchedEffect(pending) {
        val tab = pending ?: return@LaunchedEffect
        TouchPhoneTabs.consume()
        onSelect(tab)
    }
    // 返回: 「我的」与追番、下载先回探索, 探索上交给系统 (iOS 没有返回键, 安卓手机退到桌面)
    BackHandler(enabled = showMe || page != MainScreenPage.Exploration) {
        if (showMe) showMe = false else onNavigateToPage(MainScreenPage.Exploration)
    }
    val wallTone = rememberTvPosterWallTone(
        wall = tvPosterWallBackground(),
        hero = tvPosterWallHeroBackground(AniThemeDefaults.shellBackgroundColor),
        wallPage = !showMe && page != MainScreenPage.CacheManagement,
    )
    val railEnter = remember { FocusRequester() }
    Box(modifier.fillMaxSize()) {
        Spacer(Modifier.matchParentSize().drawBehind { wallTone.drawBackground(this) })
        Box(Modifier.fillMaxSize().padding(bottom = touchPhoneTabBarInset())) {
            CompositionLocalProvider(
                LocalTvRailEnter provides railEnter,
                LocalTvPosterWallTone provides wallTone,
                LocalShellContentStartInset provides 0.dp,
            ) {
                if (showMe) {
                    TouchPhoneMePage(selfInfo, navigator, onNavigateToSettings, Modifier.fillMaxSize())
                } else {
                    pageContent()
                }
            }
            if (!showMe && page == MainScreenPage.Exploration) {
                TouchPhoneHomeTopBar(onNavigateToSearch, Modifier.align(Alignment.TopCenter))
            }
            TvNoticeBubbleHost()
        }
        TouchPhoneTabBar(selected, onSelect, Modifier.align(Alignment.BottomCenter))
    }
}

/** 底部标签栏。[selected] 为当前这一项, 点别的项交给 [onSelect]。 */
@Composable
fun TouchPhoneTabBar(selected: TouchPhoneTab, onSelect: (TouchPhoneTab) -> Unit, modifier: Modifier = Modifier) {
    NavigationBar(
        modifier = modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
    ) {
        for (tab in TouchPhoneTab.entries) {
            val (icon, label) = tab.iconAndLabel()
            NavigationBarItem(
                selected = tab == selected,
                onClick = { if (tab != selected) onSelect(tab) },
                icon = { Icon(icon, contentDescription = null) },
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

@Composable
private fun TouchPhoneTab.iconAndLabel(): Pair<ImageVector, String> = when (this) {
    TouchPhoneTab.Schedule -> Icons.Rounded.CalendarMonth to stringResource(Lang.exploration_schedule)
    TouchPhoneTab.Me -> Icons.Rounded.Person to stringResource(Lang.touch_phone_tab_me)
    else -> {
        val page = checkNotNull(toMainPage())
        page.getIcon() to page.getText()
    }
}

/** 主页以外带标签栏的页 (新番时间表) 底部的标签栏: 点别的项先退回主页再切 (见 [TouchPhoneTabs])。 */
@Composable
fun BoxScope.TouchPhoneTabBarOnPage(selected: TouchPhoneTab, onBack: () -> Unit) {
    TouchPhoneTabBar(
        selected = selected,
        onSelect = { tab ->
            TouchPhoneTabs.request(tab)
            onBack()
        },
        modifier = Modifier.align(Alignment.BottomCenter),
    )
}

/** 探索页顶上的一条: 搜索框 (点了进搜索页) + 通知 (红底数字 = 没看过的条数)。 */
@Composable
private fun TouchPhoneHomeTopBar(onSearch: () -> Unit, modifier: Modifier = Modifier) {
    val fresh = rememberTvNoticesFreshCount()
    val glass = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
    // 带透明度的底色推不出内容色 (会退回 LocalContentColor 的默认黑), 显式给
    val onGlass = MaterialTheme.colorScheme.onSurface
    Row(
        modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = onSearch,
            shape = RoundedCornerShape(percent = 50),
            color = glass,
            contentColor = onGlass,
            modifier = Modifier.weight(1f).height(44.dp),
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, Modifier.size(20.dp))
                Text(stringResource(Lang.exploration_search), style = MaterialTheme.typography.bodyLarge)
            }
        }
        Surface(onClick = { TvNotices.open() }, shape = CircleShape, color = glass, contentColor = onGlass, modifier = Modifier.size(44.dp)) {
            Box(contentAlignment = Alignment.Center) {
                BadgedBox(badge = { if (fresh > 0) Badge { Text(fresh.toString()) } }) {
                    Icon(Icons.Rounded.Notifications, contentDescription = stringResource(Lang.notification_title))
                }
            }
        }
    }
}

/** 「我的」: 账号 (点了进设置的账号页, 没登录时那里就是登录)、通知、播放记录、一起看、设置、关于。 */
@Composable
fun TouchPhoneMePage(
    selfInfo: SelfInfoUiState,
    navigator: AniNavigator,
    onNavigateToSettings: (tab: SettingsTab?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val loggedIn = selfInfo.selfInfo != null && selfInfo.isSessionValid != false
    val fresh = rememberTvNoticesFreshCount()
    // 外壳里没有 Surface 垫底: 字色照页面底色给 (不给的话是 LocalContentColor 的默认黑)
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        TouchPhoneMeContent(selfInfo, loggedIn, fresh, navigator, onNavigateToSettings, modifier)
    }
}

@Composable
private fun TouchPhoneMeContent(
    selfInfo: SelfInfoUiState,
    loggedIn: Boolean,
    fresh: Int,
    navigator: AniNavigator,
    onNavigateToSettings: (tab: SettingsTab?) -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier.verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 16.dp, vertical = 16.dp),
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
            TouchPhoneRow(stringResource(Lang.notification_title), badge = fresh) { TvNotices.open() }
            TouchPhoneRowDivider()
            TouchPhoneRow(stringResource(Lang.playback_history_title)) { navigator.navigatePlaybackHistory() }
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
private fun TouchPhoneRow(label: String, badge: Int = 0, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (badge > 0) Badge { Text(badge.toString()) }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TouchPhoneRowDivider() {
    HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}
