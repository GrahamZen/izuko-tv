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
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException
import me.him188.ani.app.data.models.subject.SubjectRecurrence
import me.him188.ani.app.data.network.schedule.AnimeScheduleCache
import me.him188.ani.app.data.network.schedule.BANGUMI_DATA_REPOSITORY
import me.him188.ani.app.data.network.schedule.BangumiScheduleSource
import me.him188.ani.app.data.network.schedule.BroadcastRule
import me.him188.ani.app.data.persistent.MemoryDataStore
import me.him188.ani.app.data.persistent.database.createTestAniDatabase
import me.him188.ani.app.data.repository.realTimeTest
import me.him188.ani.app.data.repository.testSubjectCollectionEntity
import me.him188.ani.app.domain.foundation.RemoteRefresh
import me.him188.ani.app.domain.foundation.RepoFileStamp
import me.him188.ani.app.domain.foundation.RepoFileUpdates
import me.him188.ani.utils.ktor.asScopedHttpClient
import java.util.Collections
import kotlin.concurrent.Volatile
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 放送时刻改了以后跟上 ([BroadcastTimesSync]), 连同 [BangumiScheduleSource] 按月读 bangumi-data. */
class BroadcastTimesSyncTest {
    private val database = createTestAniDatabase()
    private val dao = database.subjectCollection()

    @Volatile
    private var now = Instant.parse("2026-12-29T12:00:00Z").toEpochMilliseconds()

    /** bangumi-data 现在是哪一版. */
    @Volatile
    private var commit = "a1"

    @Volatile
    private var pushedAt = "2026-12-25T00:00:00Z"

    /** GitHub 接口通不通. */
    @Volatile
    private var api = true

    /** 月份 (`2027/01`) → 文件内容; 没有的回 404. */
    private val months = Collections.synchronizedMap(mutableMapOf<String, String>())

    /** 连不上的月份. */
    private val blocked = Collections.synchronizedSet(mutableSetOf<String>())
    private val apiCalls = Collections.synchronizedList(mutableListOf<String>())
    private val downloads = Collections.synchronizedList(mutableListOf<String>())

    private val client = HttpClient(
        MockEngine { request ->
            val url = request.url.toString()
            when {
                request.url.host == "api.github.com" -> {
                    apiCalls += url
                    if (!api) throw IOException("blocked")
                    respond(
                        if ("/search/" in url) """{"items": [{"full_name": "$BANGUMI_DATA_REPOSITORY", "pushed_at": "$pushedAt"}]}"""
                        else """[{"sha": "$commit"}]""",
                    )
                }

                else -> {
                    downloads += url
                    val month = url.substringAfter("data/items/").removeSuffix(".json")
                    if (month in blocked) throw IOException("blocked")
                    months[month]?.let { respond(it) } ?: respond("", HttpStatusCode.NotFound)
                }
            }
        },
    )
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @AfterTest
    fun close() {
        scope.cancel()
        client.close()
        database.close()
    }

    private val updates = RepoFileUpdates(listOf(BANGUMI_DATA_REPOSITORY), { client.asScopedHttpClient() }, clock = { now }, foregroundVisits = { 0 })

    private inner class App(cache: AnimeScheduleCache = AnimeScheduleCache()) {
        val store = MemoryDataStore(cache)
        val source = BangumiScheduleSource(client.asScopedHttpClient(), store, clock = { now })
        val sync = BroadcastTimesSync(source, updates, dao, scope)
        private val refresh = RemoteRefresh.created.last { it.name == "bangumi-data" }

        suspend fun awaitStarted() = refresh.awaitFirstCheck()
        suspend fun check(): Boolean = refresh.refreshIfStale()
        suspend fun recurrence(subjectId: Int) = dao.findById(subjectId).first()?.recurrence
        suspend fun awaitRevision(atLeast: Int) = withTimeout(20.seconds) { sync.revision.first { it >= atLeast } }
    }

    private fun advance(duration: Duration) {
        now += duration.inWholeMilliseconds
    }

