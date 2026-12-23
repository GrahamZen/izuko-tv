/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import me.him188.ani.app.domain.media.continuation.EpisodeContinuation
import me.him188.ani.app.domain.media.continuation.LineageResolution
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.WebSourceLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.fetch.SiteCooling
import me.him188.ani.app.domain.media.fetch.SiteCoolingTest
import me.him188.ani.app.domain.media.fetch.batchedSizedSource
import me.him188.ani.app.domain.mediasource.instance.MediaSourceInstance
import me.him188.ani.app.domain.mediasource.instance.createTestMediaSourceInstance
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MatchKind
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceConfig
import me.him188.ani.datasources.api.source.MediaMatch
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.source.TestHttpMediaSource
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation

/** 存在内存里的「文件」, 重启 ([QueryCenterFixture.restarted]) 时照旧在; [readGate] 不为 null 时读文件等它 (读盘慢) */
internal class MemoryFiles : QueryResultStore.Files {
    val files = LinkedHashMap<String, String>()
    var readGate: CompletableDeferred<Unit>? = null
    override suspend fun read(name: String): String? {
        readGate?.await()
        return files[name]
    }
    override suspend fun write(name: String, text: String) {
        files[name] = text
    }

    override suspend fun delete(name: String) {
        files.remove(name)
    }

    override suspend fun list(): Map<String, Long> = files.mapValues { it.value.encodeToByteArray().size.toLong() }
}

/**
 * 查询中心的测试台: 一个源 (`dmhy`, 站就是它自己), 搜索照 [results] / [error] 答, 记住的位置照 [located] / [locationError] 答;
 * 搜索可以用 [gate] 卡在半路. 时刻是测试的虚拟时间; 查询任务挂在测试的 scope 上, advanceUntilIdle 推得动.
 */
internal class QueryCenterFixture(
    private val scope: TestScope,
    private val maxKeys: Int = QueryResultStore.MAX_KEYS,
    val files: MemoryFiles = MemoryFiles(),
) {
    val clock: () -> Long = { scope.testScheduler.currentTime }

    var fetches = 0
    var lastRequest: MediaFetchRequest? = null
    var results: List<Media> = listOf(media(2))
    var error: Throwable? = null

    /** 不为 null 时, 搜索交出第一条以后等它, 再交其余的 */
    var gate: CompletableDeferred<Unit>? = null

    var locates = 0
    /** 源打不打得开记住的位置 (EpisodeContinuation.canOpen) */
    var openable = true
    var located: List<Media>? = listOf(media(1), media(2))
    var locationError: Throwable? = null

    val source = TestHttpMediaSource(
        mediaSourceId = "dmhy",
        fetch = { request ->
            fetches++
            lastRequest = request
            error?.let { throw it }
            val matches = results.map { MediaMatch(it, MatchKind.EXACT) }
            val gate = gate
            if (gate == null) {
                batchedSizedSource(flowOf(matches), flowOf(true), flowOf(matches.size))
            } else {
                batchedSizedSource(
                    flow {
                        emit(matches.take(1))
                        gate.await()
                        emit(matches.drop(1))
                    },
                    flowOf(true), flowOf(matches.size),
                )
            }
        },
    )
    /** dmhy 以外的源 (各是各的站), 接在 dmhy 后面交给查询中心 */
    var others: List<MediaSourceInstance> = emptyList()

    /** 源的标签 (比如不让后台查询) */
    var tags: List<String> = emptyList()
    val instance get() = createTestMediaSourceInstance(source, instanceId = "dmhy", config = MediaSourceConfig(tags = tags))
    val coolingStore = SiteCoolingTest.MemoryStore()
    val cooling = SiteCooling(coolingStore, clock = clock)
    val budgetStore = SiteBudgetTest.MemoryStore()
    val budget = SiteBudget(budgetStore, clock = clock)
    val online = MutableStateFlow(true)
    val playing = MutableStateFlow(false)
    val accounts = MutableSharedFlow<Unit>()
    val holds = QueryHolds(online, playing, { false }, accounts, scope.backgroundScope)

    private val continuation = object : EpisodeContinuation {
        override fun owns(media: Media) = false
        override suspend fun lineageOf(media: Media): PlaybackLineage? = null
        override fun continues(lineage: PlaybackLineage, candidate: Media) = false
        override suspend fun resolve(lineage: PlaybackLineage, request: MediaFetchRequest) = LineageResolution.NotFound
        override suspend fun canOpen(lineage: PlaybackLineage) = openable
        override suspend fun mediaAt(lineage: PlaybackLineage, request: MediaFetchRequest): List<Media>? {
            locates++
            locationError?.let { throw it }
            return located
        }
    }

    val center = create()

    /** 同一份存盘上新起的查询中心 (进程重启) */
    fun restarted(): QueryCenter = create()

    private fun create() = QueryCenter(
        instances = { listOf(instance) + others },
        execution = QueryExecution(cooling, continuation, LatestFeeds { _, _, _ -> FeedPage(null, null, null) }),
        store = QueryResultStore(files, clock, maxKeys = maxKeys),
        budget = budget,
        cooling = cooling,
        holds = holds,
        scope = scope,
        queue = SiteQueue(scope, timeSource = scope.testScheduler.timeSource),
        clock = clock,
    )

    companion object {
        fun media(episode: Int, id: String = "dmhy.$episode"): DefaultMedia = createTestDefaultMedia(
            mediaId = id,
            mediaSourceId = "dmhy",
            originalUrl = "https://example.com/$id",
            download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$id"),
            originalTitle = "[组] 番 - ${episode.toString().padStart(2, '0')} [1080P]",
            publishedTime = 0,
            properties = createTestMediaProperties(),
            episodeRange = EpisodeRange.single(EpisodeSort(episode)),
            location = MediaSourceLocation.Online,
            kind = MediaSourceKind.BitTorrent,
        )

        fun request(subjectId: Int = 1, episode: Int = 2) = MediaFetchRequest(
            subjectId = "$subjectId",
            episodeId = "${subjectId * 1000 + episode}",
            subjectNames = listOf("番 $subjectId"),
            episodeSort = EpisodeSort(episode),
            episodeName = "",
            episodes = (1..12).map { MediaFetchRequest.Episode(episodeId = "${subjectId * 1000 + it}", sort = EpisodeSort(it)) },
        )

        fun search(fetchedAfter: Long = 0, urgency: Urgency = Urgency.Periodic, subjectId: Int = 1) =
            Query("dmhy", QueryWhat.Search(request(subjectId)), fetchedAfter, urgency)

        val lineage = WebSourceLineage("dmhy", "番 1", "线路1", subjectUrl = "https://example.com/subject/1")

        fun location(fetchedAfter: Long = 0, urgency: Urgency = Urgency.Periodic) =
            Query("dmhy", QueryWhat.Location(lineage, request()), fetchedAfter, urgency)
    }
}
