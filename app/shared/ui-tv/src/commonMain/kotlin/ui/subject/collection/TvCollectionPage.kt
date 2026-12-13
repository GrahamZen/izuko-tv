/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.collection

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.models.preference.resolveSavedOrder
import me.him188.ani.app.data.models.subject.ContinueWatchingStatus
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.toNavPlaceholder
import me.him188.ani.app.data.network.BangumiSummaryService
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.data.repository.player.EpisodePlayHistoryRepository
import me.him188.ani.app.data.repository.subject.SetSubjectCollectionTypeOrDeleteUseCase
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.foundation.LoadError
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.tv.prefetchTvTmdbSummary
import me.him188.ani.app.ui.foundation.widgets.selectedSemantics
import me.him188.ani.app.ui.main.TvPosterWallPreviewPage
import me.him188.ani.app.ui.foundation.AniDisplayTier
import me.him188.ani.app.ui.foundation.TvPageAdjustAction
import me.him188.ani.app.ui.foundation.TvPageAdjustActions
import me.him188.ani.app.ui.foundation.TvPageRefreshHandler
import me.him188.ani.app.ui.foundation.consumeHeldConfirmKey
import me.him188.ani.app.ui.foundation.focus.TV_TRANSIT_ANCHOR_SIZE
import me.him188.ani.app.ui.foundation.focus.TvFocusKey
import me.him188.ani.app.ui.foundation.focus.TvFocusRailState
import me.him188.ani.app.ui.foundation.focus.TvFocusScope
import me.him188.ani.app.ui.foundation.focus.TvFocusTransitAnchor
import me.him188.ani.app.ui.foundation.focus.rememberTvFocusRail
import me.him188.ani.app.ui.foundation.focus.rememberTvFocusScope
import me.him188.ani.app.ui.foundation.focus.rememberTvGridFocus
import me.him188.ani.app.ui.foundation.focus.tvFocusMoveRateLimit
import me.him188.ani.app.ui.foundation.focus.tvFocusNavSignal
import me.him188.ani.app.ui.foundation.focus.tvFocusRailItem
import me.him188.ani.app.ui.foundation.focus.tvFocusRailKeys
import me.him188.ani.app.ui.foundation.isAutoRepeat
import me.him188.ani.app.ui.foundation.tvLongPressKey
import me.him188.ani.app.ui.foundation.navigation.BackHandler
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground
import me.him188.ani.app.ui.foundation.navigation.OnReturnToForeground
import me.him188.ani.app.ui.foundation.session.LocalTvRailEnter
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.LocalTvPosterWallTone
import me.him188.ani.app.ui.foundation.tv.TV_BACKDROP_ASPECT_RATIO
import me.him188.ani.app.ui.foundation.tv.TV_CARD_FADE_DISTANCE
import me.him188.ani.app.ui.foundation.tv.TV_CARD_HERO_TUNING
import me.him188.ani.app.ui.foundation.tv.TV_GLASS_TAB_BAR_PADDING
import me.him188.ani.app.ui.foundation.tv.TV_GLASS_TAB_GAP
import me.him188.ani.app.ui.foundation.tv.TV_GLASS_TAB_PADDING_HORIZONTAL
import me.him188.ani.app.ui.foundation.tv.TV_GLASS_TAB_PADDING_VERTICAL
import me.him188.ani.app.ui.foundation.tv.TV_GLASS_TAB_ROW_HEIGHT
import me.him188.ani.app.ui.foundation.tv.TV_GRID_START_BLEED
import me.him188.ani.app.ui.foundation.tv.TV_GRID_TOP_BLEED
import me.him188.ani.app.ui.foundation.tv.TV_NAV_LOCK_MILLIS
import me.him188.ani.app.ui.foundation.tv.TV_PORTRAIT_CARD_COVER_RATIO
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_BOTTOM_BLEED
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_CARD_FOCUS_STYLE
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_HERO_ROW_TOP
import me.him188.ani.app.ui.foundation.tv.tvHeroScaleShift
import me.him188.ani.app.ui.foundation.tv.TvHeroMediaCache
import me.him188.ani.app.ui.foundation.tv.TvHeroMediaSpec
import me.him188.ani.app.ui.foundation.tv.TvHeroNeighbor
import me.him188.ani.app.ui.foundation.tv.TvHeroNeighbors
import me.him188.ani.app.ui.foundation.tv.TvPosterWallToneSource
import me.him188.ani.app.ui.foundation.tv.TvRailWallSelection
import me.him188.ani.app.ui.foundation.tv.enterWall
import me.him188.ani.app.ui.foundation.tv.focusScale
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridMetrics
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageCallbacks
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageMetrics
import me.him188.ani.app.ui.foundation.tv.nativeview.rememberTvNativeGridPageState
import me.him188.ani.app.ui.foundation.tv.prefetchTvSummaryFallback
import me.him188.ani.app.ui.foundation.tv.rememberTvHeroMediaPipeline
import me.him188.ani.app.ui.foundation.tv.rememberTvRailWallSelection
import me.him188.ani.app.ui.foundation.tv.rememberTvScrollActivityReporter
import me.him188.ani.app.ui.foundation.tv.rememberTvScrollHiddenProvider
import me.him188.ani.app.ui.foundation.tv.rememberTvSettledHeroProvider
import me.him188.ani.app.ui.foundation.tv.resolveTvHeroMedia
import me.him188.ani.app.ui.foundation.tv.tvGlassBackground
import me.him188.ani.app.ui.foundation.tv.tvGlassColors
import me.him188.ani.app.ui.foundation.tv.tvGlassFocusLift
import me.him188.ani.app.ui.foundation.tv.tvGlassFocusSpec
import me.him188.ani.app.ui.foundation.tv.tvGlassLabelStyle
import me.him188.ani.app.ui.foundation.tv.tvGridNeighborsOf
import me.him188.ani.app.ui.foundation.tv.tvPlayKeyShortPress
import me.him188.ani.app.ui.foundation.tv.LocalTvPosterWallScale
import me.him188.ani.app.ui.foundation.tv.TvPosterWallScaled
import me.him188.ani.app.ui.foundation.tv.tvGridPageWallContentWidth
import me.him188.ani.app.ui.foundation.tv.tvPosterWallGrid
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridWallLayout
import me.him188.ani.app.ui.foundation.tv.nativeview.tvHeroWallBlurEnabled
import me.him188.ani.app.ui.foundation.tv.tvPosterWallEndMargin
import me.him188.ani.app.ui.foundation.tv.rememberTvFocusLandingWindow
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.rememberTvBesideAnchorPositionProvider
import me.him188.ani.app.ui.foundation.widgets.showLoadError
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.collection_tv_progress_tab
import me.him188.ani.app.ui.lang.collection_tv_tab_order_title
import me.him188.ani.app.ui.lang.subject_collection_doing
import me.him188.ani.app.ui.lang.subject_collection_done
import me.him188.ani.app.ui.lang.subject_collection_dropped
import me.him188.ani.app.ui.lang.subject_collection_on_hold
import me.him188.ani.app.ui.lang.subject_collection_uncollected
import me.him188.ani.app.ui.lang.subject_collection_wish
import me.him188.ani.app.ui.main.LocalTvAdjustWindows
import me.him188.ani.app.ui.main.TvAdjustWindow
import me.him188.ani.app.ui.main.TouchPhonePullRefreshIndicator
import me.him188.ani.app.ui.main.rememberTouchPhonePullRefresh
import me.him188.ani.app.ui.main.touchPhonePullRefresh
import me.him188.ani.app.ui.main.TvWallScaleEntry
import me.him188.ani.app.ui.main.touchPhoneBarUnderlap
import me.him188.ani.app.ui.main.touchPhoneCollectionHeightInset
import me.him188.ani.app.ui.main.TouchPhoneTabRowFollow
import me.him188.ani.app.ui.main.rememberTouchPhoneTabRowFollow
import me.him188.ani.app.ui.main.touchPhoneTabFollow
import me.him188.ani.app.ui.main.touchPhoneTabRowScroll
import me.him188.ani.app.ui.main.tvPageEndPad
import me.him188.ani.app.ui.main.tvRailInset
import me.him188.ani.app.ui.search.LoadErrorCard
import me.him188.ani.app.ui.search.isLoadingFirstPageOrRefreshing
import me.him188.ani.app.ui.subject.collection.components.EditCollectionTypeDropDown
import me.him188.ani.app.ui.subject.details.layout.TvRewatchMenuItem
import me.him188.ani.app.ui.subject.details.layout.rememberTvRewatches
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.analytics.Analytics
import me.him188.ani.utils.analytics.AnalyticsEvent.Companion.SubjectEnter
import me.him188.ani.utils.analytics.recordEvent
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.jetbrains.compose.resources.stringResource

/**
 * TV 追番页 (海报墙):
 * - 顶部悬浮收藏分类 Tab (透明底, 未选中降透明度, 选中高亮 + 平滑滑动指示条), 聚焦即选中, 下面的网格等方向键松开才换
 *   (见 TvRailWallSelection);
 * - 分类标签下面直接是「海报 + 番名」网格, 卡片带播放进度条, 聚焦行尽量停在视口垂直正中 (同 Apple TV);
 *   深色主题下卡片墙的整屏底色是深灰 (由主壳铺, 见 TvPosterWallTone);
 * - 卡片上按确定先进 hero 态: 背景为聚焦条目的 TMDB backdrop (在看条目优先下一集单集剧照), 显示标题 / 评分 /
 *   连载信息 / 个人观看状态 (高亮) / 简介; hero 态里再按确定进详情页, 按返回回卡片墙.
 *   长按卡片弹收藏菜单, 播放键直接播聚焦条目的下一集.
 *
 * 焦点动线: Tab 行 ↓ 网格; 网格首行 ↑ 回选中 Tab; 行缘左右键换到相邻 Tab 的同一行.
 * 数据全部来自收藏分页列表自身 (条目信息完整, 无需二次请求); 仅 backdrop/单集剧照/简介兜底异步.
 *
 * 分工: 本页管标签行、数据、hero 媒体流水线、网格送焦框架 ([TvGridFocusState])、返回键分层、导航、收藏菜单与错误横幅;
 * 背景图 / hero 文字 / 网格是原生 View, 接线见 [TvCollectionNativeGrid].
 */
@Composable
fun TvCollectionPage(
    state: UserCollectionsState,
    modifier: Modifier = Modifier,
) {
    // 海报墙大小 (动作面板): 卡片按它缩放, 标签行与 hero 的文字不变 (见 TvPosterWallScaled)
    TvPosterWallScaled { TvCollectionPageContent(state, modifier) }
}

