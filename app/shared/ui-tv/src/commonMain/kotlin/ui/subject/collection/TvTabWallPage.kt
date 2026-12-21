/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.collection

import me.him188.ani.app.ui.main.tvRailInset
import me.him188.ani.app.ui.main.tvPageEndPad
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.domain.foundation.LoadError
import me.him188.ani.app.ui.foundation.TvPageAdjustAction
import me.him188.ani.app.ui.foundation.TvPageAdjustActions
import me.him188.ani.app.ui.foundation.TvPageRefreshHandler
import me.him188.ani.app.ui.foundation.focus.TvFocusTransitAnchor
import me.him188.ani.app.ui.foundation.focus.TvGridFocusState
import me.him188.ani.app.ui.foundation.focus.rememberTvFocusScope
import me.him188.ani.app.ui.foundation.focus.rememberTvGridFocus
import me.him188.ani.app.ui.foundation.focus.tvFocusNavSignal
import me.him188.ani.app.ui.foundation.navigation.BackHandler
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground
import me.him188.ani.app.ui.foundation.navigation.OnReturnToForeground
import me.him188.ani.app.ui.foundation.session.LocalTvRailEnter
import me.him188.ani.app.ui.foundation.session.TvShellBackEffect
import me.him188.ani.app.ui.foundation.session.TvTouchBackButton
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.LocalTvPosterWallTone
import me.him188.ani.app.ui.foundation.tv.TV_NAV_LOCK_MILLIS
import me.him188.ani.app.ui.foundation.tv.TvHeroNeighbor
import me.him188.ani.app.ui.foundation.tv.TvHeroNeighbors
import me.him188.ani.app.ui.foundation.tv.TvPosterWallToneSource
import me.him188.ani.app.ui.foundation.tv.TvRailWallSelection
import me.him188.ani.app.ui.foundation.tv.enterWall
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGlassTab
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageCallbacks
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageState
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridWallLayout
import me.him188.ani.app.ui.foundation.tv.nativeview.TvGridPageExtension
import me.him188.ani.app.ui.foundation.tv.rememberTvRailWallSelection
import me.him188.ani.app.ui.foundation.tv.rememberTvScrollActivityReporter
import me.him188.ani.app.ui.foundation.tv.tvGridNeighborsOf
import me.him188.ani.app.ui.foundation.tv.tvPlayKeyShortPress
import me.him188.ani.app.ui.main.TvPosterWallPreviewPage
import me.him188.ani.app.ui.main.TvWallScaleEntry
import me.him188.ani.app.ui.search.LoadErrorCard
import me.him188.ani.app.ui.search.isLoadingFirstPageOrRefreshing
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.math.roundToInt

/**
 * 标签行 + 海报墙的网格页 (追番页、订阅页共用这一套):
 * - 顶部悬浮玻璃标签行 (透明底, 未选中降透明度, 选中高亮), 聚焦即选中, 下面的网格等方向键松开才换 (见 TvRailWallSelection);
 * - 标签行下面直接是选中那一格的原生海报墙 (卡片、hero 内容、空页提示由 [grid] 摆), 各格的网格各记各的位置, 换格时按标签的先后水平滑过;
 * - 卡片上按确定先进 hero 态, hero 态里再按确定进详情页, 按返回回卡片墙; 长按卡片弹菜单, 播放键直接播聚焦的那部 ([onPlay]).
 *
 * 焦点动线: 标签行 ↓ 网格; 网格首行 ↑ 回选中的标签; 行缘左右键换到相邻那一格的同一行; 第一个标签按左进侧边栏.
 *
 * 分工: 本页管标签行、网格送焦框架 ([TvGridFocusState])、新进 / 返回本页的落点、返回键分层、前进导航的转场闸门、hero 的数据源 (聚焦的那张,
 * 按最新列表对回)、等条目离开本格的过渡、加载出错的横幅、海报墙大小、刷新本页; 网格本身接 [TvTabWallScope] 里的接线.
 *
 * @param T 标签 (追番页: 收藏分类; 订阅页: 按更新分的格)
 * @param I 卡片上的条目
 * @param nativeState 原生海报墙在页面这一侧的状态 (hero 态、整屏黑度、各格网格的位置), 页面要按 hero 态改数据时自己先建好
 * @param tabs 标签行上的全部标签, 按显示顺序
 * @param gridTab 网格显示的那一格 (标签行上选中的另记, 见 TvRailWallSelection); 读状态, 不捕获组合时的值
 * @param showGridTab 网格换到这一格
 * @param gridKeyOf 每格在网格页里的 key
 * @param counts 每格有几部 (标签上写, 判断空格); null = 还没读出来
 * @param items 网格显示的那一格的条目
 * @param onOpen 进详情页 (已过转场闸门)
 * @param onPlay 播放键 / 「海报上按确定」选直接播放时 (已过转场闸门)
 * @param onRefresh 动作面板「刷新本页」
 * @param page 页面名 (日志与回到前台的落点)
 * @param heroNeighborOf hero 媒体给详情页预取邻居用 (见 TvHeroNeighbor); null = 不算邻居
 * @param tabOrder 标签顺序可以排 (长按标签、动作面板)
 * @param heroLanding hero 态里焦点不落卡的页面 (订阅页: 订阅详情的按钮): 返回本页、海报墙大小改完时先落卡 (hero 跟上那张), 再送到这里
 * @param hideTabsInHero hero 态里标签行跟着卡片墙淡掉 (订阅页的海报顶到了它的位置); 否则只在点开模糊背景时淡掉
 * @param confirmPlays 「海报上按确定」选直接播放时卡片上按确定直接播; false = 恒先进 hero 态 (订阅页)
 * @param notice 标签行下面的一行说明 (订阅页: 自动下载为什么暂停着): 同标签行一起淡掉, 网格顶线往下让开它; null = 没有
 * @param noticeFocus 说明那一行能按确定时 (订阅页: 去能解决它的那一页) 挂在它上面的焦点: 标签行按下先落它, 它按下进网格、按上回选中的标签;
 *   null = 说明不落焦点, 标签行按下照旧进网格
 * @param heroOnly 只有 hero 态的页面 (单独一页的订阅详情, [nativeState] 建的时候就在 hero 态): 进页照「从别的页返回、恢复 hero 态」那条路走
 *   (落到第一张卡上, 再送到 [heroLanding]), hero 态里按返回叫它 (离开这一页), 不回卡片墙; null = 平常的页面
 */
