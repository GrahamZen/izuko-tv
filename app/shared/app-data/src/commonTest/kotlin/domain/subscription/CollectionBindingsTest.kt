/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.subscription.SubscriptionBindingAction.SUBSCRIBE
import me.him188.ani.app.domain.subscription.SubscriptionBindingAction.UNSUBSCRIBE
import me.him188.ani.app.domain.subscription.SubscriptionOrigin.User
import me.him188.ani.app.domain.subscription.SubscriptionOrigin.UserElsewhere
import me.him188.ani.app.domain.subscription.rules.withDevice
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds

/**
 * 收藏联动 ([CollectionBindings], 产品设计基本规则 2、12): 收藏改成清单里的状态时只记进这个用户档的收藏通知 ([CollectionAsk]: 要订阅的、要取消订阅的),
 * 不替他订阅或取消; 在哪里改的都一样 (本应用里改的经那一行钩子, 同步进来的经 [CollectionBindings.applyBindings]). 订不订由通知里定:
 * 取消那一侧 [CollectionBindings.unsubscribeAsked], 不处理的 [CollectionBindings.dismissAsked]. 上次看到的与收藏通知按用户档记.
 * 换用户档 = 重启进程 ([tv] 重新读文件).
 */
class CollectionBindingsTest {
    /** 订阅记录的文件 */
    private val files = TestRecordFiles()

    /** 本机的下载 (一个测试里换档也是同一台电视的) */
    private var disk: TestDownloads? = null
    private fun TestScope.disk(): TestDownloads = disk ?: TestDownloads(this).also { disk = it }

    private fun TestScope.now() = START + testScheduler.currentTime

    /** [profile] 那个用户档用着这台电视 (一个进程); 本地收藏里记着的名字是 [names] */
    private inner class Tv(scope: TestScope, profile: Int, names: Map<Int, String>) {
        val store = files.store(profile) { scope.now() }
        val facts = SubscriptionAiring(local = { ids -> ids.associateWith { AiringState.AIRING } }, series = { null }, clock = { scope.now() })
        val commands = SubscriptionCommands(store, facts, airedFacts = { AiredFacts(emptyList(), emptySet()) }, supervisor = scope.disk().supervisor)
        val reads = SubscriptionReads(store, clock = { scope.now() })
        val newWorks = SubscriptionNewWorks(store, series = { null })
        val follow = SubscriptionFollowSeries(commands, newWorks, store)
        val bindings = CollectionBindings(store, commands, follow, reads, recentCollections = { flowOf(emptyList()) }, subjectName = { names[it] })

        suspend fun asks(): Map<Int, CollectionAsk> = reads.collectionAsksFlow.first()
        suspend fun actions(): Map<Int, SubscriptionBindingAction> = asks().mapValues { it.value.action }
    }

    private fun TestScope.tv(profile: Int = A, names: Map<Int, String> = emptyMap()) = Tv(this, profile, names)

    private fun TestScope.status(subjectId: Int, type: UnifiedCollectionType, name: String = "s$subjectId") =
        CollectionStatus(subjectId, type, now(), name)

    /** 勾上「在看」提示订阅、「抛弃」提示取消订阅 */
    private suspend fun TestScope.check(bindings: CollectionBindings) {
        bindings.setBinding(UnifiedCollectionType.DOING, subscribe = true, checked = true)
        bindings.setBinding(UnifiedCollectionType.DROPPED, subscribe = false, checked = true)
        advanceTimeBy(1.seconds)
    }

    /** 让 [bindings] 同步一次 (第一次只记下) */
    private suspend fun TestScope.firstSync(bindings: CollectionBindings) {
        bindings.applyBindings(listOf(status(99, UnifiedCollectionType.WISH)))
        advanceTimeBy(1.seconds)
    }

    /** 勾上两张清单, 再同步一次 */
    private suspend fun TestScope.ready(tv: Tv) {
        check(tv.bindings)
        firstSync(tv.bindings)
    }

    // ---- 同步进来的

