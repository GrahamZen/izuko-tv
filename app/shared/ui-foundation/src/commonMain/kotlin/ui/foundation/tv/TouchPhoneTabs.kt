/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.launch
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/** 手机底栏的标签: 首页 (探索)、追番、订阅、下载、搜索, 排在同一条里。每个标签各记一叠页面, 见 [TouchPhoneTabStacks]。 */
enum class TouchPhoneTab { Home, Collection, Subscriptions, Downloads, Search }

/**
 * 手机上每个标签各记一叠页面 (同 iOS 的标签栏): 在首页点进详情, 切到追番再切回来, 还停在那个详情页; 再点一下已选中的标签, 这一叠退回标签的最上面。
 *
 * 导航栈只有一份 ([AniNavigator.backStack]): 底下是主页 ([NavRoutes.Main], 外壳照 [current] 画哪个标签), 上面是当前标签推进来的页。
 * 切到别的标签时, 当前标签推进来的那几页收进 [saved], 换上目标标签收着的那几页。收着的页面照样算在栈里 (见 [retained]): 它们的 ViewModel 与
 * rememberSaveable 状态都留着, 切回来照原样; 切换那一下导航不放转场 (见 [instantSwitch])。
 *
 * 主页以外的地方让主页换到某个标签时 (回主界面、遥控器回首页、启动时的初始页), 那个标签从最上面开始 (见 [showRoot])。
 * 收着的那几页不跟着进程保存: 进程被杀后重开, 别的标签都从最上面开始。
 */
object TouchPhoneTabStacks {
    private val scrollToTopRequests = MutableSharedFlow<TouchPhoneTab>(extraBufferCapacity = 1)

    /** 再点一下已选中、已在最上面一页的标签: 那个标签的页面滚回顶上 (见 [TouchPhoneScrollToTopEffect]), 底栏展开。 */
    val scrollToTop: SharedFlow<TouchPhoneTab> = scrollToTopRequests.asSharedFlow()

    /** 选中的标签。 */
    var current: TouchPhoneTab by mutableStateOf(TouchPhoneTab.Home)
        private set

    /** 没选中的标签推进来的页 (主页以上, 从下往上)。 */
    private val saved = mutableStateMapOf<TouchPhoneTab, List<NavRoutes>>()

    /** 刚换了标签: 这次导航栈的变化不放转场。根上的装配在几帧之后用 [settleSwitch] 清掉。 */
    var instantSwitch: Boolean by mutableStateOf(false)
        private set

    /**
     * 点了底栏的 [tab]。是别的标签: 收起当前这一叠、换上 [tab] 那一叠; 就是当前标签: 这一叠退回最上面 (带返回的转场),
     * 已经在最上面一页时页面滚回顶上 (同 iOS, 见 [scrollToTop])。
     * 导航栈里没有主页 (首次引导等) 时不做什么。
     */
    fun select(tab: TouchPhoneTab, navigator: AniNavigator) {
        val stack = navigator.mutableStack() ?: return
        val main = stack.indexOfFirst { it is NavRoutes.Main }
        if (main == -1) return
        if (tab == current) {
            if (stack.size > main + 1) {
                logger.info { "Tab $tab reselected: back to its root (${stack.size - main - 1} pages)" }
                Snapshot.withMutableSnapshot { stack.popTo(main + 1) }
            } else {
                logger.info { "Tab $tab reselected at its root: scroll to top" }
                scrollToTopRequests.tryEmit(tab)
            }
            return
        }
        Snapshot.withMutableSnapshot {
            val leaving = stack.subList(main + 1, stack.size).toList()
            if (leaving.isEmpty()) saved.remove(current) else saved[current] = leaving
            val restore = saved.remove(tab).orEmpty()
            stack.popTo(main + 1)
            stack.addAll(restore)
            logger.info { "Tab $current -> $tab: kept ${leaving.size} pages, restored ${restore.size}" }
            current = tab
            instantSwitch = true
        }
    }

    /**
     * 主页以外的地方让主页换到了 [tab] (主页的页面换成了探索 / 追番, 见外壳): 选中它, 从最上面开始 (丢掉它收着的那几页)。
     * 当前标签推进来的页照常收起。已经是 [tab] 时不做什么。
     */
    fun showRoot(tab: TouchPhoneTab, navigator: AniNavigator) {
        if (tab == current) return
        val stack = navigator.mutableStack() ?: return
        val main = stack.indexOfFirst { it is NavRoutes.Main }
        Snapshot.withMutableSnapshot {
            if (main != -1) {
                val leaving = stack.subList(main + 1, stack.size).toList()
                if (leaving.isEmpty()) saved.remove(current) else saved[current] = leaving
                stack.popTo(main + 1)
            }
            saved.remove(tab)
            logger.info { "Tab $current -> $tab from the main page (root)" }
            current = tab
            instantSwitch = true
        }
    }

