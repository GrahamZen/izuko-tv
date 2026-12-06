/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.foundation

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.network.BangumiStatusReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** [BangumiOutageWatch]: 什么时候问状态站、记不记、什么时候清; 以及状态站回应的解析 ([BangumiStatusReport]). */
class BangumiOutageWatchTest {
    private val page = "https://bgmstat.us"

    /** 状态站的一份回应: [down] 里的项挂着 (域名 to 从什么时候起), 别的都通. */
    private fun report(vararg down: Pair<String, Long?>) = BangumiStatusReport(
        updatedAtMillis = 0,
        components = listOf("bgm.tv", "next.bgm.tv/p1", "api.bgm.tv").map { domain ->
            val hit = down.firstOrNull { it.first == domain }
            BangumiStatusReport.Component(domain, "guest", down = hit != null, sinceMillis = hit?.second)
        },
        page = page,
    )

    private class Harness(val stats: BangumiRouteStats, val watch: BangumiOutageWatch) {
        var calls = 0

        fun fail(host: String = "api.bgm.tv", times: Int = 1) = repeat(times) {
            stats.allRoutesFailed(host, "/v0/subjects/12", listOf(BangumiRoute.Origin), "timeout")
        }
    }

    /** [answers] 依次是每次问状态站的回应, 问完了一直给最后一个. */
    private fun TestScope.harness(vararg answers: BangumiStatusReport?): Harness {
        val stats = BangumiRouteStats { testScheduler.currentTime }
        lateinit var harness: Harness
        val watch = BangumiOutageWatch(stats, { _ -> answers[(harness.calls++).coerceAtMost(answers.lastIndex)] }, backgroundScope) { testScheduler.currentTime }
        harness = Harness(stats, watch)
        runCurrent()
        return harness
    }

    @Test
    fun `nothing is asked while requests succeed and a single failure is enough to ask`() = runTest {
        val h = harness(report("api.bgm.tv" to 1_000L))
        runCurrent()
        assertEquals(0, h.calls)
        h.fail()
        runCurrent()
        assertEquals(1, h.calls)
        assertEquals(BangumiOutage(setOf("api.bgm.tv"), 1_000L, page), h.watch.outage.value)
    }

    @Test
    fun `repeated failures ask the status page once and record the outage it confirms`() = runTest {
        val h = harness(report("api.bgm.tv" to 1_000L))
        h.fail(times = 5)
        runCurrent()
        assertEquals(1, h.calls)
        assertEquals(BangumiOutage(setOf("api.bgm.tv"), 1_000L, page), h.watch.outage.value)
    }

    @Test
    fun `a status page saying the hosts are up records nothing and the next check waits`() = runTest {
        val h = harness(report())
        h.fail(times = 3)
        runCurrent()
        assertEquals(1, h.calls)
        assertNull(h.watch.outage.value)
        advanceTimeBy(60_000)
        h.fail(times = 3)
        runCurrent()
        assertEquals(1, h.calls)
        advanceTimeBy(BangumiOutageWatch.CHECK_INTERVAL_MILLIS)
        h.fail(times = 3)
        runCurrent()
        assertEquals(2, h.calls)
    }

    @Test
    fun `only hosts that fail here and are down there count`() = runTest {
        val h = harness(report("api.bgm.tv" to 1_000L))
        h.fail("next.bgm.tv", times = 3)
        runCurrent()
        assertEquals(1, h.calls)
        assertNull(h.watch.outage.value)
    }

    @Test
    fun `server errors on every route count as failures`() = runTest {
        val h = harness(report("next.bgm.tv/p1" to 2_000L))
        repeat(3) { h.stats.allRoutesServerError("next.bgm.tv", "/p1/subjects/12", 500) }
        runCurrent()
        assertEquals(BangumiOutage(setOf("next.bgm.tv"), 2_000L, page), h.watch.outage.value)
    }

    @Test
    fun `the outage is checked again and clears when the status page recovers`() = runTest {
        val h = harness(report("api.bgm.tv" to 1_000L), report("api.bgm.tv" to 5_000L), report())
        val recoveries = mutableListOf<BangumiRecovery>()
        backgroundScope.launch { h.watch.recoveries.collect { recoveries += it } }
        runCurrent()
        h.fail(times = 3)
        runCurrent()
        advanceTimeBy(BangumiOutageWatch.RECHECK_INTERVAL_MILLIS + 1)
        assertEquals(2, h.calls)
        // 状态站那边的开始时刻变了, 这边照旧用第一次确认时的 (不然通知会当成新的一条再提示)
        assertEquals(1_000L, h.watch.outage.value?.sinceMillis)
        advanceTimeBy(BangumiOutageWatch.RECHECK_INTERVAL_MILLIS)
        assertEquals(3, h.calls)
        assertNull(h.watch.outage.value)
        assertEquals(listOf(BangumiRecovery(setOf("api.bgm.tv"), 1_000L, testScheduler.currentTime - 1)), recoveries)
    }

    @Test
    fun `an unreachable status page keeps the outage until it goes unconfirmed for long`() = runTest {
        val h = harness(report("api.bgm.tv" to 1_000L), null)
        val recoveries = mutableListOf<BangumiRecovery>()
        backgroundScope.launch { h.watch.recoveries.collect { recoveries += it } }
        runCurrent()
        h.fail(times = 3)
        runCurrent()
        advanceTimeBy(BangumiOutageWatch.STALE_AFTER_MILLIS - BangumiOutageWatch.RECHECK_INTERVAL_MILLIS + 1)
        assertNotNull(h.watch.outage.value)
        advanceTimeBy(BangumiOutageWatch.RECHECK_INTERVAL_MILLIS)
        assertNull(h.watch.outage.value)
        // 说不准的不说: 问不到状态站而清掉的不算恢复
        assertEquals(emptyList(), recoveries)
    }

    @Test
    fun `the status report keeps only down components and converts seconds`() {
        val body = """
            {"status":"down","message":"Major outage detected","updated_at":1796512564,
             "components":[
               {"domain":"bgm.tv","kind":"guest","status":"ok","uptime":100,"days":[{"day":"2026-12-06","status":"ok"}]},
               {"domain":"bgm.tv","kind":"auth","status":"degraded","since":1796506896},
               {"domain":"next.bgm.tv/p1","kind":"guest","status":"down","since":1796502168,"probe_views":[{"probe":"x","status":"down"}]},
               {"domain":"api.bgm.tv","kind":"auth","status":"down","since":1796501947}
             ],
             "probes":[],"online":[]}
        """.trimIndent()
        val report = assertNotNull(BangumiStatusReport.parse(body, page))
        assertEquals(1796512564_000L, report.updatedAtMillis)
        val down = assertNotNull(report.downAmong(setOf("api.bgm.tv", "next.bgm.tv", "bgm.tv")))
        assertEquals(setOf("api.bgm.tv", "next.bgm.tv"), down.hosts)
        assertEquals(1796501947_000L, down.sinceMillis)
        assertNull(report.downAmong(setOf("bgm.tv")))
    }

    @Test
    fun `a page that is not a status report is not parsed`() {
        assertNull(BangumiStatusReport.parse("<!doctype html><html></html>", page))
        assertNull(BangumiStatusReport.parse("""{"status":"ok"}""", page))
    }
}