    @Test
    fun `a synced collection change is asked in the notice and subscribes or unsubscribes nothing`() = runTest {
        val tv = tv()
        val changes = mutableListOf<SubscriptionRecordChange>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { tv.store.changes.collect { changes += it } }
        tv.commands.subscribe(1, User)
        tv.commands.setDownload(1, DownloadChoice.Auto(), User)
        check(tv.bindings)

        // 登录后第一次同步: 只记下看到的状态 (没有上一次可比)
        tv.bindings.applyBindings(listOf(status(5, UnifiedCollectionType.DOING)))
        assertEquals(emptyMap(), tv.asks())

        advanceTimeBy(1.seconds)
        changes.clear()
        val syncedAt = now()
        tv.bindings.applyBindings(
            listOf(
                status(1, UnifiedCollectionType.DROPPED),
                status(2, UnifiedCollectionType.DOING),
                // 没订阅的标抛弃、状态没变的: 不用问
                status(3, UnifiedCollectionType.DROPPED),
                status(5, UnifiedCollectionType.DOING),
            ),
        )
        // 订阅不动: 2 没订上, 1 照旧订着、照旧下; 两部都进这个档的收藏通知, 一次写完, 记成同步进来的
        assertEquals(setOf(1), files.device().subjects.keys)
        assertTrue(tv.reads.subscriptions().getValue(1).autoDownload)
        assertEquals(mapOf(1 to UNSUBSCRIBE, 2 to SUBSCRIBE), tv.actions())
        assertEquals(CollectionAsk(UnifiedCollectionType.DOING, SUBSCRIBE, syncedAt, "s2"), tv.asks().getValue(2))
        assertEquals(tv.reads.subscriptions().getValue(1).subscribedAtMillis, tv.asks().getValue(1).subscribedAtMillis)
        assertEquals(listOf(SubscriptionRecordChange(emptySet(), UserElsewhere)), changes, "一次写完, 只动了这个档的")
        // 通知里取消取消那一侧的 (保留下载); 订阅那一侧的不动
        assertTrue(tv.bindings.unsubscribeAsked(listOf(1, 2)))
        assertEquals(emptySet(), tv.reads.subscriptions().keys)
        assertEquals(setOf(2), tv.asks().keys)
        // 订阅那一侧在导入收藏里订上了: 从通知里拿掉
        tv.commands.subscribe(2, User)
        assertEquals(emptyMap(), tv.asks())
        assertEquals(emptyMap(), files.profile(A).asks, "写的时候去掉")
    }

    @Test
    fun `an ask is replaced or dropped when the collection changes again`() = runTest {
        val tv = tv()
        tv.commands.subscribe(5, User)
        ready(tv)
        tv.bindings.applyBindings(listOf(status(5, UnifiedCollectionType.WISH)))
        advanceTimeBy(1.seconds)
        val wished = now() - 1000
        tv.bindings.applyBindings(listOf(status(5, UnifiedCollectionType.DROPPED)))
        assertEquals(mapOf(5 to UNSUBSCRIBE), tv.actions())
        // 库里旧的那一行因为别的写入又发了一遍 (时刻没变): 不是又改了收藏, 照旧问
        advanceTimeBy(1.seconds)
        tv.bindings.applyBindings(listOf(CollectionStatus(5, UnifiedCollectionType.WISH, wished)))
        assertEquals(mapOf(5 to UNSUBSCRIBE), tv.actions())
        // 又改成了不在清单里的状态: 不再问
        advanceTimeBy(1.seconds)
        tv.bindings.applyBindings(listOf(status(5, UnifiedCollectionType.ON_HOLD)))
        assertEquals(emptyMap(), tv.asks())
        assertEquals(setOf(5), tv.reads.subscriptions().keys)
        // 没订着的先改成在看 (订阅那一侧) 又改成抛弃: 订阅那一侧拿掉, 没订着的不进取消那一侧
        advanceTimeBy(1.seconds)
        tv.bindings.applyBindings(listOf(status(6, UnifiedCollectionType.DOING)))
        assertEquals(mapOf(6 to SUBSCRIBE), tv.actions())
        advanceTimeBy(1.seconds)
        tv.bindings.applyBindings(listOf(status(6, UnifiedCollectionType.DROPPED)))
        assertEquals(emptyMap(), tv.asks())
    }

