/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlin.test.assertNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.network.SeriesEdges
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.app.domain.subscription.SubscriptionOrigin.User
import me.him188.ani.datasources.api.PackedDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * 应用替用户盯着的系列 ([SubscriptionAutomation]): 新作通知. 收藏联动见 [CollectionBindingsTest].
 */
class SubscriptionAutomationTest {
    /** 订阅记录的文件 */
    private val files = TestRecordFiles()

    /** 后台对系列交给事件的新作 (系列 → 那一次发现的), 按先后 */
    private val events = mutableListOf<Pair<Int, List<Int>>>()

    private fun TestScope.now() = START + testScheduler.currentTime

    private fun node(id: Int, airDate: PackedDate, tags: List<String> = listOf("TV"), episodes: Int? = 12) =
        SeriesNode(id, "s$id", "", "", tags, false, airDate, episodes)

    private fun movie(id: Int, airDate: PackedDate) = node(id, airDate, tags = listOf("剧场版"), episodes = 1)

    private fun chain(vararg nodes: SeriesNode): SeriesLookup {
        val links = nodes.toList().zipWithNext()
        val byId = nodes.associateBy { it.id }
        return object : SeriesLookup {
            override fun edgesOf(subjectId: Int): SeriesEdges? =
                if (subjectId !in byId) null
                else SeriesEdges(prequels = links.filter { it.second.id == subjectId }.map { it.first }, sequels = links.filter { it.first.id == subjectId }.map { it.second })

            override fun nodeOf(subjectId: Int): SeriesNode? = byId[subjectId]
        }
    }

    /** 能换的系列关系图: 后台每天对的时候表更新了 (新作公布) 就换一张 */
    private class SwitchableLookup(var current: SeriesLookup) : SeriesLookup {
        override fun edgesOf(subjectId: Int): SeriesEdges? = current.edgesOf(subjectId)
        override fun nodeOf(subjectId: Int): SeriesNode? = current.nodeOf(subjectId)
    }

    /** 几个系列拼成一张关系图 */
    private fun merged(vararg parts: SeriesLookup): SeriesLookup = object : SeriesLookup {
        override fun edgesOf(subjectId: Int): SeriesEdges? = parts.firstNotNullOfOrNull { it.edgesOf(subjectId) }
        override fun nodeOf(subjectId: Int): SeriesNode? = parts.firstNotNullOfOrNull { it.nodeOf(subjectId) }
    }

    /** 这台电视上的订阅记录: 命令、读法、新作通知 */
    private inner class Tv(scope: TestScope, lookup: SeriesLookup?) {
        val store = files.store { scope.now() }
        val facts = SubscriptionAiring(local = { emptyMap() }, series = { lookup }, clock = { scope.now() })
        val commands = SubscriptionCommands(store, facts, airedFacts = { AiredFacts(emptyList(), emptySet()) }, supervisor = TestDownloads(scope).supervisor)
        val reads = SubscriptionReads(store, clock = { scope.now() })
        val newWorks = SubscriptionNewWorks(store, series = { lookup })

        /** 手机与 iPad 上的订阅 */
        val phone = SubscriptionFollowSeries(commands, newWorks, store).apply { mode = FollowSeriesMode.Always }

        /** 安卓平板上的订阅 */
        val tablet = SubscriptionFollowSeries(commands, newWorks, store).apply { mode = FollowSeriesMode.WhenBasic }
    }

    private fun TestScope.subscriptions(lookup: SeriesLookup?) = Tv(this, lookup)

    private fun automation(subscriptions: Tv, lookup: SeriesLookup?) = SubscriptionAutomation(
        subscriptions.reads,
        subscriptions.newWorks,
        seriesGraph = { lookup },
        events = object : SubscriptionEvents {
            override suspend fun newWorksFound(seriesId: Int, seriesName: String, works: List<NewWork>) {
                events += seriesId to works.map { it.subjectId }
            }
        },
        startupQuiet = Duration.ZERO,
    )

    // ---- 新作通知