    /**
     * 从应用外面 (桌面快捷操作的「搜索」) 要到 [tab] 的最上面一页: 是别的标签时同 [showRoot] (当前这一叠照常收起, [tab] 收着的那几页不换回来);
     * 已经是 [tab] 时退回它的最上面一页 (不滚动)。导航栈里没有主页时不做什么。
     */
    fun selectRoot(tab: TouchPhoneTab, navigator: AniNavigator) {
        val stack = navigator.mutableStack() ?: return
        val main = stack.indexOfFirst { it is NavRoutes.Main }
        if (main == -1) return
        if (tab != current) return showRoot(tab, navigator)
        if (stack.size > main + 1) {
            logger.info { "Tab $tab asked from outside: back to its root (${stack.size - main - 1} pages)" }
            Snapshot.withMutableSnapshot { stack.popTo(main + 1) }
        }
    }

    /** [instantSwitch] 用过了 (导航的转场已经按它定下来)。 */
    fun settleSwitch() {
        instantSwitch = false
    }

    /** 现在是手机的排法 (根上的手机外壳照窗口写): 不是手机时主页的页面照原样, 不跟标签走。 */
    var enabled: Boolean by mutableStateOf(false)

    /**
     * 主页第一次进来时已按启动设置的初始页选过标签 (见 [touchPhoneMainPage])。从外面换标签的 (桌面快捷操作的「搜索」) 要等它,
     * 不然冷启动时刚换过去, 又被换回启动设置那一页。
     */
    var initialTabApplied: Boolean by mutableStateOf(false)
        private set

    internal fun markInitialTabApplied() {
        initialTabApplied = true
    }

    /**
     * 进程被系统回收后重开: 恢复出来的导航栈是 [tab] 那个标签的 (主页的保存状态里记着, 见 [touchPhoneMainPage]), 只把选中的标签设回去, 栈不动。
     */
    internal fun restore(tab: TouchPhoneTab) {
        if (current == tab) return
        logger.info { "Tab restored after the process was recreated: $tab" }
        current = tab
    }

    /**
     * 主页的页面被换成了 [page] (主页里的跳转、回主界面、遥控器回首页…): 手机上选中对应的标签, 从最上面开始 (见 [showRoot])。
     * 不是手机时不做什么。
     */
    fun onMainPageChanged(page: MainScreenPage, navigator: AniNavigator) {
        if (!enabled) return
        showRoot(page.touchPhoneTab(), navigator)
    }

    /** 导航栈 [backStack] 连同各标签收着的页: 这些页的状态要留着 (给根上的导航装配判断「还在不在栈里」)。 */
    fun retained(backStack: List<NavRoutes>): List<NavRoutes> {
        if (saved.isEmpty()) return backStack
        return backStack + saved.values.flatten()
    }

    /**
     * 导航栈本身 (可改的那一份): [AniNavigator.backStack] 就是装配时交给它的 [androidx.compose.runtime.snapshots.SnapshotStateList]
     * (见 AniNavigator.setBackStack; 页面里经 OverrideNavigation 包的一层也原样转过来)。还没装配好时为 null。
     */
    private fun AniNavigator.mutableStack(): MutableList<NavRoutes>? =
        if (isBackStackReady()) backStack as? MutableList<NavRoutes> else null

    private fun MutableList<NavRoutes>.popTo(size: Int) {
        while (this.size > size) removeAt(lastIndex)
    }

    private val logger = logger<TouchPhoneTabStacks>()
}

/** 主页的页面对应手机底栏的哪个标签。 */
private fun MainScreenPage.touchPhoneTab(): TouchPhoneTab = when (this) {
    MainScreenPage.Exploration -> TouchPhoneTab.Home
    MainScreenPage.Collection -> TouchPhoneTab.Collection
    MainScreenPage.CacheManagement -> TouchPhoneTab.Downloads
    MainScreenPage.Subscriptions -> TouchPhoneTab.Subscriptions
}

/**
 * 主页这一刻画哪一页 ([page] 是主页自己记着的): 手机上照选中的标签 —— 首页 = 探索、追番 = 追番、下载 = 下载, 搜索标签时照原样 (外壳另画搜索页)。
 * 照标签当场算, 从别的标签退回主页时不会先露一下上一个标签的页面。
 * 第一次进主页时反过来, 按 [page] (启动设置里的初始页) 选中标签; 只做一次 (记在主页的保存状态里, 主页被盖住再回来不重做)。
 * 选中的标签也记在主页的保存状态里: 进程被系统回收后重开, 照它选回来 (选中的标签本身只在进程里)。
 * 不是手机时照原样。
 */
