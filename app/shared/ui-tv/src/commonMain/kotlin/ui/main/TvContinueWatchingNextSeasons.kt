/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.network.SeriesGraphTableRepository
import me.him188.ani.app.data.recommendation.nextSeasonId
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository

/**
 * 「继续观看」放的番 [infos], 连同看完了的番接上的下一季 [nextSeasons] (看完的那部 id → 下一季的条目, 见 [TvContinueWatchingNextSeasons]).
 */
data class TvContinueWatchingSources(
    val infos: List<SubjectCollectionInfo>,
    val nextSeasons: Map<Int, SubjectCollectionInfo> = emptyMap(),
) {
    /** 给 [tvContinueWatchingPicks] 的 nextSeasonOf; 没有接上的下一季为 null */
    val nextSeasonOf: ((Int) -> SubjectCollectionInfo?)? get() = nextSeasons.takeIf { it.isNotEmpty() }?.let { next -> { id -> next[id] } }
}

/**
 * 「订阅的下一集」里看完了的番接上的下一季 (探索页那一行与系统主屏频道共用, 跨季的选法见 [tvContinueWatchingPicks]):
 * 正片看完了的番 ([seasonWatched]) 按本地的系列关系表找下一季 ([nextSeasonId]), 下一季的条目从本地库读; 本地没有 (没进过它的详情页) 的取一次存进库,
 * 存好了库一变就接上. 下一季也看完了的接着往后找. 只查看完了的番, 平时不多发请求.
 */
class TvContinueWatchingNextSeasons(
    private val collections: SubjectCollectionRepository,
    private val seriesTable: SeriesGraphTableRepository,
) {
    /** [base] 每变一次给一份 [TvContinueWatchingSources]; 下一季读到 / 取到了再给一份. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun withNextSeasons(base: Flow<List<SubjectCollectionInfo>>): Flow<TvContinueWatchingSources> = channelFlow {
        // 看完的那部 → 下一季的 id
        val links = MutableStateFlow<Map<Int, Int>>(emptyMap())
        val looked = HashSet<Int>()
        val fetched = HashSet<Int>()
        val known = links.map { it.values.toSet() }.distinctUntilChanged()
            .flatMapLatest { ids -> collections.subjectCollectionsOfflineFlow(ids) }
            .map { list -> list.associateBy { it.subjectId } }
        combine(base, known, links) { list, infos, next -> Triple(list, infos, next) }.collect { (list, infos, next) ->
            // 表还没有 (刚装好又没网) 时先不记查过, 下一次再查
            if (seriesTable.current() != null) {
                for (info in list + infos.values) {
                    if (!info.seasonWatched() || !looked.add(info.subjectId)) continue
                    val nextId = seriesTable.nextSeasonId(info.subjectId) ?: continue
                    links.update { it + (info.subjectId to nextId) }
                    if (nextId !in infos && fetched.add(nextId)) launch { fetch(nextId) }
                }
            }
            send(TvContinueWatchingSources(list, next.mapNotNull { (from, to) -> infos[to]?.let { from to it } }.toMap()))
        }
    }

    /** 取一次存进本地库 (取到了库那边的流会重发); 取不到 (没权限、删了、断网) 就算了, 不重试 */
    private suspend fun fetch(subjectId: Int) {
        try {
            collections.subjectCollectionFlow(subjectId).first()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }
}