    @Test
    fun `the first sync of a new account is only recorded and the asks of the old one are dropped`() = runTest {
        val tv = tv()
        tv.commands.subscribe(7, User)
        ready(tv)
        tv.bindings.applyBindings(listOf(status(7, UnifiedCollectionType.DROPPED)))
        assertEquals(setOf(7), tv.asks().keys)
        // 换了 Bangumi 账号: 从这一刻起改的才算; 新账号收藏里一堆在看 (换账号以前改的), 第一次同步不当成新的改动
        tv.bindings.accountChanged()
        val accountAt = now()
        assertEquals(accountAt, files.profile(A).seen.sinceMillis)
        assertTrue(files.profile(A).seen.at.isEmpty())
        assertEquals(emptyMap(), tv.asks(), "旧账号的改动不再问")
        // 换账号清了库: 先给出的空列表; 新账号的收藏一页一页到, 都是换账号以前改的
        tv.bindings.applyBindings(emptyList())
        advanceTimeBy(1.seconds)
        val earlier = accountAt - 1.days.inWholeMilliseconds
        tv.bindings.applyBindings((5..6).map { CollectionStatus(it, UnifiedCollectionType.DOING, earlier) })
        advanceTimeBy(1.seconds)
        tv.bindings.applyBindings((5..9).map { CollectionStatus(it, UnifiedCollectionType.DOING, earlier) })
        assertEquals(emptyMap(), tv.asks())
        // 同步的途中别处真的新收藏了一部 (换账号以后改的): 照改动问
        advanceTimeBy(1.seconds)
        tv.bindings.applyBindings((5..9).map { CollectionStatus(it, UnifiedCollectionType.DOING, earlier) } + status(10, UnifiedCollectionType.DOING))
        assertEquals(mapOf(10 to SUBSCRIBE), tv.actions())
        assertEquals(setOf(7), tv.reads.subscriptions().keys)
    }

    @Test
    fun `a rewatch or a restored collection on this tv is not asked and voids an earlier ask`() = runTest {
        val tv = tv()
        tv.commands.subscribe(8, User)
        ready(tv)
        tv.bindings.applyBindings(listOf(status(7, UnifiedCollectionType.DONE), status(8, UnifiedCollectionType.DROPPED)))
        assertEquals(setOf(8), tv.asks().keys)
        // 开始重温: 改库之前先记成看到的
        tv.bindings.noteInAppCollection(7, UnifiedCollectionType.DOING)
        tv.bindings.noteInAppCollection(8, UnifiedCollectionType.DOING)
        advanceTimeBy(1.seconds)
        tv.bindings.applyBindings(listOf(status(7, UnifiedCollectionType.DOING), status(8, UnifiedCollectionType.DOING)))
        assertEquals(emptyMap(), tv.asks(), "又改了收藏, 先前那一条作废; 重温不问")
        assertEquals(setOf(8), tv.reads.subscriptions().keys)
    }

    @Test
    fun `an empty library fetched from the server is the first sync and the first show collected later is asked`() = runTest {
        val tv = tv()
        check(tv.bindings)
        // 本地库空、这一次登录还没从服务端取过: 还没开始看
        tv.bindings.applyBindings(emptyList(), fetched = false)
        assertNull(files.profile(A).seen.sinceMillis)
        // 取过了、库里还是空的: 真没有收藏, 从这一刻开始看
        tv.bindings.applyBindings(emptyList(), fetched = true)
        assertEquals(now(), files.profile(A).seen.sinceMillis)
        // 之后在别处收藏了第一部「在看」: 照改动问, 不当成第一次吞掉
        advanceTimeBy(1.seconds)
        tv.bindings.applyBindings(listOf(status(1, UnifiedCollectionType.DOING)), fetched = true)
        assertEquals(mapOf(1 to SUBSCRIBE), tv.actions())
        assertEquals(emptyMap(), tv.reads.subscriptions())
    }

