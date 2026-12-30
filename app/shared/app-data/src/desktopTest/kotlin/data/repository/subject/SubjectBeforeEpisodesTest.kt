/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.subject

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import me.him188.ani.app.data.models.preference.NsfwMode
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.network.EpisodeService
import me.him188.ani.app.data.network.SubjectCollectionUpdate
import me.him188.ani.app.data.network.SubjectService
import me.him188.ani.app.data.network.schedule.AnimeScheduleCache
import me.him188.ani.app.data.network.schedule.BangumiScheduleSource
import me.him188.ani.app.data.persistent.MemoryDataStore
import me.him188.ani.app.data.persistent.database.createTestAniDatabase
import me.him188.ani.app.data.persistent.database.dao.EpisodeCollectionEntity
import me.him188.ani.app.data.repository.episode.AnimeScheduleRepository
import me.him188.ani.app.data.repository.episode.EpisodeCollectionRepository
import me.him188.ani.app.data.repository.realTimeTest
import me.him188.ani.app.data.repository.testSubjectCollectionEntity
import me.him188.ani.app.domain.session.SessionEvent
import me.him188.ani.app.domain.session.SessionState
import me.him188.ani.app.domain.session.SessionStateProvider
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.datasources.api.topic.UnifiedCollectionType.DOING
import me.him188.ani.datasources.api.topic.UnifiedCollectionType.DONE
import me.him188.ani.datasources.api.topic.UnifiedCollectionType.NOT_COLLECTED
import me.him188.ani.datasources.api.topic.UnifiedCollectionType.WISH
import me.him188.ani.datasources.bangumi.next.models.BangumiNextCollectionType
import me.him188.ani.datasources.bangumi.next.models.BangumiNextSubject
import me.him188.ani.datasources.bangumi.next.models.BangumiNextSubjectAirtime
import me.him188.ani.datasources.bangumi.next.models.BangumiNextSubjectInterest
import me.him188.ani.datasources.bangumi.next.models.BangumiNextSubjectPlatform
import me.him188.ani.datasources.bangumi.next.models.BangumiNextSubjectRating
import me.him188.ani.datasources.bangumi.next.models.BangumiNextSubjectType
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.toKtPath
import me.him188.ani.utils.ktor.asScopedHttpClient
import me.him188.ani.utils.platform.currentTimeMillis
import me.him188.ani.utils.serialization.BigNum
import java.io.File
import java.io.IOException
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * 条目与分集是两个接口, 分集那个可能慢很多: 条目先存先给, 分集到了再补, 等分集的这段时间里改的收藏不会被盖掉.
 */
class SubjectBeforeEpisodesTest {
    private val database = createTestAniDatabase()
    private val subjectDao = database.subjectCollection()
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    /** 分集接口: [gate] 打开之前不回应; [failure] 不为 null 时打开后抛它. */
    private val gate = CompletableDeferred<Unit>()
    private var failure: Exception? = null
    private val episodeRequests = AtomicInteger()
    private val episodeService = object : EpisodeService by unsupported() {
        override suspend fun getEpisodeCollectionEntities(subjectId: Int, lastFetched: Long): List<EpisodeCollectionEntity> {
            episodeRequests.incrementAndGet()
            gate.await()
            failure?.let { throw it }
            return listOf(episode(11, lastFetched), episode(12, lastFetched))
        }
    }

    /** 服务端记着的收藏类型; 改收藏的请求 [patches] 一发就成功, 但已经在路上的取数拿到的还是旧的. */
    private var serverType: BangumiNextCollectionType? = null
    private val patches = mutableListOf<UnifiedCollectionType?>()
    private val subjectService = object : SubjectService by unsupported() {
        override suspend fun getSubjectCollection(subjectId: Int): BangumiNextSubject = subject(subjectId, serverType)
        override suspend fun patchSubjectCollection(subjectId: Int, payload: SubjectCollectionUpdate) {
            patches += payload.collectionType
        }
    }

    private object LoggedIn : SessionStateProvider {
        override val stateFlow: Flow<SessionState> = MutableStateFlow(SessionState.Valid(bangumiConnected = true))
        override val eventFlow: Flow<SessionEvent> = emptyFlow()
    }

