/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

/**
 * 「继续观看」来源是订阅 / 订阅的下一集时, 只订阅没收藏的作品看过的集记在本机 (TvContinueWatchingWatchedHere.kt):
 * 探索页那一行与系统主屏照并好的算接着看哪一集, 同订阅详情.
 */
class TvContinueWatchingWatchedHereTest {
    /** 11 月 4 日中午; 作品 1 每周一集, 10 月 1、8、15、22 日播出, 都已播出 */
    private val now = Instant.parse("2026-11-04T12:00:00Z")

    /** Bangumi 上没收藏的作品 [id] (各集都没收藏), 4 集; 分集 id = id × 100 + 集号 */
    private fun uncollected(id: Int): SubjectCollectionInfo = createTestSubjectCollection(
        id,
        (1..4).map { sort ->
            EpisodeCollectionInfo(
                EpisodeInfo(
                    episodeId = id * 100 + sort, type = EpisodeType.MainStory, sort = EpisodeSort(sort), ep = EpisodeSort(sort),
                    airDate = PackedDate(2026, 10, 1 + 7 * (sort - 1)),
                ),
                UnifiedCollectionType.NOT_COLLECTED,
            )
        },
        UnifiedCollectionType.NOT_COLLECTED,
    )

    private fun nextOf(infos: List<SubjectCollectionInfo>): Int? =
        tvContinueWatchingPicks(infos, emptyMap(), now, onlyWatchable = true).single().episode?.episodeId

    @Test
    fun `a subscribed show that is not collected continues after the episode watched on this tv`() = runTest {
        // 审查第 20 条: 只订阅没收藏, 本机记了第 1 集看过; 照收藏算的话还推荐第 1 集
        val raw = uncollected(1)
        assertEquals(101, nextOf(listOf(raw)))
        val merged = flowOf(listOf(raw)).withWatchedHere(flowOf(mapOf(1 to setOf(101)))).first()
        assertEquals(102, nextOf(merged))
        // 本机没记这一部的照收藏
        assertEquals(201, nextOf(flowOf(listOf(uncollected(2))).withWatchedHere(flowOf(mapOf(1 to setOf(101)))).first()))
    }

    @Test
    fun `the next season of a show is merged with what was watched on this tv too`() {
        val sources = TvContinueWatchingSources(listOf(uncollected(1)), nextSeasons = mapOf(1 to uncollected(3)))
            .withWatchedHere(mapOf(1 to setOf(101), 3 to setOf(301, 302)))
        assertEquals(102, nextOf(sources.infos))
        assertEquals(303, nextOf(listOf(sources.nextSeasons.getValue(1))))
    }
}