    @Test
    fun `the one line hooks in the collection use cases reach the bindings of the app`() = runTest {
        val tv = tv(names = mapOf(2 to "two"))
        ready(tv)
        var changed = 0
        // 订阅没起来 (没注册) 时: 只改收藏
        withInAppCollectionChange(9, UnifiedCollectionType.DOING) { changed++ }
        assertEquals(emptyMap(), tv.asks())
        startKoin { modules(module { single { tv.bindings } }) }
        try {
            // 改收藏的用例里那一行: 改成了以后记进收藏通知 (名字照本地收藏), 不订上
            withInAppCollectionChange(2, UnifiedCollectionType.DOING) { changed++ }
            assertFalse(tv.reads.isSubscribed(2))
            assertEquals(CollectionAsk(UnifiedCollectionType.DOING, SUBSCRIBE, now(), "two"), tv.asks()[2])
            // 改收藏出错 (断网): 不记
            assertFailsWith<IllegalStateException> { withInAppCollectionChange(3, UnifiedCollectionType.DOING) { error("offline") } }
            assertFalse(3 in tv.asks())
            // 后台盯收藏的那边看到同一改动: 不再记一条
            advanceTimeBy(1.seconds)
            tv.bindings.applyBindings(listOf(status(2, UnifiedCollectionType.DOING)))
            assertEquals(setOf(2), tv.asks().keys)
            assertEquals(START + 2000, tv.asks().getValue(2).atMillis)
            // 重温、放回留下的收藏: 改库之前记成看到的, 同步进来不问
            noteInAppCollectionChange(5, UnifiedCollectionType.DOING)
            advanceTimeBy(1.seconds)
            tv.bindings.applyBindings(listOf(status(5, UnifiedCollectionType.DOING)))
            assertFalse(5 in tv.asks())
        } finally {
            stopKoin()
        }
        assertEquals(2, changed)
    }

    @Test
    fun `N7 a collection change here that fails leaves no ask even when the sync saw its temporary state`() = runTest {
        val tv = tv(names = mapOf(2 to "two"))
        ready(tv)
        startKoin { modules(module { single { tv.bindings } }) }
        try {
            assertFailsWith<IllegalStateException> {
                withInAppCollectionChange(2, UnifiedCollectionType.DOING) {
                    // 先改了本地: 后台盯收藏的那边看到了临时的那一行, 然后请求失败
                    tv.bindings.applyBindings(listOf(status(2, UnifiedCollectionType.DOING)))
                    error("offline")
                }
            }
            assertFalse(2 in tv.asks())
            // 本地改回 (带改之前的时刻): 也不问
            advanceTimeBy(1.seconds)
            tv.bindings.applyBindings(listOf(CollectionStatus(2, UnifiedCollectionType.WISH, START)))
            assertFalse(2 in tv.asks())
            // 之后真在别处改成在看: 照问
            advanceTimeBy(1.seconds)
            tv.bindings.applyBindings(listOf(status(2, UnifiedCollectionType.DOING)))
            assertEquals(mapOf(2 to SUBSCRIBE), tv.actions())
        } finally {
            stopKoin()
        }
    }

    // 验收 A253 (基础订阅里收藏联动照样问)
    @Test
    fun `the basic subscription asks about collection changes like the advanced one`() = runTest {
        val tv = tv()
        assertTrue(tv.commands.setAdvanced(false))
        ready(tv)
        // 别处改的进收藏通知
        tv.bindings.applyBindings(listOf(status(2, UnifiedCollectionType.DOING)))
        assertEquals(mapOf(2 to SUBSCRIBE), tv.actions())
        // 这台设备上改的交回界面 (基础订阅里一按就订), 不进通知
        advanceTimeBy(1.seconds)
        val (_, here) = tv.bindings.askHere(3) { tv.bindings.collectionChanged(3, UnifiedCollectionType.DOING) }
        assertEquals(SUBSCRIBE, here?.action)
        assertEquals(setOf(2), tv.asks().keys)
    }

