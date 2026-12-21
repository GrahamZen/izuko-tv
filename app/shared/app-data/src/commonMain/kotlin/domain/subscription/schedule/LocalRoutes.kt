/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.continuation.encodedKey
import me.him188.ani.app.domain.media.download.isSameResource
import me.him188.ani.app.domain.media.selection.SelectionInput
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.media.selection.SelectionScope
import me.him188.ani.app.domain.media.selection.SourceSelectionService
import me.him188.ani.app.domain.media.selection.Version
import me.him188.ani.app.domain.subscription.facts.EpisodeQueryInput
import me.him188.ani.app.domain.subscription.rules.sameRoute
import me.him188.ani.datasources.api.EpisodeSort

/**
 * 本机那一路 (订阅设计 J1.7): 第 [subjectId] 部本机 (缓存、片库) 已有的剧集来自的那一路 [version], 本机有哪几集 [episodeIds].
 * 只给整部的版本列表「自动」下面那一行 (选了就是指定它) 与「已有下载」用; 自动挑版本不看它.
 * [version] 照当初那条资源认线索、起名字 (同版本列表), 分不出偏好内外, 照「不满足偏好」建 (见 [SourceSelectionService.ungradedVersionOf]).
 */
data class LocalRoute(
    val subjectId: Int,
    val version: Version,
    val episodeIds: Set<Int>,
    /** 集数最多且并列的各路, 打开整部的版本列表时照那一套偏好排 (见 [forPreferences]); 候选本身不带并列项 */
    internal val tied: List<LocalRoute> = emptyList(),
    internal val rankedFor: SelectionPreferences? = null,
    /** 本机下好的正片是从哪几路下的、各有哪几集 (这一路也在里面); 认不出线索的那几份不在里面 */
    val routes: List<LocalRouteEpisodes> = emptyList(),
) {
    /** 本机下好了这部的几集正片 (各路并起来, 同一集几份算一集): 「已有下载 N 集」 */
    val downloadedEpisodes: Int get() = (episodeIds + routes.flatMap { it.episodeIds }).toSet().size
}

/** 本机从 [lineage] 那一路 (键 [key]) 下好的是哪几集 */
data class LocalRouteEpisodes(val lineage: PlaybackLineage, val key: String, val episodeIds: Set<Int>)

/** 本机哪几集有从 [lineage] 那一路下好的一份 (T4: 同组同规格在别的站上的单集 BT 也是这一路) */
fun List<LocalRouteEpisodes>.episodesOf(lineage: PlaybackLineage): Set<Int> {
    val key = lineage.encodedKey()
    return filter { it.key == key || lineage is TorrentLineage && sameRoute(it.lineage, lineage) }.flatMapTo(HashSet()) { it.episodeIds }
}

/** T4：单集 BT 同组同规格可以跨站。整季包照种子认，不把同组的另一整季包算进来。 */
internal fun Version.sameLocalRoute(other: Version): Boolean {
    if (key == other.key) return true
    val route = other.lineage as? TorrentLineage ?: return false
    return sameRoute(lineage, route) || media.any { isSameResource(it, other.best) }
}

/** J1.7 集数一样多的几路照 [prefs] 排, 取选源器排在前的那一路 (选源器没准备好、这一集的资料读不出时照偏好里类别的先后, 再照版本键) */
internal suspend fun LocalRoute.forPreferences(
    prefs: SelectionPreferences,
    selection: SourceSelectionService,
    episode: suspend (Int, Int) -> EpisodeQueryInput?,
): LocalRoute {
    if (tied.isEmpty() || rankedFor == prefs) return this
    val input = episode(subjectId, tied.first().episodeIds.first())
    val preferred = input?.let {
        val origins = tied.map { it.version.best }
        selection.preferred(
            SelectionInput(it.bundle, origins, it.request, SelectionScope.WholeSubject(finished = true)),
            prefs, purpose = "local route: ties",
        )
    }
    val order = prefs.settings.effectiveKindOrder
    val selected = preferred?.let { winner -> tied.firstOrNull { it.version.key == winner.key } }
        ?: tied.minWith(compareBy<LocalRoute> { order.indexOf(it.version.category).takeIf { it >= 0 } ?: Int.MAX_VALUE }.thenBy { it.version.key })
    return selected.copy(tied = tied, rankedFor = prefs, routes = routes)
}