    private fun publish(newCommit: String) {
        commit = newCommit
        pushedAt = "2026-12-30T00:00:$newCommit"
    }

    private fun month(vararg items: Pair<Int, String>) = items.joinToString(",", "[", "]") { (id, start) ->
        """{"title": "t", "broadcast": "R/$start/P7D", "sites": [{"site": "bangumi", "id": "$id"}]}"""
    }

    private fun weekly(start: String) = SubjectRecurrence(Instant.parse(start), 7.days)

    @Test
    fun `时刻改了 - 照新的一版重读, 条目表与 revision 跟上`() = realTimeTest {
        dao.upsert(testSubjectCollectionEntity(SUBJECT).copy(recurrence = weekly(OLD)))
        months["2027/01"] = month(SUBJECT to OLD)
        val app = App()
        app.awaitStarted()
        assertEquals(emptyList(), apiCalls.toList(), "一个月都没读过时不问")

        assertEquals(weekly(OLD), app.source.recurrenceOf(SUBJECT, "2027-01-05"))
        assertTrue(app.check())
        assertEquals("a1", app.store.data.first().bangumiData?.commit)

        months["2027/01"] = month(SUBJECT to NEW)
        publish("a2")
        advance(1.hours)
        assertTrue(app.check())
        assertEquals(weekly(NEW), app.source.recurrenceOf(SUBJECT, "2027-01-05"))
        // revision 变的时候条目表已经写好: 只在它变时看条目表
        withTimeout(20.seconds) { app.sync.revision.first { app.recurrence(SUBJECT) == weekly(NEW) } }
        assertTrue("@a2/" in downloads.last(), downloads.last())
    }

    @Test
    fun `没有新的一版 - 一小时一个请求, 不下载`() = realTimeTest {
        val app = App(read(commit = "a1", rules = mapOf(SUBJECT to BroadcastRule(OLD, 7)), months = setOf("2027-01")))
        app.awaitStarted()
        assertEquals(1, apiCalls.size)
        assertFalse(app.check())
        advance(1.hours)
        assertTrue(app.check())
        assertEquals(2, apiCalls.size)
        assertEquals(emptyList(), downloads.toList())
    }

    @Test
    fun `只重读近半年开播的月份`() = realTimeTest {
        months["2026/10"] = month(1 to OLD)
        months["2027/01"] = month(2 to OLD)
        publish("a2")
        val app = App(read(commit = "a1", months = setOf("2020-01", "2026-05", "2026-10", "2027-01")))
        app.awaitStarted()
        assertEquals(listOf("2026/10", "2027/01"), downloads.map { it.substringAfter("data/items/").removeSuffix(".json") })
        assertEquals("a2", app.store.data.first().bangumiData?.commit)
    }

    @Test
    fun `有一个月没下到 - 都不写, 过一会儿再来`() = realTimeTest {
        months["2026/10"] = month(1 to NEW)
        blocked += "2027/01"
        publish("a2")
        val held = read(commit = "a1", rules = mapOf(1 to BroadcastRule(OLD, 7)), months = setOf("2026-10", "2027-01"))
        val app = App(held)
        app.awaitStarted()
        assertEquals(held, app.store.data.first())

        val asked = downloads.size
        advance(19.minutes)
        assertFalse(app.check())
        assertEquals(asked, downloads.size)

        blocked.clear()
        months["2027/01"] = month(2 to NEW)
        advance(1.minutes)
        assertTrue(app.check())
        assertEquals(mapOf(1 to BroadcastRule(NEW, 7), 2 to BroadcastRule(NEW, 7)), app.store.data.first().broadcastRules)
    }

    @Test
    fun `接口问不了 - 满一天才照分支重读`() = realTimeTest {
        api = false
        months["2027/01"] = month(SUBJECT to NEW)
        val app = App(read(commit = "a1", rules = mapOf(SUBJECT to BroadcastRule(OLD, 7)), months = setOf("2027-01")))
        app.awaitStarted()
        assertEquals(emptyList(), downloads.toList())
        advance(24.hours)
        assertTrue(app.check())
        assertTrue("@master/" in downloads.single(), downloads.single())
        assertEquals(NEW, app.store.data.first().broadcastRules[SUBJECT]?.startTime)
    }