    // 验收 B14a / B14 (这台设备上改的)
    @Test
    fun `a collection change asked here is handed back to the screen and never reaches the notice`() = runTest {
        val tv = tv()
        check(tv.bindings)
        tv.commands.subscribe(1, User)
        // 没订的改成在看: 交回订阅那一侧 (界面弹订阅弹窗), 不进通知
        val (_, subscribe) = tv.bindings.askHere(2) { tv.bindings.collectionChanged(2, UnifiedCollectionType.DOING) }
        assertEquals(SUBSCRIBE, subscribe?.action)
        assertEquals(emptyMap(), tv.asks())
        // 订着的改成抛弃: 交回取消那一侧 (界面弹确认), 订阅照旧, 不进通知
        advanceTimeBy(1.seconds)
        val (_, unsubscribe) = tv.bindings.askHere(1) { tv.bindings.collectionChanged(1, UnifiedCollectionType.DROPPED) }
        assertEquals(UNSUBSCRIBE, unsubscribe?.action)
        assertEquals(emptyMap(), tv.asks())
        assertTrue(tv.reads.isSubscribed(1))
        // 不用问的 (已经订着的改回在看): 没有
        advanceTimeBy(1.seconds)
        assertNull(tv.bindings.askHere(1) { tv.bindings.collectionChanged(1, UnifiedCollectionType.DOING) }.second)
        // 改收藏出错: 照旧报错, 不进通知
        assertFailsWith<IllegalStateException> { tv.bindings.askHere(3) { error("offline") } }
        assertEquals(emptyMap(), tv.asks())
        // 别处 (手机控制台) 改的另一部照旧进通知
        tv.bindings.collectionChanged(4, UnifiedCollectionType.DOING)
        assertEquals(mapOf(4 to SUBSCRIBE), tv.actions())
    }

    // 验收 B14 (手机控制台里改的) / B21
    @Test
    fun `a collection change made in the app elsewhere is asked in the notice only when it would change something`() = runTest {
        val tv = tv()
        check(tv.bindings)
        tv.commands.subscribe(1, User)
        // 已经订着的改成在看、没订着的改成抛弃: 不用问
        tv.bindings.collectionChanged(1, UnifiedCollectionType.DOING)
        tv.bindings.collectionChanged(3, UnifiedCollectionType.DROPPED)
        assertEquals(emptyMap(), tv.asks())
        // 订着的改成抛弃: 进取消那一侧, 订阅照旧
        advanceTimeBy(1.seconds)
        tv.bindings.collectionChanged(1, UnifiedCollectionType.DROPPED)
        assertEquals(mapOf(1 to UNSUBSCRIBE), tv.actions())
        assertTrue(tv.reads.isSubscribed(1))
        // 再选一次同样的状态 (没改): 照旧
        advanceTimeBy(1.seconds)
        tv.bindings.collectionChanged(1, UnifiedCollectionType.DROPPED)
        assertEquals(mapOf(1 to UNSUBSCRIBE), tv.actions())
        // 改回在看: 那一条作废 (已经订着, 不用问)
        tv.bindings.collectionChanged(1, UnifiedCollectionType.DOING)
        assertEquals(emptyMap(), tv.asks())
    }

    @Test
    fun `an ask noted before its name was read gets the name from the synced collections`() = runTest {
        val tv = tv()
        ready(tv)
        tv.bindings.collectionChanged(2, UnifiedCollectionType.DOING)
        val ask = tv.asks().getValue(2)
        assertEquals("", ask.name)
        // 后台盯收藏的那边读到这一行 (同一改动, 不再记一条): 补上名字
        advanceTimeBy(1.seconds)
        tv.bindings.applyBindings(listOf(status(2, UnifiedCollectionType.DOING, name = "two")))
        assertEquals(ask.copy(name = "two"), tv.asks().getValue(2))
    }

