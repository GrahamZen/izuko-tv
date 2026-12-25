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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.platform.PhoneTopButton
import me.him188.ani.app.platform.PhoneTopButtons
import me.him188.ani.app.platform.PlatformPhoneTopBarListener
import me.him188.ani.app.platform.platformPhoneTabBar
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.TouchPhoneDownloadsTab
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTab
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTabStacks
import me.him188.ani.app.ui.foundation.tv.TouchTopBarItems
import me.him188.ani.app.ui.foundation.tv.sfSymbolOf
import me.him188.ani.app.ui.foundation.widgets.PhonePanels
import me.him188.ani.app.ui.notice.TouchPhoneNoticeTopBar
import me.him188.ani.app.ui.notice.TvNotices
import me.him188.ani.app.ui.notice.rememberTvNoticesFreshCount
import me.him188.ani.app.ui.subject.details.layout.TvPhoneDetailsTopTitle
import me.him188.ani.app.ui.user.SelfInfoStateProducer
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

private val logger = logger("TouchPhoneNativeTopBar")

/**
 * 页面顶上那一行按钮交给平台画 (iPhone 上 iOS 26 起是系统的液态玻璃按钮, 同底栏, 见 [me.him188.ani.app.platform.PlatformPhoneTabBar.setTopButtons]):
 * 有它时 (同 [platformPhoneTabBar] 非 null) 下面几处 Compose 不再画自己的玻璃按钮, 由这里按导航栈最上面是哪一页同步过去:
 *
 * - 首页标签的最上面一页: 右边 新番时间表与通知 (挂没看过的条数) 一组、电视 (电视上没看过的通知带数字, 开着「播放到电视」时亮, 见 TouchTvButton.kt)、头像 (账户面板), 同 Compose 的首页顶栏;
 * - 追番、订阅标签的最上面一页: 右边 电视与头像 (标题照旧由 Compose 写在左边);
 * - 下载标签的最上面一页: 右边 选择 (进多选)、电视与头像; 下载页自己画顶栏时 (多选、看着某一部的分集) 没有;
 * - 详情页: 返回 · 播放到电视 (绑定过电视才有, 开着时亮; 点了开电视那一页, 同 [me.him188.ani.app.ui.subject.episode.tv.remote.TvRemoteDetailsCastButton])
 *   · 更多 (点了直接出系统的菜单, 选了交给详情页做, 见 rememberTouchPhoneDetailsMoreMenu);
 * - 新番时间表: 返回 (标题字照旧由 Compose 写在它右边);
 * - 通知: 返回 (说明那一级回列表) · 页面给的几颗 (见 TouchPhoneNoticeTopBar);
 * - 整屏的页 (播放页、授权、首次引导、Web 控制台) 没有; 别的页 (上游的页面、触屏设置、多选中的下载页…) 照页面登记的画:
 *   左边返回或「退出」、右边几颗 (见 ui-foundation 的 TouchTopBarItems; 图标照 Material 名字换成 SF Symbols, 认不出的那颗页面自己画)。
 *   搜索页顶上是真的输入框, 照旧是 Compose 的玻璃。
 * 返回键长按列出往回的几页 (系统顶栏按钮长按是出菜单, 见 TouchPhoneTopBarMenus.kt)。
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
    LaunchedEffect(bar, darkMode) { bar.setInterfaceStyle(platformInterfaceStyleOf(darkMode)) }
    // 应用的底部面板盖上来时系统画的这一层让开 (见 PhonePanels)
    val panelOpen = PhonePanels.open
    val panelCoversPage = PhonePanels.coveringPage
    LaunchedEffect(bar, panelOpen, panelCoversPage) { bar.setPanelOver(panelOpen, panelCoversPage) }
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

    // 返回键长按列出往回的几页 (见 TouchPhoneTopBarMenus.kt)
    // 菜单只在画出返回键的那几种顶栏里现建 (见下面各支), 别的顶栏不为它查番名
    val back: @Composable () -> PhoneTopButton = {
        PhoneTopButton(TOP_BACK, "chevron.backward", menu = rememberTouchPhoneBackMenu(backStack))
    }
    // 头像 (没登录或没有头像时是人形图标)
    val selfInfo by remember { SelfInfoStateProducer() }.flow.collectAsState(null)
    val avatarUrl = selfInfo?.let { info -> info.selfInfo?.avatarUrl?.takeIf { info.isSessionValid != false && it.isNotBlank() } }
    val account = PhoneTopButton(TOP_ACCOUNT, "person.crop.circle", imageUrl = avatarUrl)
    // 头像左边的「电视」(同 Compose 画的 TouchPhoneTvButton)
    val casting = target?.enabled == true
    val tv = PhoneTopButton(TOP_TV, if (casting) "tv.fill" else "tv", badge = rememberTvRemoteNoticeCount(), active = casting)
    var usesRegistry = false
    val buttons = when {
        // 冷启动的开屏盖着时先不出来 (这一行在 Compose 上面, 开屏盖不住, 见 TouchPhoneLaunchCover)
        TouchPhoneLaunch.covering -> PhoneTopButtons.Empty
        top is NavRoutes.Main && TouchPhoneTabStacks.current == TouchPhoneTab.Home -> PhoneTopButtons(
            left = emptyList(),
            right = listOf(
                PhoneTopButton(TOP_SCHEDULE, "calendar", group = 1),
                PhoneTopButton(TOP_NOTICES, "bell", badge = fresh, group = 1),
                tv,
                account,
            ),
        )

        // 追番、订阅标签: 只有电视与头像 (全部订阅的入口在订阅动态里)
        top is NavRoutes.Main && (TouchPhoneTabStacks.current == TouchPhoneTab.Collection || TouchPhoneTabStacks.current == TouchPhoneTab.Subscriptions) -> PhoneTopButtons(
            left = emptyList(),
            right = listOf(tv, account),
        )

        // 下载标签: 选择 (进多选)、电视与头像; 下载页自己画顶栏时 (多选、看着某一部的分集) 照它登记的画 (最下面那一支)
        top is NavRoutes.Main && TouchPhoneTabStacks.current == TouchPhoneTab.Downloads && !TouchPhoneDownloadsTab.ownTopBar ->
            PhoneTopButtons(
                left = emptyList(),
                right = listOf(downloadSelectionButton(TouchPhoneDownloadsTab.enterSelection != null), tv, account),
            )

        top is NavRoutes.SubjectDetail -> {
            PhoneTopButtons(
                left = listOf(back()),
                right = listOfNotNull(
                    PhoneTopButton(TOP_CAST, if (casting) "tv.fill" else "tv", active = casting, group = 1).takeIf { known.isNotEmpty() },
                    // 「⋯」点了直接出系统的菜单 (一起看、在 Bangumi 打开), 选了交给详情页做 (见 TvPhoneDetailsMoreRequest)
                    PhoneTopButton(TOP_MORE, "ellipsis", group = 1, menu = rememberTouchPhoneDetailsMoreMenu(), menuOnTap = true),
                ),
                // 滚过头部的番名后中间写番名 (见 TvPhoneDetailsTopTitle)
                title = TvPhoneDetailsTopTitle.current?.takeIf { it.first == top.subjectId }?.second.orEmpty(),
            )
        }

        top is NavRoutes.Schedule -> PhoneTopButtons(listOf(back()), emptyList())
        // 通知: 返回 (说明里回列表) · 页面给的几颗 (写反馈、全部标为已读…, 见 TouchPhoneNoticeTopBar)
        top is NavRoutes.Notices -> PhoneTopButtons(
            left = listOf(back()),
            right = TouchPhoneNoticeTopBar.buttons.map { (key, symbol) -> PhoneTopButton(TOP_NOTICE_PREFIX + key, symbol) },
        )

        // 整屏的页 (播放页、授权、首次引导、Web 控制台) 顶上没有这一行
        top == null || top is NavRoutes.EpisodeDetail || top is NavRoutes.OAuthAuthorize ||
            top == NavRoutes.TvOnboarding || top is NavRoutes.TvWebConsole -> PhoneTopButtons.Empty

        // 别的页 (上游的页面、触屏设置、搜索…): 照页面登记的画 (返回或「退出」与右边几颗, 见 TouchTopBarItems); 认不出图标的那颗页面自己画
        else -> {
            usesRegistry = true
            val leading = TouchTopBarItems.leading?.let { action -> sfSymbolOf(action.icon)?.let { action to it } }
            PhoneTopButtons(
                left = listOfNotNull(
                    leading?.let { (action, symbol) ->
                        // 返回键长按同样列出往回的几页
                        PhoneTopButton(TOP_PAGE_LEADING, symbol, enabled = action.enabled, menu = if (action.key == "back") rememberTouchPhoneBackMenu(backStack) else emptyList())
                    },
                ),
                right = TouchTopBarItems.actions.mapNotNull { action ->
                    sfSymbolOf(action.icon)?.let { PhoneTopButton(TOP_PAGE_ACTION_PREFIX + action.key, it, group = 1, enabled = action.enabled) }
                },
            )
        }
    }
    // 页面那边照这个决定登记了的按钮自己画不画 (见 TouchTopBarLeading)
    SideEffect { TouchTopBarItems.native = usesRegistry }
    // 上一次推过去时选中的标签: 换了标签就直接换上那一页的按钮, 不淡入淡出 (同 iOS 各标签各一条顶栏)
    val sentForTab = remember { arrayOfNulls<TouchPhoneTab>(1) }
    val tab = TouchPhoneTabStacks.current
    LaunchedEffect(bar, buttons, tab) {
        val animated = sentForTab[0] == null || sentForTab[0] == tab
        sentForTab[0] = tab
        logger.info {
            "Top bar for ${top?.let { it::class.simpleName } ?: "no back stack yet"} (tab=$tab, animated=$animated): " +
                "left=${buttons.left.map { it.key }} right=${buttons.right.map { it.key }}"
        }
        bar.setTopButtons(buttons.copy(animated = animated))
    }

    val currentNavigator by rememberUpdatedState(navigator)
    val currentTop by rememberUpdatedState(top)
    DisposableEffect(bar) {
        bar.setTopListener(
            object : PlatformPhoneTopBarListener {
                override fun onTopButton(key: String) {
                    logger.info { "Top bar button tapped: $key" }
                    if (key.startsWith(TOP_NOTICE_PREFIX)) return TouchPhoneNoticeTopBar.onButton(key.removePrefix(TOP_NOTICE_PREFIX))
                    if (key == TOP_PAGE_LEADING) return TouchTopBarItems.leading?.onClick?.invoke() ?: Unit
                    if (key.startsWith(TOP_PAGE_ACTION_PREFIX)) {
                        val actionKey = key.removePrefix(TOP_PAGE_ACTION_PREFIX)
                        return TouchTopBarItems.actions.firstOrNull { it.key == actionKey }?.onClick?.invoke() ?: Unit
                    }
                    if (onTouchPhoneTopBarMenuItem(key, currentNavigator)) return
                    when (key) {
                        // 通知页的说明那一级先回列表
                        TOP_BACK -> TouchPhoneNoticeTopBar.back?.takeIf { currentTop is NavRoutes.Notices }?.invoke() ?: currentNavigator.popBackStack()
                        TOP_NOTICES -> TvNotices.open()
                        TOP_SCHEDULE -> currentNavigator.navigateSchedule()
                        TOP_ACCOUNT -> TouchPhoneAccount.open = true
                        TOP_SELECT -> TouchPhoneDownloadsTab.enterSelection?.invoke()
                        TOP_TV, TOP_CAST -> TouchTvPanel.open()
                    }
                }
            },
        )
        onDispose {
            bar.setTopListener(null)
            bar.setTopButtons(PhoneTopButtons.Empty)
            TouchTopBarItems.native = false
        }
    }
}

/** 顶上那一行交给平台画 (见 [TouchPhoneNativeTopBarHost]) 时 true: Compose 不画自己的那几颗玻璃按钮, 只留文字与布局。 */
internal fun touchPhoneNativeTopBar(): Boolean = platformPhoneTabBar != null

private const val TOP_BACK = "back"
private const val TOP_NOTICES = "notices"
private const val TOP_ACCOUNT = "account"
private const val TOP_TV = "tv"
private const val TOP_SELECT = "select"

internal fun downloadSelectionButton(enabled: Boolean): PhoneTopButton =
    PhoneTopButton(TOP_SELECT, "checkmark.circle", group = 1, enabled = enabled)

/** 页面登记的左边那一颗 (返回或「退出」) 与右边几颗的键前缀 (后面是登记时的 key), 见 TouchTopBarItems */
private const val TOP_PAGE_LEADING = "page-leading"
private const val TOP_PAGE_ACTION_PREFIX = "page-action:"
private const val TOP_SCHEDULE = "schedule"
private const val TOP_CAST = "cast"
private const val TOP_MORE = "more"

/** 通知页给的那几颗的键前缀 (后面是 TouchPhoneNoticeTopBar 里的键) */
private const val TOP_NOTICE_PREFIX = "notice:"