    private val schedule = AnimeScheduleRepository(
        BangumiScheduleSource(
            HttpClient(MockEngine { throw IOException("HTTP not expected") }).asScopedHttpClient(),
            MemoryDataStore(AnimeScheduleCache()),
        ),
    )
    private val dir = createTempDirectory("subject-before-episodes").toFile()
    private val rewatch = SubjectRewatch(database, File(dir, SubjectRewatch.FILE_NAME).toKtPath().inSystem)
    private val repository = SubjectCollectionRepositoryImpl(
        subjectService = subjectService,
        subjectCollectionDao = subjectDao,
        subjectRelationsDao = database.subjectRelations(),
        animeScheduleRepository = schedule,
        episodeService = episodeService,
        episodeCollectionDao = database.episodeCollection(),
        sessionManager = LoggedIn,
        nsfwModeSettingsFlow = flowOf(NsfwMode.DISPLAY),
        getEpisodeTypeFiltersUseCase = { flowOf(EpisodeType.entries) },
        scope = scope,
        rewatch = rewatch,
    )
    private val episodes = EpisodeCollectionRepository(
        subjectDao = subjectDao,
        episodeCollectionDao = database.episodeCollection(),
        pendingOpDao = database.episodeCollectionPendingOpDao(),
        episodeService = episodeService,
        animeScheduleRepository = schedule,
        subjectCollectionRepository = lazyOf(repository),
        getEpisodeTypeFiltersUseCase = { flowOf(EpisodeType.entries) },
    )

    @AfterTest
    fun close() {
        scope.cancel()
        database.close()
        dir.deleteRecursively()
    }

    /** 像页面那样一直看着这个条目. */
    private fun watch(): MutableStateFlow<SubjectCollectionInfo?> = MutableStateFlow<SubjectCollectionInfo?>(null).also { shown ->
        scope.launch { repository.subjectCollectionFlow(SUBJECT).collect { shown.value = it } }
    }

    private suspend fun MutableStateFlow<SubjectCollectionInfo?>.waitFor(
        condition: (SubjectCollectionInfo) -> Boolean,
    ): SubjectCollectionInfo = withTimeout(TIMEOUT) { first { it != null && condition(it) }!! }

    @Test
    fun `a title never opened is shown before its episodes arrive`() = realTimeTest {
        val shown = watch()
        val early = shown.waitFor { true }
        assertEquals(NAME, early.subjectInfo.nameCn)
        assertEquals(emptyList(), early.episodes)
        assertTrue(repository.episodesFetchStateFlow(SUBJECT).first().episodesPending(hasEpisodes = false))
        // 分集还没存好就被打断的话, 下次照样重取
        assertEquals(0, subjectDao.getById(SUBJECT)!!.lastFetched)

        gate.complete(Unit)
        assertEquals(listOf(11, 12), shown.waitFor { it.episodes.isNotEmpty() }.episodes.map { it.episodeId })
        assertTrue(subjectDao.getById(SUBJECT)!!.lastFetched > 0)
        assertEquals(1, episodeRequests.get())
    }

    @Test
    fun `a collection change made while waiting is shown at once and survives the episodes`() = realTimeTest {
        val shown = watch()
        shown.waitFor { it.collectionType == NOT_COLLECTED }
        repository.setSubjectCollectionTypeOrDelete(SUBJECT, WISH)
        shown.waitFor { it.collectionType == WISH }

        gate.complete(Unit)
        assertEquals(WISH, shown.waitFor { it.episodes.isNotEmpty() }.collectionType)
        assertEquals(listOf<UnifiedCollectionType?>(WISH), patches)
    }

    @Test
    fun `a collection change made while an outdated title is refreshed survives the episodes`() = realTimeTest {
        serverType = BangumiNextCollectionType.Wish
        subjectDao.upsert(testSubjectCollectionEntity(SUBJECT, WISH))
        database.episodeCollection().upsert(listOf(episode(11, lastFetched = 0)))
        val shown = watch()
        // 新的条目信息不等分集
        shown.waitFor { it.subjectInfo.nameCn == NAME }
        repository.setSubjectCollectionTypeOrDelete(SUBJECT, DOING)
        shown.waitFor { it.collectionType == DOING }

        gate.complete(Unit)
        assertEquals(DOING, shown.waitFor { it.episodes.size == 2 }.collectionType)
    }

    @Test
    fun `a collection change made while only the episodes are missing survives them`() = realTimeTest {
        subjectDao.upsert(testSubjectCollectionEntity(SUBJECT, WISH).copy(lastFetched = currentTimeMillis()))
        val shown = watch()
        shown.waitFor { it.collectionType == WISH }
        withTimeout(TIMEOUT) { while (episodeRequests.get() == 0) delay(10) }
        repository.setSubjectCollectionTypeOrDelete(SUBJECT, DOING)

        gate.complete(Unit)
        assertEquals(DOING, shown.waitFor { it.episodes.isNotEmpty() }.collectionType)
    }