@Composable
fun touchPhoneMainPage(page: MainScreenPage, navigator: AniNavigator): MainScreenPage {
    if (!isTouchPhone()) return page
    var synced by rememberSaveable { mutableStateOf(false) }
    var savedTab by rememberSaveable { mutableStateOf<String?>(null) }
    if (synced && !TouchPhoneTabStacks.initialTabApplied) {
        TouchPhoneTab.entries.firstOrNull { it.name == savedTab }?.let { TouchPhoneTabStacks.restore(it) }
    }
    LaunchedEffect(Unit) {
        if (!synced) {
            synced = true
            TouchPhoneTabStacks.showRoot(page.touchPhoneTab(), navigator)
        }
        TouchPhoneTabStacks.markInitialTabApplied()
    }
    if (!synced) return page
    val tab = TouchPhoneTabStacks.current
    SideEffect { savedTab = tab.name }
    return when (tab) {
        TouchPhoneTab.Home -> MainScreenPage.Exploration
        TouchPhoneTab.Collection -> MainScreenPage.Collection
        TouchPhoneTab.Downloads -> MainScreenPage.CacheManagement
        // 订阅与搜索两格的页面由外壳自己画 (订阅: 基础订阅的列表, 见 TouchSubscriptionsPage), 主页记着的那一页不动
        TouchPhoneTab.Subscriptions, TouchPhoneTab.Search -> page
    }
}

/**
 * 手机上这一页上面有没有底栏 (标签栏与常驻条): 播放页、首次引导、登录授权、Web 控制台 (网页自己有底栏) 这些整屏的页没有,
 * 其余推进来的页都有 (同 iOS: 只有模态的页盖住标签栏)。
 * 设置 (连同从设置里进的编辑数据源、BT 节点设置) 也没有: 同 iOS 从头像进的账号与设置, 是盖在整个应用上的一层, 不属于哪个标签;
 * 开着时换不了标签, 不会两个标签各开一份。
 */
fun NavRoutes.showsTouchPhoneBar(): Boolean = when (this) {
    is NavRoutes.EpisodeDetail,
    is NavRoutes.OAuthAuthorize,
    NavRoutes.TvOnboarding,
    is NavRoutes.TvWebConsole,
    is NavRoutes.Settings,
    is NavRoutes.EditMediaSource,
    NavRoutes.TorrentPeerSettings,
    -> false

    else -> true
}

/**
 * 手机上底栏 (展开时的标签栏与常驻条, 连同底下的系统区域) 占的高: 页面铺到屏底, 可滚的内容在底部让开这么多, 末行才滚得出底栏。
 * 由根上的手机外壳按最上面那一页给 (那一页没有底栏时为 0); 不是手机时为 0。
 */
val LocalTouchPhoneBarInset: ProvidableCompositionLocal<Dp> = staticCompositionLocalOf { 0.dp }

/**
 * 手机底栏「搜索」那一标签的页面 (搜索页本身, 不带返回): 由主页的装配给 (搜索页的 ViewModel 跟着主页活), 外壳在选中搜索时画它。
 * 不是手机时没有。
 */
val LocalTouchPhoneSearchTab: ProvidableCompositionLocal<(@Composable (Modifier) -> Unit)?> = staticCompositionLocalOf { null }

/** 正在画的搜索页是手机底栏的「搜索」标签 (标签的最上面一页, 没有返回)。见 [LocalTouchPhoneSearchTab]。 */
val LocalTouchPhoneSearchTabRoot: ProvidableCompositionLocal<Boolean> = staticCompositionLocalOf { false }

/** 这一块内容属于手机底栏的哪个标签 (外壳给各标签的页面包上, 见 TouchPhoneShell); 不在标签的页面里为 null。 */
val LocalTouchPhoneTab = compositionLocalOf<TouchPhoneTab?> { null }

/**
 * 页面所在的标签被再点了一下、页面已经在最上面一页 (同 iOS), 或点了状态栏 (见 [TouchPhoneStatusBarScrollToTop]): 调 [onScrollToTop] 把页面滚回顶上。
 * 再点标签只在标签的页面里 ([LocalTouchPhoneTab]) 起作用; 各种列表 (卡片墙、网格) 在自己那里接。
 */
@Composable
fun TouchPhoneScrollToTopEffect(onScrollToTop: () -> Unit) {
    TouchPhoneStatusBarScrollToTop(onScrollToTop = onScrollToTop)
    val tab = LocalTouchPhoneTab.current ?: return
    val current by rememberUpdatedState(onScrollToTop)
    LaunchedEffect(tab) {
        TouchPhoneTabStacks.scrollToTop.collect { if (it == tab) current() }
    }
}

/** [TouchPhoneScrollToTopEffect]: [state] 那个列表动画滚回第一项。 */
@Composable
fun TouchPhoneScrollToTopEffect(state: LazyListState) {
    val scope = rememberCoroutineScope()
    TouchPhoneScrollToTopEffect { scope.launch { state.animateScrollToItem(0) } }
}
