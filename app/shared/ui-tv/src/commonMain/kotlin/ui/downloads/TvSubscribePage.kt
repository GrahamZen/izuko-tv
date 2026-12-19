/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.data.repository.subject.SetSubjectCollectionTypeOrDeleteUseCase
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.domain.foundation.LoadError
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.tools.WeekFormatter
import me.him188.ani.app.ui.foundation.consumeHeldConfirmKey
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.tv.TV_CARD_HERO_BACKDROP_GEOMETRY
import me.him188.ani.app.ui.foundation.tv.TV_PORTRAIT_CARD_COVER_RATIO
import me.him188.ani.app.ui.foundation.tv.TvHeroMediaCache
import me.him188.ani.app.ui.foundation.tv.TvHeroMediaPipelineState
import me.him188.ani.app.ui.foundation.tv.TvHeroMediaSpec
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCard
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageHost
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageState
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeHeroSource
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeWallBackdropTarget
import me.him188.ani.app.ui.foundation.tv.nativeview.rememberTvNativeGridPageState
import me.him188.ani.app.ui.foundation.tv.nativeview.withNsfw
import me.him188.ani.app.ui.foundation.tv.rememberTvHeroMediaPipeline
import me.him188.ani.app.ui.foundation.tv.resolveTvHeroMedia
import me.him188.ani.app.ui.foundation.tv.tvPageBackdropTreatment
import me.him188.ani.app.ui.foundation.tv.tvPosterWallBackground
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.rememberTvBesideAnchorPositionProvider
import me.him188.ani.app.ui.foundation.widgets.showLoadError
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_empty
import me.him188.ani.app.ui.lang.tv_subscribe_onboarding_start
import me.him188.ani.app.ui.lang.tv_subscribe_tab_empty
import me.him188.ani.app.ui.lang.tv_subscribe_tab_new_works_empty
import me.him188.ani.app.ui.lang.tv_subscribe_tab_new_works_empty_aired
import me.him188.ani.app.ui.subject.collection.TvTabWallScope
import me.him188.ani.app.ui.subject.collection.components.EditCollectionTypeDropDown
import me.him188.ani.app.ui.subject.collection.tvCollectionWallLayout
import me.him188.ani.app.ui.subject.details.layout.TvRewatchMenuItem
import me.him188.ani.app.ui.subject.details.layout.rememberTvRewatches
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.jetbrains.compose.resources.stringResource

/*
 * 订阅页标签下面的那面海报墙 (TvTabWallPage 的网格那一块): 选中的那一格 (按更新分, 见 tvSubscribeCards) 里订了的番, 每格一份网格,
 * 卡片上按确定进 hero 态 (订阅详情) —— 卡片墙原地淡没、左上角一张海报, 不画简介和大图 (只铺这部番的模糊背景), 卡右边是这部番的信息与一排按钮,
 * 下面一行已下载几集、每集一行的列表 (挂在网格上的扩展 TvSubscribePanelExtension, 内容见 TvSubscribeHeroPanel.kt).
 * 本文件管卡片、几何、订阅详情里冻住的数据、长按菜单、hero 背景; 标签栏、换格、落点、返回键分层都在 TvTabWallPage.
 */

