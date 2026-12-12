/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import me.him188.ani.app.data.models.preference.DarkMode
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.platform.INTERFACE_STYLE_DARK
import me.him188.ani.app.platform.INTERFACE_STYLE_LIGHT
import me.him188.ani.app.platform.INTERFACE_STYLE_SYSTEM
import me.him188.ani.app.platform.PhoneTopButton
import me.him188.ani.app.platform.PhoneTopButtons
import me.him188.ani.app.platform.PlatformPhoneTopBarListener
import me.him188.ani.app.platform.platformPhoneTabBar
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTab
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTabStacks
import me.him188.ani.app.ui.notice.TouchPhoneNoticeTopBar
import me.him188.ani.app.ui.notice.TvNotices
import me.him188.ani.app.ui.notice.rememberTvNoticesFreshCount
import me.him188.ani.app.ui.subject.details.layout.TvPhoneDetailsMoreRequest
import me.him188.ani.app.ui.subject.details.layout.TvPhoneDetailsTopTitle
import me.him188.ani.app.ui.user.SelfInfoStateProducer
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

private val logger = logger("TouchPhoneNativeTopBar")

/**
 * 页面顶上那一行按钮交给平台画 (iPhone 上 iOS 26 起是系统的液态玻璃按钮, 同底栏, 见 [me.him188.ani.app.platform.PlatformPhoneTabBar.setTopButtons]):
 * 有它时 (同 [platformPhoneTabBar] 非 null) 下面几处 Compose 不再画自己的玻璃按钮, 由这里按导航栈最上面是哪一页同步过去:
 *
 * - 首页标签的最上面一页: 右边 新番时间表与通知 (挂没看过的条数) 一组、头像 (账户面板), 同 Compose 的首页顶栏;
 * - 追番标签的最上面一页: 右边 下载与播放记录一组、头像 (标题照旧由 Compose 写在左边);
 * - 详情页: 返回 · 播放到电视 (绑定过电视才有, 开着时亮; 点了开电视那一页, 同 [me.him188.ani.app.ui.subject.episode.tv.remote.TvRemoteDetailsCastButton])
 *   · 更多 (点了由页面弹出菜单, 见 TvPhoneDetailsMoreButton);
 * - 新番时间表: 返回 (标题字照旧由 Compose 写在它右边);
 * - 通知: 返回 (说明那一级回列表) · 页面给的几颗 (见 TouchPhoneNoticeTopBar);
 * - 别的页面没有 (整行淡出)。搜索页顶上是真的输入框, 照旧是 Compose 的玻璃。
 * 选中的是哪个标签见 [TouchPhoneTabStacks]。
 *
 * 换页时这一行钉在屏幕上不跟着滑, 只淡入淡出 (同 iOS 的导航栏)。挂在全局 (见 InstallTvTouchPageVariants), 外壳不在时也在。
 * 挂的地方比导航栈建得早 (栈由 AniAppContent 建好后才交给 [AniNavigator]): 等栈有了再读, 之后读的是栈本身, 换页跟着重组。
 * 每次推给平台的那一套与点了哪颗各记一行日志。
 */
