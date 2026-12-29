/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.plus
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.data.network.SeriesEdges
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.subscription.SubscriptionOrigin.User
import me.him188.ani.app.domain.tvremote.TvSyncIdentity
import me.him188.ani.app.domain.tvremote.TvSyncLedger
import me.him188.ani.app.domain.tvremote.TvSyncWatchingOwner
import me.him188.ani.app.domain.tvremote.newerHistory
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.io.SystemPaths
import me.him188.ani.utils.io.createTempDirectory
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.resolve
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 手机与电视之间同步订阅 (产品设计 4b, [SubscriptionSync]) */
class SubscriptionSyncTest {
    private var now = 1_797_840_000_000L

    /** 一台设备: 自己的记录文件与钟 (比真实时间快 [clockAhead]), 有 [profiles] 个用户、此刻是 [profile] 号 */
    private inner class Device(scope: TestScope, var profiles: Int = 1, val profile: Int = 1, val files: TestRecordFiles = TestRecordFiles(), var clockAhead: Long = 0) {
        val store = files.store(profile) { now + clockAhead }
        val downloads = TestDownloads(scope)
        private val airing = SubscriptionAiring(local = { emptyMap() }, series = { series }, clock = { now })

        /** 订上一部之前读它的分集 (停在这里就是还没读完) */
        var readAired: suspend () -> Unit = {}
        val commands = SubscriptionCommands(store, airing, airedFacts = { readAired(); AiredFacts(emptyList(), emptySet()) }, supervisor = downloads.supervisor, profileId = { profile })
        val newWorks = SubscriptionNewWorks(store, series = { series })
        val follow = SubscriptionFollowSeries(commands, newWorks, store)
        val watchedHere = SubscriptionWatchedHere(store)
        val sync = SubscriptionSync(store, commands, follow, nameOf = { "s$it" }, profileId = { profile }, onlyProfile = { profiles == 1 })

        suspend fun subscribed(): Map<Int, Long> = store.state().subjects.mapValues { it.value.subscribedAtMillis }

        suspend fun autoDownloadUnfinished() {
            store.write(User) { state, _ ->
                state.copy(device = state.device.copy(settings = state.device.settings.copy(defaults = SubscribeDefaults().with(false, DownloadMode.AUTO))))
            }
        }
    }

    /** 1 → 2 是一个系列, 其余各自一部 */
    private val series = object : SeriesLookup {
        private fun node(id: Int) = SeriesNode(id, "s$id", "", "", listOf("TV"), false, PackedDate(2026, 12, id), 12)
        override fun nodeOf(subjectId: Int): SeriesNode = node(subjectId)
        override fun edgesOf(subjectId: Int): SeriesEdges = SeriesEdges(
            prequels = if (subjectId == 2) listOf(node(1)) else emptyList(),
            sequels = if (subjectId == 1) listOf(node(2)) else emptyList(),
        )
    }

    /** 手机连上电视同步一次 (同 `api/sync`: 手机发出去, 电视合进来再回, 手机合) */
    private suspend fun syncOnce(phone: Device, tv: Device) {
        val first = tv.sync.merge(phone.sync.read()!!)!!
        phone.sync.merge(tv.sync.read()!!.copy(first = first))!!
    }

    /** 两边都已经同步过 (第一次只合并) */
    private suspend fun synced(phone: Device, tv: Device) {
        syncOnce(phone, tv)
        now += 1000
    }

    // 验收 A277
    @Test
    fun `A277 a work subscribed on the phone is subscribed on the tv with the settings of the tv`() = runTest {
        val phone = Device(this, files = TestRecordFiles(advanced = null))
        val tv = Device(this)
        tv.autoDownloadUnfinished()
        synced(phone, tv)
        phone.commands.subscribe(5, User)
        val at = now
        now += 60_000
        syncOnce(phone, tv)
        assertEquals(mapOf(5 to now), tv.subscribed(), "订上的时刻是电视上的此刻")
        assertEquals(at, tv.store.state().subjects.getValue(5).actedAt, "先后照手机上按下的那一刻")
        val onTv = tv.store.state().subjects.getValue(5)
        assertTrue(onTv.autoDownload, "照电视自己的默认下载设置")
        assertFalse(phone.store.state().subjects.getValue(5).autoDownload, "手机上照旧不下载")
        assertEquals(SubscriptionOrigin.UserElsewhere, onTv.selection.request?.origin)
        assertEquals(1, onTv.subscription.subscribedBy)
    }

