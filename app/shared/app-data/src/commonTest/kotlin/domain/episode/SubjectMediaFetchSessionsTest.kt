/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.episode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.media.fetch.CompletedConditions
import me.him188.ani.app.domain.media.fetch.MediaFetchSession
import me.him188.ani.app.domain.media.fetch.MediaSourceFetchResult
import me.him188.ani.app.domain.media.fetch.MediaSourceFetchState
import me.him188.ani.app.domain.mediasource.clouddrive.DriveVideoInfoRefresh
import me.him188.ani.app.domain.mediasource.web.SelectorMediaSource
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.datasources.api.source.MediaSourceKind

class SubjectMediaFetchSessionsTest {
    private fun request(episodeId: Int, episodeIds: List<Int> = listOf(1, 2), subjectId: String = "1") = MediaFetchRequest(
        subjectId = subjectId,
        episodeId = episodeId.toString(),
        subjectNames = listOf("Subject"),
        episodeSort = EpisodeSort(episodeId),
        episodeName = "Episode $episodeId",
        episodes = episodeIds.map { MediaFetchRequest.Episode(it.toString(), EpisodeSort(it)) },
    )

    @Test
    fun `same subject reuses the session and keeps it subscribed`() = runTest {
        val created = mutableListOf<FakeSession>()
        val sessions = SubjectMediaFetchSessions(backgroundScope) { FakeSession(it).also { s -> created += s } }

        val first = sessions.get(request(1))
        runCurrent()
        assertEquals(1, created.size)
        assertEquals(1, created[0].subscribers)

        val second = sessions.get(request(2))
        runCurrent()
        assertSame(first, second)
        assertEquals(1, created.size)
        assertEquals(1, created[0].subscribers)
        sessions.close()
    }

    /** 长番 (在线源只产出查询时的那一集) 换了集要重新查, 同一集照旧复用. 剧集列表未知时同样. */
    @Test
    fun `long series switching episodes creates a new session`() = runTest {
        val created = mutableListOf<FakeSession>()
        val sessions = SubjectMediaFetchSessions(backgroundScope) { FakeSession(it).also { s -> created += s } }
        val episodeIds = (1..SelectorMediaSource.MAX_WHOLE_SUBJECT_EPISODES + 1).toList()

        val first = sessions.get(request(1, episodeIds))
        runCurrent()
        assertSame(first, sessions.get(request(1, episodeIds)))
        val second = sessions.get(request(2, episodeIds))
        runCurrent()
        assertNotSame(first, second)
        assertEquals(0, created[0].subscribers)
        assertEquals(1, created[1].subscribers)

        assertNotSame(sessions.get(request(1, emptyList())), sessions.get(request(2, emptyList())))
        sessions.close()
    }

    @Test
    fun `different subject query creates a new session and unsubscribes the old one`() = runTest {
        val created = mutableListOf<FakeSession>()
        val sessions = SubjectMediaFetchSessions(backgroundScope) { FakeSession(it).also { s -> created += s } }

        val first = sessions.get(request(1))
        runCurrent()
        val second = sessions.get(request(1, episodeIds = listOf(1, 2, 3)))
        runCurrent()
        assertNotSame(first, second)
        assertEquals(0, created[0].subscribers)
        assertEquals(1, created[1].subscribers)

        sessions.close()
        runCurrent()
        assertEquals(0, created[1].subscribers)
    }

    /**
     * 「重新搜索(含新数据源)」的核心保证: 请求一模一样, 但代次变了就必须换一个会话 ——
     * 会话在创建时对数据源列表取快照, 复用旧会话的话用户刚启用的源永远参与不进来.
     */
    @Test
    fun `bumping the generation creates a new session for the same subject`() = runTest {
        val created = mutableListOf<FakeSession>()
        val sessions = SubjectMediaFetchSessions(backgroundScope) { FakeSession(it).also { s -> created += s } }

        val first = sessions.get(request(1), generation = 0)
        runCurrent()
        assertSame(first, sessions.get(request(2), generation = 0)) // 同一代次内切集仍然复用
        runCurrent()
        assertEquals(1, created.size)

        val refreshed = sessions.get(request(2), generation = 1)
        runCurrent()
        assertNotSame(first, refreshed)
        assertEquals(2, created.size)
        assertEquals(0, created[0].subscribers)
        assertEquals(1, created[1].subscribers)
        sessions.close()
    }