    // 验收 B6
    @Test
    fun `turning on knows the main line and later works of any type are found once and not subscribed`() = runTest {
        // 开的时候系列是 TV 1 → 剧场版 10 → TV 2; 之后公布了剧场版 11 与 TV 3
        val lookup = SwitchableLookup(chain(node(1, EARLIEST), movie(10, FINISHED), node(2, AIRING)))
        val subscriptions = subscriptions(lookup)
        val automation = automation(subscriptions, lookup)
        val watch = subscriptions.newWorks.turnOn(2, "fallback", User)!!
        assertEquals(2, watch.seriesId)
        assertEquals("s1", watch.name, "系列照主线上最早那一部称呼")
        assertEquals(setOf(1, 10, 2), watch.known)
        // 从系列里另一部再开: 同一个系列一份
        assertNull(subscriptions.newWorks.turnOn(1, "fallback", User))
        // 已有的作品不算
        assertTrue(automation.checkSeries().isEmpty())

        lookup.current = chain(node(1, EARLIEST), movie(10, FINISHED), node(2, AIRING), movie(11, FUTURE), node(3, FUTURE_LATER))
        advanceTimeBy(1.seconds)
        val found = automation.checkSeries().single()
        assertEquals(listOf(11, 3), found.works.map { it.subjectId }, "什么类型都通知, 按首播先后")
        assertEquals("s1", found.seriesName)
        assertEquals(listOf(2 to listOf(11, 3)), events)
        // 只通知, 不订阅
        assertFalse(subscriptions.reads.isSubscribed(11))
        assertFalse(subscriptions.reads.isSubscribed(3))
        val after = subscriptions.reads.newWorksFlow.first().single()
        assertEquals(listOf(11, 3), after.found.map { it.subjectId })
        assertEquals(listOf(NewWork(11, "s11", now()), NewWork(3, "s3", now())), subscriptions.reads.newWorksToTellFlow.first().single().second)
        // 只发现一次
        assertTrue(automation.checkSeries().isEmpty())
        // 订上了的不再列在通知里
        subscriptions.commands.subscribe(3, User)
        assertEquals(listOf(11), subscriptions.reads.newWorksToTellFlow.first().single().second.map { it.subjectId })
    }

    // 验收 B7
    @Test
    fun `a new work already subscribed is only known and turning off stops the notice`() = runTest {
        val lookup = SwitchableLookup(chain(node(1, FINISHED)))
        val subscriptions = subscriptions(lookup)
        val automation = automation(subscriptions, lookup)
        subscriptions.newWorks.turnOn(1, "fallback", User)
        // 用户在发现之前自己订了 2: 只记成见过
        lookup.current = chain(node(1, FINISHED), node(2, FUTURE), node(3, FUTURE_LATER))
        subscriptions.commands.subscribe(2, User)
        assertEquals(listOf(3), automation.checkSeries().single().works.map { it.subjectId })
        assertTrue(2 in subscriptions.reads.newWorksFlow.first().single())
        // 关掉: 通知不列, 订阅着的作品不受影响
        assertTrue(subscriptions.newWorks.turnOff(1, User))
        assertTrue(subscriptions.reads.newWorksToTellFlow.first().isEmpty())
        assertTrue(subscriptions.reads.isSubscribed(2))
        assertFalse(subscriptions.newWorks.turnOff(1, User), "已经关了")
    }

    @Test
    fun `A100 T1e new works of a series are undecided or on or turned off by you and turning off is remembered`() = runTest {
        val lookup = SwitchableLookup(chain(node(1, FINISHED), node(2, FUTURE)))
        val subscriptions = subscriptions(lookup)
        // 没定过: 开着的、你关的里都没有
        assertTrue(subscriptions.reads.newWorksFlow.first().seriesOf(listOf(2)) == null)
        assertTrue(subscriptions.reads.newWorksOffFlow.first().offSeriesOf(listOf(2)) == null)
        // 没开过时在订阅弹窗里去掉了勾: 记成你关的, 认得出整条主线
        assertTrue(subscriptions.newWorks.turnOff(2, User))
        assertTrue(1 in assertNotNull(subscriptions.reads.newWorksOffFlow.first().offSeriesOf(listOf(1))))
        assertFalse(subscriptions.newWorks.turnOff(1, User), "已经是你关的")
        // 开: 你关的那一条去掉
        assertNotNull(subscriptions.newWorks.turnOn(1, "fallback", User))
        assertTrue(subscriptions.reads.newWorksOffFlow.first().isEmpty())
        // 开着的关掉: 也记成你关的
        assertTrue(subscriptions.newWorks.turnOff(1, User))
        assertTrue(subscriptions.reads.newWorksFlow.first().isEmpty())
        assertEquals(listOf(1), subscriptions.reads.newWorksOffFlow.first().map { it.seriesId })
    }