    // 验收 A278
    @Test
    fun `A278 a downloading work of the tv is only a reminder on the phone and works subscribed on both stay as they are`() = runTest {
        val phone = Device(this, files = TestRecordFiles(advanced = null))
        val tv = Device(this)
        tv.autoDownloadUnfinished()
        tv.commands.subscribe(5, User)
        tv.commands.subscribe(6, User)
        now += 10
        phone.commands.subscribe(6, User)
        val onTv = tv.store.state().device
        assertEquals(setOf(5, 6), tv.sync.read()!!.subjects.filter { it.downloading }.map { it.subjectId }.toSet())
        syncOnce(phone, tv)
        assertEquals(setOf(5, 6), phone.subscribed().keys)
        assertTrue(phone.store.state().subjects.values.none { it.autoDownload })
        assertEquals(onTv, tv.store.state().device, "电视上的版本、下载开关、订上的时刻都不动")
    }

    // 验收 A279
    @Test
    fun `A279 cancelling on either side cancels on the other and the later action wins`() = runTest {
        val phone = Device(this)
        val tv = Device(this)
        tv.commands.subscribeAll(listOf(5, 6, 7), User)
        synced(phone, tv)
        val owner = DownloadOwner.Subscription(5, tv.subscribed().getValue(5))
        val finished = tv.downloads.copy(5, 51, owner, finished = true)
        tv.downloads.copy(5, 52, owner)
        // 手机上取消: 电视上没下完的停下删掉, 下好的留着
        assertTrue(phone.commands.unsubscribe(5, User))
        // 电视上取消
        assertTrue(tv.commands.unsubscribe(6, User))
        // 手机上先取消, 电视上后来又订了一次: 照后来的
        assertTrue(phone.commands.unsubscribe(7, User))
        now += 1000
        tv.commands.unsubscribe(7, User)
        now += 1000
        tv.commands.subscribe(7, User)
        now += 1000
        syncOnce(phone, tv)
        assertEquals(setOf(7), tv.subscribed().keys)
        assertEquals(setOf(7), phone.subscribed().keys)
        runCurrent()
        assertEquals(setOf(finished), tv.downloads.cacheIds())
        // 再同步几次都不变
        val before = tv.store.state() to phone.store.state()
        now += 1000
        syncOnce(phone, tv)
        assertEquals(before, tv.store.state() to phone.store.state())
    }

    // 验收 A280
    @Test
    fun `A280 the first sync only merges and an old cancellation does not cancel later`() = runTest {
        val phone = Device(this)
        val tv = Device(this)
        phone.commands.subscribe(5, User)
        tv.commands.subscribeAll(listOf(5, 6), User)
        now += 1000
        // 电视上以前取消过第 5 部, 手机上以前取消过第 6 部
        tv.commands.unsubscribe(5, User)
        phone.commands.subscribe(6, User)
        now += 1000
        phone.commands.unsubscribe(6, User)
        repeat(3) {
            now += 1000
            syncOnce(phone, tv)
            assertEquals(setOf(5, 6), tv.subscribed().keys)
            assertEquals(setOf(5, 6), phone.subscribed().keys)
        }
        // 换一台新手机 (第一次同步): 拿到全部, 电视上的取消照旧不算
        val another = Device(this)
        syncOnce(another, tv)
        assertEquals(setOf(5, 6), another.subscribed().keys)
        // 同步过以后的取消才算
        phone.commands.unsubscribe(5, User)
        now += 1000
        syncOnce(phone, tv)
        syncOnce(another, tv)
        assertEquals(setOf(6), tv.subscribed().keys)
        assertEquals(setOf(6), another.subscribed().keys)
    }

