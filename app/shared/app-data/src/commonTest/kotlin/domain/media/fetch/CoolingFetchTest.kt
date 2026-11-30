/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.fetch

import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.repository.RepositoryRateLimitedException
import me.him188.ani.app.domain.media.query.SiteBudget
import me.him188.ani.app.domain.media.query.SiteBudgetTest
import me.him188.ani.app.domain.mediasource.instance.createTestMediaSourceInstance
import me.him188.ani.app.domain.mediasource.rule.SiteIpBlockedException
import me.him188.ani.app.domain.mediasource.web.BlockReason
import me.him188.ani.app.domain.mediasource.web.BlockedException
import me.him188.ani.app.domain.mediasource.web.PageExpectation
import me.him188.ani.app.domain.mediasource.web.SolveRequest
import me.him188.ani.app.domain.mediasource.web.WebCaptchaKind
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.paging.SizedSource
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaMatch
import me.him188.ani.datasources.api.source.TestHttpMediaSource
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours

class CoolingFetchTest {
    private val request = MediaFetchRequest(
        subjectId = "1",
        episodeId = "1",
        subjectNames = listOf("测试"),
        episodeSort = EpisodeSort("01"),
        episodeName = "",
    )

    private class Case(cooledUntil: Long? = null) {
        var now = 0L
        val store = SiteCoolingTest.MemoryStore(
            cooledUntil?.let { SiteCoolingState(mapOf("test-source" to SiteCooldown(1, it))) },
        )
        val cooling = SiteCooling(store, clock = { now })

        // 没有站点地址的源: 站就是这个源自己 (见 siteOf)
        val instance = createTestMediaSourceInstance(TestHttpMediaSource(mediaSourceId = "test-source"))
        val fetch = CoolingFetch(cooling, instance)
        var calls = 0
    }

    private fun empty(): SizedSource<MediaMatch> = batchedSizedSource(flowOf(emptyList()), flowOf(true), flowOf(0))

    @Test
    fun `the first fetch of a cooling site sends nothing`() = runTest {
        val case = Case(cooledUntil = 1.hours.inWholeMilliseconds)
        val error = assertFailsWith<SiteCoolingException> { case.fetch.fetch(request) { case.calls++; empty() } }
        assertEquals("test-source", error.site)
        assertEquals(1.hours.inWholeMilliseconds, error.untilMillis)
        assertEquals(0, case.calls)
    }

    @Test
    fun `a retry fetches even while cooling and a success clears it`() = runTest {
        val case = Case(cooledUntil = 1.hours.inWholeMilliseconds)
        assertFailsWith<SiteCoolingException> { case.fetch.fetch(request) { case.calls++; empty() } }
        val sized = case.fetch.fetch(request) { case.calls++; empty() }
        assertEquals(1, case.calls)
        sized.results.toList()
        assertNull(case.cooling.coolingUntil("test-source"))
    }

    @Test
    fun `a refusal while starting cools the site and says until when`() = runTest {
        val case = Case()
        val error = assertFailsWith<SiteCoolingException> {
            case.fetch.fetch(request) { throw RepositoryRateLimitedException("429") }
        }
        assertIs<RepositoryRateLimitedException>(error.cause)
        assertEquals(1.hours.inWholeMilliseconds, error.untilMillis)
        assertEquals(1.hours.inWholeMilliseconds, case.cooling.coolingUntil("test-source"))
    }

    @Test
    fun `a block page while collecting results cools the site`() = runTest {
        val case = Case()
        val sized = case.fetch.fetch(request) {
            batchedSizedSource(flow { throw SiteIpBlockedException("test.example") }, flowOf(false), flowOf(null))
        }
        val error = assertFailsWith<SiteCoolingException> { sized.results.toList() }
        assertIs<SiteIpBlockedException>(error.cause)
        assertEquals(6.hours.inWholeMilliseconds, case.cooling.coolingUntil("test-source"))
    }

    @Test
    fun `a web rate limit page is recorded but keeps its own error for the session`() = runTest {
        val case = Case()
        val blocked = BlockedException(
            BlockReason.RateLimited(retryAfter = null),
            SolveRequest(mediaSourceId = "test-source", pageUrl = "https://a.example", kind = WebCaptchaKind.Cloudflare, expectation = PageExpectation.AnyContent),
        )
        val error = assertFailsWith<BlockedException> { case.fetch.fetch(request) { throw blocked } }
        assertEquals(blocked, error)
        assertEquals(1.hours.inWholeMilliseconds, case.cooling.coolingUntil("test-source"))
    }

    @Test
    fun `errors that are not blocks pass through unchanged`() = runTest {
        val case = Case()
        assertFailsWith<IllegalStateException> { case.fetch.fetch(request) { throw IllegalStateException("parse") } }
        assertNull(case.cooling.coolingUntil("test-source"))
        assertFailsWith<CancellationException> { case.fetch.fetch(request) { throw CancellationException("stop") } }
        assertNull(case.cooling.coolingUntil("test-source"))
    }

    @Test
    fun `playback sends are recorded in the site budget but a cooling start sends nothing`() = runTest {
        val budget = SiteBudget(SiteBudgetTest.MemoryStore(), clock = { 0 })
        val cooled = Case(cooledUntil = 1.hours.inWholeMilliseconds)
        val gated = CoolingFetch(cooled.cooling, cooled.instance, budget)
        assertFailsWith<SiteCoolingException> { gated.fetch(request) { empty() } }
        assertEquals(0, budget.usedOf("test-source"))
        // 重查是真查: 记一次
        gated.fetch(request) { empty() }.results.toList()
        assertEquals(1, budget.usedOf("test-source"))
    }

    @Test
    fun `without a cooling store nothing is checked`() = runTest {
        val instance = createTestMediaSourceInstance(TestHttpMediaSource(mediaSourceId = "test-source"))
        var calls = 0
        CoolingFetch(null, instance).fetch(request) { calls++; empty() }
        assertEquals(1, calls)
    }
}