    @Test
    fun `an episode marked while the episodes are refreshed stays marked`() = realTimeTest {
        serverType = BangumiNextCollectionType.Doing
        subjectDao.upsert(testSubjectCollectionEntity(SUBJECT, DOING))
        database.episodeCollection().upsert(listOf(episode(11, lastFetched = 0), episode(12, lastFetched = 0)))
        val shown = watch()
        withTimeout(TIMEOUT) { while (episodeRequests.get() == 0) delay(10) }
        episodes.setEpisodeCollectionType(SUBJECT, 11, DONE)
        // 已经同步上去了, 但在路上的分集还是标之前的
        val pending = database.episodeCollectionPendingOpDao()
        pending.deletePendingOpsByIds(pending.getPendingOps().map { it.id })

        gate.complete(Unit)
        shown.waitFor { it.subjectInfo.nameCn == NAME }
        withTimeout(TIMEOUT) { while (subjectDao.getById(SUBJECT)!!.lastFetched == 0L) delay(10) }
        assertEquals(listOf(DONE, NOT_COLLECTED), subjectDao.episodeSelfStatesOf(SUBJECT).sortedBy { it.episodeId }.map { it.selfCollectionType })
    }

    @Test
    fun `an episode mark that is not synced yet survives a refresh`() = realTimeTest {
        serverType = BangumiNextCollectionType.Doing
        subjectDao.upsert(testSubjectCollectionEntity(SUBJECT, DOING))
        database.episodeCollection().upsert(listOf(episode(11, lastFetched = 0), episode(12, lastFetched = 0)))
        episodes.setEpisodeCollectionType(SUBJECT, 11, DONE)
        gate.complete(Unit)
        repository.refreshSubjectCollection(SUBJECT)
        assertEquals(listOf(DONE, NOT_COLLECTED), subjectDao.episodeSelfStatesOf(SUBJECT).sortedBy { it.episodeId }.map { it.selfCollectionType })
    }

    @Test
    fun `a rewatch ended on Bangumi takes the episodes from Bangumi`() = realTimeTest {
        serverType = BangumiNextCollectionType.Doing
        subjectDao.upsert(testSubjectCollectionEntity(SUBJECT, DONE))
        database.episodeCollection().upsert(listOf(episode(11, lastFetched = 1).copy(selfCollectionType = DONE), episode(12, lastFetched = 1)))
        rewatch.start(SUBJECT)
        gate.complete(Unit)
        repository.refreshSubjectCollection(SUBJECT)
        assertFalse(rewatch.isActive(SUBJECT))
        assertEquals(DOING, subjectDao.getById(SUBJECT)!!.collectionType)
        assertEquals(listOf(NOT_COLLECTED, NOT_COLLECTED), subjectDao.episodeSelfStatesOf(SUBJECT).map { it.selfCollectionType })
    }

    @Test
    fun `a refresh while the page is still loading waits for the same request`() = realTimeTest {
        serverType = BangumiNextCollectionType.Doing
        subjectDao.upsert(testSubjectCollectionEntity(SUBJECT, DOING))
        database.episodeCollection().upsert(listOf(episode(11, lastFetched = 1), episode(12, lastFetched = 1)))
        watch()
        withTimeout(TIMEOUT) { while (episodeRequests.get() == 0) delay(10) }
        val progress = scope.async { repository.refreshEpisodeProgress(SUBJECT) }
        val all = scope.async { repository.refreshSubjectCollection(SUBJECT) }
        delay(300)
        assertFalse(progress.isCompleted || all.isCompleted)
        assertEquals(1, episodeRequests.get())
        gate.complete(Unit)
        assertTrue(withTimeout(TIMEOUT) { progress.await() })
        withTimeout(TIMEOUT) { all.await() }
        assertEquals(1, episodeRequests.get())
        // 取完了再刷新照常重取
        assertTrue(repository.refreshEpisodeProgress(SUBJECT))
        assertEquals(2, episodeRequests.get())
    }

    @Test
    fun `an episode marked before a refresh that waits for a running request stays marked`() = realTimeTest {
        serverType = BangumiNextCollectionType.Doing
        subjectDao.upsert(testSubjectCollectionEntity(SUBJECT, DOING))
        database.episodeCollection().upsert(listOf(episode(11, lastFetched = 1), episode(12, lastFetched = 1)))
        watch()
        withTimeout(TIMEOUT) { while (episodeRequests.get() == 0) delay(10) }
        episodes.setEpisodeCollectionType(SUBJECT, 11, DONE)
        val pending = database.episodeCollectionPendingOpDao()
        pending.deletePendingOpsByIds(pending.getPendingOps().map { it.id })
        val refresh = scope.async { repository.refreshEpisodeProgress(SUBJECT) }
        delay(300)
        gate.complete(Unit)
        assertTrue(withTimeout(TIMEOUT) { refresh.await() })
        assertEquals(1, episodeRequests.get())
        assertEquals(listOf(DONE, NOT_COLLECTED), subjectDao.episodeSelfStatesOf(SUBJECT).sortedBy { it.episodeId }.map { it.selfCollectionType })
    }