    // 验收 A281
    @Test
    fun `A281 a tv whose clock runs ahead does not bring back what was just cancelled on the phone`() = runTest {
        val phone = Device(this)
        val tv = Device(this, clockAhead = 600_000)
        synced(phone, tv)
        tv.commands.subscribe(5, User)
        syncOnce(phone, tv)
        now += 5_000
        assertTrue(phone.commands.unsubscribe(5, User))
        syncOnce(phone, tv)
        assertEquals(emptySet(), tv.subscribed().keys)
        assertEquals(emptySet(), phone.subscribed().keys)
        // 马上又在手机上订: 同样照后来的
        now += 5_000
        phone.commands.subscribe(5, User)
        syncOnce(phone, tv)
        assertEquals(setOf(5), tv.subscribed().keys)
        assertEquals(setOf(5), phone.subscribed().keys)
    }

    // 验收 A286
    @Test
    fun `A286 a synced subscription starts now on the other device and keeps when the user acted`() = runTest {
        val phone = Device(this)
        val tv = Device(this)
        val at = now
        tv.commands.subscribeAll(listOf(5, 6), User)
        now += 9 * 86_400_000L
        syncOnce(phone, tv)
        val synced = now
        // 盯哪几集、通知从同步过来的那一刻算: 那之前播出的不算新的
        assertEquals(mapOf(5 to synced, 6 to synced), phone.subscribed())
        assertEquals(mapOf(5 to at, 6 to at), tv.subscribed(), "电视上的不动")
        // 传回去的照旧是按下的那一刻: 再同步几次、转到第三台都一样
        assertEquals(tv.sync.read()!!.subjects.map { it.subjectId to it.atMillis }, phone.sync.read()!!.subjects.map { it.subjectId to it.atMillis })
        val before = tv.store.state() to phone.store.state()
        now += 1000
        syncOnce(phone, tv)
        assertEquals(before, tv.store.state() to phone.store.state())
    }

    // 验收 A286
    @Test
    fun `A286 a cancellation made before the subscription arrived here still cancels it`() = runTest {
        val phone = Device(this)
        val pad = Device(this)
        val tv = Device(this)
        synced(phone, tv)
        tv.commands.subscribe(5, User)
        synced(pad, tv)
        // 平板没连电视时取消; 之后手机才从电视收到这部订阅, 再之后平板连上电视
        assertTrue(pad.commands.unsubscribe(5, User))
        now += 60_000
        syncOnce(phone, tv)
        assertEquals(mapOf(5 to now), phone.subscribed())
        now += 60_000
        syncOnce(pad, tv)
        syncOnce(phone, tv)
        assertEquals(emptySet(), tv.subscribed().keys)
        assertEquals(emptySet(), phone.subscribed().keys)
    }

    // 验收 A282
    @Test
    fun `A282 on a tv with several users only what this user subscribed is synced`() = runTest {
        val files = TestRecordFiles()
        val phone = Device(this)
        val other = Device(this, profiles = 2, profile = 2, files = files)
        other.commands.subscribeAll(listOf(5, 6), User)
        now += 1000
        // 旧版本订的, 没记过谁订的
        other.store.write(User) { state, _ -> state.copy(device = state.device.copy(subjects = state.device.subjects + (8 to Subscription(subscribedAtMillis = now)))) }
        val tv = Device(this, profiles = 2, profile = 1, files = files)
        tv.commands.subscribe(7, User)
        phone.commands.subscribe(5, User)
        synced(phone, tv)
        assertEquals(setOf(5, 7), phone.subscribed().keys, "别人订的、不知道谁订的不给")
        assertEquals(setOf(5, 6, 7, 8), tv.subscribed().keys)
        // 手机上取消的那部在电视上是别人订着的: 电视上不动
        phone.commands.unsubscribe(5, User)
        now += 1000
        syncOnce(phone, tv)
        assertEquals(setOf(5, 6, 7, 8), tv.subscribed().keys)
        assertEquals(setOf(7), phone.subscribed().keys)
        // 只剩一个用户时都算这个用户的
        tv.profiles = 1
        now += 1000
        syncOnce(phone, tv)
        assertEquals(setOf(6, 7, 8), phone.subscribed().keys, "第 5 部手机上取消得更晚")
        assertEquals(setOf(6, 7, 8), tv.subscribed().keys)
    }