/** 订阅页在页面这一侧的状态: 网格 ([grid], hero 态与位置跨导航保存)、hero 里的那几块与冻住的数据. */
@Stable
internal class TvSubscribePageState(
    val grid: TvNativeGridPageState,
    private val heroButtonName: MutableState<String>,
    private val heroRowKey: MutableState<String?>,
    private val frozenSaved: MutableState<String?>,
    private val heroSubjectSaved: MutableState<Int?>,
) {
    /** hero 态里上次从列表哪一行离开的 (那一行开播, 跨导航保存): 返回本页落点时用掉 (见 [TvSubscribePanelExtension.focusLanding]) */
    internal var heroRow: String?
        get() = heroRowKey.value
        set(value) {
            heroRowKey.value = value
        }

    /** hero 态里上次聚焦的那颗按钮 (跨导航保存): 从详情页、播放器返回回到它 */
    internal var heroButton: TvSubscribeButton
        get() = TvSubscribeButton.entries.firstOrNull { it.name == heroButtonName.value } ?: TvSubscribeButton.PLAY
        set(value) {
            heroButtonName.value = value.name
        }

    /** hero 态的信息、按钮与列表, 页面建好挂上 */
    var panel: TvSubscribePanel? by mutableStateOf(null)
        internal set

    /** hero 态里卡片墙停在进 hero 态 (或跨标签翻到这一格) 那一刻的数据, 连同是哪一格 (见 [TvSubscribeWall]); null = 跟着最新的 */
    internal var frozen: Pair<TvSubscribeTab, List<TvSubscribeCard>>? by mutableStateOf(null)
        private set

    /** [tab] 那一格冻住的数据 (不是这一格冻的不算) */
    internal fun frozenCards(tab: TvSubscribeTab): List<TvSubscribeCard>? = frozen?.takeIf { it.first == tab }?.second

    /**
     * 冻住 [tab] 那一格: 数据停在 [cards], 是哪几部、什么先后另存一份跨导航的 (去详情页、播放器再返回时本页是重新组合的, 照它拼回来:
     * hero 态与焦点按位置恢复, 拼回的先后不同就落到别的番上).
     */
    internal fun freeze(tab: TvSubscribeTab, cards: List<TvSubscribeCard>) {
        frozen = tab to cards
        frozenSaved.value = tvSubscribeFrozenKey(tab, cards)
    }

    /** 回到卡片墙: 跟着最新的数据, 跨导航存的那份与订阅详情开着的那一部一起清掉 */
    internal fun unfreeze() {
        frozen = null
        frozenSaved.value = null
        heroSubjectSaved.value = null
    }

    /** 跨导航存着的 [tab] 那一格冻住的数据, 照现在的卡 [allCards] 拼回来 (见 [tvSubscribeRestoreFrozen]); 没有为 null */
    internal fun savedFrozen(tab: TvSubscribeTab, allCards: List<TvSubscribeCard>): List<TvSubscribeCard>? =
        tvSubscribeRestoreFrozen(frozenSaved.value, tab, allCards)

    /** 订阅详情开着的那一部 (跨导航保存): 返回本页时恢复出来的不是它 (拼不回原来的先后) 就回卡片墙, 见 [TvSubscribeWall] */
    internal var heroSubject: Int?
        get() = heroSubjectSaved.value
        set(value) {
            heroSubjectSaved.value = value
        }

    /** 回到卡片墙时焦点要跟去的那部: 在 hero 里改了订阅, 它在卡片墙上挪了地方 */
    internal var followSubject: Int? = null
}

/** [heroOnly] = 单独一页的订阅详情: 海报墙一建好就在订阅详情里 (见 [TvSubscriptionDetailPage]) */
@Composable
internal fun rememberTvSubscribePageState(heroOnly: Boolean = false): TvSubscribePageState {
    val grid = rememberTvNativeGridPageState(heroActive = heroOnly)
    val heroButton = rememberSaveable { mutableStateOf(TvSubscribeButton.PLAY.name) }
    val heroRow = rememberSaveable { mutableStateOf<String?>(null) }
    val frozen = rememberSaveable { mutableStateOf<String?>(null) }
    val heroSubject = rememberSaveable { mutableStateOf<Int?>(null) }
    return remember(grid, heroButton, heroRow, frozen, heroSubject) { TvSubscribePageState(grid, heroButton, heroRow, frozen, heroSubject) }
}

/** hero 态里冻住的那一格跨导航存成的字: 「格名:条目 id,…」(见 [TvSubscribePageState.freeze]) */
internal fun tvSubscribeFrozenKey(tab: TvSubscribeTab, cards: List<TvSubscribeCard>): String =
    tab.name + ":" + cards.joinToString(",") { it.subjectId.toString() }

/**
 * 跨导航存着的冻住的那一格 ([saved], 见 [tvSubscribeFrozenKey]) 照现在的卡 [allCards] 拼回来: 先后照存的, 每部用它现在的卡
 * (在订阅详情里改了订阅、挪到别的格的也在); 取消了订阅的拼不回来, 跳过. 存的不是 [tab] 那一格、没存为 null.
 */