    // 验收 B14
    @Test
    fun `a change synced from the console without a name gets the name of the local collection`() = runTest {
        val tv = tv(names = mapOf(2 to "two"))
        ready(tv)
        tv.bindings.debugSynced(listOf(status(2, UnifiedCollectionType.DOING, name = "")))
        assertEquals("two", tv.asks().getValue(2).name)
    }

    // ---- 在通知里定

    // 验收 B19 / B22
    @Test
    fun `answering the notice unsubscribes only that subscription and dismissing drops only the given shows`() = runTest {
        val tv = tv()
        tv.commands.subscribe(6, User)
        tv.commands.subscribe(7, User)
        ready(tv)
        tv.bindings.applyBindings((6..7).map { status(it, UnifiedCollectionType.DROPPED) } + (8..9).map { status(it, UnifiedCollectionType.DOING) })
        assertEquals(setOf(6, 7, 8, 9), tv.asks().keys)
        // 6 取消了又订上: 是新的一次订阅, 先前那条不列, 照它取消也不动新订的
        tv.commands.unsubscribe(6, User)
        advanceTimeBy(1.seconds)
        tv.commands.subscribe(6, User)
        assertEquals(setOf(7, 8, 9), tv.asks().keys)
        assertTrue(tv.bindings.unsubscribeAsked(listOf(6, 7)))
        assertEquals(setOf(6), tv.reads.subscriptions().keys)
        // 弹窗里没勾的、按了「忽略」的: 只拿掉给的那几部, 订阅不动
        assertTrue(tv.bindings.dismissAsked(listOf(8)))
        assertEquals(setOf(9), tv.asks().keys)
        assertEquals(setOf(6), tv.reads.subscriptions().keys)
        // 写不进: 照实说没记下, 那一部照旧在通知里
        files.profileFile(A).failing = true
        assertFalse(tv.bindings.dismissAsked(listOf(9)))
        assertEquals(setOf(9), tv.asks().keys)
    }

    // 验收 A293
    @Test
    fun `A293 cancelling in the notice drops the new works of a series with nothing left subscribed only where subscribing follows the series`() = runTest {
        val tv = tv()
        for (id in 6..7) {
            tv.commands.subscribe(id, User)
            tv.newWorks.turnOn(id, "s$id", User)
        }
        ready(tv)
        tv.bindings.applyBindings((6..7).map { status(it, UnifiedCollectionType.DROPPED) })
        tv.follow.mode = FollowSeriesMode.Always
        assertTrue(tv.bindings.unsubscribeAsked(listOf(6)))
        assertEquals(listOf(7), tv.reads.newWorksFlow.first().map { it.seriesId })
        tv.follow.mode = FollowSeriesMode.Never
        assertTrue(tv.bindings.unsubscribeAsked(listOf(7)))
        assertEquals(emptySet(), tv.reads.subscriptions().keys)
        assertEquals(listOf(7), tv.reads.newWorksFlow.first().map { it.seriesId })
    }

    // ---- 几个用户档

    // 验收 B15
    @Test
    fun `a collection changed by one profile is asked of that profile only`() = runTest {
        val a = tv(A)
        a.commands.subscribe(6, User)
        ready(a)
        val b = tv(B)
        firstSync(b.bindings)
        b.bindings.applyBindings(listOf(status(6, UnifiedCollectionType.DROPPED), status(7, UnifiedCollectionType.DOING)))
        assertEquals(mapOf(6 to UNSUBSCRIBE, 7 to SUBSCRIBE), b.actions())
        // A 那边没有; 订阅两边一样 (都没动)
        val a2 = tv(A)
        assertEquals(emptyMap(), a2.asks())
        assertEquals(setOf(6), a2.reads.subscriptions().keys)
        // A 先取消了 6、订了 7: B 那两条照此刻的订阅已经不用问, 不列; 按了也不再做
        a2.commands.unsubscribe(6, User)
        a2.commands.subscribe(7, User)
        val b2 = tv(B)
        assertEquals(emptyMap(), b2.asks())
        assertTrue(b2.bindings.unsubscribeAsked(listOf(6)))
        assertEquals(setOf(7), b2.reads.subscriptions().keys)
        // B 写自己的记录时把它们删掉
        assertEquals(emptyMap(), files.profile(B).asks)
    }