@Composable
internal fun TouchPhoneNativeTopBarHost(navigator: AniNavigator) {
    val bar = platformPhoneTabBar ?: return
    // 系统画的那几处 (底栏、常驻条、这一行) 也用应用的主题色; 这里挂在全局, 主题色、深浅色变了跟着推
    val accent = MaterialTheme.colorScheme.primary
    LaunchedEffect(bar, accent) { bar.setAccentColor(accent.toArgb()) }
    // 应用固定了深浅色时系统画的那几处 (连同系统面板、长按菜单) 也照它, 跟随系统时不改 (见 setInterfaceStyle)
    val darkMode = LocalThemeSettings.current.darkMode
    LaunchedEffect(bar, darkMode) {
        bar.setInterfaceStyle(
            when (darkMode) {
                DarkMode.AUTO -> INTERFACE_STYLE_SYSTEM
                DarkMode.LIGHT -> INTERFACE_STYLE_LIGHT
                DarkMode.DARK -> INTERFACE_STYLE_DARK
            },
        )
    }
    // 右滑返回时这一行跟着手指变淡 (同 iOS 导航栏), 不压在滑走的页面与滑进来的那一页上
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    LaunchedEffect(bar, dispatcher) {
        dispatcher ?: return@LaunchedEffect
        dispatcher.transitionState.collect { state ->
            val progress = (state as? NavigationEventTransitionState.InProgress)
                ?.takeIf { it.direction == NavigationEventTransitionState.TRANSITIONING_BACK }
                ?.latestEvent?.progress ?: 0f
            bar.setTopBackProgress(progress)
        }
    }
    val backStack by produceState<List<NavRoutes>?>(null, navigator) { value = navigator.awaitBackStack() }
    val top = backStack?.lastOrNull()
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val known by link.known.collectAsState()
    val target by link.target.collectAsState()
    val fresh = rememberTvNoticesFreshCount()
    var tvPage by remember { mutableStateOf(false) }
    if (tvPage) TouchPhoneTvPage(onDismiss = { tvPage = false })

    val back = PhoneTopButton(TOP_BACK, "chevron.backward")
    // 头像 (没登录或没有头像时是人形图标)
    val selfInfo by remember { SelfInfoStateProducer() }.flow.collectAsState(null)
    val avatarUrl = selfInfo?.let { info -> info.selfInfo?.avatarUrl?.takeIf { info.isSessionValid != false && it.isNotBlank() } }
    val account = PhoneTopButton(TOP_ACCOUNT, "person.crop.circle", imageUrl = avatarUrl)
    val buttons = when {
        // 冷启动的开屏盖着时先不出来 (这一行在 Compose 上面, 开屏盖不住, 见 TouchPhoneLaunchCover)
        TouchPhoneLaunch.covering -> PhoneTopButtons.Empty
        top is NavRoutes.Main && TouchPhoneTabStacks.current == TouchPhoneTab.Home -> PhoneTopButtons(
            left = emptyList(),
            right = listOf(
                PhoneTopButton(TOP_SCHEDULE, "calendar", group = 1),
                PhoneTopButton(TOP_NOTICES, "bell", badge = fresh, group = 1),
                account,
            ),
        )

        top is NavRoutes.Main && TouchPhoneTabStacks.current == TouchPhoneTab.Collection -> PhoneTopButtons(
            left = emptyList(),
            right = listOf(PhoneTopButton(TOP_DOWNLOADS, "arrow.down.circle", group = 1), PhoneTopButton(TOP_HISTORY, "clock.arrow.circlepath", group = 1), account),
        )

        top is NavRoutes.SubjectDetail -> {
            val casting = target?.enabled == true
            PhoneTopButtons(
                left = listOf(back),
                right = listOfNotNull(
                    PhoneTopButton(TOP_CAST, if (casting) "tv.fill" else "tv", active = casting, group = 1).takeIf { known.isNotEmpty() },
                    PhoneTopButton(TOP_MORE, "ellipsis", group = 1),
                ),
                // 滚过头部的番名后中间写番名 (见 TvPhoneDetailsTopTitle)
                title = TvPhoneDetailsTopTitle.current?.takeIf { it.first == top.subjectId }?.second.orEmpty(),
            )
        }

        top is NavRoutes.Schedule -> PhoneTopButtons(listOf(back), emptyList())
        // 通知: 返回 (说明里回列表) · 页面给的几颗 (写反馈、全部标为已读…, 见 TouchPhoneNoticeTopBar)
        top is NavRoutes.Notices -> PhoneTopButtons(
            left = listOf(back),
            right = TouchPhoneNoticeTopBar.buttons.map { (key, symbol) -> PhoneTopButton(TOP_NOTICE_PREFIX + key, symbol) },
        )

        else -> PhoneTopButtons.Empty
    }
    LaunchedEffect(bar, buttons) {
        logger.info {
            "Top bar for ${top?.let { it::class.simpleName } ?: "no back stack yet"} (tab=${TouchPhoneTabStacks.current}): " +
                "left=${buttons.left.map { it.key }} right=${buttons.right.map { it.key }}"
        }
        bar.setTopButtons(buttons)
    }

    val currentNavigator by rememberUpdatedState(navigator)
    val currentTop by rememberUpdatedState(top)
    DisposableEffect(bar) {
        bar.setTopListener(
            object : PlatformPhoneTopBarListener {
                override fun onTopButton(key: String) {
                    logger.info { "Top bar button tapped: $key" }
                    if (key.startsWith(TOP_NOTICE_PREFIX)) return TouchPhoneNoticeTopBar.onButton(key.removePrefix(TOP_NOTICE_PREFIX))
                    when (key) {
                        // 通知页的说明那一级先回列表
                        TOP_BACK -> TouchPhoneNoticeTopBar.back?.takeIf { currentTop is NavRoutes.Notices }?.invoke() ?: currentNavigator.popBackStack()
                        TOP_NOTICES -> TvNotices.open()
                        TOP_SCHEDULE -> currentNavigator.navigateSchedule()
                        TOP_DOWNLOADS -> currentNavigator.navigateCaches()
                        TOP_HISTORY -> currentNavigator.navigatePlaybackHistory()
                        TOP_ACCOUNT -> TouchPhoneAccount.open = true
                        TOP_CAST -> tvPage = true
                        TOP_MORE -> TvPhoneDetailsMoreRequest.open = true
                    }
                }
            },
        )
        onDispose {
            bar.setTopListener(null)
            bar.setTopButtons(PhoneTopButtons.Empty)
        }
    }
}

/** 顶上那一行交给平台画 (见 [TouchPhoneNativeTopBarHost]) 时 true: Compose 不画自己的那几颗玻璃按钮, 只留文字与布局。 */
internal fun touchPhoneNativeTopBar(): Boolean = platformPhoneTabBar != null

private const val TOP_BACK = "back"
private const val TOP_NOTICES = "notices"
private const val TOP_DOWNLOADS = "downloads"
private const val TOP_HISTORY = "history"
private const val TOP_ACCOUNT = "account"
private const val TOP_SCHEDULE = "schedule"
private const val TOP_CAST = "cast"
private const val TOP_MORE = "more"

/** 通知页给的那几颗的键前缀 (后面是 TouchPhoneNoticeTopBar 里的键) */
private const val TOP_NOTICE_PREFIX = "notice:"