    @Test
    fun `a watch not known when turned on only notes the main line on the first check`() = runTest {
        val lookup = chain(node(1, FINISHED), node(2, FUTURE))
        // 开的时候表还答不了这个系列: 名字用调用方给的
        val subscriptions = subscriptions(lookup = null)
        val watch = subscriptions.newWorks.turnOn(1, "Fallback", User)!!
        assertEquals("Fallback", watch.name)
        assertNull(watch.known)
        // 之后表读进来了: 后台对的时候用它
        val automation = automation(subscriptions, lookup)
        assertTrue(automation.checkSeries().isEmpty(), "第一次对只记下主线")
        assertEquals(setOf(1, 2), subscriptions.reads.newWorksFlow.first().single().known)
    }

    @Test
    fun `forgetting known works makes them new on the next check`() = runTest {
        val lookup = chain(node(1, FINISHED), node(2, AIRING), node(3, FUTURE))
        val subscriptions = subscriptions(lookup)
        val automation = automation(subscriptions, lookup)
        subscriptions.newWorks.turnOn(1, "fallback", User)
        subscriptions.newWorks.debugForget(1, setOf(3))
        assertEquals(listOf(3), automation.checkSeries().single().works.map { it.subjectId })
        subscriptions.newWorks.debugForget(1, null)
        // 3 发现过的照样再算一次新的, 发现过的里换成这一次的, 不重复
        assertEquals(listOf(2, 3), automation.checkSeries().single().works.map { it.subjectId })
        assertEquals(listOf(2, 3), subscriptions.reads.newWorksFlow.first().single().found.map { it.subjectId })
    }

    // ---- 手机与 iPad: 订阅连同系列的新作通知

    @Test
    fun `A264 subscribing on a phone turns on new works of its series and a later work is only told`() = runTest {
        val lookup = SwitchableLookup(chain(node(1, FINISHED), node(2, AIRING)))
        val subscriptions = subscriptions(lookup)
        val automation = automation(subscriptions, lookup)
        assertTrue(subscriptions.phone.subscribe(2, "n2").subscribed)
        val watch = subscriptions.reads.newWorksFlow.first().single()
        assertEquals("s1", watch.name, "系列照主线上最早那一部称呼")
        assertEquals(setOf(1, 2), watch.known)
        // 订同系列的另一部: 还是这一份
        assertTrue(subscriptions.phone.subscribe(1, "n1").subscribed)
        assertEquals(1, subscriptions.reads.newWorksFlow.first().size)

        lookup.current = chain(node(1, FINISHED), node(2, AIRING), node(3, FUTURE))
        assertEquals(listOf(3), automation.checkSeries().single().works.map { it.subjectId })
        assertFalse(subscriptions.reads.isSubscribed(3), "新作只通知")
    }

    @Test
    fun `A264 subscribing on a phone turns on a series turned off before and an existing subscription turns on nothing`() = runTest {
        val subscriptions = subscriptions(merged(chain(node(1, FINISHED), node(2, AIRING)), chain(node(5, AIRING))))
        // 搬过来的数据里这个系列是你关的: 手机上订阅就是开关, 照开
        subscriptions.newWorks.turnOff(1, User)
        subscriptions.phone.subscribe(2, "n2")
        assertEquals(listOf(2), subscriptions.reads.newWorksFlow.first().map { it.seriesId })
        assertTrue(subscriptions.reads.newWorksOffFlow.first().isEmpty())

        // 已经订着的 (没订上) 不开
        subscriptions.commands.subscribe(5, User)
        assertFalse(subscriptions.phone.subscribe(5, "n5").subscribed)
        assertEquals(listOf(2), subscriptions.reads.newWorksFlow.first().map { it.seriesId })
    }