    @Test
    fun `启动时对一遍条目表 - 不一样的改, 没有时刻的只补近期开播的`() = realTimeTest {
        for (id in 1..4) dao.upsert(testSubjectCollectionEntity(id).copy(recurrence = if (id <= 2) weekly(OLD) else null))
        val app = App(
            read(
                commit = "a1", months = setOf("2027-01"),
                rules = mapOf(
                    1 to BroadcastRule(OLD, 7), 2 to BroadcastRule(NEW, 7), 3 to BroadcastRule(NEW, 7),
                    4 to BroadcastRule("2020-01-05T15:00:00.000Z", 7), 5 to BroadcastRule(NEW, 7),
                ),
            ),
        )
        app.awaitRevision(1)
        assertEquals(listOf(weekly(OLD), weekly(NEW), weekly(NEW), null), (1..4).map { app.recurrence(it) })
        assertNull(app.recurrence(5))
    }

    @Test
    fun `启动时条目表都对得上 - 不算换过`() = realTimeTest {
        dao.upsert(testSubjectCollectionEntity(SUBJECT).copy(recurrence = weekly(OLD)))
        val app = App(read(commit = "a1", rules = mapOf(SUBJECT to BroadcastRule(OLD, 7)), months = setOf("2027-01")))
        app.awaitStarted()
        // 内容变一次, 确认存着的那一份早就对过了, 而它没有算进去
        months["2027/01"] = month(SUBJECT to NEW)
        publish("a2")
        advance(1.hours)
        assertTrue(app.check())
        assertEquals(1, app.awaitRevision(1))
    }

    @Test
    fun `一个月连不上时几部一起查 - 只试一次, 一分钟后再试`() = realTimeTest {
        blocked += "2027/01"
        val app = App()
        app.awaitStarted()
        coroutineScope { for (id in 1..5) launch { assertNull(app.source.recurrenceOf(id, "2027-01-05")) } }
        val tried = downloads.size
        assertEquals(downloads.distinct().size, tried)

        blocked.clear()
        months["2027/01"] = month(3 to NEW)
        advance(2.minutes)
        assertEquals(weekly(NEW), app.source.recurrenceOf(3, "2027-01-05"))
    }

    @Test
    fun `还没有这个月的文件 - 同一版不再问, 有了新的一版再问`() = realTimeTest {
        months["2026/10"] = month(1 to OLD)
        val app = App(read(commit = "a1", months = setOf("2026-10")))
        app.awaitStarted()
        assertNull(app.source.recurrenceOf(9, "2027-04-03"))
        val tried = downloads.size
        advance(30.minutes)
        assertNull(app.source.recurrenceOf(9, "2027-04-03"))
        assertEquals(tried, downloads.size)

        months["2027/04"] = month(9 to NEW)
        publish("a2")
        advance(1.hours)
        assertTrue(app.check())
        assertEquals(weekly(NEW), app.source.recurrenceOf(9, "2027-04-03"))
    }

    /** 早先照 [commit] 读过 [months] 的缓存. */
    private fun read(commit: String, months: Set<String>, rules: Map<Int, BroadcastRule> = emptyMap()) = AnimeScheduleCache(
        broadcastRules = rules,
        streamLeads = rules.mapValues { 0L },
        siteMonths = months,
        bangumiDataMonths = months.associateWith { now },
        bangumiData = RepoFileStamp(commit = commit, pushedAt = "2026-12-25T00:00:00Z", checkedAt = now),
    )

    private companion object {
        const val SUBJECT = 400602
        const val OLD = "2027-01-05T15:00:00.000Z"
        const val NEW = "2027-01-04T14:30:00.000Z"
    }
}