    @Test
    fun `switching to another profile takes its first collections as only seen`() = runTest {
        val a = tv(A)
        a.bindings.setBinding(UnifiedCollectionType.DOING, subscribe = true, checked = true)
        advanceTimeBy(1.seconds)
        a.bindings.applyBindings(listOf(status(5, UnifiedCollectionType.WISH)))
        // 切到用户档 B: 它的收藏另一套, 第一批只记下 (不因为跟 A 看到的不一样就问)
        val b = tv(B)
        advanceTimeBy(1.seconds)
        b.bindings.applyBindings((5..7).map { status(it, UnifiedCollectionType.DOING) })
        assertEquals(emptyMap(), b.asks())
        // 清单整机一份: B 之后改的照问; A 记着的不受影响
        advanceTimeBy(1.seconds)
        b.bindings.applyBindings(listOf(status(8, UnifiedCollectionType.DOING)))
        assertEquals(setOf(8), b.asks().keys)
        assertEquals(UnifiedCollectionType.WISH, files.profile(A).seen.at[5]?.type)
        assertEquals(a.reads.bindingsFlow.first(), b.reads.bindingsFlow.first())
    }

    @Test
    fun `the binding lists are shared by the device`() = runTest {
        val tv = tv()
        tv.bindings.setBinding(UnifiedCollectionType.DOING, subscribe = true, checked = true)
        tv.bindings.setBinding(UnifiedCollectionType.DONE, subscribe = false, checked = true)
        assertEquals(setOf(UnifiedCollectionType.DOING), tv.reads.bindingsFlow.first().subscribeOn.keys)
        // 看过也能放进取消订阅那一张
        assertEquals(setOf(UnifiedCollectionType.DONE), tv.reads.bindingsFlow.first().unsubscribeOn.keys)
        // 别的档眼里是同一份清单
        assertEquals(tv.reads.bindingsFlow.first(), tv(B).reads.bindingsFlow.first())
    }

    @Test
    fun `uncollecting is never asked to subscribe and still asks to unsubscribe`() = runTest {
        val uncollected = UnifiedCollectionType.NOT_COLLECTED
        // 提示订阅那张勾「取消收藏」不记 (取消了收藏的作品在导入收藏里订不了)
        val tv = tv()
        tv.bindings.setBinding(uncollected, subscribe = true, checked = true)
        assertEquals(emptyMap(), tv.reads.bindingsFlow.first().subscribeOn)
        // 引导里一次设的也不收; 两边都给了的落到取消订阅那张
        val listed = SubscriptionBindings().withLists(setOf(uncollected, UnifiedCollectionType.DOING), setOf(uncollected), now = 5)
        assertEquals(setOf(UnifiedCollectionType.DOING), listed.subscribeOn.keys)
        assertEquals(setOf(uncollected), listed.unsubscribeOn.keys)

        // 取消收藏不提示订阅
        firstSync(tv.bindings)
        tv.bindings.collectionChanged(2, uncollected)
        assertEquals(emptyMap(), tv.asks())

        // 提示取消订阅那张照旧能勾它: 订着的取消收藏进取消那一侧
        tv.bindings.setBinding(uncollected, subscribe = false, checked = true)
        advanceTimeBy(1.seconds)
        tv.commands.subscribe(3, User)
        tv.bindings.collectionChanged(3, uncollected)
        assertEquals(mapOf(3 to UNSUBSCRIBE), tv.actions())
    }

    private companion object {
        /** 用户档 */
        const val A = 1
        const val B = 2

        /** 2027-01-15 */
        const val START = 1_800_000_000_000L
    }
}