@Composable
internal fun <T, I : Any> TvTabWallPage(
    nativeState: TvNativeGridPageState,
    tabs: List<T>,
    gridTab: () -> T,
    showGridTab: (T) -> Unit,
    gridKeyOf: (T) -> Int,
    counts: (T) -> Int?,
    label: @Composable (T) -> String,
    items: TvTabWallItems<I>,
    subjectIdOf: (I) -> Int,
    onOpen: (I) -> Unit,
    onPlay: (I) -> Unit,
    onRefresh: () -> Unit,
    page: String,
    wallScalePage: TvPosterWallPreviewPage,
    modifier: Modifier = Modifier,
    heroNeighborOf: ((I) -> TvHeroNeighbor)? = null,
    tabOrder: TvTabWallTabOrder<T>? = null,
    heroLanding: (() -> Unit)? = null,
    hideTabsInHero: Boolean = false,
    confirmPlays: Boolean = true,
    notice: (@Composable () -> Unit)? = null,
    noticeFocus: FocusRequester? = null,
    heroOnly: (() -> Unit)? = null,
    grid: @Composable TvTabWallScope<I>.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    // 效应与按键回调里调用时要读到最新的 (页面传进来的可能捕获了组合时的值)
    val currentTabs by rememberUpdatedState(tabs)
    val currentGridTab by rememberUpdatedState(gridTab)
    val currentShowGridTab by rememberUpdatedState(showGridTab)
    val currentCounts by rememberUpdatedState(counts)
    val currentOnOpen by rememberUpdatedState(onOpen)
    val currentOnPlay by rememberUpdatedState(onPlay)
    val currentOnRefresh by rememberUpdatedState(onRefresh)
    val currentHeroLanding by rememberUpdatedState(heroLanding)

    // 重新进入本页 (从主页其它 tab 切回来) 一律回到"第一次进入"的样子: 落到标签行的第一格 + 网格回顶.
    // 标签是固定的一排, 不看哪格有条目、数据到没到 (按数据定的话数据晚到时落点会跳, 焦点与下面的格对不上).
    // 网格位置不用复位: 原生网格各格的位置存在 TvNativeGridPageState 里, 与 enteredBefore 一样随重新进入丢掉,
    // 网格从顶部排起 —— 与 hero 默认展示的列表第一项对得上.
    //
    // 不复位的话网格显示的那一格 (追番页存在 ViewModel 级、跨页面存活的 UserCollectionsState 里) 带着上次的
    // 值回来, 而本页的焦点簿记随组合销毁清零 —— 进页焦点由焦点系统落在标签行第一个标签上,
    // 选中项与网格内容却还是上次那一格, 二者对不上 (标签的"聚焦即选中"刻意不认系统塞来的
    // 焦点, 见 selectByFocusArmed), 表现为"焦点在最左标签、内容是别的标签、往左直接进侧边栏".
    //
    // 判据用 rememberSaveable 的存活: 主页各 tab 的 AnimatedContent 不带 SaveableStateHolder,
    // 切走本页保存态就丢了 = 重新进入; 而进详情页/播放器时本页随 NavHost 目的地被
    // SaveableStateProvider 保存, 返回时原样回来 —— 那条路要保留上次的那一格与落点
    // (见下方 restoreCardIndex), 不能复位.
    var enteredBefore by rememberSaveable { mutableStateOf(heroOnly != null) }
    val freshEntry = remember { !enteredBefore }
    if (freshEntry && !enteredBefore) {
        enteredBefore = true
        // 写在组合体里而不是效应里: 效应要等一帧, 那一帧会先用上次的那一格渲染一次
        // (标签指示条与网格内容闪一下再跳走)
        val firstTab = tabs.first()
        if (gridTab() != firstTab) showGridTab(firstTab)
    }
    val gridTabKey = gridKeyOf(gridTab())

    // 标签行上选中的那一格与网格显示的那一格分开走: 标签上左右移, 网格等方向键松开才换 (见 TvRailWallSelection).
    // 各格的网格各记各的位置, 换过去不复位
    val selection = rememberTvRailWallSelection(
        wall = { currentGridTab() },
        showOnWall = { tab, _ -> currentShowGridTab(tab) },
    )
    // 统一网格落点协调器 (进页恢复焦点 / 标签行下键 / 跨 tab 行对齐 / 返回回首卡 / 改收藏后的落点共用,
    // 机制见 [TvGridFocusState]; 原生网格经 NativeSendFocusEffect 接请求); 声明在 hero 默认值效应之前, 后者要在解析期间让路
    val focus = rememberTvFocusScope()
    val gridFocus = rememberTvGridFocus(focus)
    // 等条目消失 (改收藏状态让它离开本格) 那段过渡期的隐形焦点驻留点 (理由见 TvFocusTransitAnchor)
    val transitAnchor = remember { FocusRequester() }
    // 焦点当前是否在网格卡片上: 原生网格报卡片获焦置 true, 焦点离开网格 (去 tab/侧边栏) 置 false.
    // 触屏左右滑换格时拿它判断落在哪一行
    var gridRegionFocused by remember { mutableStateOf(false) }

    // 当前格内最后聚焦的卡片下标 (跨导航保存, 返回本页恢复焦点); 切格重置
    var lastFocusedCard by rememberSaveable { mutableIntStateOf(if (heroOnly != null) 0 else -1) }
    // Hero 数据源: 聚焦卡片时记录该条目快照; 展示时再按 subjectId 对回最新列表数据
    // (看完一集返回本页后分页已刷新, 快照里的进度是旧的).
    // 从详情页 / 播放器返回 (本页重新组合) 时先是要恢复焦点的那张 (焦点马上落回它): 不等原生网格建好、焦点落到卡上报回来 ——
    // 那段 hero 空着, 订阅详情只有空架子 (没有标题与列表、播放键写尚未开播), 背景图与落到按钮的焦点都跟着晚
    var heroItem by remember { mutableStateOf(lastFocusedCard.takeIf { it >= 0 }?.let { items.peek(it) }) }
    // 聚焦卡的邻居 (subjectId -> 邻居), 在 onCardFocused 里按网格几何算好; 记 subjectId 是为了
    // 默认 hero (列表第一项, 没被聚焦过) 时不错用上一次聚焦位置的邻居
    var heroNeighbors by remember { mutableStateOf<Pair<Int, TvHeroNeighbors>?>(null) }
    // 进页恢复期间的闸门: 这段时间不许设默认 hero。组合那刻武装, 由下方进页恢复效应
    // (LaunchedEffect(Unit)) 的两个分支清掉 —— 恢复分支等落点有结果后清, 新进页分支立即清。
    //
    // 为什么 `!gridFocus.switching` 不够: 它只覆盖"落点已派出"之后。而从详情页返回时本页是**新
    // 组合**的 —— heroItem 归零、列表数据又已在分页缓存里立刻可用, 于是"组合 → 派出落点"那一小段
    // 里 switching 还是 false, 默认 hero 当场被设成列表第一项: 用户看到返回瞬间先闪一下第一张卡
    // 的 backdrop 与信息块, 随后才跳回真正聚焦的那张 (2026-08-23 实测, 与 issue #2 三段接力里
    // 漏掉的那段同源 —— 都是"数据已到但焦点请求还没派出"这个缝)。
    var heroDefaultBlockedByRestore by remember { mutableStateOf(true) }
    // 刚进页 / 切 tab 后还没聚焦过卡片: 默认展示当前列表第一项. 切 tab 数据加载期间保留
    // 旧 hero (hero 态的背景图与文字不闪没, 新信息到了再换入); 确认新 tab 为空才清掉.
    // 落点解析期间不设默认 (否则先闪一下第一张卡的状态): 目标卡聚焦后由 onCardFocused
    // 设置 hero; 解析结束 (gridTarget 清空) 后本效应重跑, 只兜底解析失败的情况.
    // 观察值收进 snapshotFlow, 不当 effect key: pending 每次落点请求 设置→清除 变两次,
    // itemCount/加载态也是热读, 当 key 会让页面 body 作用域每键重组 (见 TvGridFocusState.SendFocusEffect)
    LaunchedEffect(gridTabKey, items) {
        snapshotFlow {
            Triple(
                items.count > 0,
                items.loading,
                !gridFocus.switching && !heroDefaultBlockedByRestore,
            )
        }.collect { (hasItems, loadingFirstPage, pendingIdle) ->
            val cur = heroItem
            if (hasItems) {
                // 仅当当前 hero 不属于本 tab 列表时设默认, 不抢用户已聚焦的卡
                val curInList = cur != null && items.loaded.any { subjectIdOf(it) == subjectIdOf(cur) }
                if (pendingIdle && !curInList) {
                    heroItem = items.peek(0)
                }
            } else if (!loadingFirstPage) {
                heroItem = null
            }
        }
    }
    // 状态化 (derivedStateOf) 而非普通局部值: 页面里 LaunchedEffect 的 snapshotFlow 要能观察到变化
    val heroInfo by remember(items) {
        derivedStateOf {
            heroItem?.let { snapshot ->
                items.loaded.firstOrNull { subjectIdOf(it) == subjectIdOf(snapshot) } ?: snapshot
            }
        }
    }

    // 前进导航的转场闸门 (与探索页同款, 见 TvExplorationPage 里那段长注释): 导航发出之后本页
    // 还要在转场动画里活一小会儿, 期间它**仍在组合、仍在收按键**. 不锁的话再按一次确认键 -> 连进两层,
    // 返回要按两下. (转场里按返回原先会被本页或主壳的 BackHandler 吃掉 —— 2026-08-22 真机: 详情页退出后
    // 落在探索页顶部 / 弹出侧边栏; 现在不在栈顶的页面返回处理一律不生效, 见 BackHandler, 这里不必再吞)
    // 定时解锁而非永不解锁: 本页正常随导航退出组合, remember 一并丢弃; 万一没退出 (导航被拒)
    // 也能自愈. 进去马上又退回来 (本页还没被移出组合) 时回到栈顶就解锁
    var navLocked by remember { mutableStateOf(false) }
    val pageForeground = LocalPageIsForeground.current
    LaunchedEffect(pageForeground) {
        snapshotFlow { pageForeground.value }.collect { if (it) navLocked = false }
    }
    fun lockNavigationForTransition() {
        navLocked = true
        scope.launch {
            delay(TV_NAV_LOCK_MILLIS)
            navLocked = false
        }
    }
    val open: (I) -> Unit = { item ->
        if (!navLocked) {
            lockNavigationForTransition()
            currentOnOpen(item)
        }
    }
    val play: (I) -> Unit = { item ->
        if (!navLocked) {
            lockNavigationForTransition()
            currentOnPlay(item)
        }
    }

    // 标签行: 原生玻璃标签栏, 挂在原生网格页上 (见 TvNativeTabBarExtension). 签与网格在同一个原生根里, 首行按上回签、签上按下进网格
    // 都在原生里走; 选中哪一格、按下进哪里、长按做什么还由本页定 (下面的回调). 签的字与数字、选中推给它
    val tabBar = rememberTvTabWallTabRow()
    val tabExtensions = tabBar.wallExtensions
    val tabLabels = tabs.map { label(it) }
    // 组合当帧就推进去 (签那一排得在焦点进页之前建出来, 不然焦点先落到卡上); 之后数字与选中变了由下面的效应推
    SideEffect {
        val details = currentTabs.map { currentCounts(it)?.toString() }
        tabBar.setTabs(
            tabLabels.mapIndexed { i, text -> TvNativeGlassTab(id = i.toString(), label = text, detail = details.getOrNull(i)) },
            currentTabs.indexOf(selection.selected),
        )
    }
    LaunchedEffect(tabBar, tabs, tabLabels) {
        snapshotFlow { currentTabs.map { currentCounts(it)?.toString() } to currentTabs.indexOf(selection.selected) }
            .collect { (details, selected) ->
                val glassTabs = tabLabels.mapIndexed { i, text -> TvNativeGlassTab(id = i.toString(), label = text, detail = details.getOrNull(i)) }
                tabBar.setTabs(glassTabs, selected)
            }
    }
    // 标签行上选中的标签在显示顺序里的下标. 用函数而非捕获值: 效应/按键回调里调用时要读到最新选中项
    val selectedTabIndex: () -> Int = { currentTabs.indexOf(selection.selected) }
    // 当前持有焦点的标签下标 (按显示顺序); -1 = 焦点不在标签行上
    var focusedTabIndex by remember { mutableIntStateOf(-1) }
    // 聚焦当前选中的 tab (签还没排出来时它记下, 排好再给)
    val focusSelectedTab: () -> Boolean = {
        val index = selectedTabIndex()
        index >= 0 && tabBar.focusTab(index)
    }
    // 列表加载出错 (如未登录) 时的错误横幅: 挂请求器让 tab 下键能落到横幅里的按钮 (登录/重试)
    val errorCardFocusRequester = remember { FocusRequester() }
    // 空页上的按钮 (订阅页一部没订时的「开始使用」, 见 TvTabWallScope.emptyAction): 没有卡、也没有错误横幅时 tab 下键落到它
    val emptyActionFocusRequester = remember { FocusRequester() }
    // 错误横幅的高度 (含上间距): 原生网格的顶线跟着它往下让
    var errorCardHeightPx by remember { mutableIntStateOf(0) }
    // 页面那一行说明 (notice) 的高度 (含上间距): 同样让开
    var noticeHeightPx by remember { mutableIntStateOf(0) }
    // 刚被改掉、正等着离开本格的条目 (见下方等待效应); null = 没有
    var awaitingRemovalSubjectId by remember { mutableStateOf<Int?>(null) }
    var prevGridKey by rememberSaveable { mutableIntStateOf(gridTabKey) }
    if (prevGridKey != gridTabKey) {
        prevGridKey = gridTabKey
        lastFocusedCard = -1
        // 用户自己切了 tab: 旧 tab 的卡去哪已无关紧要, 别让等待效应在新 tab 里安排落点
        awaitingRemovalSubjectId = null
    }
    // 回到第 [index] 张卡. hero 态里焦点不落卡的页面 (见 heroLanding): 先落到卡上 (hero 跟上那张), 落定了再送过去
    val focusCard: (index: Int) -> Unit = { index ->
        gridFocus.focusItem(index)
        val land = currentHeroLanding
        if (land != null && nativeState.heroActive) {
            scope.launch {
                snapshotFlow { gridFocus.switching }.first { !it }
                nativeState.surface?.postToView { if (nativeState.heroActive) land() }
            }
        }
    }
    // 进入本页要恢复的目标卡片下标 (进页那一刻的快照; -1 = 聚焦选中 tab)
    val restoreCardIndex = remember { lastFocusedCard }
    // 新进本页落在选中的签上: 组合当帧就记到签栏上 —— 焦点从外面进原生网格页时网格先照它给签 (见 TvNativeTabBarExtension.onEntryFocus),
    // 不先落到第一张卡上再跳上来. 下面进页的效应照常再送一次 (签已经挂上时当场就给)
    val entryFocusRegistered = remember { booleanArrayOf(false) }
    SideEffect {
        if (restoreCardIndex < 0 && !entryFocusRegistered[0]) {
            entryFocusRegistered[0] = true
            focusSelectedTab()
        }
    }
    // 恢复期间抑制标签的"聚焦即选中": 返回本页瞬间系统会把默认焦点塞给第一个可聚焦元素
    // (第一个 tab 标签), 若不抑制, 其"聚焦即选中"会把选中 tab 改掉, 恢复目标卡随之落进错误的 tab
    var restorePending by remember { mutableStateOf(restoreCardIndex >= 0) }
    LaunchedEffect(Unit) {
        // 初始焦点: 返回本页恢复此前卡片; 新进页把请求登记到选中 tab 锚点.
        // 系统先把焦点塞给首标签时会触发 fallback 事件, Resolver 随即重送到真正选中项.
        if (restoreCardIndex >= 0) {
            focusCard(restoreCardIndex)
            // 送焦有结果 (送达 / 用户接手 / 判空取消) 才放开 tab 的"聚焦即选中" —— 快照事件,
            // 不再空转 120 轮. 无超时是刻意的, 出口见 TvGridFocusState 文件头
            snapshotFlow { gridFocus.switching }.first { !it }
            restorePending = false
            // 落点有结果 (送达 / 用户接手 / 判空取消) 才放开默认 hero: 送达时 hero 已由
            // onCardFocused 设成正确那张, 这里放开只是为了兜住"恢复失败"的情形
            heroDefaultBlockedByRestore = false
        } else {
            focusSelectedTab()
            heroDefaultBlockedByRestore = false // 新进页没有要恢复的卡, 默认 hero 该照常出
        }
    }

    // 从详情页/播放器返回本页时重新落点.
    //
    // 不能只靠上面那个 LaunchedEffect(Unit): 本页作为主页的一个 tab, 快速返回时整棵子树可能
    // 一直没被销毁 (TV 用 crossfade 过渡), 该效应不会再跑; 而网格项在离开期间被销毁, 焦点随之
    // 悬空 —— 表现为返回后看不到焦点圈, 按下键才落到首卡. 判据与组合是否存活无关, 因此用
    // OnReturnToForeground: 每次重新回到栈顶 (首次进页面除外, 那次由上面的效应处理) 补一次落点.
    //
    // **原先读的是页面 lifecycle 的 RESUMED**, Nav3 里被盖住的条目一直是 RESUMED, 那条路一个
    // 事件都不发了 (2026-08-22 改), 见 LocalPageIsForeground 的文档.
    OnReturnToForeground(page) {
        val card = lastFocusedCard
        if (card >= 0) focusCard(card) else focusSelectedTab()
    }

    // 焦点卡因改动 (改收藏状态、取消订阅) 离开本格: 等它真的从列表里消失, 再安排落点.
    //
    // 不能在点下拉菜单那一刻就 request: 改动要一次网络往返, 那时卡还在, 落点解析第一帧就会
    // 把焦点聚焦回原卡并判定"到位"结束; 等卡真消失时已无人接管, 焦点悬空 —— Compose 会
    // clearFocus 整棵树并做一次初始焦点分配 (见 FocusTargetNode.onReset/onDetach, 源码明确
    // **不**把焦点交给焦点祖先, 那只是注释里的将来打算), 落点是遍历顺序第一个可聚焦元素 =
    // 第一个 tab 标签; 而标签的"聚焦即选中"刻意不认系统塞来的焦点 (见 selectByFocusArmed),
    // 于是高亮停在第一个标签而指示条还留在当前 tab 上.
    //
    // 一次 request 覆盖两种结局, 由 [TvGridFocusState] 与下方的判空取消 (TvTabWallEmptyCancel) 一起分岔:
    // 本格还有卡 -> 夹到相邻下标 (焦点留在原位置); 整格空了 -> 请求被取消, 隐形锚点的 onStranded 回到选中标签.
    LaunchedEffect(awaitingRemovalSubjectId) {
        val subjectId = awaitingRemovalSubjectId ?: return@LaunchedEffect
        // 超时兜底: 请求成功但列表迟迟不刷新时也要收尾, 否则隐形锚点一直可聚焦, 焦点就停在
        // 那个不可见节点上 (方向键还能走, 但看不到焦点圈)
        withTimeoutOrNull(TV_TAB_WALL_AWAIT_REMOVAL_TIMEOUT_MILLIS) {
            snapshotFlow { items.loaded.none { subjectIdOf(it) == subjectId } }
                .first { it }
        }
        awaitingRemovalSubjectId = null
        gridFocus.focusItem(lastFocusedCard.coerceAtLeast(0))
    }

    // 网格通用返回规则: 不在首卡时按返回先回网格第一张卡 (借统一落点解析, 原生网格远跳回去,
    // 见下方 wallFarJump). 已在首卡时不启用, 返回交给上层 (回探索页).
    // derivedStateOf: 焦点下标每移一格都变, 直接读会让整页每格重组, 收窄成布尔
    var gridHasFocus by remember { mutableStateOf(false) }
    // **不能只看 gridHasFocus**: 从详情页/播放器返回本页时它要等分页数据到达 → 原生网格排到目标卡 →
    // 聚焦到位才变 true. 这段窗口里本处判 false, 返回键就被放行到上层, 用户明明停在网格深处却**一步弹回探索页**
    // (与 issue #2 同一个根因). 三段接力覆盖整个恢复过程:
    //   组合 → 派出落点: restorePending (上方进页恢复的现成标志, 组合那刻就是 true)
    //   派出 → 焦点落位: gridFocus.switching
    //   落位之后:       gridHasFocus
    val backToFirstCard by remember {
        derivedStateOf {
            val gridEngaged = gridHasFocus || gridFocus.switching || restorePending
            gridEngaged && lastFocusedCard > 0
        }
    }
    val nativeScrollReporter = rememberTvScrollActivityReporter()
    val railEnter = LocalTvRailEnter.current

    // 返回键回首卡是远跳: 这一发送焦前的滚动走 Apple TV 那条 spring, 一路滚上去 (原生网格按它选滚法), 别的送焦照旧
    // 瞬时对齐. 只在处理按键 / 协程里读写; 首卡本来就在屏上 (不用滚) 时这一发收尾就清掉
    var wallFarJump by remember { mutableStateOf(false) }
    LaunchedEffect(gridFocus) {
        snapshotFlow { gridFocus.switching }.collect { if (!it) wallFarJump = false }
    }
    BackHandler(enabled = !navLocked && backToFirstCard) {
        // 回首卡还在滚又按了返回 (多半是嫌慢): 当场落到首卡, 同途中按方向键
        if (nativeState.surface?.landFarJump() == true) return@BackHandler
        wallFarJump = true
        gridFocus.focusItem(0)
    }

    // 动作面板「刷新本页」
    TvPageRefreshHandler { currentOnRefresh() }
    // 动作面板里的「海报墙大小」: 盖在本页上开编辑窗口. 值变了原生网格按新尺寸重建 (TvNativeHost 的 rebuildKey), 打开前焦点在网格上的话回到那张卡
    val wallRefocusPending = TvWallScaleEntry(
        page = wallScalePage,
        wallHasFocus = { nativeState.surface?.hasFocus() == true },
        beforeOpen = { nativeState.capture() },
        refocus = { focusCard(lastFocusedCard.coerceAtLeast(0)) },
    )
    // 标签顺序: 长按一个标签 (焦点落在那个标签上进去) 或动作面板里的「自定义标签顺序」, 都开盖在本页上的排序窗口.
    // 排完焦点跟着那一格走: 标签是按位置排的节点, 新顺序落到这排标签上之后, 持焦的那个节点上已经是别的格 ——
    // 打开前焦点在标签上的话, 显式交回选中的那个 (聚焦即选中, 长按的那个就是它)
    var tabRefocusPending by remember { mutableStateOf(false) }
    LaunchedEffect(tabs) {
        if (tabRefocusPending) {
            tabRefocusPending = false
            focusSelectedTab()
        }
    }
    val onTabOrderClosed: () -> (changed: Boolean) -> Unit = {
        val tabFocused = focusedTabIndex >= 0
        { changed -> if (changed && tabFocused) tabRefocusPending = true }
    }
    if (tabOrder != null) {
        TvPageAdjustActions(
            TvPageAdjustAction(Icons.Rounded.SwapHoriz, tabOrder.title) { tabOrder.openFromPanel(onTabOrderClosed()) },
        )
    }
    // hero 态 (见 TvNativeGridPageState): 卡片上按确定先切到 hero 态, 再按确定才放大进详情页 (从详情页返回仍停在 hero 态); 按返回变回卡片墙.
    // 排在网格返回规则 (回首卡) 之后登记, 优先级更高: hero 态里按返回先回卡片墙. 网格页自己的 (点开途中按返回倒放) 登记在后, 更优先
    val currentHeroOnly by rememberUpdatedState(heroOnly)
    fun heroBack() {
        val leave = currentHeroOnly
        when {
            // 只有 hero 态的一页: 海报、信息、列表先淡没 (留着模糊背景) 再离开, 背后的页面从背景上淡回来
            leave != null -> nativeState.surface?.fadeOutHeroContent(leave) ?: leave()
            else -> nativeState.exitHero()
        }
    }
    BackHandler(enabled = nativeState.heroActive) { heroBack() }
    // 触屏没有返回键: 订阅页的订阅详情在侧边栏左上角给「返回」(只有 hero 态的一页自己在左上角摆, 见下方根上)
    TvShellBackEffect(enabled = nativeState.heroActive && heroOnly == null && heroLanding != null) { heroBack() }
    val playKeyModifier = tvPlayKeyShortPress(
        onPlay = {
            val info = lastFocusedCard.takeIf { it >= 0 }?.let { items.peek(it) }
            if (info != null) {
                play(info)
                true
            } else {
                false
            }
        },
    )

    // 从外面进来时改送 hero 的按钮 (见下方根上的 onEnter), 送出去到焦点进了本页之间为 true: 那一下送焦也要进本页, 放行
    var heroEnterLanding by remember { mutableStateOf(false) }
    Box(
        modifier.fillMaxSize()
            // 方向/确认键即取消在途送焦; 全页只在这一处上报
            .tvFocusNavSignal(focus)
            .then(playKeyModifier)
            .onFocusChanged { if (it.hasFocus) heroEnterLanding = false }
            // hero 态里焦点不落卡的页面 (heroLanding, 订阅详情): 从外面进来 (侧边栏按右回内容区) 时落到 hero 的按钮;
            // 默认进组会落到第一个可聚焦的, 是 hero 态里淡掉的标签行. 页面自己的送焦 (进页恢复、返回本页落卡) 在途时、视图还没建好时放行
            .focusProperties {
                onEnter = {
                    val land = currentHeroLanding
                    val surface = nativeState.surface
                    if (land != null && surface != null && !heroEnterLanding && nativeState.heroActive && !gridFocus.switching && !restorePending) {
                        cancelFocusChange()
                        heroEnterLanding = true
                        surface.postToView { if (nativeState.heroActive) land() else heroEnterLanding = false }
                    }
                }
            }
            .focusGroup(),
    ) {
        // 整屏底色 (主壳画, 见 TvPosterWallTone): 深色主题下 hero 态近黑, 卡片墙深灰. 黑度由原生视图逐帧写进来
        // (见 TvNativeGridPageState.tone)
        TvPosterWallToneSource(LocalTvPosterWallTone.current) { nativeState.tone }
        // 标签行下面那行说明与错误横幅 (有的话) 的高度, 网格顶线往下让开它们
        val wallLayout = tvCollectionWallLayout(
            errorTopPx = (if (notice != null) noticeHeightPx else 0) + if (items.error != null) errorCardHeightPx else 0,
        )
        // hero 态里往左右 (−1 / +1) 换格时落到哪一格: 那一边下一个有条目的格 (空的格里没有 hero 可显示, 跳过); 那一边没有了 null
        fun heroTabTarget(direction: Int): T? {
            val tabsNow = currentTabs
            val start = tabsNow.indexOf(currentGridTab())
            return generateSequence(start + direction) { it + direction }
                .takeWhile { start >= 0 && it in tabsNow.indices }
                .map { tabsNow[it] }
                .firstOrNull { (currentCounts(it) ?: 0) > 0 }
        }

        // 墙不动的 hero 态里翻过了这一格的头 (订阅页的订阅详情): 换到 [heroTabTarget], 落在它的最后一张 (往左) / 第一张 (往右).
        // 墙看不见, 背后跟着换 (原生网格页先记下要落的那张, 见 TvNativeGridPageView.flipHeroTo); 标签行上的选中跟着走, 回到卡片墙时对得上
        fun flipHeroTab(direction: Int): Boolean {
            val target = heroTabTarget(direction) ?: return false
            val index = if (direction > 0) 0 else (currentCounts(target) ?: 1) - 1
            if (nativeState.surface?.flipHeroTo(gridKeyOf(target), index) != true) return false
            selection.select(target, fromRail = false)
            return true
        }

        val callbacks = TvNativeGridPageCallbacks<I>(
            onCardFocused = { index, info ->
                info?.let {
                    heroItem = it
                    // 邻居按网格几何算 (见 tvGridNeighborsOf): 卡片墙上不画背景图, hero 流水线也要拿它们给详情页预取.
                    // 剧照偏好按每个邻居自己的状态定 (见 TvHeroNeighbor)
                    if (heroNeighborOf != null) {
                        heroNeighbors = subjectIdOf(it) to tvGridNeighborsOf(index, wallLayout.columns) { i ->
                            if (i in 0 until items.count) items.peek(i)?.let(heroNeighborOf) else null
                        }
                    }
                }
                lastFocusedCard = index
                gridRegionFocused = true
            },
            onCardClick = { _, info -> open(info) },
            onCardPlay = if (confirmPlays) ({ _: Int, info: I -> play(info) }) else null,
            onTopRowUp = { focusSelectedTab() },
            // 这一格最后一张在菜单 / 确认弹窗开着时没了 (取消订阅、关了新作通知): 焦点悬空, 落回选中的标签
            onFocusedGridEmptied = { focusSelectedTab() },
            onRowEdge = { direction, row ->
                // 行缘换标签 (当场换): 行末按右 → 右边标签同一行行首, 行首按左对称
                val index = currentTabs.indexOf(currentGridTab())
                when {
                    direction > 0 -> {
                        if (index in 0..<currentTabs.size - 1) {
                            gridFocus.focusRowEdge(row, direction = 1)
                            selection.select(currentTabs[index + 1], fromRail = false)
                        }
                        true
                    }

                    index > 0 -> {
                        gridFocus.focusRowEdge(row, direction = -1)
                        selection.select(currentTabs[index - 1], fromRail = false)
                        true
                    }

                    else -> {
                        railEnter?.requestFocus()
                        true
                    }
                }
            },
            // 触屏左右滑换标签: 落点同行缘按左右 (新标签同一行的行缘), 只是两头不往外走 (第一个标签往右滑不进侧边栏).
            // hero 态里跳过空的格 (见 heroTabTarget); 墙不动的 hero 态 (订阅详情) 里左右滑先由原生页换上一部 / 下一部, 翻过这一格的头才到这里,
            // 同遥控器在列表里翻过头 (flipHeroTab), 海报与内容跟着换
            onSwipe = { delta ->
                if (!nativeState.heroActive) {
                    val index = currentTabs.indexOf(currentGridTab())
                    val target = index + delta
                    if (index >= 0 && target in currentTabs.indices) {
                        val row = if (gridRegionFocused && lastFocusedCard >= 0) lastFocusedCard / wallLayout.columns else 0
                        gridFocus.focusRowEdge(row, direction = delta)
                        selection.select(currentTabs[target], fromRail = false)
                    }
                } else if (!flipHeroTab(delta)) {
                    heroTabTarget(delta)?.let { target ->
                        val row = if (lastFocusedCard >= 0) lastFocusedCard / wallLayout.columns else 0
                        gridFocus.focusRowEdge(row, direction = delta)
                        selection.select(target, fromRail = false)
                    }
                }
            },
            onGridFocusChanged = { has ->
                gridHasFocus = has
                if (!has) gridRegionFocused = false
            },
            onScrollingChanged = { nativeScrollReporter?.setScrolling(it) },
            // 墙不动的 hero 态 (订阅详情) 里点标题、空白处: 同返回
            onHeroDismissTap = { heroBack() },
        )
        TvTabWallScope(
            nativeState = nativeState,
            gridFocus = gridFocus,
            wallLayout = wallLayout,
            gridKey = gridTabKey,
            slideDirection = { from, to ->
                val order: (Int) -> Int = { key -> currentTabs.indexOfFirst { gridKeyOf(it) == key } }
                if (order(to) > order(from)) 1 else -1
            },
            hero = { heroInfo },
            heroNeighbors = { subjectId -> heroNeighbors?.takeIf { it.first == subjectId }?.second ?: TvHeroNeighbors() },
            callbacks = callbacks,
            farJump = { wallFarJump },
            onFarJumpConsumed = { wallFarJump = false },
            extensions = tabExtensions,
            // 返回本页恢复的那张 (见上方进页恢复) / 海报墙大小改完按新尺寸重建时焦点要回的那张: 建网格时就按住聚焦态
            landingIndex = if (wallRefocusPending) lastFocusedCard else restoreCardIndex,
            lastFocusedCard = { lastFocusedCard },
            open = open,
            play = play,
            focusItem = { gridFocus.focusItem(it) },
            focusSelectedTab = focusSelectedTab,
            // 按上键显式送回选中 tab (同错误横幅: 跨层级的方向搜索不可靠)
            emptyAction = Modifier.focusRequester(emptyActionFocusRequester).onPreviewKeyEvent { event ->
                event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp && focusSelectedTab()
            },
            awaitRemoval = { subjectId ->
                // 改动之后条目会离开本格, 焦点此刻正在它的卡片上 (菜单是长按它弹出的). 先把焦点钉到隐形锚点躲开即将到来的销毁,
                // 再登记等待条目消失 —— 落点由上方的等待效应安排. 直接留在卡上等销毁的话焦点会悬空并被系统重分配到第一个 tab 标签
                awaitingRemovalSubjectId = subjectId
                runCatching { transitAnchor.requestFocus() }
            },
            removalFailed = { subjectId ->
                // 没改成, 条目不会离开列表: 立刻收尾并把焦点送回原卡, 否则等待效应要空等到超时, 期间焦点停在不可见锚点上
                if (awaitingRemovalSubjectId == subjectId) {
                    awaitingRemovalSubjectId = null
                    gridFocus.focusItem(lastFocusedCard.coerceAtLeast(0))
                }
            },
            flipHeroTab = ::flipHeroTab,
        ).grid()
        TvTabWallEmptyCancel(
            items = items,
            countSaysEmpty = { currentCounts(currentGridTab()) == 0 },
            gridFocus = gridFocus,
        )

        // 进网格 (见 enterWall): 标签上还在等方向键松开的选择当场换上; 上到标签行再下来回到刚才看的那一行, 换过 tab
        // (切 tab 时 lastFocusedCard 重置成 -1) 从第一行进; 没有卡时退到错误横幅 (登录/重试按钮), 没有横幅时到空页上的按钮 (有的话)
        fun enterWall(): Boolean =
            selection.enterWall(
                gridFocus = gridFocus,
                wall = nativeState,
                visitedWall = { lastFocusedCard >= 0 },
                hasCards = { switched ->
                    if (switched) {
                        // 刚换上的那份下一帧才排出来: 按计数判断, 计数没到当有 (送焦等数据, 空了由判空取消)
                        currentCounts(selection.selected) != 0
                    } else {
                        nativeState.surface?.firstIndexBelowTopLine() != null
                    }
                },
                onNoCards = {
                    runCatching { (if (items.error != null) errorCardFocusRequester else emptyActionFocusRequester).requestFocus() }
                },
            )

        // 签栏的回调: 左右移 = 聚焦即选中 (跨 tab 落点解析期间与进页恢复焦点期间不改选中), 确定 = 当场换, 长按去排序窗口,
        // 下键先落能按确定的说明 (订阅页: 自动下载暂停着), 落不上进网格; 第一个签按左进侧边栏
        tabBar.longClickable = tabOrder != null
        tabBar.hideInHero = hideTabsInHero
        tabBar.callbacks = object : TvTabWallTabRowCallbacks {
            override fun onMoved(index: Int) {
                val tab = currentTabs.getOrNull(index) ?: return
                if (!gridFocus.switching && !restorePending) selection.moveTo(tab)
            }

            override fun onClick(index: Int) {
                val tab = currentTabs.getOrNull(index) ?: return
                if (!gridFocus.switching && !restorePending) selection.select(tab, fromRail = true)
            }

            override fun onLongClick(index: Int) {
                val tab = currentTabs.getOrNull(index) ?: return
                tabOrder?.openFromTab(tab, onTabOrderClosed())
            }

            override fun onDown() {
                if (notice != null && noticeFocus != null && runCatching { noticeFocus.requestFocus() }.getOrDefault(false)) return
                enterWall()
            }

            override fun onExitLeft() {
                railEnter?.requestFocus()
            }

            override fun onFocusChanged(index: Int) {
                focusedTabIndex = index
                // 返回页首帧还压在详情页退场层后面时, 网格锚点虽已附着却会拒绝送焦; 签拿到焦点是「页面已可聚焦」的真实事件, 以它重试原目标
                if (index >= 0) focus.notifyFocusFallbackSettled()
            }
        }

        // 页面从屏幕左缘铺起 (侧边栏盖在上面, 见 TvMainScreenLayout), 左边让开侧边栏
        Column(
            Modifier.fillMaxSize()
                .padding(start = tvRailInset() + TV_COLLECTION_START_PAD, top = TV_COLLECTION_TOP_PAD),
        ) {
            // 悬浮标签 (玻璃胶囊浮于卡片上), 靠左: 居中会压住 hero 背景图, 左边的标题上方也会空出一块. 签那一排是原生的 (挂在网格页上,
            // 见上方 tabBar): 这里留一块同高的空, 把位置告诉它
            Box(
                Modifier.height(TV_COLLECTION_TAB_ROW_HEIGHT).fillMaxWidth().onGloballyPositioned { coordinates ->
                    val position = coordinates.positionInWindow()
                    tabBar.setAnchor(position.x.roundToInt(), position.y.roundToInt())
                },
            ) {
                // 签画在网格页上的 (安卓原生) 这里是空的; 别的端在这块里画 (见 TvTabWallTabRow.Content)
                tabBar.Content { 1f - if (hideTabsInHero) nativeState.heroAbove else nativeState.wallFade }
            }

            // 过渡期的隐形焦点驻留点 (条目离开本格时焦点先躲到这里,
            // 机制与摆放位置的讲究见 [TvFocusTransitAnchor]; 与时间表换天共用同一实现).
            // extraCanFocus: 等条目消失那条路径上没有挂起的落点请求 (要等条目真的从列表消失才发),
            // 锚点得靠这个条件保持可聚焦
            TvFocusTransitAnchor(
                requester = transitAnchor,
                switching = { gridFocus.switching },
                // 驻留期间的按键被锚点吞掉, 不算用户接管 (否则在途送焦被取消, 焦点落回标签行)
                scope = focus,
                extraCanFocus = { awaitingRemovalSubjectId != null },
                // 在途请求被取消 / 等条目消失结束: 焦点还在锚点上而锚点即将不可聚焦, 补落点到选中标签
                onStranded = { focusSelectedTab() },
            )

            // 页面的一行说明, 在标签行下面, 同标签行一起淡掉. 能按确定的 (noticeFocus) 按下进网格、按上回选中的标签; 别的不落焦点
            if (notice != null) {
                Box(
                    Modifier.onSizeChanged { noticeHeightPx = it.height }
                        .padding(top = TV_COLLECTION_NOTICE_TOP_GAP, end = tvPageEndPad())
                        .graphicsLayer { alpha = 1f - if (hideTabsInHero) nativeState.heroAbove else nativeState.wallFade }
                        .then(
                            if (noticeFocus == null) Modifier else Modifier.onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (event.key) {
                                    Key.DirectionDown -> enterWall()
                                    Key.DirectionUp -> focusSelectedTab()
                                    // 左右不出这一行
                                    Key.DirectionLeft, Key.DirectionRight -> true
                                    else -> false
                                }
                            },
                        ),
                ) {
                    notice()
                }
            }

            // 列表加载出错时的错误横幅, 在标签行下面
            val error = items.error
            if (error != null) {
                LoadErrorCard(
                    error,
                    onRetry = { items.retry() },
                    // 原生网格的顶线按它的高度往下让 (见 tvCollectionWallLayout)
                    Modifier.onSizeChanged { errorCardHeightPx = it.height }
                        .padding(top = TV_COLLECTION_HERO_TO_GRID_GAP, end = tvPageEndPad())
                        // 请求器挂在卡片容器上, requestFocus 委托给子树第一个焦点目标 (登录/重试按钮);
                        // 按上键显式送回选中 tab (跨层级的方向搜索不可靠)
                        .focusRequester(errorCardFocusRequester)
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                                focusSelectedTab()
                            } else {
                                false
                            }
                        },
                )
            }
        }
        // 只有 hero 态的一页 (单独一页的订阅详情, 没有侧边栏) 在触屏上自己在左上角摆「返回」
        if (heroOnly != null && LocalTvTouchInputEnabled.current) TvTouchBackButton(::heroBack)
    }
}

