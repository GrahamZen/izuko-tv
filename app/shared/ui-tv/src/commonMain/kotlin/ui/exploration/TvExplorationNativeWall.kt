/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration

import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.data.models.preference.TvExploreLayout
import me.him188.ani.app.data.models.episode.preferredDisplayName
import me.him188.ani.app.data.models.recommend.RecommendedSubjectInfo
import me.him188.ani.app.data.models.recommend.preferredDisplayName
import me.him188.ani.app.data.models.subject.ContinueWatchingStatus
import me.him188.ani.app.data.models.subject.FollowedSubjectInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.preferredDisplayName
import me.him188.ani.app.data.models.subject.subjectInfo
import me.him188.ani.app.data.recommendation.RecommendationGroup
import me.him188.ani.app.data.recommendation.RecommendationGroupKind
import me.him188.ani.app.tools.rememberWeekTexts
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_COLUMN_SPACING
import me.him188.ani.app.ui.foundation.tv.nativeview.TvExploreSurface
import me.him188.ani.app.ui.foundation.tv.nativeview.withNsfwCards
import me.him188.ani.app.ui.foundation.tv.nativeview.withNsfw
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.stateOf
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.TvHeroMediaPipelineState
import me.him188.ani.app.ui.foundation.tv.TvNextEpisodeMedia
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeBackdropTarget
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCard
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeExploreItem
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeExploreListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeExploreMetrics
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeHeroSource
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeHeroStatus
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeHeroText
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTextSpan
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeWallBackdropTarget
import me.him188.ani.app.ui.foundation.tv.rememberTvTitleLogoLookup
import me.him188.ani.app.ui.foundation.tv.rememberTvTmdbTitles
import me.him188.ani.app.ui.foundation.tv.tvHeroBangumiSummary
import me.him188.ani.app.ui.foundation.tv.tvHeroNextEpisodeName
import me.him188.ani.app.ui.foundation.tv.tvHeroSecondaryContentColor
import me.him188.ani.app.ui.foundation.tv.tvHeroTmdbFallbackSummary
import me.him188.ani.app.ui.foundation.tv.tvHeroTmdbSummary
import me.him188.ani.app.ui.foundation.tv.tvHeroTmdbSummaryPending
import me.him188.ani.app.ui.foundation.tv.tvHeroTmdbTextPending
import me.him188.ani.app.ui.foundation.tv.TvPageBackdropGeometry
import me.him188.ani.app.ui.foundation.tv.tvTitle
import me.him188.ani.app.ui.foundation.tv.tvUseOriginalTitle
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.exploration_continue_watching
import me.him188.ani.app.ui.lang.exploration_tv_air_date
import me.him188.ani.app.ui.lang.exploration_tv_all_caught_up
import me.him188.ani.app.ui.lang.exploration_tv_minutes_left
import me.him188.ani.app.ui.lang.exploration_tv_next_episode
import me.him188.ani.app.ui.lang.exploration_tv_watched_latest
import me.him188.ani.app.ui.lang.playback_history_episode_label
import me.him188.ani.app.ui.lang.subject_progress_updates_on
import me.him188.ani.app.ui.lang.tv_continue_episode
import me.him188.ani.app.ui.settings.tv.formatTvTemplate
import me.him188.ani.app.ui.subject.AiringLabelState
import me.him188.ani.app.ui.subject.collection.rememberTvProgressNow
import me.him188.ani.app.ui.subject.collection.rememberTvProgressStrings
import me.him188.ani.app.ui.subject.collection.tvProgressCardLine
import me.him188.ani.app.ui.subject.rememberSubjectStatusStrings
import me.him188.ani.datasources.api.toLocalDateOrNull
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/*
 * 探索页海报墙: 页面 (TvExplorationPage) 管数据、hero 媒体流水线、换挡规则、焦点簿记、返回键分层、导航;
 * 画面与焦点在 [TvExploreSurface] (安卓是原生的 TvNativeExploreView, 别的端是 Compose 版). 本文件是两边的接线: 列表项 / 两路 hero 内容 /
 * 程序化落点 → 画面, 画面的焦点与 hero 态 → 页面 (TvNativeExploreListener 由页面实现), 以及返回本页 (页面重建) 时的恢复.
 */

