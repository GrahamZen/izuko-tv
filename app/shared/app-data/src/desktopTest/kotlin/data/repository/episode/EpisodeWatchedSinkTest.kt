/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.episode

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import me.him188.ani.app.data.models.subject.RatingInfo
import me.him188.ani.app.data.models.subject.SelfRatingInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionStats
import me.him188.ani.app.data.network.EpisodeServiceImpl
import me.him188.ani.app.data.network.schedule.AnimeScheduleCache
import me.him188.ani.app.data.network.schedule.BangumiScheduleSource
import me.him188.ani.app.data.persistent.MemoryDataStore
import me.him188.ani.app.data.persistent.database.AniDatabase
import me.him188.ani.app.data.persistent.database.createTestAniDatabase
import me.him188.ani.app.data.persistent.database.dao.EpisodeCollectionEntity
import me.him188.ani.app.data.persistent.database.dao.SubjectCollectionEntity
import me.him188.ani.app.data.repository.subject.GetEpisodeTypeFiltersUseCase
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.datasources.bangumi.apis.DefaultApi
import me.him188.ani.utils.ktor.ApiInvoker
import me.him188.ani.utils.ktor.asScopedHttpClient
import kotlin.test.Test
import kotlin.test.assertEquals

/** 单集看过状态改了告诉订阅 ([EpisodeWatchedSink]): 已收藏的作品照常写 Bangumi 不变; 明确没收藏的照旧不入同步队列 */
class EpisodeWatchedSinkTest {
    private object UnusedBangumiApi : ApiInvoker<DefaultApi> {
        override suspend fun <R> invoke(action: suspend DefaultApi.() -> R): R = error("ApiInvoker not expected")
    }

    private data class Told(val subjectId: Int, val episodeIds: Set<Int>, val type: UnifiedCollectionType, val collected: Boolean)

    private class Fixture(val database: AniDatabase, val repository: EpisodeCollectionRepository, val told: List<Told>)

    private fun runRepositoryTest(block: suspend Fixture.() -> Unit) = runBlocking {
        val database = createTestAniDatabase()
        val told = ArrayList<Told>()
        try {
            val repository = EpisodeCollectionRepository(
                subjectDao = database.subjectCollection(),
                episodeCollectionDao = database.episodeCollection(),
                pendingOpDao = database.episodeCollectionPendingOpDao(),
                episodeService = EpisodeServiceImpl(UnusedBangumiApi),
                animeScheduleRepository = AnimeScheduleRepository(
                    BangumiScheduleSource(HttpClient(MockEngine { error("HTTP not expected") }).asScopedHttpClient(), MemoryDataStore(AnimeScheduleCache())),
                ),
                subjectCollectionRepository = lazy { error("SubjectCollectionRepository not expected") },
                getEpisodeTypeFiltersUseCase = GetEpisodeTypeFiltersUseCase { flowOf(EpisodeType.entries) },
                nowMillis = { 1_000 },
                watchedSink = { subjectId, episodeIds, type, collected -> told += Told(subjectId, episodeIds.toSet(), type, collected) },
            )
            Fixture(database, repository, told).block()
        } finally {
            database.close()
        }
    }

    private suspend fun Fixture.seed(subjectId: Int, collection: UnifiedCollectionType, episodeIds: List<Int>) {
        database.subjectCollection().upsert(listOf(subject(subjectId, collection)))
        database.episodeCollection().upsert(episodeIds.map { episode(subjectId, it) })
    }

    private suspend fun Fixture.localType(episodeId: Int) = database.episodeCollection().findByEpisodeId(episodeId).first()!!.selfCollectionType

    @Test
    fun `a collected show is written and queued as before and told as collected`() = runRepositoryTest {
        seed(1, UnifiedCollectionType.DOING, listOf(11, 12))
        repository.setEpisodeCollectionType(1, 11, UnifiedCollectionType.DONE)
        assertEquals(UnifiedCollectionType.DONE, localType(11))
        assertEquals(listOf(11), repository.pendingOpsFlow.first().map { it.episodeId })
        repository.setAllEpisodesWatched(1)
        assertEquals(setOf(11, 12), repository.pendingOpsFlow.first().mapTo(HashSet()) { it.episodeId })
        assertEquals(
            listOf(Told(1, setOf(11), UnifiedCollectionType.DONE, true), Told(1, setOf(11, 12), UnifiedCollectionType.DONE, true)),
            told,
        )
    }

    @Test
    fun `a show not collected is told as not collected and its single episode is not queued`() = runRepositoryTest {
        seed(2, UnifiedCollectionType.NOT_COLLECTED, listOf(21))
        repository.setEpisodeCollectionType(2, 21, UnifiedCollectionType.DONE)
        assertEquals(UnifiedCollectionType.WISH, localType(21))
        assertEquals(emptyList(), repository.pendingOpsFlow.first())
        assertEquals(listOf(Told(2, setOf(21), UnifiedCollectionType.DONE, false)), told)
    }

    private fun subject(subjectId: Int, collection: UnifiedCollectionType) = SubjectCollectionEntity(
        subjectId = subjectId,
        name = "subject-$subjectId",
        nameCn = "条目 $subjectId",
        summary = "",
        nsfw = false,
        imageLarge = "",
        totalEpisodes = 12,
        airDate = PackedDate.Invalid,
        aliases = emptyList(),
        tags = emptyList(),
        collectionStats = SubjectCollectionStats.Zero,
        ratingInfo = RatingInfo.Empty,
        completeDate = PackedDate.Invalid,
        selfRatingInfo = SelfRatingInfo(score = 0, comment = null, tags = emptyList(), isPrivate = false),
        collectionType = collection,
        recurrence = null,
        lastUpdated = subjectId.toLong(),
        lastFetched = 0,
        cachedStaffUpdated = 0,
        cachedCharactersUpdated = 0,
    )

    private fun episode(subjectId: Int, episodeId: Int) = EpisodeCollectionEntity(
        subjectId = subjectId,
        episodeId = episodeId,
        episodeType = EpisodeType.MainStory,
        name = "ep",
        nameCn = "第 $episodeId 集",
        airDate = PackedDate.Invalid,
        comment = 0,
        desc = "",
        sort = EpisodeSort(episodeId),
        sortNumber = episodeId.toFloat(),
        selfCollectionType = UnifiedCollectionType.WISH,
        lastFetched = 0,
    )
}