/**
 * [TvTabWallPage] 交给网格那一块 ([TvTabWallPage] 的 grid) 的接线: 网格页 ([nativeState] / [gridFocus] / [wallLayout] / [gridKey] /
 * [slideDirection] / [callbacks] / [farJump] / [landingIndex] 原样交给 TvNativeGridPageHost) 与页面这一侧的动作.
 *
 * @property hero hero 该显示的那部 (聚焦的那张, 按最新列表对回; 没聚焦过是列表第一项). 收 provider: 在组合体里读会让那一块每换一格重组
 * @property heroNeighbors hero 那部的邻居 (给 hero 媒体流水线预取)
 * @property lastFocusedCard 当前格内最后聚焦的卡片下标 (-1 = 没有)
 * @property open 进详情页 (过转场闸门)
 * @property play 播放 (过转场闸门)
 * @property awaitRemoval 卡片菜单里的改动会让这部离开本格: 焦点先躲开, 等它消失再落到相邻那张 (整格空了回选中的标签)
 * @property removalFailed 那次改动没成: 焦点送回原卡
 * @property flipHeroTab 墙不动的 hero 态里左右翻 (−1 / +1) 过了这一格的头: 换到那一边下一个有条目的格 (背后跟着换); 那一边没有了 false
 * @property emptyAction 空页上的按钮挂上它 (订阅页一部没订时的「开始使用」): 标签行往下没有卡、也没有错误横幅时落到它, 按上回选中的标签
 */