@Composable
private fun TvCollectionPageContent(
    state: UserCollectionsState,
    modifier: Modifier,
) {
    val navigator = LocalNavigator.current
    val tmdb = remember { GlobalKoin.get<TmdbImageService>() }
    val bangumiSummaryService = remember { GlobalKoin.get<BangumiSummaryService>() }
    val settingsRepository = remember { GlobalKoin.get<SettingsRepository>() }
    val collectionRepo = remember { GlobalKoin.get<SubjectCollectionRepository>() }
    val playHistoryRepository = remember { GlobalKoin.get<EpisodePlayHistoryRepository>() }
    val setCollectionTypeUseCase = remember { GlobalKoin.get<SetSubjectCollectionTypeOrDeleteUseCase>() }
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current

    // 重新进入本页 (从主页其它 tab 切回来) 一律回到"第一次进入"的样子: 落到本页显示顺序里
    // 第一个有条目的分类 (全空则第一个) + 网格回顶.
    //
    // 不复位的话选中分类留在 [UserCollectionsState] (ViewModel 级, 跨页面存活) 里带着上次的
    // 值回来, 而本页的焦点簿记随组合销毁清零 —— 进页焦点由焦点系统落在标签行第一个标签上,
    // 选中项与网格内容却还是上次那个分类, 二者对不上 (标签的"聚焦即选中"刻意不认系统塞来的
    // 焦点, 见 selectByFocusArmed), 表现为"焦点在最左标签、内容是别的标签、往左直接进侧边栏".
    //
    // 判据用 rememberSaveable 的存活: 主页三个 tab 的 AnimatedContent 不带 SaveableStateHolder,
    // 切走本页保存态就丢了 = 重新进入; 而进详情页/播放器时本页随 NavHost 目的地被
    // SaveableStateProvider 保存, 返回时原样回来 —— 那条路要保留上次的分类与落点
    // (见下方 restoreCardIndex), 不能复位.
    var enteredBefore by rememberSaveable { mutableStateOf(false) }
    val freshEntry = remember { !enteredBefore }
    // 「追更」页 (见 TvCollectionProgressPane): 标签行上的一格 (位置用户可排, 默认最前), 不是收藏分类, 胶囊行上用 null 表示. 排在最前时新进本页落在它上面
    val progress = rememberTvCollectionProgress()
    val progressPane = rememberTvCollectionProgressPaneState()
    var progressSelected by rememberSaveable { mutableStateOf(false) }
    // 分类标签的显示顺序 —— 用户可以自己排 (长按标签 / 动作面板「自定义标签顺序」).
    // 选中项仍按类型存取 (state 内部是 COLLECTION_TABS_SORTED 的下标), 所以重排只换展示与左右
    // 导航次序, 不会把内容切走
    val tabOrder = rememberTvCollectionTabOrder()
    // 标签行上的全部标签: 用户排的分类与「追更」(null), 「追更」的位置也是用户排的 (默认最前)
    val railTabs = rememberTvCollectionRailTabs()
    // 收藏计数是异步来的, 冷启动进页时往往还是 null: 全按 0 算 -> 落到第一个标签, 计数到达后
    // 由下方效应再定一次
    val firstNonEmptyTabIndex: () -> Int = {
        val counts = state.collectionCounts
        val type = tabOrder.firstOrNull { (counts?.getCount(it) ?: 0) > 0 }
            ?: tabOrder.first()
        COLLECTION_TABS_SORTED.indexOf(type)
    }
    if (freshEntry && !enteredBefore) {
        enteredBefore = true
        // 写在组合体里而不是效应里: 效应要等一帧, 那一帧会先用上次的分类渲染一次
        // (标签指示条与网格内容闪一下再跳走)
        val target = firstNonEmptyTabIndex()
        if (state.selectedTypeIndex != target) state.selectTypeIndex(target)
        // 「追更」排在最前就落在它上面; 不在最前同没有它时, 落第一个有收藏的分类
        progressSelected = railTabs.first() == null
    }

    // 页面这里只取实例、不收集: 原生网格的接线 (TvCollectionNativeGrid) 已对同一缓存实例
    // collectWithLifecycle, 页面级再收集会有两个协程并发把每个分页 generation 灌进
    // 同一个 presenter —— 整表 diff 白做两遍, 还会互相竞争
    val items = remember(state.selectedTypeIndex) {
        state.getCollectionLazyPagingItems(state.selectedTypeIndex)
    }
    TvCollectionAutoRefresh(COLLECTION_TABS_SORTED[state.selectedTypeIndex], items)

    // 标签行上选中的分类与网格显示的分类 (state.selectedTypeIndex) 分开走: 标签上左右移, 网格等方向键松开才换 (见 TvRailWallSelection).
    // 本页 tab 显示顺序与 state 的存储顺序不同 (见 TV_COLLECTION_TABS), 界面一律用类型换算下标. 各分类的网格各记各的位置, 换过去不复位
    // 原生海报墙在页面这一侧的状态 (见下方 heroDisplay 处); 声明在胶囊行之前: 换到「追更」时要先记下网格的位置
    val nativeState = rememberTvNativeGridPageState()
    val tabs = rememberTvRailWallSelection<UnifiedCollectionType?>(
        wall = { if (progressSelected) null else COLLECTION_TABS_SORTED[state.selectedTypeIndex] },
        showOnWall = { type, _ ->
            if (type == null) {
                // 「追更」是网格页里的另一份内容 (见 TvCollectionProgressPane.kt), 同网格之间换标签: hero 态留着; 各分类网格的位置先记下
                nativeState.capture()
                progressSelected = true
            } else {
                progressSelected = false
                state.selectTypeIndex(COLLECTION_TABS_SORTED.indexOf(type))
            }
        },
    )
    // 统一网格落点协调器 (进页恢复焦点 / 标签行下键 / 跨 tab 行对齐 / 返回回首卡 / 改收藏后的落点共用,
    // 机制见 [TvGridFocusState]; 原生网格经 NativeSendFocusEffect 接请求); 声明在 hero 默认值效应之前, 后者要在解析期间让路
    val focus = rememberTvFocusScope()
    val gridFocus = rememberTvGridFocus(focus)
    // 等条目消失 (改收藏状态让它离开本 tab) 那段过渡期的隐形焦点驻留点 (理由见 TvFocusTransitAnchor)
    val transitAnchor = remember { FocusRequester() }
    // 焦点当前是否在网格卡片上: 原生网格报卡片获焦置 true, 焦点离开网格 (去 tab/侧边栏) 置 false.
    // 下方重新进入的收尾效应拿它判断用户是否已经进了网格
    var gridRegionFocused by remember { mutableStateOf(false) }

    // 重新进入本页的收尾 (承上方 freshEntry): 等收藏计数到达后再定一次落哪个分类.
    // 网格位置不用在这里复位: 原生网格各标签的位置存在 rememberTvNativeGridPageState 里, 与 enteredBefore
    // 一样随重新进入丢掉, 网格从顶部排起 —— 与 hero 默认展示的列表第一项对得上.
    // 声明在这里而不是 freshEntry 那段旁边: 要用下方才声明的 gridFocus 判断用户是否已接手.
    LaunchedEffect(Unit) {
        // 新进本页落在「追更」上, 不必等计数定分类
        if (!freshEntry || progressSelected) return@LaunchedEffect
        if (state.collectionCounts == null) {
            val keysAtStart = focus.userNavGeneration
            withTimeoutOrNull(TV_COLLECTION_COUNTS_WAIT_MILLIS) {
                snapshotFlow { state.collectionCounts }.filterNotNull().first()
            }
            // 等待期间用户自己切了标签/进了网格: 他说了算, 不再改选中项
            if (focus.userNavGeneration == keysAtStart && !gridRegionFocused) {
                tabs.select(COLLECTION_TABS_SORTED[firstNonEmptyTabIndex()], fromRail = false)
            }
        }
    }

    // Hero 数据源: 聚焦卡片时记录该条目快照; 展示时再按 subjectId 对回最新列表数据
    // (看完一集返回本页后分页已刷新, 快照里的进度是旧的)
    var heroItem by remember { mutableStateOf<SubjectCollectionInfo?>(null) }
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
    LaunchedEffect(state.selectedTypeIndex, items) {
        snapshotFlow {
            Triple(
                items.itemCount > 0,
                items.isLoadingFirstPageOrRefreshing,
                // 「追更」选中时 hero 跟着那一页聚焦的卡 (不在网格这一类的列表里), 不改成网格的第一项
                !gridFocus.switching && !heroDefaultBlockedByRestore && !progressSelected,
            )
        }.collect { (hasItems, loadingFirstPage, pendingIdle) ->
            val cur = heroItem
            if (progressSelected) return@collect
            if (hasItems) {
                // 仅当当前 hero 不属于本 tab 列表时设默认, 不抢用户已聚焦的卡
                val curInList = cur != null && items.itemSnapshotList.items.any { it.subjectId == cur.subjectId }
                if (pendingIdle && !curInList) {
                    heroItem = items.peek(0)
                }
            } else if (!loadingFirstPage) {
                heroItem = null
            }
        }
    }
    // 「追更」选中而 hero 还是别的标签那张 (标签行上换过来): 换成这一页上次那张 (没进过就是第一张), 同网格换标签时的默认 hero
    LaunchedEffect(progressSelected) {
        if (!progressSelected) return@LaunchedEffect
        snapshotFlow { progress.sections }.collect { sections ->
            val entries = sections.orEmpty().flatMap { it.entries }
            val cur = heroItem
            if (cur != null && entries.any { it.subjectId == cur.subjectId }) return@collect
            val last = progressPane.focusedRowKey?.let { key ->
                sections?.firstOrNull { tvProgressRowKey(it.group) == key }?.entries?.getOrNull(progressPane.focusedCardIndex)
            }
            heroItem = (last ?: entries.firstOrNull())?.info
            heroNeighbors = null
        }
    }
    // 状态化 (derivedStateOf) 而非普通局部值: 下方 LaunchedEffect 的 snapshotFlow 要能观察到变化
    val heroInfo by remember(items) {
        derivedStateOf {
            heroItem?.let { snapshot ->
                items.itemSnapshotList.items.firstOrNull { it.subjectId == snapshot.subjectId } ?: snapshot
            }
        }
    }

    // hero 的**展示**目标: 低特效档下连发导航期间不换背景图/文字, 停下来才换一次 (完整特效档
    // 原样直通). 下面的数据预取仍读真实的 heroInfo —— 停下来时数据已在缓存里, 换挡不等网络.
    // 收 provider: 在 body 里读 heroInfo 会把那次读记到本页上, 每换一格整页重组, 正是
    // hero 内容收 lambda 交给原生接线 (只让那一小块随换卡重组) 想避免的事. 机理与实测数据见 [rememberTvSettledHeroProvider]
    // 原生海报墙在页面这一侧的状态 (hero 态、整屏黑度、各标签网格的位置, 见 TvNativeGridPageState). 背景图与 hero 文字只在
    // hero 态画; hero 流水线在卡片墙上照样跑 —— 它同时是详情页的预取 (nativeState 声明在胶囊行之前)
    // 进出 hero 态那一刻背景图与文字当场换到聚焦的那张 (返回键远跳落地后排队的确认, 焦点刚到就进 hero 态). 「追更」在同一个网格页里, 同一个 hero 态
    val heroDisplay = rememberTvSettledHeroProvider(flushOn = { nativeState.heroActive }) { heroInfo }
    // hero **文字**的展示目标, 与背景图分开: 低特效档下网格滚动 (换行) 期间为 null, 停稳后才是
    // 最后聚焦那张; 完整档透传. 机理与实测见 TvScrollActivity
    val heroTextDisplay = rememberTvScrollHiddenProvider(flushOn = { nativeState.heroActive }) { heroInfo }

    // hero 媒体全部走 TvHeroMediaCache (进程级, 四个 TV 页共用): 原先本页各存一份 remember 表,
    // 于是同一部作品从探索页进详情页有图、从本页进没图 —— 见那里的 KDoc
    val episodeStillCache = TvHeroMediaCache.nextEpisodeMedia
    val summaryFallbackCache = TvHeroMediaCache.summaryFallbacks
    // 播放历史 (响应式): 卡片进度条与 hero 剩余分钟, 退出播放器回本页自动更新
    val playHistories by playHistoryRepository.flow.collectAsStateWithLifecycle(emptyList())

    // hero 媒体流水线 (连发合并/调度器/邻居预取/图片预热/封面兜底), 与探索页同一 host ——
    // 见 rememberTvHeroMediaPipeline. 本页条目信息来自列表 (种进进程缓存后解析链第一跳
    // 直接命中, 不发请求), 解析链实际只剩剧照 + backdrop 两跳.
    // 剧照那跳的语义与从前一致: 观看途中 (Continue/Watched) 优先"下一集"单集剧照;
    // backdrop **有剧照也照拉** —— 它同时是详情页的预取, 见 resolveTvHeroMedia 的 KDoc.
    // 剧照原图 (停稳后升档): 视觉效果完整档且 4K 界面才要 (见 TvVisualEffectsLevel.originalImages) —— 1080p 界面上
    // 原图看不出区别, 只白花流量与解码
    val fullVisualEffects = LocalThemeSettings.current.visualEffects.originalImages && AniDisplayTier.isHighRes
    val heroPipeline = rememberTvHeroMediaPipeline(
        tmdb = tmdb,
        fullVisualEffects = fullVisualEffects,
        // 键到 items 上: 切 tab 换分页实例时重启, 不然闭包里捕获的是旧 tab 的状态
        restartKey = items,
        logoOnBlurBackdrop = tvHeroWallBlurEnabled(),
        spec = {
            heroInfo?.let { info ->
                info.toHeroMediaSpec(
                    heroNeighbors?.takeIf { it.first == info.subjectId }?.second ?: TvHeroNeighbors(),
                )
            }
        },
        resolve = { s ->
            resolveTvHeroMedia(
                s.subjectId, collectionRepo, tmdb,
                preferNextEpisodeStill = s.preferNextEpisodeStill,
                settingsRepository = settingsRepository,
            )
        },
        resolveNeighbor = { _, neighbor ->
            // 邻居的信息就在列表里: 种进进程缓存让第一跳直接命中.
            // 剧照偏好用邻居自带的 (算邻居时就按它自己的状态定好了, 与图片预热同一份判据)
            items.itemSnapshotList.items.firstOrNull { it.subjectId == neighbor.subjectId }
                ?.let { TvHeroMediaCache.putSubjectInfo(neighbor.subjectId, it) }
            resolveTvHeroMedia(
                neighbor.subjectId, collectionRepo, tmdb,
                preferNextEpisodeStill = neighbor.preferNextEpisodeStill,
                settingsRepository = settingsRepository,
            )
        },
        beforeResolve = { s ->
            // 列表自带完整信息 (含分集), 种进进程缓存 —— hero 文字本来就直读列表, 不受媒体链影响
            heroInfo?.takeIf { it.subjectId == s.subjectId }
                ?.let { TvHeroMediaCache.putSubjectInfo(s.subjectId, it) }
        },
        // hero 的简介与标题先用 TMDB 界面语言的 (见 tvHeroTmdbSummary): 列表自带条目信息, 和图同时取
        afterSettle = { s ->
            heroInfo?.takeIf { it.subjectId == s.subjectId }?.let { launch { tmdb.prefetchTvTmdbSummary(it) } }
        },
        afterResolve = { s ->
            val info = heroInfo
            if (info?.subjectId == s.subjectId && info.subjectInfo.summary.isBlank()) {
                launch { bangumiSummaryService.prefetchTvSummaryFallback(s.subjectId) }
            }
            true
        },
    )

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

    val navigateToSubject: (SubjectCollectionInfo) -> Unit = { info ->
        if (!navLocked) {
            Analytics.recordEvent(SubjectEnter) {
                put("source", "collection_card")
                put("subject_id", info.subjectId)
            }
            lockNavigationForTransition()
            navigator.navigateSubjectDetails(
                subjectId = info.subjectId,
                placeholder = info.subjectInfo.toNavPlaceholder(),
            )
        }
    }
    // 播放键 (见下方 playKeyModifier): 直接进播放页, 播哪一集见 playKeyEpisodeId; 无分集信息退化为进详情页
    val navigateToPlay: (SubjectCollectionInfo) -> Unit = { info ->
        val episodeId = info.playKeyEpisodeId()
        if (episodeId != null) {
            if (!navLocked) {
                Analytics.recordEvent(SubjectEnter) {
                    put("source", "collection_play")
                    put("subject_id", info.subjectId)
                }
                lockNavigationForTransition()
                navigator.navigateEpisodeDetails(info.subjectId, episodeId)
            }
        } else {
            navigateToSubject(info)
        }
    }

    // 焦点动线锚点: 每个 tab 标签一个请求器 (按 TV 显示顺序).
    //
    // 不给"选中的那个 tab"单独共享一个请求器: 那需要 `.then(if (selected) focusRequester(..))`
    // 这样的条件 modifier, 而条件元素位于 clickable (内含 focus target) 之前 —— 选中态一变,
    // 该 tab 后面的焦点节点就会被重建; 焦点恰好在这个 tab 上时会被丢掉, 焦点系统随即把默认
    // 焦点发回第一个可聚焦元素 (第一个 tab). 而"聚焦即选中"意味着每次焦点落到新 tab 都会触发
    // 一次选中态变化, 于是按住方向键快速移动时偶发被拉回最左标签.
    val tabFocusKeys = remember { List(railTabs.size) { CollectionTabFocusKey(it) } }
    // 标签行上选中的标签在本页显示顺序里的下标 (「追更」是 0). 用函数而非捕获值: 效应/按键回调里调用时要读到最新选中项
    val selectedTabTvIndex: () -> Int = { railTabs.indexOf(tabs.selected) }
    // 当前持有焦点的标签下标 (按本页显示顺序); -1 = 焦点不在标签行上
    var focusedTabTvIndex by remember { mutableIntStateOf(-1) }
    // 空 tab 的网格落点放弃后, 必须等“选中的标签真实获焦”才能重新开放标签行导航. 真机上
    // requestFocus 返回 accepted 到 onFocusChanged 之间仍有一小段窗口; 长按右键的下一发连发若在
    // 这时交给默认方向搜索, 会从无确定落点的标签行绕回第一项, 但内容仍停在末 tab.
    var selectedTabFocusPending by remember { mutableStateOf(false) }
    // 聚焦当前选中的 tab
    val focusSelectedTab: () -> Boolean = {
        val tvIndex = selectedTabTvIndex()
        if (tvIndex >= 0) {
            selectedTabFocusPending = true
            // 标签也走事件驱动锚点: 请求只由目标标签的真实 onFocusChanged 完成. 系统先把焦点
            // 塞给第一标签时, 它会上报 fallback 触发重送, 不再把 requestFocus(true) 当到位.
            focus.request(tabFocusKeys[tvIndex])
            true
        } else {
            false
        }
    }
    // 列表加载出错 (如未登录) 时的错误横幅: 挂请求器让 tab 下键能落到横幅里的按钮 (登录/重试)
    val errorCardFocusRequester = remember { FocusRequester() }
    // 错误横幅的高度 (含上间距): 原生网格的顶线跟着它往下让
    var nativeErrorCardHeightPx by remember { mutableIntStateOf(0) }
    // 当前 tab 内最后聚焦的卡片下标 (跨导航保存, 返回本页恢复焦点); 切 tab 重置
    var lastFocusedCard by rememberSaveable { mutableIntStateOf(-1) }
    // 收藏状态刚被改掉、正等着离开本 tab 的条目 (见下方等待效应); null = 没有
    var awaitingRemovalSubjectId by remember { mutableStateOf<Int?>(null) }
    var prevTabIndex by rememberSaveable { mutableIntStateOf(state.selectedTypeIndex) }
    if (prevTabIndex != state.selectedTypeIndex) {
        prevTabIndex = state.selectedTypeIndex
        lastFocusedCard = -1
        // 用户自己切了 tab: 旧 tab 的卡去哪已无关紧要, 别让等待效应在新 tab 里安排落点
        awaitingRemovalSubjectId = null
    }
    // 「追更」上没有网格: 网格的落点簿记作废, 返回本页 / 回到前台时不去网格里找卡
    if (progressSelected && lastFocusedCard != -1) lastFocusedCard = -1
    // 把焦点送进「追更」页: 有卡回上次那张, 空页时进出错卡片. 页面刚换过去 (还没组合出来) 或数据还没从库里读出来时先挂着, 到了再送
    // (见下方效应); 挂着期间焦点先躲到隐形锚点上 —— 网格随之撤出组合, 持焦的卡被拆掉时焦点不至于被系统塞给第一个标签
    var progressFocusPending by remember { mutableStateOf(false) }
    // 挂着的那一发落在哪 (从网格行首按左过来, 见 TvCollectionProgressPaneState.focusCards): 纵向离这个高度 (窗口坐标) 最近的那一行 /
    // 第几行 (hero 态); 都是 null = 回上次那张
    var progressFocusNearY by remember { mutableStateOf<Int?>(null) }
    var progressFocusRow by remember { mutableStateOf<Int?>(null) }
    var progressFocusFromLeft by remember { mutableStateOf(false) }
    fun focusProgressNow(nearY: Int?, row: Int?, fromLeft: Boolean): Boolean {
        if (progressPane.view == null) return false
        val sections = progress.sections ?: return false
        return if (sections.isNotEmpty()) progressPane.focusCards(nearY, row, fromLeft) else progress.error != null && progressPane.focusError()
    }
    val focusProgressAt: (nearY: Int?, row: Int?, fromLeft: Boolean) -> Unit = { nearY, row, fromLeft ->
        if (!focusProgressNow(nearY, row, fromLeft)) {
            progressFocusNearY = nearY
            progressFocusRow = row
            progressFocusFromLeft = fromLeft
            progressFocusPending = true
            runCatching { transitAnchor.requestFocus() }
        }
    }
    val focusProgress: () -> Unit = { focusProgressAt(null, null, false) }

    // 从网格的第 [row] 行换到「追更」: hero 态里按行号对 (同网格之间换标签; 各行都停在 hero 线上, 屏上高度对不出行), 卡片墙上按屏上高度就近
    // —— 先量出发那张 (换过去之后网格就滑走了). [fromLeft] = 「追更」在右边 (行末按右过去): 落那一行屏上最左边那张, 否则最右边那张
    fun enterProgressFromGrid(row: Int, fromLeft: Boolean = false) {
        val view = nativeState.surface
        val hero = view?.heroActive == true
        val y = if (hero) null else view?.focusedCardCenterYInWindow()
        tabs.select(null, fromRail = false)
        focusProgressAt(y, if (hero) row else null, fromLeft)
    }
    LaunchedEffect(progressFocusPending) {
        if (!progressFocusPending) return@LaunchedEffect
        val landed = withTimeoutOrNull(TV_COLLECTION_PROGRESS_FOCUS_WAIT_MILLIS) {
            snapshotFlow { progressSelected && progressPane.view != null && progress.sections != null }.first { it }
            // 视图建出来的这一帧还没挂上窗口: 等一帧再送
            withFrameNanos {}
            focusProgressNow(progressFocusNearY, progressFocusRow, progressFocusFromLeft)
        }
        progressFocusPending = false
        // 没送进去 (没有在播的番、等超时): 回到选中的标签
        if (landed != true && progressSelected) focusSelectedTab()
    }
    // 从「追更」行缘换到旁边的网格 (卡片墙上): 等新网格排出卡, 落在纵向离出发那张最近的那一行的行缘 (右边落行首、左边落行末) —— 一组一行与
    // 网格的行号对不上, 按屏上的高度对 (没换行就按回去, 回到原来那张). 等的时候焦点躲在隐形锚点上. hero 态里按行号对, 不走这里 (见 leaveProgress)
    var gridEnterFromProgress by remember { mutableStateOf<TvCollectionGridEnter?>(null) }
    LaunchedEffect(gridEnterFromProgress) {
        val enter = gridEnterFromProgress ?: return@LaunchedEffect
        try {
            val y = enter.windowY
            val row = if (y == null || state.collectionCounts?.getCount(enter.type) == 0) {
                0
            } else {
                withTimeoutOrNull(TV_COLLECTION_GRID_ENTER_WAIT_MILLIS) {
                    var found: Int? = null
                    while (found == null) {
                        withFrameNanos {}
                        val view = nativeState.surface
                        if (!progressSelected && view != null && view.currentKey == COLLECTION_TABS_SORTED.indexOf(enter.type)) {
                            found = view.rowNearestWindowY(y)
                        }
                    }
                    found
                } ?: 0
            }
            gridFocus.focusRowEdge(row, direction = enter.direction)
        } finally {
            gridEnterFromProgress = null
        }
    }
    // 进入本页要恢复的目标卡片下标 (进页那一刻的快照; -1 = 聚焦选中 tab)
    val restoreCardIndex = remember { lastFocusedCard }
    // 恢复期间抑制标签的"聚焦即选中": 返回本页瞬间系统会把默认焦点塞给第一个可聚焦元素
    // (第一个 tab 标签), 若不抑制, 其"聚焦即选中"会把选中 tab 改掉, 恢复目标卡随之落进错误的 tab
    var restorePending by remember { mutableStateOf(restoreCardIndex >= 0) }
    LaunchedEffect(Unit) {
        // 初始焦点: 返回本页恢复此前卡片; 新进页把请求登记到选中 tab 锚点.
        // 系统先把焦点塞给首标签时会触发 fallback 事件, Resolver 随即重送到真正选中项.
        if (restoreCardIndex >= 0) {
            gridFocus.focusItem(restoreCardIndex)
            // 送焦有结果 (送达 / 用户接手 / 判空取消) 才放开 tab 的"聚焦即选中" —— 快照事件,
            // 不再空转 120 轮. 无超时是刻意的, 出口见 TvGridFocusState 文件头
            snapshotFlow { gridFocus.switching }.first { !it }
            restorePending = false
            // 落点有结果 (送达 / 用户接手 / 判空取消) 才放开默认 hero: 送达时 hero 已由
            // onCardFocused 设成正确那张, 这里放开只是为了兜住"恢复失败"的情形
            heroDefaultBlockedByRestore = false
        } else if (progressSelected && progressPane.returnToCards) {
            // 从「追更」的卡上进的播放器 / 别的页: 回到那张卡
            focusProgress()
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
    OnReturnToForeground("collection") {
        val card = lastFocusedCard
        when {
            progressSelected -> if (progressPane.returnToCards) focusProgress() else focusSelectedTab()
            card >= 0 -> gridFocus.focusItem(card)
            else -> focusSelectedTab()
        }
    }

    // 焦点卡因收藏状态改变离开本 tab: 等它真的从列表里消失, 再安排落点.
    //
    // 不能在点下拉菜单那一刻就 request: 改收藏要一次网络往返, 那时卡还在, 落点解析第一帧就会
    // 把焦点聚焦回原卡并判定"到位"结束; 等卡真消失时已无人接管, 焦点悬空 —— Compose 会
    // clearFocus 整棵树并做一次初始焦点分配 (见 FocusTargetNode.onReset/onDetach, 源码明确
    // **不**把焦点交给焦点祖先, 那只是注释里的将来打算), 落点是遍历顺序第一个可聚焦元素 =
    // 第一个 tab 标签; 而标签的"聚焦即选中"刻意不认系统塞来的焦点 (见 selectByFocusArmed),
    // 于是高亮停在第一个标签而指示条还留在当前 tab 上.
    //
    // 一次 request 覆盖两种结局, 由 [TvGridFocusState] 与原生网格接线里的判空取消 (TvCollectionNativeGrid) 一起分岔:
    // 本 tab 还有卡 -> 夹到相邻下标 (焦点留在原位置); 整个 tab 空了 -> 请求被取消, 隐形锚点的 onStranded 回到选中标签.
    LaunchedEffect(awaitingRemovalSubjectId) {
        val subjectId = awaitingRemovalSubjectId ?: return@LaunchedEffect
        // 超时兜底: 请求成功但列表迟迟不刷新时也要收尾, 否则隐形锚点一直可聚焦, 焦点就停在
        // 那个不可见节点上 (方向键还能走, 但看不到焦点圈)
        withTimeoutOrNull(TV_COLLECTION_AWAIT_REMOVAL_TIMEOUT_MILLIS) {
            snapshotFlow { items.itemSnapshotList.items.none { it.subjectId == subjectId } }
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

    // 从「追更」行缘换到旁边的标签 ([direction] +1 右边 / −1 左边): hero 态里同网格之间换标签, 按行号落到那份同一行的行缘 (右边落行首、左边落行末);
    // 卡片墙上落在纵向离出发那张最近的那一行 (见 gridEnterFromProgress). 那一边没有标签: 右边吞掉, 左边进侧边栏
    fun leaveProgress(direction: Int) {
        val next = railTabs.getOrNull(railTabs.indexOf(null) + direction)
        if (next == null) {
            if (direction < 0) railEnter?.requestFocus()
            return
        }
        val rows = nativeState.rows
        if (nativeState.heroActive) {
            gridFocus.focusRowEdge(rows?.focusedRowNumber() ?: 0, direction = direction)
        } else {
            gridEnterFromProgress = TvCollectionGridEnter(next, rows?.focusedCardCenterYInWindow(), direction)
            runCatching { transitAnchor.requestFocus() }
        }
        tabs.select(next, fromRail = false)
    }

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

    // 卡片长按弹出的收藏下拉 (与探索页一致, 锚在原生网格报上来的封面框上); 打开后短暂吞掉长按残余的确认键, 避免误触第一项.
    // remember: 工厂传给原生网格的接线 (TvCollectionNativeGrid), 每次新实例都会让它跟着重组
    // 末尾的「重温」见 TvRewatches: 重温中收藏类型那几项都不勾
    val rewatches = rememberTvRewatches()
    val collectionMenuFor: (SubjectCollectionInfo) -> @Composable (expanded: Boolean, onDismiss: () -> Unit) -> Unit = remember {
        { info ->
            { expanded, onDismiss ->
                // 开始重温后条目改成在看: 不在在看标签时同下面改成别的状态一样, 先躲开、等它离开; 没开始成就送回原卡
                val rewatch = rewatches.of(
                    info.subjectId,
                    beforeStart = {
                        if (COLLECTION_TABS_SORTED[state.selectedTypeIndex] != UnifiedCollectionType.DOING) {
                            awaitingRemovalSubjectId = info.subjectId
                            runCatching { transitAnchor.requestFocus() }
                        }
                    },
                    onFailed = {
                        if (awaitingRemovalSubjectId == info.subjectId) {
                            awaitingRemovalSubjectId = null
                            gridFocus.focusItem(lastFocusedCard.coerceAtLeast(0))
                        }
                    },
                )
                EditCollectionTypeDropDown(
                    currentType = info.collectionType.takeUnless { rewatch.rewatching },
                    expanded = expanded,
                    onDismissRequest = onDismiss,
                    onClick = { action ->
                        // 改成别的状态后本条目会离开当前 tab, 焦点此刻正在它的卡片上 (菜单是长按它
                        // 弹出的). 先把焦点钉到隐形锚点躲开即将到来的销毁,
                        // 再登记等待条目消失 —— 落点由上方的等待效应安排. 直接留在卡上等销毁的话
                        // 焦点会悬空并被系统重分配到第一个 tab 标签.
                        //
                        // 这里现读 state (网格显示的分类), 不捕获组合时的值: 本工厂 remember 无 key
                        // (避免每次重组换实例让原生网格的接线跟着重组), 捕获的值会停在首次组合那一刻.
                        if (action.type != COLLECTION_TABS_SORTED[state.selectedTypeIndex]) {
                            awaitingRemovalSubjectId = info.subjectId
                            runCatching { transitAnchor.requestFocus() }
                        }
                        scope.launch {
                            runCatching { setCollectionTypeUseCase(info.subjectId, action.type) }
                                .onFailure {
                                    // 改失败, 条目不会离开列表: 立刻收尾并把焦点送回原卡,
                                    // 否则等待效应要空等到超时, 期间焦点停在不可见锚点上
                                    if (awaitingRemovalSubjectId == info.subjectId) {
                                        awaitingRemovalSubjectId = null
                                        gridFocus.focusItem(lastFocusedCard.coerceAtLeast(0))
                                    }
                                    toaster.showLoadError(LoadError.fromException(it))
                                }
                        }
                    },
                    // 卡片的菜单只有长按一个入口, 恒吞掉那次长按残余的确认键
                    modifier = Modifier.consumeHeldConfirmKey(),
                    // 摆在长按的那张卡旁边 (右边放得下放右边, 否则左边), 不压住封面
                    positionProvider = rememberTvBesideAnchorPositionProvider(),
                    trailingItems = { TvRewatchMenuItem(rewatch, info.collectionType, onDismiss) },
                )
            }
        }
    }

    // 播放键: 短按播聚焦条目的下一集, 长按强制重拉当前 tab 的收藏列表 (默认只在进页/一小时
    // 定时同步时刷新). 挂在页面根上而不是网格上: 焦点在 tab 行时也能刷
    // 动作面板「刷新本页」= 强制重拉当前分类 (播放键长按已改为全局的「打开动作面板」)
    // 「追更」上 = 同步在看与想看两类
    TvPageRefreshHandler { if (progressSelected) progress.syncInBackground(force = true) else state.refreshSelectedPage() }
    // 手机上往下拉同「刷新本页」(见 TouchPhonePullRefresh)
    val pullRefresh = rememberTouchPhonePullRefresh(
        onRefresh = { if (progressSelected) progress.syncInBackground(force = true) else state.refreshSelectedPage() },
        busy = { items.isLoadingFirstPageOrRefreshing },
    )
    // 动作面板里的「海报墙大小」: 盖在本页上开编辑窗口. 值变了原生网格按新尺寸重建 (TvNativeHost 的 rebuildKey), 打开前焦点在网格上的话回到那张卡
    val wallRefocusPending = TvWallScaleEntry(
        page = TvPosterWallPreviewPage.COLLECTION,
        wallHasFocus = { if (progressSelected) progressPane.cardsFocused else nativeState.surface?.hasFocus() == true },
        beforeOpen = { if (progressSelected) progressPane.capture() else nativeState.capture() },
        refocus = { if (progressSelected) focusProgress() else gridFocus.focusItem(lastFocusedCard.coerceAtLeast(0)) },
    )
    // 标签顺序: 长按一个标签 (焦点落在那个标签上进去) 或动作面板里的「自定义标签顺序」, 都开盖在本页上的排序窗口.
    // 排完焦点跟着分类走: 标签是按位置排的节点, 新顺序落到这排标签上之后, 持焦的那个节点上已经是别的分类 ——
    // 打开前焦点在标签上的话, 显式交回选中的那个 (聚焦即选中, 长按的那个就是它)
    val adjustWindows = LocalTvAdjustWindows.current
    var tabRefocusPending by remember { mutableStateOf(false) }
    LaunchedEffect(railTabs) {
        if (tabRefocusPending) {
            tabRefocusPending = false
            focusSelectedTab()
        }
    }
    // 手机上不开电视那个排序窗口, 开底下升起的排序面板 (见 TouchPhoneTabOrderSheet)
    val phoneTabOrder = isTouchPhone()
    var phoneTabOrderOpen by remember { mutableStateOf(false) }
    if (phoneTabOrderOpen) TouchPhoneTabOrderSheet(onDismiss = { phoneTabOrderOpen = false })
    val openTabOrder: (focusedTab: UnifiedCollectionType?, focusedProgress: Boolean) -> Unit = { focusedTab, focusedProgress ->
        val tabFocused = focusedTabTvIndex >= 0
        if (phoneTabOrder) {
            phoneTabOrderOpen = true
        } else {
            adjustWindows?.open(
                TvAdjustWindow.TabOrder(focusedTab, focusedProgress) { changed -> if (changed && tabFocused) tabRefocusPending = true },
            )
        }
    }
    if (adjustWindows != null) {
        TvPageAdjustActions(
            TvPageAdjustAction(Icons.Rounded.SwapHoriz, stringResource(Lang.collection_tv_tab_order_title)) { openTabOrder(null, false) },
        )
    }
    // hero 态 (见 TvNativeGridPageState): 卡片上按确定先切到 hero 态 (背景图与简介淡入, 聚焦行移到简介下面),
    // 再按确定才放大进详情页 (从详情页返回仍停在 hero 态); 按返回变回卡片墙.
    // 排在网格返回规则 (回首卡) 之后登记, 优先级更高: hero 态里按返回先回卡片墙
    BackHandler(enabled = nativeState.heroActive) {
        nativeState.exitHero()
    }
    val playKeyModifier = tvPlayKeyShortPress(
        onPlay = {
            val info = if (progressSelected) {
                progressPane.focusedInfo(progress.sections)
            } else {
                lastFocusedCard.takeIf { it >= 0 }?.let { runCatching { items.peek(it) }.getOrNull() }
            }
            if (info != null) {
                navigateToPlay(info)
                true
            } else {
                false
            }
        },
    )

    Box(
        modifier.fillMaxSize()
            // 方向/确认键即取消在途送焦; 全页只在这一处上报
            .tvFocusNavSignal(focus)
            .then(playKeyModifier)
            .touchPhonePullRefresh(pullRefresh),
    ) {
        // 整屏底色 (主壳画, 见 TvPosterWallTone): 深色主题下 hero 态近黑, 卡片墙深灰. 黑度由原生视图逐帧写进来
        // (见 TvNativeGridPageState.tone; 「追更」在同一个网格页里)
        val wallTone = LocalTvPosterWallTone.current
        TvPosterWallToneSource(wallTone) { nativeState.tone }
        val heroFadeColor = wallTone?.heroColor ?: AniThemeDefaults.shellBackgroundColor
        // 海报墙本体 (见 TvCollectionNativeGrid.kt): 背景图 / hero 文字 / 网格都在原生视图里, 画在标签行底下.
        // 背景图恒用"卡片态"渐变, 观看途中优先下一集剧照, 缺失回退整部官方主图; 三级回落 + 封面兜底/垫底 (四页同构),
        // 语义见 TvHeroMediaPipelineState
        // 标签行下面错误横幅 (有的话) 的高度, 网格顶线往下让开它
        val wallLayout = tvCollectionWallLayout(errorTopPx = if (!progressSelected && items.loadState.hasError) nativeErrorCardHeightPx else 0)
        // 「追更」(见 TvCollectionProgressPane.kt) 是网格页里与各分类网格换着显示的一份一组一行的内容: 换标签时同网格之间一起滑, hero 态、
        // 点开进详情页同网格
        val progressRows = rememberTvCollectionProgressRows(TV_COLLECTION_PROGRESS_GRID_KEY)
        TvCollectionNativeGrid(
            state = nativeState,
            metrics = wallLayout.metrics,
            cardWidth = wallLayout.cardWidth,
            selectedTab = if (progressSelected) TV_COLLECTION_PROGRESS_GRID_KEY else state.selectedTypeIndex,
            // 按标签行上的位置 (「追更」也在里面)
            tabOrderIndex = { tab -> railTabs.indexOf(if (tab == TV_COLLECTION_PROGRESS_GRID_KEY) null else COLLECTION_TABS_SORTED[tab]) },
            items = items,
            countSaysEmpty = state.collectionCounts?.getCount(COLLECTION_TABS_SORTED[state.selectedTypeIndex]) == 0,
            playHistories = { playHistories },
            heroRaw = { heroInfo },
            heroDisplay = heroDisplay,
            heroText = heroTextDisplay,
            heroPipeline = heroPipeline,
            episodeStillCache = episodeStillCache,
            summaryFallbackCache = summaryFallbackCache,
            fadeColor = heroFadeColor,
            gridFocus = gridFocus,
            farJump = { wallFarJump },
            onFarJumpConsumed = { wallFarJump = false },
            callbacks = TvNativeGridPageCallbacks(
                onCardFocused = { index, info ->
                    info?.let {
                        heroItem = it
                        // 邻居按网格几何算 (见 tvGridNeighborsOf): 卡片墙上不画背景图, hero 流水线也要拿它们给详情页预取.
                        // 剧照偏好按每个邻居自己的观看状态定 (网格里"在看"与其余条目是混着的, 见 TvHeroNeighbor)
                        heroNeighbors = it.subjectId to tvGridNeighborsOf(index, wallLayout.columns) { i ->
                            if (i in 0 until items.itemCount) {
                                items.peek(i)?.let { n -> TvHeroNeighbor(n.subjectId, n.stillEpisodeIdOrNull() != null) }
                            } else {
                                null
                            }
                        }
                    }
                    lastFocusedCard = index
                    gridRegionFocused = true
                },
                onCardClick = { _, info -> navigateToSubject(info) },
                onCardPlay = { _, info -> navigateToPlay(info) },
                onTopRowUp = { focusSelectedTab() },
                onRowEdge = { direction, row ->
                    // 行缘换标签 (当场换): 行末按右 → 右边标签同一行行首, 行首按左对称; 旁边是「追更」时落在它纵向离这一行最近的那一行
                    // (hero 态里同一行) 屏上的行缘那张 (卡片墙上一组一行与网格的行号对不上, 按屏上的高度对)
                    val tvIndex = railTabs.indexOf(COLLECTION_TABS_SORTED[state.selectedTypeIndex])
                    when {
                        direction > 0 -> {
                            if (tvIndex in 0..<railTabs.size - 1) {
                                val target = railTabs[tvIndex + 1]
                                if (target == null) {
                                    enterProgressFromGrid(row, fromLeft = true)
                                } else {
                                    gridFocus.focusRowEdge(row, direction = 1)
                                    tabs.select(target, fromRail = false)
                                }
                            }
                            true
                        }

                        tvIndex > 0 -> {
                            val target = railTabs[tvIndex - 1]
                            if (target == null) {
                                enterProgressFromGrid(row)
                            } else {
                                gridFocus.focusRowEdge(row, direction = -1)
                                tabs.select(target, fromRail = false)
                            }
                            true
                        }

                        else -> {
                            railEnter?.requestFocus()
                            true
                        }
                    }
                },
                // 触屏左右滑换标签: 落点同行缘按左右 (新标签同一行的行缘), 只是两头不往外走 (第一个标签往右滑不进侧边栏)
                onSwipe = { delta ->
                    // 「追更」上滑: 换到旁边的分类, 落点同它的行缘按左右 (见 leaveProgress); 两头不往外走 (第一个标签往右滑不进侧边栏)
                    val tvIndex = railTabs.indexOf(COLLECTION_TABS_SORTED[state.selectedTypeIndex])
                    val target = tvIndex + delta
                    if (progressSelected) {
                        if (railTabs.getOrNull(railTabs.indexOf(null) + delta) != null) leaveProgress(delta)
                    } else if (tvIndex >= 0 && target in railTabs.indices) {
                        val targetTab = railTabs[target]
                        val row = if (gridRegionFocused && lastFocusedCard >= 0) lastFocusedCard / wallLayout.columns else 0
                        if (targetTab == null) {
                            enterProgressFromGrid(row, fromLeft = delta > 0)
                        } else {
                            gridFocus.focusRowEdge(row, direction = delta)
                            tabs.select(targetTab, fromRail = false)
                        }
                    }
                },
                onGridFocusChanged = { has ->
                    gridHasFocus = has
                    if (!has) gridRegionFocused = false
                },
                onScrollingChanged = { nativeScrollReporter?.setScrolling(it) },
            ),
            menuFor = collectionMenuFor,
            // 返回本页恢复的那张 (见上方进页恢复) / 海报墙大小改完按新尺寸重建时焦点要回的那张: 建网格时就按住聚焦态
            landingIndex = if (wallRefocusPending) lastFocusedCard else restoreCardIndex,
            rows = progressRows,
        )
        if (progressSelected) {
            // hero 内容同网格: 聚焦的那部交给同一条 hero 流水线 (heroItem)
            TvCollectionProgressPane(
                progress = progress,
                state = progressPane,
                view = nativeState.rows,
                heroActive = { nativeState.heroActive },
                playHistories = { playHistories },
                onPlay = navigateToPlay,
                onDetails = navigateToSubject,
                onFocused = { info ->
                    heroItem = info
                    heroNeighbors = null
                },
                onTopRowUp = { focusSelectedTab() },
                // 行首按左 / 行尾按右: 换到旁边的标签 (见 leaveProgress)
                onExitLeft = { leaveProgress(-1) },
                onExitRight = { leaveProgress(1) },
                onCardAreaFocusChanged = { has -> if (has) gridRegionFocused = false },
            )
        }

        // 页面从屏幕左缘铺起 (侧边栏盖在上面, 见 TvMainScreenLayout), 左边让开侧边栏
        Column(
            Modifier.fillMaxSize()
                .padding(start = tvRailInset() + TV_COLLECTION_START_PAD, top = TV_COLLECTION_TOP_PAD),
        ) {
            // 悬浮分类标签 (玻璃胶囊浮于卡片上), 靠左: 居中会压住 hero 背景图, 左边的标题上方也会空出一块
            val tabFollow = rememberTouchPhoneTabRowFollow()
            TvCollectionTabRow(
                // hero 态的模糊背景点开时标签行跟着卡片淡没 (见 TvNativeGridPageState.wallFade), 在绘制里读
                // 手机上放不下时左右拖 (标签不挤), 选中的标签换了滚到正中
                modifier = Modifier.touchPhoneTabRowScroll(TV_COLLECTION_START_PAD, tabFollow)
                    .height(TV_COLLECTION_TAB_ROW_HEIGHT).graphicsLayer { alpha = 1f - nativeState.wallFade },
                tabs = railTabs,
                selection = tabs,
                follow = tabFollow,
                counts = { type -> if (type == null) progress.count else state.collectionCounts?.getCount(type) },
                // 跨 tab 落点解析期间与进页恢复焦点期间抑制 tab 的选中 (兜底: 万一
                // 瞬时焦点飘到某个标签上, 不能让它改写目标 tab 的选择)
                onSelectByFocus = { type -> if (!gridFocus.switching && !restorePending) tabs.moveTo(type) },
                onSelect = { type -> if (!gridFocus.switching && !restorePending) tabs.select(type, fromRail = true) },
                // 长按标签: 去排序窗口, 焦点落在这个标签上 (见上方 openTabOrder)
                onLongPress = { type -> openTabOrder(type, type == null) },
                focusScope = focus,
                tabFocusKeys = tabFocusKeys,
                navigationLocked = { selectedTabFocusPending },
                onTabFocusChanged = { index, focused ->
                    if (focused) {
                        focusedTabTvIndex = index
                        if (index == selectedTabTvIndex()) {
                            selectedTabFocusPending = false
                        } else if (selectedTabFocusPending) {
                            // 正等着"选中的标签获焦" (focusSelectedTab 已发过请求), 焦点却落到了
                            // 别的标签 —— 只能是系统兜底/焦点重分配塞来的: 用户的左右键在按下时
                            // 就清掉本标志 (onUserNavigation), 长按期间标签行又被 navigationLocked
                            // 锁着. 把请求再发一遍 (下面 notifyFocusFallbackSettled 只重试**还挂着
                            // 的** scope 请求, 请求已被消耗/短路时就没人管了; 每次重发都由一次真实
                            // 获焦事件驱动, 不自旋). 不修的话高亮停在错的标签, 而指示条/hero 还在
                            // 选中 tab 上 —— 登录返回后偶发的"焦点跑到第一个标签"就是这个形状.
                            collectionLogger.info { "TvCollection: 等选中标签期间焦点落到 $index, 改派回选中标签" }
                            focusSelectedTab()
                        }
                        // 返回页首帧还压在详情页退场层后面时, 网格锚点虽已附着却会拒绝送焦;
                        // 系统随后把焦点塞到首标签, 以这个真实的"页面已可聚焦"事件重试原目标.
                        focus.notifyFocusFallbackSettled()
                    } else if (focusedTabTvIndex == index) {
                        focusedTabTvIndex = -1
                    }
                },
                // 标签间导航也算用户接手: 取消挂起的网格落点解析, 否则它的 onEmptyIdle
                // 会把焦点拉回"选中的标签"(选中态比焦点滞后一帧, 于是像是被拉回上一个标签)
                onUserNavigation = {
                    // **不在这里调 focus.notifyUserNavigation()**: 页面根的 tvFocusNavSignal 是外层
                    // onPreviewKeyEvent, 每次按键必先于本行跑过一遍, 再报一次只会让一次按键推进
                    // 两次代数 —— 网格送焦的取消判据就得靠"在协程里重取基线"去躲那个中间态, 而
                    // 重取会吞掉真正的用户取消 (见 TvGridFocusState.SendFocusEffect).
                    selectedTabFocusPending = false
                },
                onNavigateDown = {
                    if (tabs.selected == null) {
                        // 进「追更」: 标签上还在等方向键松开的选择当场换上, 回上次那张卡 (没进过就是第一行); 刚换过去的这一帧还没组合出来, 由送焦效应接着送
                        tabs.commit()
                        focusProgress()
                        true
                    } else {
                        // 进网格 (见 enterWall): 标签上还在等方向键松开的选择当场换上; 上到标签行再下来回到刚才看的那一行, 换过 tab
                        // (切 tab 时 lastFocusedCard 重置成 -1) 从第一行进; 没有卡时退到错误横幅 (登录/重试按钮)
                        tabs.enterWall(
                            gridFocus = gridFocus,
                            wall = nativeState,
                            visitedWall = { lastFocusedCard >= 0 },
                            hasCards = { switched ->
                                if (switched) {
                                    // 刚换上的那份下一帧才排出来: 按收藏计数判断, 计数没到当有 (送焦等数据, 空了由网格接线取消)
                                    tabs.selected?.let { state.collectionCounts?.getCount(it) } != 0
                                } else {
                                    nativeState.surface?.firstIndexBelowTopLine() != null
                                }
                            },
                            onNoCards = { runCatching { errorCardFocusRequester.requestFocus() } },
                        )
                    }
                },
                onExitLeft = { railEnter?.requestFocus() },
            )

            // 过渡期的隐形焦点驻留点 (改收藏状态让条目离开本 tab 时焦点先躲到这里,
            // 机制与摆放位置的讲究见 [TvFocusTransitAnchor]; 与时间表换天共用同一实现).
            // extraCanFocus: 改收藏状态那条路径上没有挂起的落点请求 (要等条目真的从列表消失才发),
            // 锚点得靠这个条件保持可聚焦
            TvFocusTransitAnchor(
                requester = transitAnchor,
                switching = { gridFocus.switching },
                // 驻留期间的按键被锚点吞掉, 不算用户接管 (否则在途送焦被取消, 焦点落回标签行)
                scope = focus,
                // 「追更」那几条路 (送焦进追更页、长按跳到网格的卡) 也先躲在这里
                extraCanFocus = { awaitingRemovalSubjectId != null || progressFocusPending || gridEnterFromProgress != null },
                // 在途请求被取消 / 等条目消失结束: 焦点还在锚点上而锚点即将不可聚焦, 补落点到选中标签
                onStranded = { focusSelectedTab() },
            )

            // 列表加载出错时的错误横幅, 在标签行下面
            if (!progressSelected && items.loadState.hasError) {
                LoadErrorCard(
                    LoadError.fromCombinedLoadStates(items.loadState),
                    onRetry = { items.refresh() },
                    // 原生网格的顶线按它的高度往下让 (见 tvCollectionWallLayout)
                    Modifier.onSizeChanged { nativeErrorCardHeightPx = it.height }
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
        TouchPhonePullRefreshIndicator(pullRefresh)
    }
}

/** Hero 背景想用"下一集剧照"时返回该集 id (观看途中/追平连载); 其余状态用整部 backdrop. */
internal fun SubjectCollectionInfo.stillEpisodeIdOrNull(): Int? {
    val status = progressInfo.continueWatchingStatus
    return if (status is ContinueWatchingStatus.Continue || status is ContinueWatchingStatus.Watched) {
        progressInfo.nextEpisodeIdToPlay
    } else null
}

/** 交给共享流水线/展示层的最小描述, 见 [TvHeroMediaSpec]. */
internal fun SubjectCollectionInfo.toHeroMediaSpec(neighbors: TvHeroNeighbors = TvHeroNeighbors()) =
    TvHeroMediaSpec(
        subjectId = subjectId,
        preferNextEpisodeStill = stillEpisodeIdOrNull() != null,
        coverUrl = subjectInfo.imageLarge,
        neighbors = neighbors,
    )

/**
 * 悬浮分类标签行: 一整条浮在卡片上的玻璃胶囊 (照 tvOS 顶部标签栏, 配色见 TvGlassColors), 没选中的字降透明度, 选中的垫一块半透明
 * 浅灰片并加粗, 聚焦的换成浅色实底配黑字并抬起; 聚焦即选中, 下方网格等方向键松开才换 (见 [TvRailWallSelection]). 数字统计以小号淡色
 * 跟在标签后. 按下键把焦点送入下方网格 (没有卡时送进错误横幅).
 * 长按确认键 = [onLongPress] (排标签顺序).
 */
@Composable
private fun TvCollectionTabRow(
    /** 本行要摆的标签, 按显示顺序: null = 「追更」, 其余是分类 (见 [rememberTvCollectionTabOrder]). */
    tabs: List<UnifiedCollectionType?>,
    selection: TvRailWallSelection<UnifiedCollectionType?>,
    /** 手机上标签行跟着选中的走 (见 TouchPhoneTabRowFollow) */
    follow: TouchPhoneTabRowFollow,
    counts: (UnifiedCollectionType?) -> Int?,
    /** 左右键移到了这个标签 (网格等方向键松开才换). */
    onSelectByFocus: (UnifiedCollectionType?) -> Unit,
    /** 点按选中 (当场换). */
    onSelect: (UnifiedCollectionType?) -> Unit,
    onLongPress: (UnifiedCollectionType?) -> Unit,
    focusScope: TvFocusScope,
    tabFocusKeys: List<TvFocusKey>,
    navigationLocked: () -> Boolean,
    /** 某个标签获得/失去焦点 (下标按本行显示顺序); 进页落点循环靠它判断"选中的标签到位了没". */
    onTabFocusChanged: (index: Int, focused: Boolean) -> Unit,
    onUserNavigation: () -> Unit,
    onNavigateDown: () -> Boolean,
    /** 第一个标签按左: 进侧边栏. */
    onExitLeft: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 焦点下标记账 / "聚焦即选中"封印 / 左右键显式移动 / 连发守卫都在共享原语里 (见 TvFocusRail.kt), 选中与网格的先后见 TvRailWallSelection.
    // 标签恒在屏且必然可聚焦, 所以送焦直接 requestFocus, 不用走 scope 请求 + 悬挂.
    val rail = rememberTvFocusRail(
        scope = focusScope,
        keyAt = { index -> tabFocusKeys[index] },
        onMove = { index -> runCatching { focusScope.requesterOf(tabFocusKeys[index]).requestFocus() } },
    )
    // 卡片墙上越过网格顶线的卡照常从标签行底下滑过 (不压暗)
    TvCollectionGlassTabBar(
        modifier
            // 长按方向键的移动频率上限 (全局上限, 高于系统连发; 同新番时间表的日期行)
            .tvFocusMoveRateLimit()
            .tvFocusRailKeys(
                state = rail,
                itemCount = { tabs.size },
                onUserNavigation = onUserNavigation,
                onNavigateDown = onNavigateDown,
                // 第一个标签按左进侧边栏 (按住的连发也算) —— 本页唯一的左出口
                onLeftEdge = onExitLeft,
                // 从空网格回落标签的那一小段窗口只吞长按残余连发. 新的一次独立按键仍可取消
                // 程序化落点并正常导航, 避免极端情况下目标始终拒焦时把标签行永久锁住.
                preSwallow = { event -> navigationLocked() && event.isAutoRepeat == true },
            ),
    ) {
        tabs.forEachIndexed { index, type ->
            TvCollectionGlassRailTab(
                rail = rail,
                index = index,
                item = type,
                selection = selection,
                label = type?.displayTextTv() ?: stringResource(Lang.collection_tv_progress_tab),
                detail = counts(type)?.toString(),
                onSelectByFocus = { onSelectByFocus(type) },
                onClick = { onSelect(type) },
                onFocusChanged = { f -> onTabFocusChanged(index, f) },
                // 短按同点击 (选中); 长按去排顺序 (遥控器的确认键挂在 clickable 之前接管, 见 tvLongPressKey; 手指长按走 onLongClick)
                modifier = Modifier.tvLongPressKey(onLongPress = { onLongPress(type) }, onShortPress = { onSelect(type) })
                    .touchPhoneTabFollow(follow) { selection.selected == type },
                onLongClick = if (LocalTvTouchInputEnabled.current) ({ onLongPress(type) }) else null,
            )
        }
    }
}

/**
 * 玻璃标签栏 (照 tvOS 顶部标签栏, 配色见 TvGlassColors): 一整条玻璃胶囊, 里面横排 [TvCollectionGlassTab]. 追番页的分类标签行与
 * 标签排序页共用, 两边长得一样; 高度由调用方给 ([TV_COLLECTION_TAB_ROW_HEIGHT]). 手机上画成一颗颗独立胶囊 ([TouchPhoneTabChipRow]).
 */
@Composable
internal fun TvCollectionGlassTabBar(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    if (isTouchPhone()) return TouchPhoneTabChipRow(modifier, content)
    Row(
        modifier
            .tvGlassBackground(CircleShape)
            .padding(horizontal = TV_COLLECTION_TAB_BAR_PADDING),
        horizontalArrangement = Arrangement.spacedBy(TV_COLLECTION_TAB_GAP),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * 玻璃标签栏里的一个标签: 没选中的字降透明度, 选中的垫一块半透明浅灰片, 聚焦的换成浅色实底配黑字并抬起 (配色见 TvGlassColors).
 * 字在各状态下都是同一档粗体 (见 [tvGlassLabelStyle]).
 * [count] (或 [detail], 新番时间表的日期) 以小号淡色跟在后面; [dot] = 字的右上角一个红点 (有没看过的东西, 通知弹窗的签).
 * 焦点与点击挂在 [modifier] 上, [focused] 由调用方按 onFocusChanged 记好传进来. 手机上画成 [TouchPhoneTabChip] (不画聚焦).
 */
@Composable
internal fun TvCollectionGlassTab(
    label: String,
    selected: Boolean,
    focused: Boolean,
    modifier: Modifier = Modifier,
    count: Int? = null,
    detail: String? = count?.toString(),
    dot: Boolean = false,
) {
    if (isTouchPhone()) return TouchPhoneTabChip(label, selected, modifier, detail, dot)
    val glass = tvGlassColors()
    // 进页 / 返回本页的落点落在这个标签上 (标签栏常驻, 组合出来的头几帧里拿到焦点): 聚焦态当场到位, 不先按未聚焦画出来再抬一遍
    val landing by rememberTvFocusLandingWindow()
    // 选中片与聚焦片各是一层, 只动透明度 (照 tvOS: 聚焦的白片淡入淡出): 按颜色插值的话"没有片"得写成 Color.Transparent,
    // 那是 alpha 0 的**黑** —— 淡入途中先经过半透明深灰, 浅色主题下到达的标签先黑一下再变白. 选中片只在没聚焦时露出,
    // 与聚焦片同一时长交叉淡入淡出. 两层的进度只在绘制里读
    val focusLayer by animateFloatAsState(if (focused) 1f else 0f, tvGlassFocusSpec(focused, landing), label = "tabFocusPlatter")
    val selectLayer by animateFloatAsState(
        if (selected && !focused) 1f else 0f,
        tvGlassFocusSpec(focused, landing),
        label = "tabSelectPlatter",
    )
    val labelColor by animateColorAsState(
        when {
            focused -> glass.focusedContent
            selected -> glass.selectedContent
            else -> glass.idleContent
        },
        tvGlassFocusSpec(focused, landing),
        label = "tabLabel",
    )
    Row(
        modifier
            .selectedSemantics(selected)
            .tvGlassFocusLift(focused, CircleShape, snap = landing)
            .drawBehind {
                val outline = CircleShape.createOutline(size, layoutDirection, this)
                if (selectLayer > 0f) drawOutline(outline, glass.selectedPlatter, alpha = selectLayer)
                if (focusLayer > 0f) drawOutline(outline, glass.focusedPlatter, alpha = focusLayer)
            }
            .padding(horizontal = TV_COLLECTION_TAB_PADDING_HORIZONTAL, vertical = TV_COLLECTION_TAB_PADDING_VERTICAL),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            Text(
                label,
                color = labelColor,
                style = tvGlassLabelStyle(),
                maxLines = 1,
                softWrap = false,
            )
            if (dot) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = TV_COLLECTION_TAB_DOT_OFFSET)
                        .size(TV_COLLECTION_TAB_DOT_SIZE)
                        .background(MaterialTheme.colorScheme.error, CircleShape),
                )
            }
        }
        detail?.let {
            Text(
                it,
                color = labelColor.copy(alpha = labelColor.alpha * 0.7f),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}

/**
 * 胶囊行里的一枚 (追番页的分类标签、新番时间表的日期共用): [TvCollectionGlassTab] 的外观, 挂 [rail] 的焦点锚点与"聚焦即选中"
 * (本行左右键移过来的才算, 见 tvFocusRailItem), 点按同样选中. 选没选中 ([item] 是不是 [selection] 选中的那一项) 在本组合里判断:
 * 换选中时只有选中态变了的两枚重组, 胶囊行与页面都不重组. [modifier] 挂在焦点接线外面 (胶囊的高度与底板、确认键的长按).
 *
 * @param onSelectByFocus 本行左右键移到了这一枚; 默认 [TvRailWallSelection.moveTo] (海报墙等方向键松开才换)
 * @param onClick 点按; 默认 [TvRailWallSelection.select] (当场换)
 * @param onLongClick 手指长按 (遥控器确认键的长按由调用方挂在 [modifier] 上, 见 tvLongPressKey); null = 不认
 */
@Composable
internal fun <T> TvCollectionGlassRailTab(
    rail: TvFocusRailState,
    index: Int,
    item: T,
    selection: TvRailWallSelection<T>,
    label: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    onSelectByFocus: () -> Unit = { selection.moveTo(item) },
    onClick: () -> Unit = { selection.select(item, fromRail = true) },
    onFocusChanged: (focused: Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    // 焦点按 onFocusChanged 记 (见 FocusHighlight.kt 开头: 收集交互事件会丢掉进页那一次 Focus)
    var focused by remember { mutableStateOf(false) }
    val selected by remember(selection, item) { derivedStateOf { selection.selected == item } }
    // 触屏 (平板 / iPad) 上不画聚焦的样子, 只画选中: 点了别的标签 / 左右滑换了标签之后焦点还停在原来那枚, 画出来就是两枚同时有颜色
    val touchInput = LocalTvTouchInputEnabled.current
    TvCollectionGlassTab(
        label = label,
        selected = selected,
        focused = focused && !touchInput,
        detail = detail,
        modifier = modifier
            // 无条件挂: 链上元素个数恒定, 选中态变化不会重建其后的焦点节点
            .tvFocusRailItem(
                state = rail,
                index = index,
                onFocusChanged = { f ->
                    focused = f
                    onFocusChanged(f)
                },
                onSelectByFocus = onSelectByFocus,
            )
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(interactionSource, indication = null, onLongClick = onLongClick, onClick = onClick)
                } else {
                    Modifier.clickable(interactionSource, indication = null, onClick = onClick)
                },
            ),
    )
}

/**
 * 本页分类标签的显示顺序: 用户排过的那份 ([ThemeSettings.tvCollectionTabOrder]) 对齐到当前全集.
 *
 * 排过之后集合仍可能变 (以后加/删分类), 所以一律经 [resolveSavedOrder]: 缺的按默认位置补回,
 * 不认识的丢掉 —— 自定义页与本页共用这一个函数, 两边才不会排出两个样子.
 */
@Composable
internal fun rememberTvCollectionTabOrder(): List<UnifiedCollectionType> {
    val saved = LocalThemeSettings.current.tvCollectionTabOrder
    return remember(saved) { resolveSavedOrder(saved, TV_COLLECTION_TABS) }
}

/** 标签行上的全部标签 (null = 「追更」): 分类按 [rememberTvCollectionTabOrder], 「追更」插在用户排的位置 (见 [tvCollectionRailTabs]). */
@Composable
internal fun rememberTvCollectionRailTabs(): List<UnifiedCollectionType?> {
    val tabOrder = rememberTvCollectionTabOrder()
    val progressIndex = LocalThemeSettings.current.tvCollectionProgressTabIndex
    return remember(tabOrder, progressIndex) { tvCollectionRailTabs(tabOrder, progressIndex) }
}

/** 分类 [tabOrder] 中间插上「追更」(null), 排第 [progressIndex] 个 (见 ThemeSettings.tvCollectionProgressTabIndex; 超出两头按排在两头). */
internal fun tvCollectionRailTabs(tabOrder: List<UnifiedCollectionType>, progressIndex: Int): List<UnifiedCollectionType?> =
    tabOrder.toMutableList<UnifiedCollectionType?>().apply { add(progressIndex.coerceIn(0, size), null) }

@Composable
internal fun UnifiedCollectionType.displayTextTv(): String {
    return when (this) {
        UnifiedCollectionType.WISH -> stringResource(Lang.subject_collection_wish)
        UnifiedCollectionType.DOING -> stringResource(Lang.subject_collection_doing)
        UnifiedCollectionType.DONE -> stringResource(Lang.subject_collection_done)
        UnifiedCollectionType.ON_HOLD -> stringResource(Lang.subject_collection_on_hold)
        UnifiedCollectionType.DROPPED -> stringResource(Lang.subject_collection_dropped)
        UnifiedCollectionType.NOT_COLLECTED -> stringResource(Lang.subject_collection_uncollected)
    }
}

/**
 * TV 追番页分类 tab 的**默认**顺序: 想看 在看 搁置 看过 抛弃. 用户排过之后以他排的为准
 * (见 [rememberTvCollectionTabOrder]); 这份仍是"全集"与补位基准, 加新分类时按它该在的位置插.
 *
 * 仅影响本页展示与左右导航次序; [UserCollectionsState] 内部仍按 [COLLECTION_TABS_SORTED] 的下标
 * 存取, 使用处经类型换算.
 */
internal val TV_COLLECTION_TABS = listOf(
    UnifiedCollectionType.WISH,
    UnifiedCollectionType.DOING,
    UnifiedCollectionType.ON_HOLD,
    UnifiedCollectionType.DONE,
    UnifiedCollectionType.DROPPED,
)

/** 默认的整排: 「追更」最前, 分类按 [TV_COLLECTION_TABS] (声明在它后面: 同一文件的顶层属性按先后初始化). */
internal val TV_COLLECTION_RAIL_TABS: List<UnifiedCollectionType?> = listOf(null) + TV_COLLECTION_TABS

/** 每个标签常驻一个事件驱动焦点锚点; 下标按 [TV_COLLECTION_TABS] 的显示顺序. */
private data class CollectionTabFocusKey(val index: Int) : TvFocusKey

/**
 * 重新进入本页时等收藏计数到达的上限 (毫秒). 超时就按当前 (可能为空的) 计数定分类,
 * 不让"等计数"把进页焦点拖在半空.
 */
private const val TV_COLLECTION_COUNTS_WAIT_MILLIS = 3000L

/** 把焦点送进「追更」页时等它组合出来、数据从库里读出来的上限 (毫秒); 超时回到选中的标签. */
private const val TV_COLLECTION_PROGRESS_FOCUS_WAIT_MILLIS = 3000L

/** 从「追更」行尾按右换到网格时等新网格排出卡的上限 (毫秒); 超时落第一行. */
private const val TV_COLLECTION_GRID_ENTER_WAIT_MILLIS = 1500L

/**
 * 从「追更」行缘换到 [type] 那一份网格: [windowY] = 出发那张卡的中线在窗口里的纵坐标 (null = 量不到, 落第一行); [direction] = 往哪边换
 * (+1 右边, 落那一行行首; −1 左边, 落行末).
 */
private data class TvCollectionGridEnter(val type: UnifiedCollectionType, val windowY: Int?, val direction: Int)

/** 「追更」在网格页里占的 key (见 TvNativeGridPageRows): 各分类网格的 key 是分类下标, 从 0 起. */
private const val TV_COLLECTION_PROGRESS_GRID_KEY = -1

/**
 * 等"改了收藏状态的条目"从当前 tab 列表消失的上限 (毫秒). 需覆盖一次网络往返 + 分页刷新;
 * 超时只是收尾兜底 (把焦点从隐形锚点送走), 正常路径远早于此.
 */
private const val TV_COLLECTION_AWAIT_REMOVAL_TIMEOUT_MILLIS = 5000L

/**
 * 追番页海报墙的几何 (见 [TvNativeGridWallLayout]), 页面与「海报墙大小」的预览页共用. [errorTopPx] = 标签行下面错误横幅的高度 (没有是 0),
 * 网格顶线往下让开它. 背景图恒用"卡片态"渐变 (见 TV_CARD_HERO_TUNING).
 */
@Composable
internal fun tvCollectionWallLayout(errorTopPx: Int = 0): TvNativeGridWallLayout {
    val density = LocalDensity.current
    val railWidth = tvRailInset()
    val windowSize = LocalWindowInfo.current.containerSize
    val pageWidth = with(density) { if (windowSize.width > 0) windowSize.width.toDp() else 960.dp } - railWidth
    val pageHeight = with(density) { if (windowSize.height > 0) windowSize.height.toDp() else 540.dp } - touchPhoneCollectionHeightInset()
    // 列数与卡宽按海报墙大小算 (见 tvPosterWallGrid), 标签行与 hero 照常
    val nativeGrid = with(density) { tvPosterWallGrid(tvGridPageWallContentWidth(), LocalTvPosterWallScale.current) }
    val nativeColumns = nativeGrid.columns
    val nativeCardWidth = nativeGrid.cardWidth
    val nativeCardHeight = nativeCardWidth / TV_PORTRAIT_CARD_COVER_RATIO
    val heroWidth = pageWidth - TV_COLLECTION_START_PAD - tvPageEndPad()
    // hero 态聚焦行离网格顶线多远: 行落在三页对齐的 TV_POSTER_WALL_HERO_ROW_TOP. 网格顶线在标签行下面、隔着简介到网格的间距
    // (简介块画在原生视图里, 不占布局高度)
    val wallHeroLinePx = with(density) {
        (TV_POSTER_WALL_HERO_ROW_TOP - TV_COLLECTION_TOP_PAD - TV_COLLECTION_TAB_ROW_HEIGHT - TV_COLLECTION_HERO_TO_GRID_GAP).roundToPx()
    }
    val nativeMetrics = with(density) {
        val backdropHeightPx = (pageHeight * TV_CARD_HERO_TUNING.backdropHeight).roundToPx()
        // 页面比参照高高 (界面缩放调小) 时背景图跟着变大: hero 态聚焦行与简介块下沿一起下移, 行落在背景图的同一处 (见 tvHeroScaleShift), 100% 时是 0
        val heroShiftPx = tvHeroScaleShift(pageHeight, TV_POSTER_WALL_HERO_ROW_TOP).roundToPx()
        TvNativeGridPageMetrics(
            pageWidthPx = pageWidth.roundToPx(),
            pageHeightPx = pageHeight.roundToPx(),
            // 标签行 + 过渡锚点 (1dp) + 错误横幅 (有的话) + 简介到网格的间距
            gridTopPx = (TV_COLLECTION_TOP_PAD + TV_COLLECTION_TAB_ROW_HEIGHT + TV_TRANSIT_ANCHOR_SIZE + TV_COLLECTION_HERO_TO_GRID_GAP)
                .roundToPx() + errorTopPx,
            grid = TvNativeGridMetrics(
                columns = nativeColumns,
                startPx = TV_GRID_START_BLEED.roundToPx(),
                endPx = tvPageEndPad().roundToPx(),
                topBleedPx = TV_GRID_TOP_BLEED.roundToPx(),
                // 手机上网格往下一直画到屏底, 从底栏下面透过去 (可见区不变, 末行照样滚得出底栏)
                bottomBleedPx = (TV_POSTER_WALL_BOTTOM_BLEED + touchPhoneBarUnderlap()).roundToPx(),
                endMarginPx = tvPosterWallEndMargin(nativeCardHeight, TV_POSTER_WALL_CARD_FOCUS_STYLE.focusScale).roundToPx(),
                heroLinePx = wallHeroLinePx + heroShiftPx,
                fadeDistancePx = TV_CARD_FADE_DISTANCE.toPx(),
            ),
            backdropWidthPx = (backdropHeightPx * TV_BACKDROP_ASPECT_RATIO).roundToInt(),
            backdropHeightPx = backdropHeightPx,
            heroLeftPx = TV_COLLECTION_START_PAD.roundToPx(),
            heroTopPx = (TV_COLLECTION_TOP_PAD + TV_COLLECTION_TAB_ROW_HEIGHT + TV_COLLECTION_TABS_TO_HERO_GAP).roundToPx(),
            heroWidthPx = heroWidth.roundToPx(),
            heroHeightPx = TV_COLLECTION_WALL_HERO_INFO_HEIGHT.roundToPx() + heroShiftPx,
            titleWidthPx = (heroWidth * TV_CARD_HERO_TUNING.titleWidth).roundToPx(),
            summaryWidthPx = (heroWidth * TV_CARD_HERO_TUNING.summaryWidth).roundToPx(),
            // 网格从收起的侧边栏底下画过 (同探索页): 最左一列的放大与投影不在页面左缘被裁掉
            bleedLeftPx = railWidth.roundToPx(),
        )
    }
    return TvNativeGridWallLayout(nativeColumns, nativeCardWidth, nativeMetrics)
}

/** 内容左侧留白: 页面从屏幕左缘铺起 (侧边栏盖在上面), 内容左缘 = 侧边栏收起宽度 48dp + 此值, 与探索页一致. */
internal val TV_COLLECTION_START_PAD = 16.dp

/** 页面顶部留白 (tab 行之上). */
internal val TV_COLLECTION_TOP_PAD = 24.dp

/** 玻璃标签栏里: 两端离胶囊边的留白、标签之间的空、每个标签的片的内边距. */
private val TV_COLLECTION_TAB_BAR_PADDING = TV_GLASS_TAB_BAR_PADDING
private val TV_COLLECTION_TAB_GAP = TV_GLASS_TAB_GAP
private val TV_COLLECTION_TAB_PADDING_HORIZONTAL = TV_GLASS_TAB_PADDING_HORIZONTAL
private val TV_COLLECTION_TAB_PADDING_VERTICAL = TV_GLASS_TAB_PADDING_VERTICAL

/** 签上红点的大小与它往字外探出去多少 (同原生版 TvNativeGlassTabs) */
private val TV_COLLECTION_TAB_DOT_SIZE = 8.dp
private val TV_COLLECTION_TAB_DOT_OFFSET = 8.dp

/** Tab 行到 Hero 信息块 (标题) 的间距. */
private val TV_COLLECTION_TABS_TO_HERO_GAP = 10.dp

/** 玻璃标签栏的定高 (标签的片 = 一行字 24 + 上下各 4, 胶囊比它高一截): 网格顶线与 Hero 信息块的高度由它倒推, 见 [TV_COLLECTION_WALL_HERO_INFO_HEIGHT]. */
internal val TV_COLLECTION_TAB_ROW_HEIGHT = TV_GLASS_TAB_ROW_HEIGHT

/**
 * 网格上方的间距: 卡片墙是 Tab 行 (及错误横幅) 到网格顶线, hero 态是 Hero 信息块 (简介底部) 到聚焦行.
 * 聚焦卡放大时顶边向上伸出 7.6~9dp, 这段要盖得住, 否则第一行放大的卡会顶到简介最后一行.
 */
private val TV_COLLECTION_HERO_TO_GRID_GAP = 16.dp

/**
 * hero 态的 Hero 信息块高度 (标题 + 评分/连载行 + 个人状态行 + 简介): 从 Tab 行下方 [TV_COLLECTION_TABS_TO_HERO_GAP] 处往下长,
 * 下沿停在聚焦行 (三页对齐的 [TV_POSTER_WALL_HERO_ROW_TOP]) 上方 [TV_COLLECTION_HERO_TO_GRID_GAP] 处; 标题与信息行之外的高度全给简介.
 */
private val TV_COLLECTION_WALL_HERO_INFO_HEIGHT = TV_POSTER_WALL_HERO_ROW_TOP - TV_COLLECTION_HERO_TO_GRID_GAP -
        TV_COLLECTION_TOP_PAD - TV_COLLECTION_TAB_ROW_HEIGHT - TV_COLLECTION_TABS_TO_HERO_GAP

/**
 * 本页的诊断日志: 只在"焦点被塞到了不该去的地方、由页面自愈改派"时打一条 —— 那是偶发的
 * (系统兜底/焦点重分配挑的时机), 事后只有日志分得清"焦点自己跑了"与"用户按的".
 */
private val collectionLogger = logger("TvCollectionPage")

/**
 * 「直接播这一部」播哪一集 (追番页卡片上的播放键、手机长按卡片菜单里的播放 / 后台播放): 看完全部则从第一集重温, 其余接着播
 * progressInfo.nextEpisodeIdToPlay (追平连载时它指回已看完的最新一集, 即重温最新一集), 没有就第一集; 没有分集信息时 null。
 */
internal fun SubjectCollectionInfo.playKeyEpisodeId(): Int? = when (progressInfo.continueWatchingStatus) {
    is ContinueWatchingStatus.Done -> episodes.firstOrNull()?.episodeId
    else -> progressInfo.nextEpisodeIdToPlay ?: episodes.firstOrNull()?.episodeId
}