    @Test
    fun `A265 unsubscribing on a phone drops new works only after the last work of the series and not as turned off`() = runTest {
        val subscriptions = subscriptions(merged(chain(node(1, FINISHED), node(2, AIRING)), chain(node(7, AIRING))))
        subscriptions.phone.subscribe(1, "n1")
        subscriptions.phone.subscribe(2, "n2")
        subscriptions.phone.subscribe(7, "n7")
        assertEquals(setOf(1, 7), subscriptions.reads.newWorksFlow.first().mapTo(HashSet()) { it.seriesId })

        // 同系列还订着 2: 不关
        assertTrue(subscriptions.phone.unsubscribe(1))
        assertEquals(setOf(1, 7), subscriptions.reads.newWorksFlow.first().mapTo(HashSet()) { it.seriesId })
        // 这个系列一部都不订了: 一起关, 别的系列不动, 不记成你关的
        assertTrue(subscriptions.phone.unsubscribe(2))
        assertEquals(listOf(7), subscriptions.reads.newWorksFlow.first().map { it.seriesId })
        assertTrue(subscriptions.reads.newWorksOffFlow.first().isEmpty())
        assertFalse(subscriptions.phone.unsubscribe(2), "已经取消了")

        // 再订照开 (认系列用的是开的那一部)
        subscriptions.phone.subscribe(2, "n2")
        val reopened = subscriptions.reads.newWorksFlow.first().single { it.seriesId != 7 }
        assertEquals(2, reopened.seriesId)
        assertEquals(setOf(1, 2), reopened.known)
    }

    // ---- 安卓平板: 照「订阅方式」

    @Test
    fun `A293 an android tablet follows the series while it reminds about airings and drops it with the last work`() = runTest {
        val subscriptions = subscriptions(chain(node(1, FINISHED), node(2, AIRING)))
        subscriptions.commands.setAdvanced(false)
        assertTrue(subscriptions.tablet.subscribe(1, "n1").subscribed)
        assertTrue(subscriptions.tablet.subscribe(2, "n2").subscribed)
        assertEquals("s1", subscriptions.reads.newWorksFlow.first().single().name)
        assertTrue(subscriptions.tablet.unsubscribe(1))
        assertEquals(1, subscriptions.reads.newWorksFlow.first().size, "还订着第 2 部")
        assertTrue(subscriptions.tablet.unsubscribe(2))
        assertTrue(subscriptions.reads.newWorksFlow.first().isEmpty())
        assertTrue(subscriptions.reads.newWorksOffFlow.first().isEmpty(), "不记成你关的")
    }

    // 验收 A298: 收藏通知里「订阅这 N 部作品」一次订上几部
    @Test
    fun `A298 works subscribed together follow their series only while the tablet reminds about airings`() = runTest {
        val subscriptions = subscriptions(merged(chain(node(1, FINISHED), node(2, AIRING)), chain(node(7, AIRING))))
        subscriptions.commands.setAdvanced(true)
        subscriptions.commands.subscribeAll(listOf(2, 7), SubscriptionOrigin.Import)
        subscriptions.tablet.joined(mapOf(2 to "n2", 7 to "n7"))
        assertTrue(subscriptions.reads.newWorksFlow.first().isEmpty(), "跟踪版本: 在订阅弹窗里勾")
        subscriptions.commands.setAdvanced(false)
        subscriptions.tablet.joined(mapOf(2 to "n2", 7 to "n7"))
        assertEquals(listOf("s1", "s7"), subscriptions.reads.newWorksFlow.first().map { it.name }.sorted())
    }

    @Test
    fun `A293 an android tablet that tracks versions leaves new works to the subscribe dialog`() = runTest {
        val subscriptions = subscriptions(chain(node(1, FINISHED), node(2, AIRING)))
        subscriptions.commands.setAdvanced(true)
        assertTrue(subscriptions.tablet.subscribe(1, "n1").subscribed)
        assertTrue(subscriptions.reads.newWorksFlow.first().isEmpty())
        // 在订阅弹窗里勾了的: 取消到一部不剩照开着
        subscriptions.newWorks.turnOn(1, "n1", User)
        assertTrue(subscriptions.tablet.unsubscribe(1))
        assertEquals(1, subscriptions.reads.newWorksFlow.first().size)

        // 换成「播出提醒」不改已有的; 之后在这种方式里订了再取消到一部不剩才关
        subscriptions.commands.setAdvanced(false)
        assertEquals(1, subscriptions.reads.newWorksFlow.first().size)
        subscriptions.tablet.subscribe(2, "n2")
        subscriptions.tablet.unsubscribe(2)
        assertTrue(subscriptions.reads.newWorksFlow.first().isEmpty())
    }

    private companion object {
        /** 2027-01-15 */
        const val START = 1_800_000_000_000L

        val FUTURE = PackedDate(2027, 10, 1)
        val FUTURE_LATER = PackedDate(2028, 1, 1)
        val AIRING = PackedDate(2027, 1, 1)
        val FINISHED = PackedDate(2025, 1, 1)

        /** 比 [FINISHED] 早的一部 (系列主线上最早的那一部) */
        val EARLIEST = PackedDate(2023, 4, 1)
    }
}