internal class TvTabWallScope<I : Any>(
    val nativeState: TvNativeGridPageState,
    val gridFocus: TvGridFocusState,
    val wallLayout: TvNativeGridWallLayout,
    val gridKey: Int,
    val slideDirection: (from: Int, to: Int) -> Int,
    val hero: () -> I?,
    val heroNeighbors: (subjectId: Int) -> TvHeroNeighbors,
    val callbacks: TvNativeGridPageCallbacks<I>,
    val farJump: () -> Boolean,
    val onFarJumpConsumed: () -> Unit,
    val landingIndex: Int,
    val lastFocusedCard: () -> Int,
    val open: (I) -> Unit,
    val play: (I) -> Unit,
    val focusItem: (index: Int) -> Unit,
    val focusSelectedTab: () -> Boolean,
    val emptyAction: Modifier,
    val awaitRemoval: (subjectId: Int) -> Unit,
    val removalFailed: (subjectId: Int) -> Unit,
    val flipHeroTab: (direction: Int) -> Boolean,
    /** 页面挂在网格页上的原生视图 (标签栏, 见 TvNativeTabBarExtension): 各页建网格时传给 TvNativeGridPageHost */
    val extensions: List<TvGridPageExtension> = emptyList(),
)

/** [TvTabWallPage] 网格显示的那一格的条目 (追番页是收藏分页, 订阅页是现成的列表). 属性都读快照状态, 页面的效应靠它们观察变化. */
@Stable
internal interface TvTabWallItems<I : Any> {
    /** 已经有的条目, 按显示顺序 (分页只含已加载的) */
    val loaded: List<I>

