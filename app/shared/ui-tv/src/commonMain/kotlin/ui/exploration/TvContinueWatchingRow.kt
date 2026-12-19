/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.data.models.preference.TvContinueWatching
import me.him188.ani.app.data.models.subject.FollowedSubjectInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.network.SeriesGraphTableRepository
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.data.network.tmdbStillCardSizeUrl
import me.him188.ani.app.data.repository.player.EpisodePlayHistoryRepository
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.AbstractViewModel
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.main.TvContinueWatchingArt
import me.him188.ani.app.ui.main.TvContinueWatchingNextSeasons
import me.him188.ani.app.ui.main.TvContinueWatchingPick
import me.him188.ani.app.ui.main.TvContinueWatchingSources
import me.him188.ani.app.ui.main.continueWatchingArt
import me.him188.ani.app.ui.main.tvContinueWatchingPicks
import me.him188.ani.app.ui.main.withWatchedHere
import me.him188.ani.app.ui.subject.collection.rememberTvProgressNow

/**
 * 探索页「继续观看」那一行放的 (设置「继续观看」, 见 [TvContinueWatching]): 在看的番、订了的番里有下一集能看的 (竖海报),
 * 或同那几部的下一集 (横版剧照; 看完了的番接上下一季, 见 [TvContinueWatchingNextSeasons]). 选与排见 [tvContinueWatchingPicks] (同系统主屏频道).
 *
 * @property items 按显示顺序, 卡片、hero、长按菜单、播放键都按它; 空 = 没有这一行
 * @property picks 与 [items] 一一对应: 接着看的那一集
 * @property wide 横版剧照 (订阅的下一集)
 */
@Immutable
internal data class TvContinueWatchingRow(
    val items: List<FollowedSubjectInfo>,
    val picks: List<TvContinueWatchingPick>,
    val wide: Boolean,
) {
    fun getOrNull(index: Int): FollowedSubjectInfo? = items.getOrNull(index)
}

/**
 * 「继续观看」订阅那两种的数据与横版卡的图, 放在页面条目的 ViewModel 里 (条目在返回栈里就一直在): 进播放器再回来, 页面的组合拆掉又重建,
 * 这一行第一帧就在 (现收的话要等库读出来, 那段空窗里整行不在, 焦点先落到下面的推荐行, 行回来再跳回去), 横图也不用再取一遍.
 * 页面不在前台时库的订阅 5 秒后停, 回来先用停之前的那份、再换成新读的.
 */
internal class TvContinueWatchingViewModel : AbstractViewModel(Dispatchers.Main) {
    private val reads = GlobalKoin.get<SubscriptionReads>()
    private val collections = GlobalKoin.get<SubjectCollectionRepository>()

