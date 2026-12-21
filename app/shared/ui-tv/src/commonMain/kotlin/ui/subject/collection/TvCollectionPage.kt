/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.collection

import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.main.tvRailInset
import me.him188.ani.app.ui.main.tvPageEndPad
import me.him188.ani.app.ui.main.touchPhoneCollectionHeightInset
import me.him188.ani.app.ui.main.touchPhoneBarUnderlap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.him188.ani.app.ui.foundation.tv.TV_GLASS_TAB_BAR_PADDING
import me.him188.ani.app.ui.foundation.tv.TV_GLASS_TAB_GAP
import me.him188.ani.app.ui.foundation.tv.TV_GLASS_TAB_PADDING_HORIZONTAL
import me.him188.ani.app.ui.foundation.tv.TV_GLASS_TAB_PADDING_VERTICAL
import me.him188.ani.app.ui.foundation.tv.TV_GLASS_TAB_ROW_HEIGHT
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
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
import me.him188.ani.app.ui.downloads.TvSubscribeMenuItem
import me.him188.ani.app.ui.foundation.tv.prefetchTvTmdbSummary
import me.him188.ani.app.ui.foundation.widgets.selectedSemantics
import me.him188.ani.app.ui.main.TvPosterWallPreviewPage
import me.him188.ani.app.ui.foundation.AniDisplayTier
import me.him188.ani.app.ui.foundation.consumeHeldConfirmKey
import me.him188.ani.app.ui.foundation.focus.TV_TRANSIT_ANCHOR_SIZE
import me.him188.ani.app.ui.foundation.focus.TvFocusRailState
import me.him188.ani.app.ui.foundation.focus.tvFocusRailItem
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.LocalTvPosterWallTone
import me.him188.ani.app.ui.foundation.tv.TV_BACKDROP_ASPECT_RATIO
import me.him188.ani.app.ui.foundation.tv.TV_CARD_FADE_DISTANCE
import me.him188.ani.app.ui.foundation.tv.TV_CARD_HERO_TUNING
import me.him188.ani.app.ui.foundation.tv.TV_GRID_START_BLEED
import me.him188.ani.app.ui.foundation.tv.TV_GRID_TOP_BLEED
import me.him188.ani.app.ui.foundation.tv.TV_PORTRAIT_CARD_COVER_RATIO
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_BOTTOM_BLEED
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_CARD_FOCUS_STYLE
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_HERO_ROW_TOP
import me.him188.ani.app.ui.foundation.tv.tvHeroScaleShift
import me.him188.ani.app.ui.foundation.tv.TvHeroMediaCache
import me.him188.ani.app.ui.foundation.tv.TvHeroMediaSpec
import me.him188.ani.app.ui.foundation.tv.TvHeroNeighbor
import me.him188.ani.app.ui.foundation.tv.TvHeroNeighbors
import me.him188.ani.app.ui.foundation.tv.TvRailWallSelection
import me.him188.ani.app.ui.foundation.tv.focusScale
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridMetrics
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageMetrics
import me.him188.ani.app.ui.foundation.tv.nativeview.rememberTvNativeGridPageState
import me.him188.ani.app.ui.foundation.tv.prefetchTvSummaryFallback
import me.him188.ani.app.ui.foundation.tv.rememberTvHeroMediaPipeline
import me.him188.ani.app.ui.foundation.tv.rememberTvScrollHiddenProvider
import me.him188.ani.app.ui.foundation.tv.rememberTvSettledHeroProvider
import me.him188.ani.app.ui.foundation.tv.resolveTvHeroMedia
import me.him188.ani.app.ui.foundation.tv.tvGlassBackground
import me.him188.ani.app.ui.foundation.tv.tvGlassColors
import me.him188.ani.app.ui.foundation.tv.tvGlassFocusLift
import me.him188.ani.app.ui.foundation.tv.tvGlassFocusSpec
import me.him188.ani.app.ui.foundation.tv.tvGlassLabelStyle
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
import me.him188.ani.app.ui.lang.collection_tv_tab_order_title
import me.him188.ani.app.ui.lang.subject_collection_doing
import me.him188.ani.app.ui.lang.subject_collection_done
import me.him188.ani.app.ui.lang.subject_collection_dropped
import me.him188.ani.app.ui.lang.subject_collection_on_hold
import me.him188.ani.app.ui.lang.subject_collection_uncollected
import me.him188.ani.app.ui.lang.subject_collection_wish
import me.him188.ani.app.ui.main.LocalTvAdjustWindows
import me.him188.ani.app.ui.main.TvAdjustWindow
import me.him188.ani.app.ui.subject.collection.components.EditCollectionTypeDropDown
import me.him188.ani.app.ui.subject.details.layout.TvRewatchMenuItem
import me.him188.ani.app.ui.subject.details.layout.rememberTvRewatches
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.analytics.Analytics
import me.him188.ani.utils.analytics.AnalyticsEvent.Companion.SubjectEnter
import me.him188.ani.utils.analytics.recordEvent
import org.jetbrains.compose.resources.stringResource
import me.him188.ani.app.ui.downloads.LocalTvSubscribeFlow
import me.him188.ani.app.ui.downloads.changeCollectionHere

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
 * 分工: 标签行、网格送焦框架、新进 / 返回本页的落点、返回键分层、导航闸门、等条目离开本格的过渡、错误横幅都在共用的 [TvTabWallPage]
 * (订阅页同一套); 本页管收藏数据、hero 媒体流水线、收藏菜单与标签顺序;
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

    // 标签行上的全部标签: 用户排的分类顺序 (长按标签 / 动作面板「自定义标签顺序」).
    // 选中项仍按类型存取 (state 内部是 COLLECTION_TABS_SORTED 的下标), 所以重排只换展示与左右导航次序, 不会把内容切走
    val railTabs = rememberTvCollectionTabOrder()

    // 页面这里只取实例、不收集: 原生网格的接线 (TvCollectionNativeGrid) 已对同一缓存实例
    // collectWithLifecycle, 页面级再收集会有两个协程并发把每个分页 generation 灌进
    // 同一个 presenter —— 整表 diff 白做两遍, 还会互相竞争
    val items = remember(state.selectedTypeIndex) {
        state.getCollectionLazyPagingItems(state.selectedTypeIndex)
    }
    TvCollectionAutoRefresh(COLLECTION_TABS_SORTED[state.selectedTypeIndex], items)
    val wallItems = remember(items) { TvTabWallPagingItems(items) }
    // 原生海报墙在页面这一侧的状态 (hero 态、整屏黑度、各标签网格的位置, 见 TvNativeGridPageState). 背景图与 hero 文字只在
    // hero 态画; hero 流水线在卡片墙上照样跑 —— 它同时是详情页的预取
    val nativeState = rememberTvNativeGridPageState()

    val navigateToSubject: (SubjectCollectionInfo) -> Unit = { info ->
        Analytics.recordEvent(SubjectEnter) {
            put("source", "collection_card")
            put("subject_id", info.subjectId)
        }
        navigator.navigateSubjectDetails(
            subjectId = info.subjectId,
            placeholder = info.subjectInfo.toNavPlaceholder(),
        )
    }
    // 播放键: 直接进播放页, 播哪一集见 playKeyEpisodeId; 无分集信息退化为进详情页
    val navigateToPlay: (SubjectCollectionInfo) -> Unit = { info ->
        val episodeId = info.playKeyEpisodeId()
        if (episodeId != null) {
            Analytics.recordEvent(SubjectEnter) {
                put("source", "collection_play")
                put("subject_id", info.subjectId)
            }
            navigator.navigateEpisodeDetails(info.subjectId, episodeId)
        } else {
            navigateToSubject(info)
        }
    }
    // 播放历史 (响应式): 卡片进度条与 hero 剩余分钟, 退出播放器回本页自动更新
    val playHistories by playHistoryRepository.flow.collectAsStateWithLifecycle(emptyList())
    // 标签顺序: 长按一个标签或动作面板里的「自定义标签顺序」, 都开盖在本页上的排序窗口 (长按的那个标签是排序窗口里的焦点)
    val adjustWindows = LocalTvAdjustWindows.current
    val tabOrderTitle = stringResource(Lang.collection_tv_tab_order_title)
    // 手机上不开电视那个排序窗口, 开底下升起的排序面板 (见 TouchPhoneTabOrderSheet)
    val phoneTabOrder = isTouchPhone()
    var phoneTabOrderOpen by remember { mutableStateOf(false) }
    if (phoneTabOrderOpen) TouchPhoneTabOrderSheet(onDismiss = { phoneTabOrderOpen = false })
    val tabOrder = remember(adjustWindows, tabOrderTitle, phoneTabOrder) {
        if (phoneTabOrder) {
            TvTabWallTabOrder<UnifiedCollectionType>(
                title = tabOrderTitle,
                openFromTab = { _, _ -> phoneTabOrderOpen = true },
                openFromPanel = { phoneTabOrderOpen = true },
            )
        } else {
            adjustWindows?.let { windows ->
                TvTabWallTabOrder<UnifiedCollectionType>(
                    title = tabOrderTitle,
                    openFromTab = { type, onClosed -> windows.open(TvAdjustWindow.TabOrder(type, onClosed)) },
                    openFromPanel = { onClosed -> windows.open(TvAdjustWindow.TabOrder(null, onClosed = onClosed)) },
                )
            }
        }
    }

    TvTabWallPage(
        nativeState = nativeState,
        tabs = railTabs,
        gridTab = { COLLECTION_TABS_SORTED[state.selectedTypeIndex] },
        showGridTab = { type -> state.selectTypeIndex(COLLECTION_TABS_SORTED.indexOf(type)) },
        // 本页 tab 显示顺序与 state 的存储顺序不同 (见 TV_COLLECTION_TABS): 各分类网格的 key 是存储下标
        gridKeyOf = { type -> COLLECTION_TABS_SORTED.indexOf(type) },
        counts = { type -> state.collectionCounts?.getCount(type) },
        label = { type -> type.displayTextTv() },
        items = wallItems,
        subjectIdOf = { it.subjectId },
        onOpen = navigateToSubject,
        onPlay = navigateToPlay,
        // 动作面板「刷新本页」= 强制重拉当前分类 (默认只在进页/一小时定时同步时刷新)
        onRefresh = { state.refreshSelectedPage() },
        page = "collection",
        wallScalePage = TvPosterWallPreviewPage.COLLECTION,
        modifier = modifier,
        // 剧照偏好按每个邻居自己的观看状态定 (网格里"在看"与其余条目是混着的, 见 TvHeroNeighbor)
        heroNeighborOf = { n -> TvHeroNeighbor(n.subjectId, n.stillEpisodeIdOrNull() != null) },
        tabOrder = tabOrder,
    ) {
        // hero 的**展示**目标: 低特效档下连发导航期间不换背景图/文字, 停下来才换一次 (完整特效档
        // 原样直通). 下面的数据预取仍读真实的 hero —— 停下来时数据已在缓存里, 换挡不等网络.
        // 收 provider: 在组合体里读 hero 会把那次读记到这一块上, 每换一格跟着重组, 正是
        // hero 内容收 lambda 交给原生接线 (只让那一小块随换卡重组) 想避免的事. 机理与实测数据见 [rememberTvSettledHeroProvider]
        // 进出 hero 态那一刻背景图与文字当场换到聚焦的那张 (返回键远跳落地后排队的确认, 焦点刚到就进 hero 态)
        val heroDisplay = rememberTvSettledHeroProvider(flushOn = { nativeState.heroActive }, target = hero)
        // hero **文字**的展示目标, 与背景图分开: 低特效档下网格滚动 (换行) 期间为 null, 停稳后才是
        // 最后聚焦那张; 完整档透传. 机理与实测见 TvScrollActivity
        val heroTextDisplay = rememberTvScrollHiddenProvider(flushOn = { nativeState.heroActive }, target = hero)

        // hero 媒体全部走 TvHeroMediaCache (进程级, 四个 TV 页共用): 原先本页各存一份 remember 表,
        // 于是同一部作品从探索页进详情页有图、从本页进没图 —— 见那里的 KDoc
        val episodeStillCache = TvHeroMediaCache.nextEpisodeMedia
        val summaryFallbackCache = TvHeroMediaCache.summaryFallbacks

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
                hero()?.let { info -> info.toHeroMediaSpec(heroNeighbors(info.subjectId)) }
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
                hero()?.takeIf { it.subjectId == s.subjectId }
                    ?.let { TvHeroMediaCache.putSubjectInfo(s.subjectId, it) }
            },
            // hero 的简介与标题先用 TMDB 界面语言的 (见 tvHeroTmdbSummary): 列表自带条目信息, 和图同时取
            afterSettle = { s ->
                hero()?.takeIf { it.subjectId == s.subjectId }?.let { launch { tmdb.prefetchTvTmdbSummary(it) } }
            },
            afterResolve = { s ->
                val info = hero()
                if (info?.subjectId == s.subjectId && info.subjectInfo.summary.isBlank()) {
                    launch { bangumiSummaryService.prefetchTvSummaryFallback(s.subjectId) }
                }
                true
            },
        )

        // 卡片长按弹出的收藏下拉 (与探索页一致, 锚在原生网格报上来的封面框上); 打开后短暂吞掉长按残余的确认键, 避免误触第一项.
        // remember: 工厂传给原生网格的接线 (TvCollectionNativeGrid), 每次新实例都会让它跟着重组
        // 末尾的「重温」见 TvRewatches: 重温中收藏类型那几项都不勾
        val rewatches = rememberTvRewatches()
        val wall = this
        val collectionMenuFor: (SubjectCollectionInfo) -> @Composable (expanded: Boolean, onDismiss: () -> Unit) -> Unit = remember {
            { info ->
                { expanded, onDismiss ->
                    // 开始重温后条目改成在看: 不在在看标签时同下面改成别的状态一样, 先躲开、等它离开; 没开始成就送回原卡
                    val rewatch = rewatches.of(
                        info.subjectId,
                        beforeStart = {
                            if (COLLECTION_TABS_SORTED[state.selectedTypeIndex] != UnifiedCollectionType.DOING) {
                                wall.awaitRemoval(info.subjectId)
                            }
                        },
                        onFailed = { wall.removalFailed(info.subjectId) },
                    )
                    val hereFlow = LocalTvSubscribeFlow.current
                    EditCollectionTypeDropDown(
                        currentType = info.collectionType.takeUnless { rewatch.rewatching },
                        expanded = expanded,
                        onDismissRequest = onDismiss,
                        onClick = { action ->
                            // 改成别的状态后本条目会离开当前 tab: 焦点先躲开, 等它消失再落到相邻那张 (见 TvTabWallScope.awaitRemoval).
                            //
                            // 这里现读 state (网格显示的分类), 不捕获组合时的值: 本工厂 remember 无 key
                            // (避免每次重组换实例让原生网格的接线跟着重组), 捕获的值会停在首次组合那一刻.
                            if (action.type != COLLECTION_TABS_SORTED[state.selectedTypeIndex]) {
                                wall.awaitRemoval(info.subjectId)
                            }
                            scope.launch {
                                runCatching { hereFlow.changeCollectionHere(info.subjectId, "", toaster) { setCollectionTypeUseCase(info.subjectId, action.type) } }
                                    .onFailure {
                                        // 改失败, 条目不会离开列表: 焦点送回原卡
                                        wall.removalFailed(info.subjectId)
                                        toaster.showLoadError(LoadError.fromException(it))
                                    }
                            }
                        },
                        // 卡片的菜单只有长按一个入口, 恒吞掉那次长按残余的确认键
                        modifier = Modifier.consumeHeldConfirmKey(),
                        // 摆在长按的那张卡旁边 (右边放得下放右边, 否则左边), 不压住封面
                        positionProvider = rememberTvBesideAnchorPositionProvider(),
                        trailingItems = { TvRewatchMenuItem(rewatch, info.collectionType, onDismiss) },
                        leadingItems = { TvSubscribeMenuItem(info.subjectId, info.subjectInfo.displayName, onDismiss) },
                    )
                }
            }
        }

        val heroFadeColor = LocalTvPosterWallTone.current?.heroColor ?: AniThemeDefaults.shellBackgroundColor
        // 海报墙本体 (见 TvCollectionNativeGrid.kt): 背景图 / hero 文字 / 网格都在原生视图里, 画在标签行底下.
        // 背景图恒用"卡片态"渐变, 观看途中优先下一集剧照, 缺失回退整部官方主图; 三级回落 + 封面兜底/垫底 (四页同构),
        // 语义见 TvHeroMediaPipelineState
        TvCollectionNativeGrid(
            state = nativeState,
            metrics = wallLayout.metrics,
            cardWidth = wallLayout.cardWidth,
            gridKey = gridKey,
            slideDirection = slideDirection,
            items = items,
            playHistories = { playHistories },
            heroRaw = hero,
            heroDisplay = heroDisplay,
            heroText = heroTextDisplay,
            heroPipeline = heroPipeline,
            episodeStillCache = episodeStillCache,
            summaryFallbackCache = summaryFallbackCache,
            fadeColor = heroFadeColor,
            gridFocus = gridFocus,
            farJump = farJump,
            onFarJumpConsumed = onFarJumpConsumed,
            callbacks = callbacks,
            menuFor = collectionMenuFor,
            landingIndex = landingIndex,
            extensions = extensions,
        )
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
internal val TV_COLLECTION_HERO_TO_GRID_GAP = 16.dp