    /** 网格上的卡数 (分页含还没加载的占位) */
    val count: Int

    /** 第一页还在加载 / 刷新 */
    val loading: Boolean

    /** 加载出错 (标签行下面出错误横幅); null = 没有 */
    val error: LoadError?

    fun peek(index: Int): I?

    /** 错误横幅上的「重试」 */
    fun retry()
}

/** 收藏分页 ([items] 本页不收集, 收集者是原生网格的接线) 交给 [TvTabWallPage]. */
internal class TvTabWallPagingItems<I : Any>(private val items: LazyPagingItems<I>) : TvTabWallItems<I> {
    override val loaded: List<I> get() = items.itemSnapshotList.items
    override val count: Int get() = items.itemCount
    override val loading: Boolean get() = items.isLoadingFirstPageOrRefreshing
    override val error: LoadError? get() = LoadError.fromCombinedLoadStates(items.loadState)
    override fun peek(index: Int): I? = runCatching { items.peek(index) }.getOrNull()
    override fun retry() = items.refresh()
}

/** 现成的列表 ([list] 读快照状态; null = 还没读出来) 交给 [TvTabWallPage]: 没有分页, 也不会出错. */
internal class TvTabWallListItems<I : Any>(private val list: () -> List<I>?) : TvTabWallItems<I> {
    override val loaded: List<I> get() = list().orEmpty()
    override val count: Int get() = list()?.size ?: 0
    override val loading: Boolean get() = list() == null
    override val error: LoadError? get() = null
    override fun peek(index: Int): I? = list()?.getOrNull(index)
    override fun retry() {}
}