internal fun tvSubscribeRestoreFrozen(saved: String?, tab: TvSubscribeTab, allCards: List<TvSubscribeCard>): List<TvSubscribeCard>? {
    if (saved == null || saved.substringBefore(':') != tab.name) return null
    val byId = allCards.associateBy { it.subjectId }
    return saved.substringAfter(':', "").split(',').mapNotNull { it.toIntOrNull()?.let(byId::get) }
}

/**
 * 订阅页一格的海报墙: [tab] = 网格显示的那一格, [allCards] = 订阅页的卡 (还没读出来为 null),
 * [tabCards] = 这一格的 (最新的), [wallCards] = 墙上摆的 (hero 态里冻住的那份), [empty] = 整页一张卡都没有 (空页写暂无订阅、给「开始使用」).
 * 单独一页的订阅详情另给 [onLeaveHero] (离开订阅详情 = 离开那一页) 与 [snapshot] (补上了那部作品的快照, 见 [TvSubscribeSnapshot.with]).
 * 网格页的接线 ([wall]: 送焦、回调、落点、换格的 key) 来自 TvTabWallPage.
 *
 * 卡片墙上按确定进 hero 态: 卡片墙原地淡没, 左上角淡入这一部的海报 (TvNativeGridPageView.heroPosterTopPx), 右边是信息与按钮、下面是列表 (列表扩展).
 * 焦点直接到按钮, 列表里左右按卡片墙的顺序换上一部 / 下一部 (只换海报与内容, 墙不动; 退出时趁墙还看不见挪到换到的那张); 翻过这一格的头换到旁边有番的那一格
 * (往左落它的最后一部、往右落第一部; 墙看不见, 背后跟着换格, 见 TvTabWallScope.flipHeroTab); 按返回回卡片墙.
 * hero 态里卡片墙不换数据 ([TvSubscribePageState.frozen], 跨标签翻过去时冻住那一格的): 在 hero 里改订阅会让这部番挪位置 (开关新剧集、下完一集会换格, 取消订阅就整个离开), 当场换数据
 * hero 那一张就换成了别的番, 左右翻的顺序也乱了. 回到卡片墙再换, 焦点跟着这部番去它的新位置 (见 [tvSubscribeLanding]).
 */
