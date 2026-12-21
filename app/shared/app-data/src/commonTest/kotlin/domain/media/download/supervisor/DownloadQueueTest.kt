/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download.supervisor

import me.him188.ani.app.domain.subscription.rules.RuleFixtures.copy
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.media
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 请求怎么排队 ([DownloadQueue]): 名额、整机的挡、建时报的挡、网页内核、暂停 */
class DownloadQueueTest {
    private val owner = DownloadOwner.Subscription(1, 0)
    private fun request(media: Media, episode: Int = 2, webView: Boolean = false, handsOver: Set<String> = emptySet()) =
        DownloadRequest(owner, 1, 1000 + episode, media, handsOver = handsOver, webView = webView)

    private fun admitted(
        waiting: List<DownloadRequest>,
        active: List<SupervisedDownload> = emptyList(),
        maxOthers: Int = 10,
        hold: DeviceHold? = null,
        holds: Map<String, CreateHold> = emptyMap(),
        paused: Boolean = false,
        playing: Boolean = false,
        at: Long = now,
    ): List<String> = DownloadQueue.admitted(waiting, active, maxOthers, hold, holds, paused, playing, at).map { it.request.media.mediaId }

    @Test
    fun `episodes of one torrent take one slot and a held device creates nothing`() {
        fun hash(n: Int) = n.toString().padStart(40, '0')
        val running = (1..6).map { copy("c$it", episode = it, mediaId = "t$it", slotKey = "torrent:${hash(it)}") }
        // 6 个种子在下: 新的种子等名额, 跟在下的同一个种子的几集不占新名额
        val waiting = listOf(request(media("a", episode = 7, hash = hash(7)), 7), request(media("b", episode = 8, hash = hash(1)), 8))
        assertEquals(listOf("b"), admitted(waiting, running, maxOthers = 2))
        assertTrue(admitted(listOf(request(media("a", episode = 7, hash = hash(7)), 7)), hold = DeviceHold.LOW_SPACE).isEmpty())
    }

    @Test
    fun `drives and online sources take the slots the owner gives and others downloads take none`() {
        val waiting = (1..3).map { request(media("w$it", episode = it, sourceId = "web", kind = MediaSourceKind.WEB), it) }
        assertEquals(listOf("w1", "w2"), admitted(waiting, maxOthers = 2))
        // 订阅外的在下的不占订阅的名额; 订阅的在下的占
        val mine = copy("o1", episode = 9, mediaId = "o1", slotKey = "o1")
        val theirs = copy("o2", episode = 9, mediaId = "o2", slotKey = "o2", owner = DownloadOwner.Other)
        assertEquals(listOf("w1"), admitted(waiting, listOf(mine, theirs), maxOthers = 2))
        // 下好的、下到一半出错的不占
        assertEquals(listOf("w1", "w2"), admitted(waiting, listOf(copy("o1", episode = 9, mediaId = "o1", slotKey = "o1", finished = true)), maxOthers = 2))
        assertEquals(listOf("w1", "w2"), admitted(waiting, listOf(copy("o1", episode = 9, mediaId = "o1", slotKey = "o1", problem = DownloadProblem.Failed(0))), maxOthers = 2))
    }