/**
 * 标签顺序可以排 (追番页): 长按一个标签 ([openFromTab], 焦点落在那个标签上进去) 或动作面板里的 [title] 那一项 ([openFromPanel]), 都开排序窗口;
 * 关掉时报改没改 (onClosed): 改了的话焦点交回选中的标签.
 */
internal class TvTabWallTabOrder<T>(
    val title: String,
    val openFromTab: (tab: T, onClosed: (changed: Boolean) -> Unit) -> Unit,
    val openFromPanel: (onClosed: (changed: Boolean) -> Unit) -> Unit,
)

/** 数据到了但网格显示的那一格是空的, 目标卡永远不会出现: 取消在途的送焦请求. 单独一个小组合: 送焦状态每次请求变两次, 不让整页跟着重组. */
@Composable
private fun TvTabWallEmptyCancel(
    items: TvTabWallItems<*>,
    countSaysEmpty: () -> Boolean,
    gridFocus: TvGridFocusState,
) {
    val empty = countSaysEmpty()
    LaunchedEffect(items.count, items.loading, empty, gridFocus.switching) {
        if (items.count == 0 && (empty || !items.loading) && gridFocus.switching) {
            gridFocus.cancel()
        }
    }
}


/**
 * 等"改动了的条目"从当前格的列表消失的上限 (毫秒). 需覆盖一次网络往返 + 分页刷新;
 * 超时只是收尾兜底 (把焦点从隐形锚点送走), 正常路径远早于此.
 */
private const val TV_TAB_WALL_AWAIT_REMOVAL_TIMEOUT_MILLIS = 5000L

/** 标签行到它下面那行说明 (notice) 的间距 */
private val TV_COLLECTION_NOTICE_TOP_GAP = 8.dp

/**
 * 本页的诊断日志: 只在"焦点被塞到了不该去的地方、由页面自愈改派"时打一条 —— 那是偶发的
 * (系统兜底/焦点重分配挑的时机), 事后只有日志分得清"焦点自己跑了"与"用户按的".
 */
private val tabWallLogger = logger("TvTabWallPage")