/**
 * 海报墙在页面这一侧的状态: 画面 ([surface])、hero 态 (跨导航保存, 返回本页时停在 hero 态)、交给主壳画整屏底色的黑度与分界线, 以及页面
 * 重建时恢复用的列表停位 / 各行行首与上次停的那张.
 */
@Stable
internal class TvExplorationNativeState(
    heroActive: Boolean,
    internal var savedScrollPx: Int,
    internal val savedRowLeft: HashMap<String, Int>,
    internal val savedRowFocused: HashMap<String, Int>,
    wallOpened: Boolean = false,
    /** 各行停在哪 (见 [TvExploreSurface.rowScrollPositions]). */
    internal val savedRowScroll: HashMap<String, Pair<Int, Int>> = HashMap(),
    bigCarousel: Boolean = false,
) {
    var surface: TvExploreSurface? by mutableStateOf(null)
        internal set
    val focusRequester = FocusRequester()

    /** hero 态 (页面的返回键按它开关). */
    var heroActive: Boolean by mutableStateOf(heroActive)
        internal set

    /** 整屏黑度 (hero 态进度) 与轮播分界线 (px, 从页面顶算), 主壳画底色时读. */
    var tone: Float by mutableFloatStateOf(0f)
        internal set
    var splitY: Float by mutableFloatStateOf(Float.NaN)
        internal set

    /** 标题此刻显示的条目 (观察放大转场的缩回用). */
    internal var titleSubjectId: Int? by mutableStateOf(null)

    /** 菜单锚点 (长按卡片): 条目, 封面在窗口里的框. */
    internal var menu: Pair<Int, Rect>? by mutableStateOf(null)

    /** 最近一次交给视图的「各行从第一张看起」(见 [TvRecRowsRestart]); 每个只做一次, 重建视图也不再做. */
    internal var appliedRowsRestart: TvRecRowsRestart? = null

    /** hero 态模糊背景点开途中 (对焦还没到位、还没进详情页, 见 TvNativeExploreView.heroBlur): 返回键取消点开. */
    internal var wallOpening: Boolean by mutableStateOf(false)

    /** hero 态模糊背景点开进了详情页 (跨导航保存: 返回时页面重建也从清晰图起), 回到本页倒放. */
    internal var wallOpened: Boolean by mutableStateOf(wallOpened)

    /** 点开之后本页离开过前台 (真进了详情页); 恢复出来的状态算离开过. */
    internal var wallOpenLeft: Boolean = wallOpened

    /** 平板模式停在大图状态 (顶上拉到停靠位停住的, 跨导航保存: 进新番时间表、点轮播进详情页再回来照样是大图). */
    internal var bigCarousel: Boolean = bigCarousel

    /** 触屏上手指按着轮播时停住它 (画面报手指, 页面管自动翻页) */
    internal val carouselHold = TvCarouselTouchHold()

    /** 退出 hero 态 (返回键). */
    fun exitHero() {
        surface?.setHeroActive(false)
        heroActive = false
    }

    /** 记下视图此刻的停位与各行位置 (页面重建时恢复). */
    internal fun capture() {
        val v = surface ?: return
        savedScrollPx = v.scrolledPx
        savedRowLeft.clear()
        savedRowLeft.putAll(v.rowLeftIndex)
        savedRowFocused.clear()
        savedRowFocused.putAll(v.rowFocusedIndexMap)
        savedRowScroll.clear()
        savedRowScroll.putAll(v.rowScrollPositions)
        heroActive = v.heroActive
        bigCarousel = v.bigCarousel
    }
}

@Composable
internal fun rememberTvExplorationNativeState(): TvExplorationNativeState =
    rememberSaveable(saver = TvExplorationNativeStateSaver) {
        TvExplorationNativeState(heroActive = false, savedScrollPx = 0, savedRowLeft = HashMap(), savedRowFocused = HashMap())
    }