@Composable
internal fun TvSubscribeWall(
    wall: TvTabWallScope<TvSubscribeCard>,
    tab: TvSubscribeTab,
    state: TvSubscribePageState,
    model: TvSubscribeModel,
    allCards: List<TvSubscribeCard>?,
    tabCards: List<TvSubscribeCard>?,
    wallCards: List<TvSubscribeCard>?,
    empty: Boolean,
    onLeaveHero: (() -> Unit)? = null,
    snapshot: TvSubscribeSnapshot? = null,
) {
    val scope = rememberCoroutineScope()
    // 订阅、引擎状态、本地的名字封面都读出来了才排 (见 rememberTvSubscribeCards): 先到的先排的话, 后到的 (要处理的、刚出新集的) 插在前面, 进页的落点被挤走
    val loaded = allCards != null
    val currentTabCards by rememberUpdatedState(tabCards.orEmpty())
    val currentAllCards by rememberUpdatedState(allCards)
    val shownCards = wallCards.orEmpty()
    val currentShownCards by rememberUpdatedState(shownCards)

    val texts = rememberTvSubscribeCardTexts()
    val warnColor = MaterialTheme.colorScheme.error.toArgb()
    val baseCards = remember(shownCards, texts, warnColor) {
        val timeZone = TimeZone.currentSystemDefault()
        shownCards.map { card ->
            val (line, warn) = tvSubscribeCardLineText(card.line, texts, timeZone) { WeekFormatter.System.format(it) }
            TvNativeCard(
                imageUrl = card.imageUrl,
                title = card.newWorks?.let { tvFill(texts.newWorksTitle, card.title) } ?: card.title,
                subtitle = line,
                subjectId = card.subjectId,
                subtitleColor = if (warn) warnColor else null,
                count = card.badgeCount,
            )
        }
    }
    // 在下的那几张卡补上下到多少: 进度一变只换这几张卡上的字, 不重排卡片 (卡片照不带进度的汇总排, 见 TvSubscribeModel.locals)
    val progress by model.downloadProgress.collectAsState()
    val nativeCards = remember(baseCards, progress) {
        val timeZone = TimeZone.currentSystemDefault()
        baseCards.mapIndexed { index, native ->
            val card = shownCards.getOrNull(index)
            val line = card?.line as? TvSubscribeCardLine.Downloading ?: return@mapIndexed native
            val shown = progress[card.subjectId]?.get(line.episodeId) ?: return@mapIndexed native
            val percent = tvSubscribeDownloadPercent(shown.fraction)
            native.copy(subtitle = tvSubscribeCardLineText(line, texts, timeZone, percent, paused = shown.paused, awaitingInfo = shown.awaitingInfo) { WeekFormatter.System.format(it) }.first)
        }
    }

    val heroActive = wall.nativeState.heroActive
    // 在订阅详情里取消了开着的那部、它在哪一格都没有卡了: 回卡片墙 (详情冻着它, 播放键、进度都对不上了), 焦点照下面落在原来那个位置附近.
    // 等数据变了才回 (不在按下取消订阅时就回: 那时墙还没换数据, 焦点回到的那张卡随后消失, 没人接)
    val heroSubject = wall.hero()?.subjectId
    // 离开订阅详情: 订阅页里回卡片墙; 单独一页的订阅详情 ([onLeaveHero]) 离开那一页
    val leaveHero = onLeaveHero ?: { wall.nativeState.exitHero() }
    val currentLeaveHero by rememberUpdatedState(leaveHero)
    LaunchedEffect(heroActive, heroSubject, allCards) {
        if (tvSubscribeHeroGone(heroActive, heroSubject, allCards)) currentLeaveHero()
    }
    // hero 态里冻住卡片墙 (数据都读出来了才冻: 页面重建时 hero 态先恢复, 冻成空墙 hero 里就没有卡了); 跨标签翻到别的格时冻那一格的;
    // 退出时数据变过就记下焦点要跟去的那部
    LaunchedEffect(heroActive, loaded, tab) {
        if (heroActive) {
            // 从详情页、播放器返回时照跨导航存的那份拼回来 (不然 hero 照位置恢复到最新数据上, 那一部挪了地方就成了别的番)
            if (state.frozen?.first != tab && loaded) state.freeze(tab, currentAllCards?.let { state.savedFrozen(tab, it) } ?: currentTabCards)
        } else {
            val frozen = state.frozenCards(tab)
            state.unfreeze()
            if (frozen != null && frozen != currentTabCards) state.followSubject = frozen.getOrNull(wall.lastFocusedCard())?.subjectId
        }
    }
    // 记下订阅详情开着的是哪一部; 返回本页后恢复出来的不是离开前那一部 (它取消了订阅, 拼不回原来的先后) 就回卡片墙,
    // 不把别的番当成它. 只在返回后第一次对 (之后左右换番照常记)
    var heroChecked by remember { mutableStateOf(false) }
    LaunchedEffect(heroActive, heroSubject, loaded) {
        if (!heroActive || heroSubject == null || !loaded) return@LaunchedEffect
        val before = state.heroSubject
        if (!heroChecked) {
            heroChecked = true
            if (before != null && before != heroSubject) {
                wall.nativeState.exitHero()
                return@LaunchedEffect
            }
        }
        state.heroSubject = heroSubject
    }
    // 回到卡片墙、换上了最新的数据: 焦点跟着这部番去它的新位置; 在 hero 里取消了订阅的, 墙上已经没有它: 落在原来那个位置附近;
    // 一张卡都不剩回标签栏
    LaunchedEffect(shownCards) {
        val id = state.followSubject ?: return@LaunchedEffect
        state.followSubject = null
        val index = wall.lastFocusedCard()
        if (shownCards.getOrNull(index)?.subjectId == id) return@LaunchedEffect
        val landing = tvSubscribeLanding(shownCards, id, index)
        if (landing == null) wall.focusSelectedTab() else wall.focusItem(landing)
    }

    val panel = rememberTvSubscribePanel(
        lastButton = { state.heroButton },
        onButtonFocused = { state.heroButton = it },
        onLeaveFromRow = { state.heroRow = it },
    )
    SideEffect {
        if (state.panel !== panel) state.panel = panel
        // 列表里翻过这一格的头: 换到旁边有番的那一格 (墙看不见, 背后跟着换)
        panel.onFlipPastEnd = { direction -> wall.flipHeroTab(direction) }
    }

    // 卡片长按弹出的收藏下拉 (同探索、追番、搜索、时间表): 前面是订阅的几项 (「订阅」打勾、「订阅详情」), 末尾「重温」; 打开后吞掉长按残余的确认键;
    // 新作通知的卡弹它自己的两项 (TvSubscribeNewWorksMenu).
    // 收藏状态先用本地条目里的, 菜单里改成了就当场记下 (本地条目要等下次读才变).
    // remember: 工厂只建一份, 页面重组时不换实例
    val setCollectionType = remember { GlobalKoin.get<SetSubjectCollectionTypeOrDeleteUseCase>() }
    val collectionTypes = remember { mutableStateMapOf<Int, UnifiedCollectionType>() }
    val rewatches = rememberTvRewatches()
    val toaster = LocalToaster.current
    val subjects by model.subjects.collectAsState()
    val currentSubjects by rememberUpdatedState(subjects)
    val onboarded by model.onboarded.collectAsState()
    val introduced by model.introduced.collectAsState()
    val subscribeFlow = LocalTvSubscribeFlow.current
    // 这个档没看过引导第一页: 第一次打开订阅页时引导自己出现一次 (两种订阅方式都是, 产品设计 4a B0.7; 可以跳过; 看过第一页就记下,
    // 之后空页上还有「开始使用」). 读出来之前 null, 不出
    LaunchedEffect(introduced, onboarded, subscribeFlow) {
        if (introduced == false && onboarded == false) subscribeFlow?.introOnFirstVisit()
    }
    val menuFor: (TvSubscribeCard) -> @Composable (expanded: Boolean, onDismiss: () -> Unit) -> Unit = remember {
        { card ->
            { expanded, onDismiss ->
                // 新作通知的卡不是一部作品: 只有「编辑」「关闭新作通知」两项
                val watch = card.newWorks
                if (watch != null) {
                    TvSubscribeNewWorksMenu(watch, expanded, onDismiss)
                } else {
                    val subjectId = card.subjectId
                    val type = collectionTypes[subjectId] ?: currentSubjects?.get(subjectId)?.info?.collectionType ?: UnifiedCollectionType.NOT_COLLECTED
                    val rewatch = rewatches.of(subjectId)
                    val hereFlow = LocalTvSubscribeFlow.current
                    EditCollectionTypeDropDown(
                        currentType = type.takeUnless { rewatch.rewatching },
                        expanded = expanded,
                        onDismissRequest = onDismiss,
                        onClick = { action ->
                            scope.launch {
                                runCatching { hereFlow.changeCollectionHere(subjectId, card.title, toaster) { setCollectionType(subjectId, action.type) } }
                                    .onSuccess { collectionTypes[subjectId] = action.type }
                                    .onFailure { toaster.showLoadError(LoadError.fromException(it)) }
                            }
                        },
                        modifier = Modifier.consumeHeldConfirmKey(),
                        // 摆在长按的那张卡旁边 (右边放得下放右边, 否则左边), 不压住封面
                        positionProvider = rememberTvBesideAnchorPositionProvider(),
                        trailingItems = { TvRewatchMenuItem(rewatch, type, onDismiss) },
                        leadingItems = { TvSubscribeMenuItem(subjectId, card.title, onDismiss) },
                    )
                }
            }
        }
    }
    val wallColor = tvPosterWallBackground()
    // hero 背景同详情页、追番页: 整部的 TMDB 横版图 (没有时回退封面), 走共用的 hero 媒体流水线; 只取 hero 那部, 不预取邻居
    val tmdb = remember { GlobalKoin.get<TmdbImageService>() }
    val collectionRepo = remember { GlobalKoin.get<SubjectCollectionRepository>() }
    val heroPipeline = rememberTvHeroMediaPipeline(
        tmdb = tmdb,
        fullVisualEffects = false,
        restartKey = Unit,
        spec = { wall.hero()?.tvSubscribeHeroSpec() },
        resolve = { s ->
            // 本地条目读到了就种进进程缓存: 解析链第一跳 (拿原名) 不发请求
            currentSubjects?.get(s.subjectId)?.info?.let { TvHeroMediaCache.putSubjectInfo(s.subjectId, it) }
            resolveTvHeroMedia(s.subjectId, collectionRepo, tmdb)
        },
        resolveNeighbor = { _, _ -> },
    )

    // 网格的几何用页面给的那一份: 顶线让开标签行下面的说明 (自动下载为什么暂停着) 与错误横幅
    TvNativeGridPageHost(
        state = wall.nativeState,
        metrics = wall.wallLayout.metrics,
        cardWidth = wall.wallLayout.cardWidth,
        // 每格一份网格, 换格时按标签栏的先后水平滑过 (各记各的位置)
        gridKey = wall.gridKey,
        slideDirection = wall.slideDirection,
        items = shownCards,
        cards = nativeCards,
        focusableCount = { currentShownCards.size },
        // 订阅详情就是 hero 态, 不看「海报上按确定」那一档
        heroEnabled = true,
        badge = null,
        fadeColor = wallColor,
        treatment = remember(wallColor) {
            tvPageBackdropTreatment(1f, topScrim = false, fadeColor = wallColor, geometry = TV_CARD_HERO_BACKDROP_GEOMETRY)
        },
        gridFocus = wall.gridFocus,
        farJump = wall.farJump,
        onFarJumpConsumed = wall.onFarJumpConsumed,
        // 卡片墙上按确定由视图自己进 hero 态, hero 态里卡上的确定由列表扩展接走 (到按钮); 点开 (onCardClick) 只有 hero 态里按「详情」对焦到位的那一下
        callbacks = wall.callbacks,
        menuFor = menuFor,
        landingIndex = wall.landingIndex,
        source = null,
        // 标签栏 (页面的, 见 TvTabWallPage) 与 hero 态右边的信息、按钮、列表
        extensions = remember(panel, wall.extensions) { wall.extensions + panel },
        heroPosterTop = TV_SUBSCRIBE_HERO_CARD_TOP,
        // 没看几集画在封面右上角 (同追番页「追更」)
        countBadge = true,
    ) {
        if (tvSubscribeShowsEmpty(loaded, tabCards, heroActive)) {
            // 一张卡都没有而还没走完过跟踪版本的引导: 底下一个按钮开引导 (同没登录时别的页上的登录按钮)
            val startOnboarding = empty && onboarded == false
            // 播出提醒里订阅不弹订阅弹窗, 新作通知只在导入收藏里能开
            val basic = model.rememberBasicSubscription()
            Column(
                Modifier.fillMaxSize().padding(horizontal = TV_SUBSCRIBE_EMPTY_PAD),
                verticalArrangement = Arrangement.spacedBy(TV_SUBSCRIBE_EMPTY_GAP, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    // 一张卡都没有 / 这一格下没有 (新作通知那一格写怎么开)
                    stringResource(
                        when {
                            empty -> Lang.tv_subscribe_empty
                            tab == TvSubscribeTab.NewWorks && basic -> Lang.tv_subscribe_tab_new_works_empty_aired
                            tab == TvSubscribeTab.NewWorks -> Lang.tv_subscribe_tab_new_works_empty
                            else -> Lang.tv_subscribe_tab_empty
                        },
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                if (startOnboarding) {
                    TvSubscribeButton(stringResource(Lang.tv_subscribe_onboarding_start), wall.emptyAction) { subscribeFlow?.startOnboarding() }
                }
            }
        }
    }
    TvSubscribeHero(wall, heroPipeline, panel, model, scope, onUnsubscribed = onLeaveHero ?: {}, snapshot)
    DisposableEffect(state) {
        onDispose { state.panel = null }
    }
}

/**
 * 订阅详情: 背景 ([TvSubscribeHeroBackdrop]) 与挂在网格上的信息、按钮、列表 ([TvSubscribeHeroContent]), 都跟着 hero 那部 ([TvTabWallScope.hero]).
 * 单独一个小组合: hero 换番时只这一块重组.
 */
@Composable
private fun TvSubscribeHero(
    wall: TvTabWallScope<TvSubscribeCard>,
    pipeline: TvHeroMediaPipelineState,
    panel: TvSubscribePanel,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    onUnsubscribed: () -> Unit,
    given: TvSubscribeSnapshot?,
) {
    val card = wall.hero()
    val saved by model.snapshot.collectAsState()
    val snapshot = given ?: saved
    TvSubscribeHeroBackdrop(wall.nativeState, pipeline, card)
    val watch = card?.newWorks
    if (watch != null) {
        // 新作通知的卡: 它的详情 (通知什么、哪天开的、通知过的新作), 关掉了回卡片墙
        TvSubscribeNewWorksHeroContent(panel, card, watch, model, onClosed = onUnsubscribed)
    } else {
        TvSubscribeHeroContent(
            panel, card, snapshot, model, scope,
            onUnsubscribed = onUnsubscribed,
            // 同别的页 hero 态里按确定: 模糊背景对焦变清晰 (海报与右边、下面的跟着淡没), 到位再进 (见 onCardClick)
            onOpenDetails = { wall.nativeState.surface?.openHeroPoster() },
        )
    }
}

/**
 * hero 背景交给原生 (同追番页的 TvCollectionNativeSource): 整部横版图的模糊版 (进详情页时对焦变清晰), 横版图还没取到时什么都不铺, 没有横版图时是封面的模糊版
 * (见 [TvHeroMediaPipelineState.seriesBackdropUrl]); 用户关了模糊背景就什么都不铺. 不画大图与简介.
 * 单独一个小组合: 背景图地址落表 (服务层热表) 时只这一块重组.
 */
@Composable
private fun TvSubscribeHeroBackdrop(grid: TvNativeGridPageState, pipeline: TvHeroMediaPipelineState, card: TvSubscribeCard?) {
    val url = pipeline.seriesBackdropUrl(card?.tvSubscribeHeroSpec())
    val source = card?.let {
        TvNativeHeroSource(
            backdrop = null,
            dimming = false,
            rawSubjectId = it.subjectId,
            text = null,
            // 横版图能变清晰 (按「详情」对焦进详情页, 同别的页 hero 态里按确定); 封面只铺模糊版
            wall = url?.let { u -> TvNativeWallBackdropTarget(u, it.subjectId, sharp = u != it.imageUrl) },
        )
    }
    // NSFW 设为模糊时背景打码 (见 withNsfw)
    val shown = source?.withNsfw(rememberNsfwPolicy())
    val surface = grid.surface
    SideEffect { if (shown != null) surface?.setSource(shown) }
}

/** hero 媒体流水线的输入: 封面做兜底 (卡片上就是这张) */
private fun TvSubscribeCard.tvSubscribeHeroSpec() = TvHeroMediaSpec(heroSubjectId, coverUrl = imageUrl.orEmpty())

/**
 * 订阅详情 (hero 态) 里那张海报多大: 同卡片墙上的卡 (随海报墙大小). 海报在第一列、封面顶在页面顶留白处 (标签栏在 hero 态淡掉),
 * 海报右边的按钮与封面底边 ([height] = 封面高) 对齐. 卡片墙自己的几何是页面给的那一份 ([TvTabWallScope.wallLayout]).
 */
internal class TvSubscribeHeroCardSize(val width: Dp, val height: Dp)

@Composable
internal fun tvSubscribeHeroCardSize(): TvSubscribeHeroCardSize {
    val width = tvCollectionWallLayout().cardWidth
    return TvSubscribeHeroCardSize(width, width / TV_PORTRAIT_CARD_COVER_RATIO)
}

/** 空页说明左右各让出这么多 */
private val TV_SUBSCRIBE_EMPTY_PAD = 96.dp

/** 空页上一句话与「开始用订阅」按钮之间 */
private val TV_SUBSCRIBE_EMPTY_GAP = 24.dp