    // 验收 A283
    @Test
    fun `A283 episodes watched here follow the last change on either side`() = runTest {
        val phone = Device(this)
        val tv = Device(this)
        synced(phone, tv)
        tv.watchedHere.edited(5, listOf(51, 52), UnifiedCollectionType.DONE, collected = false)
        now += 1000
        syncOnce(phone, tv)
        assertEquals(mapOf(5 to setOf(51, 52)), phone.watchedHere.current())
        // 手机上撤销、再撤到一集不剩: 电视上跟着
        phone.watchedHere.edited(5, listOf(52), UnifiedCollectionType.WISH, collected = false)
        now += 1000
        syncOnce(phone, tv)
        assertEquals(mapOf(5 to setOf(51)), tv.watchedHere.current())
        phone.watchedHere.edited(5, listOf(51), UnifiedCollectionType.WISH, collected = false)
        now += 1000
        syncOnce(phone, tv)
        assertEquals(emptyMap(), tv.watchedHere.current())
        assertEquals(emptyMap(), phone.watchedHere.current())
    }

    // 验收 A284
    @Test
    fun `A284 on phones a synced subscription follows its series and the last synced cancellation stops it`() = runTest {
        val phone = Device(this).apply { follow.mode = FollowSeriesMode.Always }
        val tv = Device(this)
        tv.commands.subscribeAll(listOf(1, 2), User)
        synced(phone, tv)
        assertEquals(listOf("s1"), phone.store.state().device.newWorks.map { it.name })
        assertEquals(emptyList(), tv.store.state().device.newWorks, "电视上照订阅弹窗里勾的")
        tv.commands.unsubscribe(1, User)
        now += 1000
        syncOnce(phone, tv)
        assertEquals(1, phone.store.state().device.newWorks.size, "还订着第 2 部")
        tv.commands.unsubscribe(2, User)
        now += 1000
        syncOnce(phone, tv)
        assertEquals(emptyList(), phone.store.state().device.newWorks)
        assertEquals(emptyList(), phone.store.state().device.newWorksOff)
    }

    // 验收 A293
    @Test
    fun `A293 a synced subscription follows its series on a tablet that reminds about airings and not on one that tracks versions`() = runTest {
        val tv = Device(this)
        tv.commands.subscribe(1, User)
        val reminding = Device(this).apply { follow.mode = FollowSeriesMode.WhenBasic }
        reminding.commands.setAdvanced(false)
        syncOnce(reminding, tv)
        assertEquals(listOf("s1"), reminding.store.state().device.newWorks.map { it.name })
        val tracking = Device(this).apply { follow.mode = FollowSeriesMode.WhenBasic }
        tracking.commands.setAdvanced(true)
        syncOnce(tracking, tv)
        assertEquals(setOf(1), tracking.subscribed().keys)
        assertEquals(emptyList(), tracking.store.state().device.newWorks)
    }

    @Test
    fun `changes are told for what is synced and not for versions or notices`() = runTest {
        val tv = Device(this)
        tv.commands.subscribe(5, User)
        var told = 0
        tv.sync.changes.onEach { told++ }.launchIn(backgroundScope + UnconfinedTestDispatcher(testScheduler))
        tv.commands.markSeen(setOf(5), User)
        tv.newWorks.turnOn(5, "s5", User)
        assertEquals(0, told)
        tv.commands.unsubscribe(5, User)
        assertEquals(1, told)
        tv.watchedHere.edited(5, listOf(51), UnifiedCollectionType.DONE, collected = false)
        assertEquals(2, told)
    }

    // 导入设置备份: 只订还没订的, 当成此刻在这台上订的; 备份里的取消不管, 也不算同步过
    @Test
    fun `subscriptions of a settings backup are added and nothing is cancelled`() = runTest {
        val device = Device(this)
        device.autoDownloadUnfinished()
        device.commands.subscribe(5, User)
        val at = now
        now += 60_000
        val cancelled = SyncedSubscription(6, at, subscribed = false)
        assertTrue(device.sync.addAll(SyncedSubscriptions(subjects = listOf(SyncedSubscription(5, 1), cancelled, SyncedSubscription(7, 1)))))
        assertEquals(mapOf(5 to at, 7 to now), device.subscribed())
        assertTrue(device.store.state().subjects.getValue(7).autoDownload, "照这台的默认下载设置")
        // 之后第一次与别的设备同步仍然只合并, 不会照那边没有的取消
        val other = Device(this)
        syncOnce(other, device)
        assertEquals(setOf(5, 7), device.subscribed().keys)
        // 记录一时读不出来: 说没写成
        val failing = Device(this, files = TestRecordFiles().apply { deviceFile.readFailing = true })
        assertFalse(failing.sync.addAll(SyncedSubscriptions(subjects = listOf(SyncedSubscription(5, 1)))))
    }