private val TvExplorationNativeStateSaver = Saver<TvExplorationNativeState, ArrayList<Any>>(
    save = { state ->
        state.capture()
        arrayListOf(
            state.heroActive,
            state.savedScrollPx,
            ArrayList(state.savedRowLeft.keys),
            ArrayList(state.savedRowLeft.values),
            ArrayList(state.savedRowFocused.keys),
            ArrayList(state.savedRowFocused.values),
            state.wallOpened,
            ArrayList(state.savedRowScroll.keys),
            ArrayList(state.savedRowScroll.values.map { it.first }),
            ArrayList(state.savedRowScroll.values.map { it.second }),
            state.bigCarousel,
        )
    },
    restore = { list ->
        @Suppress("UNCHECKED_CAST")
        fun <T> at(i: Int) = list[i] as T
        val leftKeys: List<String> = at(2)
        val leftValues: List<Int> = at(3)
        val focusedKeys: List<String> = at(4)
        val focusedValues: List<Int> = at(5)
        val scrollKeys = list.getOrNull(7) as? List<String> ?: emptyList()
        val scrollIndexes = list.getOrNull(8) as? List<Int> ?: emptyList()
        val scrollOffsets = list.getOrNull(9) as? List<Int> ?: emptyList()
        TvExplorationNativeState(
            heroActive = at(0),
            savedScrollPx = at(1),
            savedRowLeft = HashMap(leftKeys.zip(leftValues).toMap()),
            savedRowFocused = HashMap(focusedKeys.zip(focusedValues).toMap()),
            wallOpened = list.getOrNull(6) as? Boolean ?: false,
            savedRowScroll = HashMap(scrollKeys.zip(scrollIndexes.zip(scrollOffsets)).toMap()),
            bigCarousel = list.getOrNull(10) as? Boolean ?: false,
        )
    },
)

/**
 * 探索页用不用钉死锚点版式 (设置「探索页风格」选了固定焦点, 见 TvExploreLayout). 平板触屏照旧是海报墙.
 */
@Composable
internal fun tvExploreFixedAnchor(): Boolean =
    LocalThemeSettings.current.tvExploreLayout == TvExploreLayout.FixedFocus && !LocalTvTouchInputEnabled.current

/** 页面要这些行从第一张看起 (推荐换一批, 见 TvNativeRowWallView.restartRows). 按实例区分: 每换一批一个新的. */
internal class TvRecRowsRestart(val rows: (String) -> Boolean)

/** 还能接着推荐的行尾放几张占位: 翻得比接得快时焦点先落在占位上, 接上的新卡在原位顶掉它们 (见 TV_NATIVE_CARDS_TAIL_SLACK). */
private const val TV_REC_AUTO_LOAD_PLACEHOLDERS = 2

/** 循环行 (见 TvNativeExploreItem.Row.loopPeriod) 把这一行重复多少遍: 一直按住右键也要走一分钟多才到头. */
private const val TV_EXPLORE_LOOP_COPIES = 100

/** 继续观看横版卡 (订阅的下一集剧照) 剧照的宽高比, 同详情页选集卡 */
private const val TV_EXPLORE_WIDE_CARD_RATIO = 16f / 9f

/** 继续观看横版卡大约是竖海报的几倍宽 (定一排几张, 见 [tvExploreWideColumns]) */
private const val TV_EXPLORE_WIDE_CARD_WIDTH_SCALE = 1.5f

/** 继续观看横版卡一排几张: 竖海报一排 [columns] 张 ÷ 1.5 取最近的整数 (6 张 → 4 张, 7 → 5, 5 → 3). */
internal fun tvExploreWideColumns(columns: Int): Int =
    (columns / TV_EXPLORE_WIDE_CARD_WIDTH_SCALE).roundToInt().coerceAtLeast(1)