    /** 订阅设置 (「订阅」总开关); 读出来之前为 null */
    val config: StateFlow<SubscriptionSettings?> = reads.settingsFlow
        .stateIn(backgroundScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    /** 播放记录 (含墓碑), 按分集 id; 读出来之前为 null */
    val historyByEpisode: StateFlow<Map<Int, EpisodeHistory>?> = GlobalKoin.get<EpisodePlayHistoryRepository>().allHistoriesFlow
        .map { histories -> histories.associateBy { it.episodeId } }
        .stateIn(backgroundScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    /** 这个用户档订了的番在本地库里的条目, 并上本机记的看过 (见 TvContinueWatchingWatchedHere.kt) */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val subscribedInfos: Flow<List<SubjectCollectionInfo>> = reads.subscriptionsFlow.map { it.keys }.distinctUntilChanged()
        .flatMapLatest { ids -> collections.subjectCollectionsOfflineFlow(ids) }
        .withWatchedHere(reads.watchedHereFlow)

    /** 这个用户档订了的番在本地库里的条目 (设置选了订阅时收); 读出来之前为 null */
    val subscribed: StateFlow<TvContinueWatchingSources?> = subscribedInfos.map { TvContinueWatchingSources(it) }
        .stateIn(backgroundScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    /** 同 [subscribed], 连同看完了的番接上的下一季 (设置选了订阅的下一集时收, 见 [TvContinueWatchingNextSeasons]; 下一季也并上本机记的看过) */
    val subscribedWithNextSeasons: StateFlow<TvContinueWatchingSources?> =
        TvContinueWatchingNextSeasons(collections, GlobalKoin.get<SeriesGraphTableRepository>()).withNextSeasons(subscribedInfos)
            .combine(reads.watchedHereFlow) { sources, watched -> sources.withWatchedHere(watched) }
            .stateIn(backgroundScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    /** 横版卡的图的材料, 按条目 (见 [rememberTvContinueWatchingImages]) */
    val arts = mutableStateMapOf<Int, TvContinueWatchingArt>()

    /** 材料里没有那一集的剧照、为它再取过一次的 (条目, 集) */
    val refetched = HashSet<Pair<Int, Int>>()

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

/**
 * 按设置给出「继续观看」那一行: 在看的取 [followed] (探索页原来那份, 刷新照旧), 订阅的取这个用户档订了的番在本地库里的条目
 * (见 [TvContinueWatchingViewModel]). 「订阅」关着时照在看. 播放记录给接着看的那一集续播的位置; 每分钟按此刻重算 (新集到点播出).
 */
@Composable
internal fun rememberTvContinueWatchingRow(followed: List<FollowedSubjectInfo?>): TvContinueWatchingRow {
    val vm = viewModel { TvContinueWatchingViewModel() }
    val setting = LocalThemeSettings.current.tvContinueWatching
    val config by vm.config.collectAsStateWithLifecycle()
    // 读出来之前照开着 (默认开): 先显示订阅的、再换成在看, 比反过来闪一下少见
    val mode = if (setting != TvContinueWatching.Doing && config?.enabled == false) TvContinueWatching.Doing else setting
    val historyByEpisode by vm.historyByEpisode.collectAsStateWithLifecycle()
    val subscribed = when (mode) {
        TvContinueWatching.Doing -> null
        TvContinueWatching.Subscriptions -> vm.subscribed.collectAsStateWithLifecycle().value
        TvContinueWatching.NextEpisodes -> vm.subscribedWithNextSeasons.collectAsStateWithLifecycle().value
    }
    val now = rememberTvProgressNow()
    return remember(mode, followed, subscribed, historyByEpisode, now) {
        val histories = historyByEpisode.orEmpty()
        if (mode == TvContinueWatching.Doing) {
            val byId = followed.filterNotNull().associateBy { it.subjectCollectionInfo.subjectId }
            val picks = tvContinueWatchingPicks(byId.values.map { it.subjectCollectionInfo }, histories, now, onlyWatchable = false)
            TvContinueWatchingRow(picks.map { byId.getValue(it.info.subjectId) }, picks, wide = false)
        } else {
            // 订阅的下一集那一种跨季: 看完了的番换成下一季接着看的那一集 (见 tvContinueWatchingPicks)
            val picks = tvContinueWatchingPicks(subscribed?.infos.orEmpty(), histories, now, onlyWatchable = true, nextSeasonOf = subscribed?.nextSeasonOf)
            val items = picks.map { FollowedSubjectInfo(it.info, it.info.airingInfo, it.info.progressInfo, nsfwMode = it.info.nsfwMode) }
            TvContinueWatchingRow(items, picks, wide = mode == TvContinueWatching.NextEpisodes)
        }
    }
}

/**
 * 横版那一种 ([TvContinueWatchingRow.wide]) 各张卡的图, 按条目: 下一集的剧照 (选集卡那一档), 没有就整部的背景图, 再没有是竖海报 (卡片居中裁成横的).
 * 按条目记整部的材料 ([TvContinueWatchingArt], 各集剧照一次取全; 记在 [TvContinueWatchingViewModel], 从播放器回来不用再取): 看完一集换成
 * 下一集时当场就有那一集的图, 卡不先空一下. 按卡的先后一部部取,
 * 头一回取到之前那张卡空着 (先放竖海报再换成剧照会闪一下); 材料里没有那一集的剧照 (新播的集) 再取一次.
 */
@Composable
internal fun rememberTvContinueWatchingImages(row: TvContinueWatchingRow): Map<Int, String> {
    val vm = viewModel { TvContinueWatchingViewModel() }
    val tmdb = remember { GlobalKoin.get<TmdbImageService>() }
    val settings = remember { GlobalKoin.get<SettingsRepository>() }
    val arts = vm.arts
    val refetched = vm.refetched
    val wanted = if (row.wide) row.picks.mapNotNull { pick -> pick.episode?.let { pick.info to it.episodeId } } else emptyList()
    val keys = wanted.map { (info, episodeId) -> info.subjectId to episodeId }
    LaunchedEffect(keys) {
        for ((info, episodeId) in wanted) {
            val art = arts[info.subjectId]
            if (art != null && (episodeId in art.stills || !refetched.add(info.subjectId to episodeId))) continue
            arts[info.subjectId] = tmdb.continueWatchingArt(settings, info)
        }
    }
    return wanted.mapNotNull { (info, episodeId) ->
        arts[info.subjectId]?.let { art -> info.subjectId to (art.imageOf(episodeId, ::tmdbStillCardSizeUrl) ?: info.subjectInfo.imageLarge) }
    }.toMap()
}