    @Test
    fun `J6_1 a stalled copy keeps its slot and the request taking it over uses that slot`() {
        val waiting = listOf(request(media("w1", sourceId = "web", kind = MediaSourceKind.WEB)))
        // 停滞着的 (没进度、拿不到种子信息) 还在接着下, 照占
        val stalled = copy("o1", episode = 9, mediaId = "o1", slotKey = "o1", problem = DownloadProblem.Stalled(0))
        assertTrue(admitted(waiting, listOf(stalled), maxOthers = 1).isEmpty())
        assertTrue(admitted(waiting, listOf(stalled.copy(problem = DownloadProblem.NoTorrentInfo(0))), maxOthers = 1).isEmpty())
        // 接替它的那一条用它的名额 (名额满着也放); 接替的是别的那一份的不放
        val takingOver = listOf(request(media("w9", episode = 9, sourceId = "web", kind = MediaSourceKind.WEB), 9, handsOver = setOf("o1")))
        assertEquals(listOf("w9"), admitted(takingOver + waiting, listOf(stalled), maxOthers = 1))
        val otherHandsOver = listOf(request(media("w9", episode = 9, sourceId = "web", kind = MediaSourceKind.WEB), 9, handsOver = setOf("o2")))
        assertTrue(admitted(otherHandsOver, listOf(stalled), maxOthers = 1).isEmpty())
        // 种子同理: 6 个种子在下、其中一个停滞了, 接替它的新种子照放, 别的新种子等名额
        fun hash(n: Int) = n.toString().padStart(40, '0')
        val torrents = (1..6).map { copy("c$it", episode = it, mediaId = "t$it", slotKey = "torrent:${hash(it)}") }
        val stalledTorrents = listOf(torrents.first().copy(problem = DownloadProblem.Stalled(0))) + torrents.drop(1)
        val newTorrent = request(media("a", episode = 1, hash = hash(7)), 1, handsOver = setOf("c1"))
        val another = request(media("b", episode = 8, hash = hash(8)), 8)
        assertEquals(listOf("a"), admitted(listOf(another, newTorrent), stalledTorrents))
        assertEquals(listOf("a"), admitted(listOf(newTorrent, another), stalledTorrents))
    }

    @Test
    fun `A88 one old torrent lends its slot to one hand-over at a time`() {
        val torrent = "torrent:" + "1".padStart(40, '0')
        val other = copy("o0", episode = 20, mediaId = "o0", slotKey = "o0")
        // 一个停滞的合集种子的 12 集, 各被一条在线的新请求接替; 网盘与在线同时一集, 已经有一集在下
        val old = (1..12).map { copy("c$it", episode = it, mediaId = "t$it", slotKey = torrent, problem = DownloadProblem.Stalled(0)) }
        fun online(n: Int) = request(media("w$n", episode = n, sourceId = "web", kind = MediaSourceKind.WEB), n, handsOver = setOf("c$n"))
        val waiting = (1..12).map { online(it) }
        assertEquals(listOf("w1"), admitted(waiting, listOf(other) + old, maxOthers = 1))
        // 第 1 集的新份建起来、旧份删了: 那个种子的名额借出去了, 其余照常等名额
        val first = copy("n1", episode = 1, mediaId = "w1", slotKey = "n1", borrowedSlot = torrent)
        assertTrue(admitted(waiting.drop(1), listOf(other, first) + old.drop(1), maxOthers = 1).isEmpty())
        // 借的那一份下好了: 旧种子还占着名额, 再借给下一条
        assertEquals(listOf("w2"), admitted(waiting.drop(1), listOf(other, first.copy(finished = true)) + old.drop(1), maxOthers = 1))
        // 旧种子都没了: 借出去的那一份照常占名额, 不再越过上限
        assertTrue(admitted(waiting.drop(1), listOf(other, first), maxOthers = 1).isEmpty())
        // 两个旧种子各借一个
        val second = "torrent:" + "2".padStart(40, '0')
        val other2 = copy("d1", episode = 13, mediaId = "u13", slotKey = second, problem = DownloadProblem.Stalled(0))
        assertEquals(listOf("w1", "w13"), admitted(listOf(online(1), online(2), online(13).copy(handsOver = setOf("d1"))), listOf(other) + old + other2, maxOthers = 1))
    }

    @Test
    fun `an unreadable copy keeps no slot while a copy still being listed keeps one`() {
        val waiting = listOf(request(media("w1", sourceId = "web", kind = MediaSourceKind.WEB)))
        // 盘拔了的那一份 (记录留着) 不占名额
        val unplugged = copy("usb", episode = 9, mediaId = "usb", slotKey = "usb", presence = Presence.UNREADABLE, uncertain = true)
        assertEquals(listOf("w1"), admitted(waiting, listOf(unplugged), maxOthers = 1))
        // 刚建、下载列表里还没有的那一份照旧占着
        val creating = copy("new", episode = 9, mediaId = "new", slotKey = "new", presence = Presence.PENDING, uncertain = true)
        assertTrue(admitted(waiting, listOf(creating), maxOthers = 1).isEmpty())
    }