    // 同一个用户档换了账号: 上一个账号的收起来, 登录回去时放回来, 不混进新账号
    @Test
    fun `watching data of the previous account is set aside and comes back with it`() = runTest {
        val dir = SystemPaths.createTempDirectory("tv-sync-owner-test")
        val tv = Device(this)
        var history = listOf(EpisodeHistory(episodeId = 51, positionMillis = 1000, updatedAtMillis = 5))
        val owner = TvSyncWatchingOwner(
            TvSyncLedger(dir.resolve("ledger.json")), dir.resolve("shelf.json"), tv.sync,
            readHistory = { history },
            clearHistory = { history = emptyList() },
            mergeHistory = { history = history + newerHistory(history, it) },
        )
        suspend fun seen() = tv.subscribed().keys to history.map { it.episodeId }.toSet()
        fun user(id: Int) = TvSyncIdentity(local = false, bangumiId = id, profileId = 1)

        tv.commands.subscribe(5, User)
        // 没同步过: 换账号不动这些
        assertTrue(owner.claim(user(9), begin = false))
        assertTrue(owner.claim(user(1), begin = true))
        assertEquals(setOf(5) to setOf(51), seen())

        assertTrue(owner.claim(user(2), begin = false))
        assertEquals(emptySet<Int>() to emptySet(), seen())
        assertFalse(tv.sync.read()!!.subjects.any { it.subjectId == 5 })
        tv.commands.subscribe(6, User)
        history = listOf(EpisodeHistory(episodeId = 61, positionMillis = 1000, updatedAtMillis = 6))

        assertTrue(owner.claim(user(1), begin = true))
        assertEquals(setOf(5) to setOf(51), seen())
        assertTrue(owner.claim(user(2), begin = true))
        assertEquals(setOf(6) to setOf(61), seen())
        dir.deleteRecursively()
    }

    @Test
    fun `a downloading subscription stays on the device when the account changes`() = runTest {
        val tv = Device(this)
        tv.autoDownloadUnfinished()
        tv.commands.subscribe(5, User)
        tv.sync.leave()
        assertEquals(setOf(5), tv.subscribed().keys)
    }

    // 验收 A303: 正在读分集的那一部、还排着的都跟着上一个账号收起来
    @Test
    fun `A303 a work still being subscribed when the account changes does not reach the new account`() = runTest {
        val tv = Device(this)
        val reading = CompletableDeferred<Unit>()
        tv.commands.startImports(backgroundScope)
        tv.commands.subscribe(5, User)
        tv.readAired = { reading.await() }
        backgroundScope.launch { tv.commands.subscribeAll(listOf(6, 7), SubscriptionOrigin.Import) }
        runCurrent()
        val shelved = tv.sync.read()!!
        assertEquals(listOf(5, 6, 7), shelved.subjects.map { it.subjectId })

        tv.sync.leave()
        reading.complete(Unit)
        runCurrent()
        assertEquals(emptySet(), tv.subscribed().keys)
        assertEquals(emptyList(), tv.sync.read()!!.subjects)

        tv.sync.merge(shelved.copy(first = true))
        runCurrent()
        assertEquals(setOf(5, 6, 7), tv.subscribed().keys, "登录回去时都放回来")
    }

    // 订阅记录一时读不出来时不当成一部都没有
    @Test
    fun `nothing is synced while the records cannot be read`() = runTest {
        val files = TestRecordFiles().apply { deviceFile.readFailing = true }
        val tv = Device(this, files = files)
        assertEquals(null, tv.sync.read())
        assertEquals(null, tv.sync.merge(SyncedSubscriptions(subjects = listOf(SyncedSubscription(5, 1)))))
    }
}