/**
 * 继续观看横版卡 (订阅的下一集剧照) 的卡格宽高: 一排 [tvExploreWideColumns] 张正好铺满竖海报那一排 ([columns] 张 [cardWidth], 列距同竖海报),
 * 两种行的左右两边对齐. 卡格四边含聚焦框的空隙 [focusGap] (卡片样式的 gapPx, 海报墙大小缩放过), 剧照是卡格减去它, 正好 16:9
 * (同详情页的选集卡), 比竖海报矮. 照 tvOS 的网格 (一排 6 张竖版 260pt、4 张横版 410pt, 都铺满同一宽度): 1080p 默认 6 列时
 * 横版约是竖海报的 1.58 倍宽, 一屏四张, 同 Infuse「接下来」. 卡片样式与几何里那一行的行高都按它.
 */
internal fun tvExploreWideCardSize(cardWidth: Dp, columns: Int, focusGap: Dp): DpSize {
    val wideColumns = tvExploreWideColumns(columns)
    val rowWidth = cardWidth * columns + TV_POSTER_WALL_COLUMN_SPACING * (columns - 1)
    val width = (rowWidth - TV_POSTER_WALL_COLUMN_SPACING * (wideColumns - 1)) / wideColumns
    return DpSize(width, (width - focusGap * 2) / TV_EXPLORE_WIDE_CARD_RATIO + focusGap * 2)
}

/** [base] 重复 [copies] 遍的只读列表 (循环行), 不另存元素. */
private class TvLoopedCards(private val base: List<TvNativeCard?>, private val copies: Int) : AbstractList<TvNativeCard?>() {
    override val size: Int get() = base.size * copies
    override fun get(index: Int): TvNativeCard? = base[index % base.size]
}

/**
 * 原生海报墙的列表项 (结构见 TvNativeExploreList.kt): hero 占位 + 继续观看 (标题 + 一行) + 各组推荐 (标题 + 行).
 * 继续观看行放什么见 [TvContinueWatchingRow] (没有就没有这一行). 竖海报的卡上带集数观看进度条 (见 followedCardProgress), 番名下面写放送进度、
 * 有新集的画没看几集的角标 (见 tvProgressCardLine); 横版的 (订阅的下一集) 画那一集的剧照 ([continueImages], 取到之前空着),
 * 番名下面写第几集 · 集名, 进度条是那一集看到哪.
 * 还能接着推荐的组 ([RecommendationGroup.extendable]) 行尾多 [TV_REC_AUTO_LOAD_PLACEHOLDERS] 张占位: 往右翻快到头时页面自动接下一批
 * (见 TvExplorationPage), 接上的新卡顶掉它们.
 * 钉死锚点版式 ([tvExploreFixedAnchor]) 下未登录时的整份推荐 ([RecommendationGroupKind.FEED], 切成定长的几行) 按右循环: 行里是这几张重复很多遍.
 */