    @Test
    fun `a copy the user paused keeps no slot and takes one again once resumed`() {
        val waiting = listOf(request(media("w1", sourceId = "web", kind = MediaSourceKind.WEB)))
        // 缓存页里暂停的那一份 (网盘的一集) 不占「同时下载」
        val paused = copy("drive1", episode = 9, mediaId = "drive1", slotKey = "drive1", pausedByUser = true, uncertain = true)
        assertEquals(listOf("w1"), admitted(waiting, listOf(paused), maxOthers = 1))
        // 继续以后照常占: 名额满着, 不再放新的
        assertTrue(admitted(waiting, listOf(paused.copy(pausedByUser = false, uncertain = false)), maxOthers = 1).isEmpty())
        // 暂停着的种子也不占种子的名额
        fun hash(n: Int) = n.toString().padStart(40, '0')
        val torrents = (1..6).map { copy("c$it", episode = it, mediaId = "t$it", slotKey = "torrent:${hash(it)}") }
        val newTorrent = listOf(request(media("a", episode = 7, hash = hash(7)), 7))
        assertTrue(admitted(newTorrent, torrents).isEmpty())
        assertEquals(listOf("a"), admitted(newTorrent, listOf(torrents.first().copy(pausedByUser = true)) + torrents.drop(1)))
    }

    @Test
    fun `copies still being restored after a restart keep their slots while unplugged ones do not`() {
        fun hash(n: Int) = n.toString().padStart(40, '0')
        val newTorrent = listOf(request(media("a", episode = 7, hash = hash(7)), 7))
        // 重启后 BT 存储还在从记录里恢复: 6 个在下的种子列表里都还没有 (读不到, 恢复中)
        val restoring = (1..6).map {
            copy("c$it", episode = it, mediaId = "t$it", slotKey = "torrent:${hash(it)}", presence = Presence.UNREADABLE, uncertain = true, restoring = true)
        }
        assertTrue(admitted(newTorrent, restoring).isEmpty(), "恢复中的照旧占名额, 不放超")
        // 盘拔着读不到的 (不是恢复中) 不占
        assertEquals(listOf("a"), admitted(newTorrent, restoring.map { it.copy(restoring = false) }))
    }

    @Test
    fun `a torrent without a readable hash takes a torrent slot both while waiting and once created`() {
        val noHash = media("t1", hash = "nohash")
        val slot = DownloadQueue.slotOf(noHash, "cache-t1")
        assertEquals(DownloadQueue.TORRENT_SLOT + "t1", slot)
        // 建好的那一份照同一个键算 BT 的名额, 不占网盘与在线的
        val created = copy("cache-t1", episode = 9, mediaId = "t1", slotKey = slot)
        assertEquals(listOf("w1"), admitted(listOf(request(media("w1", sourceId = "web", kind = MediaSourceKind.WEB))), listOf(created), maxOthers = 1))
        // 不是 BT 的照这一份自己的 id
        assertEquals("cache-w1", DownloadQueue.slotOf(media("w1", sourceId = "web", kind = MediaSourceKind.WEB), "cache-w1"))
    }