/**
 * hero 态的 Hero 信息块高度 (标题 + 评分/连载行 + 个人状态行 + 简介): 从 Tab 行下方 [TV_COLLECTION_TABS_TO_HERO_GAP] 处往下长,
 * 下沿停在聚焦行 (三页对齐的 [TV_POSTER_WALL_HERO_ROW_TOP]) 上方 [TV_COLLECTION_HERO_TO_GRID_GAP] 处; 标题与信息行之外的高度全给简介.
 */
private val TV_COLLECTION_WALL_HERO_INFO_HEIGHT = TV_POSTER_WALL_HERO_ROW_TOP - TV_COLLECTION_HERO_TO_GRID_GAP -
        TV_COLLECTION_TOP_PAD - TV_COLLECTION_TAB_ROW_HEIGHT - TV_COLLECTION_TABS_TO_HERO_GAP

/**
 * 「直接播这一部」播哪一集 (追番页卡片上的播放键、手机长按卡片菜单里的播放 / 后台播放): 看完全部则从第一集重温, 其余接着播
 * progressInfo.nextEpisodeIdToPlay (追平连载时它指回已看完的最新一集, 即重温最新一集), 没有就第一集; 没有分集信息时 null。
 */
internal fun SubjectCollectionInfo.playKeyEpisodeId(): Int? = when (progressInfo.continueWatchingStatus) {
    is ContinueWatchingStatus.Done -> episodes.firstOrNull()?.episodeId
    else -> progressInfo.nextEpisodeIdToPlay ?: episodes.firstOrNull()?.episodeId
}