    @Test
    fun `callers that need episodes wait for them`() = realTimeTest {
        watch().waitFor { true }
        val complete = scope.async { repository.subjectCollectionWithEpisodes(SUBJECT) }
        delay(300)
        assertFalse(complete.isCompleted)
        gate.complete(Unit)
        assertEquals(2, withTimeout(TIMEOUT) { complete.await() }.episodes.size)
    }

    @Test
    fun `callers that need episodes go on without them when they cannot be fetched`() = realTimeTest {
        failure = IOException("Connection timed out")
        gate.complete(Unit)
        val info = withTimeout(TIMEOUT) { repository.subjectCollectionWithEpisodes(SUBJECT) }
        assertEquals(NAME, info.subjectInfo.nameCn)
        assertEquals(emptyList(), info.episodes)
    }

    @Test
    fun `episodes that arrive with the title are saved together`() = realTimeTest {
        gate.complete(Unit)
        val shown = watch()
        shown.waitFor { it.episodes.size == 2 }
        assertTrue(subjectDao.getById(SUBJECT)!!.lastFetched > 0)
    }

    @Test
    fun `episodes on their way count as unwatched and are marked once they arrive`() = realTimeTest {
        val shown = watch()
        shown.waitFor { true }
        assertTrue(episodes.hasUnwatchedEpisodes(SUBJECT))
        val marking = scope.launch { episodes.setAllEpisodesWatched(SUBJECT) }
        gate.complete(Unit)
        withTimeout(TIMEOUT) { marking.join() }
        shown.waitFor { info -> info.episodes.size == 2 && info.episodes.all { it.collectionType == DONE } }
        assertFalse(episodes.hasUnwatchedEpisodes(SUBJECT))
    }

    @Test
    fun `episodes are not written for a title that is gone`() = realTimeTest {
        subjectDao.upsertEpisodesOf(SUBJECT, listOf(episode(11, 1)), subjectFetchedAt = 1, keepWatched = false, watchedBefore = emptyList())
        assertEquals(null, subjectDao.getById(SUBJECT))
        assertEquals(emptyList(), subjectDao.episodeSelfStatesOf(SUBJECT))
    }

    private fun episode(episodeId: Int, lastFetched: Long) = EpisodeCollectionEntity(
        subjectId = SUBJECT, episodeId = episodeId, episodeType = EpisodeType.MainStory, name = "", nameCn = "",
        airDate = PackedDate(2020, 1, episodeId), comment = 0, desc = "", sort = EpisodeSort(episodeId - 10),
        sortNumber = (episodeId - 10).toFloat(), selfCollectionType = NOT_COLLECTED, lastFetched = lastFetched,
    )

    private fun subject(subjectId: Int, type: BangumiNextCollectionType?) = BangumiNextSubject(
        airtime = BangumiNextSubjectAirtime(date = "2020-01-11", month = 1, weekday = 6, year = 2020),
        collection = emptyMap(), eps = 2, id = subjectId, infobox = emptyList(), info = "", metaTags = emptyList(),
        locked = false, name = "", nameCN = NAME, nsfw = false,
        platform = BangumiNextSubjectPlatform(id = 1, type = "TV", typeCN = "TV", alias = "tv"),
        rating = BangumiNextSubjectRating(rank = 0, count = List(10) { 0 }, score = BigNum(0), total = 0),
        redirect = 0, series = false, seriesEntry = 0, summary = "", type = BangumiNextSubjectType.Anime,
        volumes = 0, tags = emptyList(),
        interest = type?.let {
            BangumiNextSubjectInterest(
                id = 1, rate = 0, type = it, comment = "", tags = emptyList(), epStatus = 0, volStatus = 0, private = false, updatedAt = 1,
            )
        },
    )

    private companion object {
        const val SUBJECT = 1
        const val NAME = "测试条目"
        val TIMEOUT = 20.seconds

        /** 没用到的方法一调就报错. */
        inline fun <reified T : Any> unsupported(): T = Proxy.newProxyInstance(
            T::class.java.classLoader, arrayOf(T::class.java),
        ) { _, method, _ -> throw UnsupportedOperationException(method.name) } as T
    }
}