    @Test
    fun `reusing restarts failed and abandoned sources only`() = runTest {
        val failed = FakeSource("failed", MediaSourceFetchState.Failed(IllegalStateException(), 0))
        val abandoned = FakeSource("abandoned", MediaSourceFetchState.Abandoned(IllegalStateException(), 0))
        val working = FakeSource("working", MediaSourceFetchState.Working)
        val succeed = FakeSource("succeed", MediaSourceFetchState.Succeed(0))
        val sessions = SubjectMediaFetchSessions(backgroundScope) {
            FakeSession(it, listOf(failed, abandoned, working, succeed))
        }

        sessions.get(request(1))
        assertEquals(listOf(0, 0, 0, 0), listOf(failed, abandoned, working, succeed).map { it.restarts })
        sessions.get(request(2))
        assertEquals(listOf(1, 1, 0, 0), listOf(failed, abandoned, working, succeed).map { it.restarts })
        sessions.close()
    }

    @Test
    fun `reusing restarts drive sources that read new video info`() = runTest {
        val drive = FakeSource("webdav-test-drive", MediaSourceFetchState.Succeed(0))
        val other = FakeSource("other", MediaSourceFetchState.Succeed(0))
        val sessions = SubjectMediaFetchSessions(backgroundScope) { FakeSession(it, listOf(drive, other)) }

        sessions.get(request(1))
        DriveVideoInfoRefresh.markStale("webdav-test-drive")
        sessions.get(request(2))
        assertEquals(listOf(1, 0), listOf(drive, other).map { it.restarts })
        // 重查过了, 再切集不再重查
        sessions.get(request(1))
        assertEquals(listOf(1, 0), listOf(drive, other).map { it.restarts })
        sessions.close()
    }

    @Test
    fun `reusing looks up local caches again`() = runTest {
        // 看第 1 集时下好了第 2 集: 切过去要看得到它
        val cache = FakeSource("local", MediaSourceFetchState.Succeed(0), MediaSourceKind.LocalCache)
        val online = FakeSource("online", MediaSourceFetchState.Succeed(0))
        val sessions = SubjectMediaFetchSessions(backgroundScope) { FakeSession(it, listOf(cache, online)) }

        sessions.get(request(1))
        sessions.get(request(2))
        sessions.get(request(1))
        assertEquals(listOf(2, 0), listOf(cache, online).map { it.restarts })
        sessions.close()
    }

    private class FakeSession(
        request: MediaFetchRequest,
        override val mediaSourceResults: List<MediaSourceFetchResult> = emptyList(),
    ) : MediaFetchSession {
        var subscribers = 0
        override val request: Flow<MediaFetchRequest> = flowOf(request)
        override val cumulativeResults: Flow<List<Media>> = flow {
            subscribers++
            try {
                emit(emptyList())
                awaitCancellation()
            } finally {
                subscribers--
            }
        }
        override val hasCompleted: Flow<CompletedConditions> = flowOf(CompletedConditions.AllCompleted)
        override fun setFetchRequest(request: MediaFetchRequest) = Unit
    }

    private class FakeSource(
        id: String,
        initial: MediaSourceFetchState,
        override val kind: MediaSourceKind = MediaSourceKind.WEB,
    ) : MediaSourceFetchResult {
        var restarts = 0
        override val instanceId = id
        override val mediaSourceId = id
        override val sourceInfo = MediaSourceInfo(id)
        override val state = MutableStateFlow(initial)
        override val results: Flow<List<Media>> = flowOf(emptyList())
        override fun restart() {
            restarts++
        }

        override fun pause() = Unit

        override fun enable() = Unit
    }
}