@Composable
internal fun rememberTvExplorationNativeItems(
    continueRow: TvContinueWatchingRow,
    continueImages: Map<Int, String>,
    recRows: List<TvRecRow>,
    recFlat: List<RecommendedSubjectInfo>,
    playHistories: List<EpisodeHistory>,
): List<TvNativeExploreItem> {
    val followedTitle = stringResource(Lang.exploration_continue_watching)
    val groupTitles = recRows.map { if (it.header) tvRecGroupTitle(it.group) else "" }
    val followed: List<FollowedSubjectInfo?>? = continueRow.items.takeIf { it.isNotEmpty() }
    val wide = continueRow.wide
    val episodeFormat = stringResource(Lang.tv_continue_episode)
    val episodeUnnamedFormat = stringResource(Lang.playback_history_episode_label)
    // NSFW 设为模糊时封面打码 (见 withNsfwCards; 隐藏的在数据那头已经去掉了, 见 SubjectNsfw)
    val nsfw = rememberNsfwPolicy()
    val fixedAnchor = tvExploreFixedAnchor()
    val useOriginalTitle = tvUseOriginalTitle()
    // 非中文界面: 查到过 TMDB 标题的番用它 (见 SubjectInfo.tvTitle)
    val tmdbTitles = rememberTvTmdbTitles()
    // 继续观看各卡的放送进度 (按卡的位置): 每分钟重算, 算出来没变 (List 按内容比) 下面整份列表就不重建
    val progressStrings = rememberTvProgressStrings()
    val now = rememberTvProgressNow()
    val timeZone = remember { TimeZone.currentSystemDefault() }
    val followedLines = remember(followed, progressStrings, now) {
        followed?.map { item -> item?.let { tvProgressCardLine(it.subjectCollectionInfo, progressStrings, now, timeZone) } }
    }
    return remember(
        continueRow, continueImages, recRows, recFlat, playHistories, followedTitle, groupTitles,
        nsfw.snapshot, useOriginalTitle, tmdbTitles, followedLines, fixedAnchor, episodeFormat, episodeUnnamedFormat,
    ) {
        val result = ArrayList<TvNativeExploreItem>()
        val loopRows = HashSet<String>()
        result.add(TvNativeExploreItem.Spacer(TV_WALL_HERO_SPACER_KEY))
        if (followed != null) {
            val followedCards: List<TvNativeCard?> = followed.mapIndexed { index, item: FollowedSubjectInfo? ->
                item?.subjectInfo?.let { subject ->
                    val title = tmdbTitles[subject.subjectId] ?: subject.preferredDisplayName(useOriginalTitle)
                    val pick = continueRow.picks.getOrNull(index)
                    if (wide && pick?.episode != null) {
                        val episode = pick.episode
                        val sort = episode.episodeInfo.sort.toString()
                        val name = episode.episodeInfo.preferredDisplayName(useOriginalTitle)
                        TvNativeCard(
                            imageUrl = continueImages[subject.subjectId],
                            title = title,
                            subtitle = if (name.isBlank()) formatTvTemplate(episodeUnnamedFormat, listOf(sort)) else formatTvTemplate(episodeFormat, listOf(sort, name)),
                            progress = pick.resume?.let { resume ->
                                resume.durationMillis?.takeIf { it > 0 }?.let { (resume.positionMillis.toFloat() / it).coerceIn(0f, 1f) }
                            },
                            subjectId = subject.subjectId,
                        )
                    } else {
                        val line = followedLines?.getOrNull(index)
                        TvNativeCard(
                            imageUrl = subject.imageLarge,
                            title = title,
                            subtitle = line?.subtitle,
                            progress = followedCardProgress(item, playHistories),
                            subjectId = subject.subjectId,
                            count = line?.count,
                        )
                    }
                }
            }
            result.add(TvNativeExploreItem.Header(TV_FOLLOWED_HEADER_KEY, followedTitle))
            result.add(TvNativeExploreItem.Row(TV_FOLLOWED_ROW_KEY, followedCards, wide = wide))
        }
        recRows.forEachIndexed { recRow, row ->
            if (row.header) result.add(TvNativeExploreItem.Header(tvRecHeaderKey(recRow), groupTitles[recRow]))
            val cards: List<TvNativeCard?> = List(row.size) { i ->
                recFlat.getOrNull(row.start + i)?.let {
                    TvNativeCard(imageUrl = it.imageLarge, title = tmdbTitles[it.bangumiId] ?: it.preferredDisplayName(useOriginalTitle), subjectId = it.bangumiId)
                }
            }
            // 占位接在一组的最后一行末尾 (能接着推荐的组都是一组一行; 切成多行的只有匿名推荐, 它不接)
            val lastRowOfGroup = recRows.getOrNull(recRow + 1)?.group !== row.group
            val placeholders = if (row.group.extendable && lastRowOfGroup) TV_REC_AUTO_LOAD_PLACEHOLDERS else 0
            result.add(TvNativeExploreItem.Row(tvRecRowKey(recRow), cards + List(placeholders) { null }))
            if (fixedAnchor && row.group.kind == RecommendationGroupKind.FEED) loopRows += tvRecRowKey(recRow)
        }
        result.withNsfwCards(nsfw).map { item ->
            if (item is TvNativeExploreItem.Row && item.key in loopRows && item.cards.isNotEmpty()) {
                item.copy(cards = TvLoopedCards(item.cards, TV_EXPLORE_LOOP_COPIES), loopPeriod = item.cards.size)
            } else {
                item
            }
        }
    }
}