/**
 * 各部本机那一路 ([routes]): 照本机的各份现算 (不存进订阅记录, 删了那几份就没了), 本机的各份增删时跟着变, 不联网.
 * 一部的剧集来自几路时取集数最多的那一路; 一样多时照这一部此刻那一套偏好的先后 (选源器给这几路排的先后; 选源器没准备好、
 * 这一集的资料读不出时照偏好里类别的先后, 再照版本键). 认不出线索的那几份不算.
 *
 * @param copies 本机的每一份 (各存储的下载列表)
 * @param preferences 这一部此刻用的那一套偏好
 * @param episode 这一部这一集的查询资料 (一样多时排先后用); 读不出为 null
 */
class LocalRoutes internal constructor(
    copies: Flow<List<MediaCache>>,
    private val selection: SourceSelectionService,
    private val preferences: suspend (subjectId: Int) -> SelectionPreferences,
    private val episode: suspend (subjectId: Int, episodeId: Int) -> EpisodeQueryInput?,
    scope: CoroutineScope,
    preferenceChanges: Flow<Unit> = emptyFlow(),
) {
    /** 各部上一次算的: 照哪几份 ([copies]: 资源与集)、哪一套偏好算出的 [route]; 都没变的不重算. 只在 [routes] 那一条里读写 */
    private class Known(val copies: Set<Pair<String, String>>, val preferences: SelectionPreferences, val route: LocalRoute?)

    private val known = HashMap<Int, Known>()

    /** 各部本机那一路 (作品 → 那一路); 本机没有这部的剧集、都认不出线索的不在里面 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val routes: StateFlow<Map<Int, LocalRoute>> = copies
        .flatMapLatest { list ->
            if (list.isEmpty()) flowOf(emptyList())
            else combine(list.map { cache ->
                cache.state.map { it == MediaCacheState.COMPLETED }.distinctUntilChanged()
            }) { finished -> list.filterIndexed { index, _ -> finished[index] } }
        }
        .distinctUntilChanged()
        .combine(preferenceChanges.onStart { emit(Unit) }) { list, _ -> list }
        .mapLatest { list -> routesOf(list) }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** 照已经下好的 [copies] 算各部的那一路; 一部本机的那几份与它此刻那一套偏好都跟上一次一样的照上一次的, 不重算 */
    internal suspend fun routesOf(copies: List<MediaCache>): Map<Int, LocalRoute> {
        val result = HashMap<Int, LocalRoute>()
        // T1b：只有正片参与本机选版。特典的分集编号也是数字，按缓存对应的集序区分。
        val bySubject = copies.asSequence()
            .filter { it.metadata.episodeSort is EpisodeSort.Normal }
            .groupBy { it.metadata.subjectId.toIntOrNull() }
        known.keys.retainAll(bySubject.keys.filterNotNull().toSet())
        for ((subjectId, list) in bySubject) {
            if (subjectId == null) continue
            val prefs = preferences(subjectId)
            val copiesKey = list.mapTo(HashSet()) { it.origin.mediaId to it.metadata.episodeId }
            val route = known[subjectId]?.takeIf { it.copies == copiesKey && it.preferences == prefs }?.let { return@let it.route }
                ?: routeOf(subjectId, list, prefs).also { known[subjectId] = Known(copiesKey, prefs, it) }
            route?.let { result[subjectId] = it }
        }
        return result
    }

    private suspend fun routeOf(subjectId: Int, copies: List<MediaCache>, prefs: SelectionPreferences): LocalRoute? {
        val groups = mutableListOf<Pair<Version, MutableSet<Int>>>()
        val byMedia = mutableMapOf<String, MutableSet<Int>>()
        for (copy in copies) {
            val episodeId = copy.metadata.episodeId.toIntOrNull() ?: continue
            val origin = copy.origin
            var ids = byMedia[origin.mediaId]
            if (ids == null) {
                val version = selection.ungradedVersionOf(origin, prefs) ?: continue
                ids = groups.firstOrNull { it.first.sameLocalRoute(version) }?.second
                    ?: mutableSetOf<Int>().also { groups += version to it }
                byMedia[origin.mediaId] = ids
            }
            ids += episodeId
        }
        val most = groups.maxOfOrNull { it.second.size } ?: return null
        val tied = groups.filter { it.second.size == most }.map { (version, ids) -> LocalRoute(subjectId, version, ids) }
        val routes = groups.map { (version, ids) -> LocalRouteEpisodes(version.lineage, version.key, ids) }
        return tied.singleOrNull()?.copy(routes = routes) ?: tied.first().copy(tied = tied, routes = routes).forPreferences(prefs, selection, episode)
    }
}