    @Test
    fun `a hold reported while creating stops only its own kind until it is tried again`() {
        val bt = media("b2")
        val web = media("w2", sourceId = "web", kind = MediaSourceKind.WEB)
        val drive = media("d2", sourceId = "drive1", kind = MediaSourceKind.WEB)
        val otherDrive = media("e2", sourceId = "drive2", kind = MediaSourceKind.WEB)
        val all = listOf(request(bt), request(web), request(drive), request(otherDrive))
        fun ids(holds: Map<String, CreateHold>, at: Long) = admitted(all, holds = holds, at = at)
        // BT 服务连不上: 只挡 BT
        val btHeld = CreateHolds.held(emptyMap(), bt, DeviceHold.BT_SERVICE, now)
        assertEquals(listOf("w2", "d2", "e2"), ids(btHeld, now))
        // 一个网盘登录过期: 只挡那一个网盘
        assertEquals(listOf("b2", "w2", "e2"), ids(CreateHolds.held(emptyMap(), drive, DeviceHold.DRIVE_LOGIN, now), now))
        // 空间不够: 全挡
        assertTrue(ids(CreateHolds.held(emptyMap(), web, DeviceHold.LOW_SPACE, now), now).isEmpty())
        // 到点放一条过去再试; 又挡了的起点不变
        val retryAt = now + CreateHolds.RETRY.inWholeMilliseconds
        assertEquals(retryAt, CreateHolds.nextRetryAt(btHeld, now))
        assertEquals(listOf("b2", "w2", "d2", "e2"), ids(btHeld, retryAt))
        assertEquals(now, CreateHolds.held(btHeld, bt, DeviceHold.BT_SERVICE, retryAt).getValue("bt").sinceMillis)
        // 建成了就不挡
        assertEquals(listOf("b2", "w2", "d2", "e2"), ids(CreateHolds.created(btHeld, bt), now))
    }

    @Test
    fun `the BT service connecting lifts only the hold it caused`() {
        val bt = media("b1")
        val drive = media("d1", sourceId = "drive1", kind = MediaSourceKind.WEB)
        val btHeld = CreateHolds.held(CreateHolds.held(emptyMap(), drive, DeviceHold.DRIVE_LOGIN, now), bt, DeviceHold.BT_SERVICE, now)
        val lifted = CreateHolds.serviceConnected(btHeld)
        assertEquals(null, CreateHolds.heldFor(lifted, bt, now), "服务连上了, BT 不用等到点再试")
        assertEquals(DeviceHold.DRIVE_LOGIN, CreateHolds.heldFor(lifted, drive, now)?.hold, "网盘没登录照样挡")
        val spaceHeld = CreateHolds.held(emptyMap(), bt, DeviceHold.LOW_SPACE, now)
        assertEquals(spaceHeld, CreateHolds.serviceConnected(spaceHeld), "别的原因挡的不放")
    }

    @Test
    fun `J4_7 the holds on a source are only the ones of its own kind and source`() {
        val drive = media("d2", sourceId = "drive1", kind = MediaSourceKind.WEB)
        val bt = media("b2")
        val holds = CreateHolds.held(CreateHolds.held(emptyMap(), drive, DeviceHold.DRIVE_LOGIN, now), bt, DeviceHold.BT_SERVICE, now)
        assertEquals(listOf(DeviceHold.DRIVE_LOGIN), CreateHolds.heldForSource(holds, "drive1", bt = false, now).map { it.hold })
        assertTrue(CreateHolds.heldForSource(holds, "drive2", bt = false, now).isEmpty(), "别的网盘没登录不挡这个网盘")
        assertEquals(listOf(DeviceHold.BT_SERVICE), CreateHolds.heldForSource(holds, bt.mediaSourceId, bt = true, now).map { it.hold })
        // 整机的挡全部, 到它不挡为止
        val withDevice = CreateHolds.withDevice(holds, DeviceHold.STORAGE, now)
        assertEquals(listOf(DeviceHold.STORAGE), CreateHolds.heldForSource(withDevice, "drive2", bt = false, now + 365L * 24 * 3600 * 1000).map { it.hold })
    }

    @Test
    fun `requests that need the web kernel go one at a time and wait while playing`() {
        val first = request(media("w1", episode = 1, sourceId = "web", kind = MediaSourceKind.WEB), 1, webView = true)
        val second = request(media("w2", episode = 2, sourceId = "web", kind = MediaSourceKind.WEB), 2, webView = true)
        val bt = request(media("b3", episode = 3), 3)
        assertEquals(listOf("w1", "b3"), admitted(listOf(first, second, bt)))
        // 播放页在眼前: 要起网页内核的先不建, 别的照建
        assertEquals(listOf("b3"), admitted(listOf(first, second, bt), playing = true))
    }

    @Test
    fun `nothing is admitted while the owner pauses`() {
        assertTrue(admitted(listOf(request(media("b2"))), paused = true).isEmpty())
    }
}