/**
 * 原生海报墙本体: 建视图、把列表项 / 轮播 / 主题尺寸交给它, 把页面的程序化落点 ([cardFocusRequest] / [heroFocusRequest]) 转给它送焦, 观察放大
 * 转场的缩回 (标题让位 / 停跑马灯). [listener] 由页面实现 (焦点簿记、hero 媒体、导航都在那边).
 */
@Composable
internal expect fun TvExplorationNativeWall(
    state: TvExplorationNativeState,
    metrics: TvNativeExploreMetrics,
    cardWidth: Dp,
    items: List<TvNativeExploreItem>,
    carouselCount: Int,
    carouselIndex: () -> Int,
    fadeColor: Color,
    geometry: TvPageBackdropGeometry,
    splitGate: () -> Float,
    listener: TvNativeExploreListener,
    cardFocusRequest: () -> TvCardFocusRequest?,
    heroFocusRequest: () -> TvHeroFocusRequest?,
    farJumpRow: () -> String?,
    focusedRowKey: () -> String?,
    focusedCardIndex: () -> Int,
    menuFor: (subjectId: Int) -> @Composable (expanded: Boolean, onDismiss: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    rowsRestart: TvRecRowsRestart? = null,
)

/**
 * 两路 hero 内容 (热门轮播 / 聚焦卡) 交给原生: 背景图 (停稳后的展示目标, 见 rememberTvSettledHeroProvider)、真实目标 (按下即压暗)、
 * 文字 (滚动 / 连发中为 null, 见 rememberTvScrollHiddenProvider). 单独一个小组合: 这些都是每换一张卡就变的热状态, 只让这一块重组.
 */
@Composable
internal fun TvExplorationNativeSources(
    state: TvExplorationNativeState,
    heroPipeline: TvHeroMediaPipelineState,
    carouselRaw: () -> TvHeroTarget?,
    carouselDisplay: () -> TvHeroTarget?,
    carouselText: () -> TvHeroTarget?,
    cardRaw: () -> TvHeroTarget?,
    cardDisplay: () -> TvHeroTarget?,
    cardText: () -> TvHeroTarget?,
    autoAdvanced: () -> Boolean,
    infoCache: Map<Int, SubjectCollectionInfo>,
    episodeStillCache: Map<Int, TvNextEpisodeMedia>,
    summaryFallbackCache: Map<Int, String>,
    playHistories: () -> List<EpisodeHistory>,
) {
    val carousel = tvExplorationNativeSource(
        heroPipeline, carouselRaw(), carouselDisplay(), carouselText(), infoCache, episodeStillCache, summaryFallbackCache, playHistories,
    )
    val card = tvExplorationNativeSource(
        heroPipeline, cardRaw(), cardDisplay(), cardText(), infoCache, episodeStillCache, summaryFallbackCache, playHistories,
    )
    // NSFW 设为模糊时背景打码 (见 withNsfw)
    val nsfw = rememberNsfwPolicy()
    val shownCarousel = carousel.withNsfw(nsfw)
    val shownCard = card.withNsfw(nsfw)
    val surface = state.surface
    SideEffect {
        surface?.setSources(shownCarousel.copy(autoAdvanced = autoAdvanced()), shownCard)
    }
}

@Composable
private fun tvExplorationNativeSource(
    heroPipeline: TvHeroMediaPipelineState,
    raw: TvHeroTarget?,
    display: TvHeroTarget?,
    textTarget: TvHeroTarget?,
    infoCache: Map<Int, SubjectCollectionInfo>,
    episodeStillCache: Map<Int, TvNextEpisodeMedia>,
    summaryFallbackCache: Map<Int, String>,
    playHistories: () -> List<EpisodeHistory>,
): TvNativeHeroSource {
    val spec = display?.toHeroMediaSpec()
    val url = heroPipeline.backdropUrl(spec)
    val underlay = heroPipeline.underlayUrl(spec)
    val backdrop = if (url != null && display != null) {
        // 完整档 + 4K 界面的下一集剧照: 停稳后原地升到原图; 取色用详情页铺的那张整部横版背景 (继续观看的剧照与它不同)
        TvNativeBackdropTarget(url, display.subjectId, underlay, upgradeUrl = heroPipeline.upgradeUrl(spec), seedUrl = heroPipeline.seriesBackdropUrl(spec))
    } else {
        null
    }
    // hero 态铺在整页底下的模糊背景 (设置里开了才用): 整部的横版背景图, 没有横版图时是竖版封面 (只铺模糊版, 不变清晰)
    val wall = if (display != null && spec != null) {
        heroPipeline.seriesBackdropUrl(spec)?.let { TvNativeWallBackdropTarget(it, display.subjectId, sharp = it != spec.coverUrl) }
    } else {
        null
    }
    val text = textTarget?.let { tvExplorationNativeHeroText(it, infoCache, episodeStillCache, summaryFallbackCache, playHistories) }
    return TvNativeHeroSource(
        backdrop = backdrop,
        dimming = raw?.subjectId != display?.subjectId,
        rawSubjectId = raw?.subjectId,
        text = text,
        wall = wall,
        cover = display?.coverUrl?.takeIf { it.isNotEmpty() }?.let { TvNativeBackdropTarget(it, display.subjectId) },
    )
}

/**
 * hero 文字: 标题; 条目信息到了才有 ★评分、开播状态 · 总集数 (总集数用正文色)、开播年月;
 * 继续观看的条目多一行下一集 (集号 · 集名 · 剩余分钟 / 已看完); 简介优先下一集的 TMDB 单集简介, 再整部简介, 再 Bangumi 兜底.
 */
@Composable
private fun tvExplorationNativeHeroText(
    target: TvHeroTarget,
    infoCache: Map<Int, SubjectCollectionInfo>,
    episodeStillCache: Map<Int, TvNextEpisodeMedia>,
    summaryFallbackCache: Map<Int, String>,
    playHistories: () -> List<EpisodeHistory>,
): TvNativeHeroText {
    // 标题 logo (设置里开了才有); 对应表里的条目不等条目信息, 表里没有的等原名到了再查
    val logo = rememberTvTitleLogoLookup(target.subjectId, infoCache[target.subjectId]?.subjectInfo?.name)
    val info = infoCache[target.subjectId]
        ?: return TvNativeHeroText(target.subjectId, target.title, infoReady = false, logo = logo.logo, logoPending = logo.pending)
    val secondary = tvHeroSecondaryContentColor().toArgb()
    val onSurface = LocalContentColor.current.toArgb()
    val strings = rememberSubjectStatusStrings()
    val airing = remember(info) { AiringLabelState(stateOf(info.airingInfo), stateOf(info.progressInfo)) }
    val meta = buildList {
        airing.progressText(strings)?.let { add(TvNativeTextSpan(it, secondary)) }
        airing.totalEpisodesText(strings)?.let {
            add(TvNativeTextSpan(" · ", onSurface))
            add(TvNativeTextSpan(it, onSurface))
        }
        val airDate = info.subjectInfo.airDate
        if (airDate.isValid) {
            add(TvNativeTextSpan("    " + stringResource(Lang.exploration_tv_air_date, airDate.year, airDate.month), secondary))
        }
    }
    val score = info.subjectInfo.ratingInfo.score
    // 「继续观看」那一行与追番页的同为主要色 (它加粗, 与下面的简介靠字重分开, 见 rememberTvNativeHeroTextStyle)
    val status = if (target.fromFollowed) tvExplorationNativeStatus(info, playHistories, onSurface) else null
    // 两张表是进程级共享的 (邻居预取会写进来): 收进 derivedStateOf, 写入别的条目时不重组
    // 非中文界面讲本条目的 TMDB 简介排在 Bangumi 的前面 (见 tvHeroTmdbSummary)
    val tmdbSummary = tvHeroTmdbSummary(target.subjectId)
    // Bangumi 与 bgm.tv 都没有简介、或只有日文时用 TMDB 的, 日文在前时从中文起 (见 tvHeroBangumiSummary)
    val tmdbFallbackSummary = tvHeroTmdbFallbackSummary(target.subjectId)
    // 非中文界面 TMDB 那段还没结果时 Bangumi 的先不显示 (见 tvHeroTmdbSummaryPending)
    val tmdbPending = tvHeroTmdbSummaryPending(target.subjectId)
    val tmdbTextPending = tvHeroTmdbTextPending(target.subjectId)
    val summary by remember(target, info, tmdbSummary, tmdbFallbackSummary, tmdbPending, tmdbTextPending) {
        derivedStateOf {
            val nextEpOverview = target.takeIf { it.fromFollowed }
                ?.let { episodeStillCache[it.subjectId]?.overview }
                ?.takeIf { it.isNotBlank() }
            nextEpOverview ?: tmdbSummary ?: if (tmdbPending) {
                ""
            } else {
                tvHeroBangumiSummary(info.subjectInfo.summary, summaryFallbackCache[target.subjectId], tmdbFallbackSummary, tmdbTextPending)
            }
        }
    }
    return TvNativeHeroText(
        subjectId = target.subjectId,
        title = info.subjectInfo.tvTitle(),
        infoReady = true,
        rating = score.takeIf { (it.toFloatOrNull() ?: 0f) > 0f },
        meta = meta,
        status = status,
        summary = summary,
        logo = logo.logo,
        logoPending = logo.pending,
    )
}

/** 继续观看的下一集行, 三态: 已看完最新一集 / 看到一半剩几分钟 / 下一集. */
@Composable
private fun tvExplorationNativeStatus(
    info: SubjectCollectionInfo,
    playHistories: () -> List<EpisodeHistory>,
    color: Int,
): TvNativeHeroStatus? {
    val nextEp = info.progressInfo.nextEpisodeIdToPlay?.let { nextId -> info.episodes.firstOrNull { it.episodeId == nextId } }
        ?: return null
    val epLabel = stringResource(Lang.playback_history_episode_label, nextEp.episodeInfo.sort.toString())
    val epName = tvHeroNextEpisodeName(info.subjectId, nextEp.episodeId, nextEp.episodeInfo)
    val caughtUp = info.progressInfo.continueWatchingStatus.let {
        it is ContinueWatchingStatus.Watched || it is ContinueWatchingStatus.Done
    }
    val remainingMinutes = if (caughtUp) {
        null
    } else {
        playHistories().firstOrNull { it.episodeId == nextEp.episodeId }?.let { history ->
            val duration = history.durationMillis
            if (duration != null && duration > 0 && history.positionMillis > 0) {
                // 向上取整: 剩 30 秒也显示 1 分钟
                (((duration - history.positionMillis).coerceAtLeast(0L) + 59_999) / 60_000).toInt().coerceAtLeast(1)
            } else {
                null
            }
        }
    }
    val lead = if (caughtUp || remainingMinutes != null) epLabel else stringResource(Lang.exploration_tv_next_episode, epLabel)
    val tail = when {
        caughtUp -> {
            val watchedStatus = info.progressInfo.continueWatchingStatus as? ContinueWatchingStatus.Watched
            val updatesOn = watchedStatus?.nextEpisodeAirDate?.toLocalDateOrNull()?.let { date ->
                stringResource(Lang.subject_progress_updates_on, rememberWeekTexts().format(date))
            }
            val caught = if (watchedStatus != null) {
                stringResource(Lang.exploration_tv_watched_latest)
            } else {
                stringResource(Lang.exploration_tv_all_caught_up)
            }
            " · " + caught + (updatesOn?.let { " · $it" } ?: "")
        }

        remainingMinutes != null -> " · " + stringResource(Lang.exploration_tv_minutes_left, remainingMinutes)
        else -> null
    }
    return TvNativeHeroStatus(lead = lead, name = epName.ifBlank { null }, tail = tail, color = color)
}
