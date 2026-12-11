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
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.platform.PhoneTopButton
import me.him188.ani.app.platform.PhoneTopButtons
import me.him188.ani.app.platform.PlatformPhoneTopBarListener
import me.him188.ani.app.platform.platformPhoneTabBar
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.exploration_search
import me.him188.ani.app.ui.notice.TvNotices
import me.him188.ani.app.ui.notice.rememberTvNoticesFreshCount
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.jetbrains.compose.resources.stringResource

private val logger = logger("TouchPhoneNativeTopBar")

/**
 * 页面顶上那一行按钮交给平台画 (iPhone 上 iOS 26 起是系统的液态玻璃按钮, 同底栏, 见 [me.him188.ani.app.platform.PlatformPhoneTabBar.setTopButtons]):
 * 有它时 (同 [platformPhoneTabBar] 非 null) 下面几处 Compose 不再画自己的玻璃按钮, 由这里按导航栈最上面是哪一页同步过去:
 *
 * - 首页 (首页标签, [TouchPhoneHomeTab]): 通知 (挂没看过的条数) · 搜索框 · 新番时间表, 同 Compose 的首页顶栏;
 * - 详情页: 返回 · 播放到电视 (绑定过电视才有, 开着时亮; 点了开电视那一页, 同 [me.him188.ani.app.ui.subject.episode.tv.remote.TvRemoteDetailsCastButton]);
 * - 新番时间表: 返回 (标题字照旧由 Compose 写在它右边);
 * - 别的页面没有 (整行淡出)。搜索页顶上是真的输入框, 照旧是 Compose 的玻璃。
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
    val searchLabel = stringResource(Lang.exploration_search)
    var tvPage by remember { mutableStateOf(false) }
    if (tvPage) TouchPhoneTvPage(onDismiss = { tvPage = false })

    val back = PhoneTopButton(TOP_BACK, "chevron.backward")
    val buttons = when {
        // 冷启动的开屏盖着时先不出来 (这一行在 Compose 上面, 开屏盖不住, 见 TouchPhoneLaunchCover)
        TouchPhoneLaunch.covering -> PhoneTopButtons.Empty
        top is NavRoutes.Main && TouchPhoneHomeTab.shown -> PhoneTopButtons(
            left = listOf(PhoneTopButton(TOP_NOTICES, "bell", badge = fresh)),
            center = PhoneTopButton(TOP_SEARCH, "magnifyingglass", title = searchLabel),
            right = listOf(PhoneTopButton(TOP_SCHEDULE, "calendar")),
        )

        top is NavRoutes.SubjectDetail -> {
            val casting = target?.enabled == true
            PhoneTopButtons(
                left = listOf(back),
                center = null,
                right = if (known.isEmpty()) emptyList() else listOf(PhoneTopButton(TOP_CAST, if (casting) "tv.fill" else "tv", active = casting)),
            )
        }

        top is NavRoutes.Schedule -> PhoneTopButtons(listOf(back), null, emptyList())
        else -> PhoneTopButtons.Empty
    }
    LaunchedEffect(bar, buttons) {
        logger.info {
            "Top bar for ${top?.let { it::class.simpleName } ?: "no back stack yet"} (home tab=${TouchPhoneHomeTab.shown}): " +
                "left=${buttons.left.map { it.key }} center=${buttons.center?.key} right=${buttons.right.map { it.key }}"
        }
        bar.setTopButtons(buttons)
    }

    val currentNavigator by rememberUpdatedState(navigator)
    DisposableEffect(bar) {
        bar.setTopListener(
            object : PlatformPhoneTopBarListener {
                override fun onTopButton(key: String) {
                    logger.info { "Top bar button tapped: $key" }
                    when (key) {
                        TOP_BACK -> currentNavigator.popBackStack()
                        TOP_NOTICES -> TvNotices.open()
                        TOP_SEARCH -> currentNavigator.navigateSubjectSearch()
                        TOP_SCHEDULE -> currentNavigator.navigateSchedule()
                        TOP_CAST -> tvPage = true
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

/** 手机外壳此刻在不在「首页」标签 (顶栏那一行只在首页标签上有), 外壳写。 */
internal object TouchPhoneHomeTab {
    var shown by mutableStateOf(false)
}

private const val TOP_BACK = "back"
private const val TOP_NOTICES = "notices"
private const val TOP_SEARCH = "search"
private const val TOP_SCHEDULE = "schedule"
private const val TOP_CAST = "cast"
