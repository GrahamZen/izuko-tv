/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download.supervisor

import me.him188.ani.app.domain.media.cache.MediaCacheState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class DownloadProblemsTest {
    private val minute = 1.minutes.inWholeMilliseconds

    private fun problem(
        bt: Boolean = true,
        state: MediaCacheState = MediaCacheState.IN_PROGRESS,
        awaitingInfo: Boolean = false,
        unreadable: Boolean = false,
        pausedForSpace: Boolean = false,
        infoSince: Long = 0,
        now: Long,
        stalledMillis: Long = now,
    ) = DownloadProblems.problemOf(bt, state, awaitingInfo, unreadable, pausedForSpace, infoSince, stalledMillis, failedSince = 0, now)

    @Test
    fun `a torrent without its info counts from the later of creation and process start`() {
        // 建好在 0, 进程在第 20 分钟起来: 从第 20 分钟起等, 第 49 分钟还不算, 第 50 分钟算
        assertNull(problem(awaitingInfo = true, infoSince = 20 * minute, now = 49 * minute))
        assertEquals(DownloadProblem.NoTorrentInfo(20 * minute), problem(awaitingInfo = true, infoSince = 20 * minute, now = 50 * minute))
    }

    @Test
    fun `stalled after two hours for torrents and half an hour for the rest`() {
        assertNull(problem(now = 2.hours.inWholeMilliseconds - 1))
        assertEquals(DownloadProblem.Stalled(0), problem(now = 2.hours.inWholeMilliseconds))
        assertEquals(DownloadProblem.Stalled(0), problem(bt = false, now = 30 * minute))
        // 进程被收掉过: 只算应用开着时累计的那些
        assertNull(problem(stalledMillis = 2.hours.inWholeMilliseconds - 1, now = 10.hours.inWholeMilliseconds))
    }

    @Test
    fun `a torrent the subscription made is stalled after the hours of the setting or never`() {
        val hours = 6.hours
        fun bySetting(stalledAfter: Duration?, stalled: Long) = DownloadProblems.problemOf(
            bt = true, state = MediaCacheState.IN_PROGRESS, awaitingTorrentInfo = false, unreadable = false, pausedForSpace = false,
            infoSince = 0, stalledMillis = stalled, failedSince = 0, now = stalled, stalledAfter = stalledAfter, settingHours = stalledAfter?.inWholeHours?.toInt(),
        )
        assertNull(bySetting(hours, hours.inWholeMilliseconds - 1))
        assertEquals(DownloadProblem.Stalled(0, settingHours = 6), bySetting(hours, hours.inWholeMilliseconds))
        // 「不限」: 多久都不算
        assertNull(bySetting(null, 100.hours.inWholeMilliseconds))
    }

    @Test
    fun `finished unreadable paused and space-held copies are not stalled`() {
        val late = 10.hours.inWholeMilliseconds
        assertNull(problem(state = MediaCacheState.COMPLETED, now = late))
        assertNull(problem(unreadable = true, now = late))
        assertNull(problem(state = MediaCacheState.PAUSED, now = late))
        assertNull(problem(pausedForSpace = true, now = late))
        // 读不到的盘上报失败也不是下坏了
        assertNull(problem(state = MediaCacheState.FAILED, unreadable = true, now = late))
        assertEquals(DownloadProblem.Failed(0), problem(state = MediaCacheState.FAILED, now = late))
        // 种子里没有这一集: 当场算, 记下原因
        assertEquals(
            DownloadProblem.Failed(0, episodeMissing = true),
            DownloadProblems.problemOf(
                bt = true, state = MediaCacheState.FAILED, awaitingTorrentInfo = false, unreadable = false, pausedForSpace = false,
                infoSince = 0, stalledMillis = 0, failedSince = 0, now = 0, episodeMissing = true,
            ),
        )
    }

    @Test
    fun `time without progress adds up only while the app runs and goes on after a restart`() {
        val watch = ProgressWatch()
        fun seen(progress: Float, now: Long, counting: Boolean = true) =
            watch.observe("a", progress, failed = false, awaitingTorrentInfo = false, now = now, counting = counting).stalledMillis
        // 进程起来后第一次看到: 从零算; 之后每次看之间的计进去
        assertEquals(0L, seen(0.5f, now = 0))
        assertEquals(minute, seen(0.5f, now = minute))
        assertEquals(2 * minute, seen(0.5f, now = 2 * minute))
        // 隔了好久才看一次 (进程被冻住): 至多计 STALL_GAP
        val gap = DownloadProblems.STALL_GAP.inWholeMilliseconds
        assertEquals(2 * minute + gap, seen(0.5f, now = 3.hours.inWholeMilliseconds))
        // 不该有进度的时候 (暂停、在等种子信息) 不计, 也不清
        assertEquals(2 * minute + gap, seen(0.5f, now = 3.hours.inWholeMilliseconds + 10 * minute, counting = false))
        // 进度动了: 清零
        assertEquals(0L, seen(0.6f, now = 4.hours.inWholeMilliseconds))
        assertEquals(minute, seen(0.6f, now = 4.hours.inWholeMilliseconds + minute))

        // 重启: 存下的读回来, 进度没变的接着算 (被收掉的那段不算), 变了的从零算
        val records = watch.records()
        assertEquals(StallRecord(minute, mapOf("a" to 0.6f)), records.getValue("a"))
        val next = ProgressWatch()
        next.restore(records)
        assertEquals(minute, next.observe("a", 0.6f, failed = false, awaitingTorrentInfo = false, now = 10.hours.inWholeMilliseconds).stalledMillis)
        assertEquals(2 * minute, next.observe("a", 0.6f, failed = false, awaitingTorrentInfo = false, now = 10.hours.inWholeMilliseconds + minute).stalledMillis)
        // 读回来、还没看到的: 还认得的留着, 不认得的 (删掉了) 不再存
        next.restore(mapOf("c" to StallRecord(minute, mapOf("c" to 0.1f)), "d" to StallRecord(minute, mapOf("d" to 0.1f))))
        next.retain(present = setOf("a", "b"), known = setOf("a", "b", "c"))
        assertEquals(setOf("a", "c"), next.records().keys)
        // 不在了的不再记, 再出现从头算
        next.retain(emptySet())
        assertEquals(0L, next.observe("a", 0.6f, failed = false, awaitingTorrentInfo = false, now = 11.hours.inWholeMilliseconds).stalledMillis)
    }

    @Test
    fun `a download finished at the time this process saw it finish`() {
        val watch = ProgressWatch()
        assertNull(watch.observe("a", 0.5f, failed = false, awaitingTorrentInfo = false, now = 100).finishedSince)
        // 看着它下完: 从这一刻算, 之后不变
        assertEquals(200L, watch.observe("a", 1f, failed = false, awaitingTorrentInfo = false, now = 200, finished = true).finishedSince)
        assertEquals(200L, watch.observe("a", 1f, failed = false, awaitingTorrentInfo = false, now = 900, finished = true).finishedSince)
        // 进程起来时就已经下好了: 时刻不知道
        assertNull(watch.observe("b", 1f, failed = false, awaitingTorrentInfo = false, now = 100, finished = true).finishedSince)
    }

    @Test
    fun `waiting for torrent info counts from when this process first saw it waiting`() {
        val watch = ProgressWatch()
        // 进程起来以后才建的: 从第一次看到它在等算, 不从进程起来算
        assertEquals(500L, watch.observe("a", 0f, failed = false, awaitingTorrentInfo = true, now = 500).infoSince)
        assertEquals(500L, watch.observe("a", 0f, failed = false, awaitingTorrentInfo = true, now = 2500).infoSince)
        // 不等了以后又在等: 从又等的那一刻算
        watch.observe("a", 0f, failed = false, awaitingTorrentInfo = false, now = 3000)
        assertEquals(4000L, watch.observe("a", 0f, failed = false, awaitingTorrentInfo = true, now = 4000).infoSince)
    }

    @Test
    fun `a paused torrent waiting for its info has no problem and is timed again from when it is resumed`() {
        // 用户在缓存页暂停的 BT、因空间停着的 BT (都还在等种子信息): 等了多久都不判
        assertNull(problem(state = MediaCacheState.PAUSED, awaitingInfo = true, infoSince = 0, now = 31 * minute))
        assertNull(problem(awaitingInfo = true, pausedForSpace = true, infoSince = 0, now = 31 * minute))
        // 暂停着不计时, 继续以后从继续那一刻重新计
        val watch = ProgressWatch()
        assertEquals(0L, watch.observe("a", 0f, failed = false, awaitingTorrentInfo = true, now = 0).infoSince)
        watch.observe("a", 0f, failed = false, awaitingTorrentInfo = true, now = 20 * minute, counting = false, paused = true)
        val resumed = watch.observe("a", 0f, failed = false, awaitingTorrentInfo = true, now = 40 * minute)
        assertEquals(40 * minute, resumed.infoSince)
        assertNull(problem(awaitingInfo = true, infoSince = resumed.infoSince, now = 69 * minute))
        assertEquals(DownloadProblem.NoTorrentInfo(40 * minute), problem(awaitingInfo = true, infoSince = resumed.infoSince, now = 70 * minute))
    }

    @Test
    fun `missing copies are pending then unreadable while the record is kept then gone`() {
        val settle = DownloadProblems.SETTLE.inWholeMilliseconds
        assertEquals(Presence.PRESENT, DownloadProblems.presenceOf(listed = true, unreadable = false, hasRecord = true, createdAtMillis = 0, now = 0))
        assertEquals(Presence.UNREADABLE, DownloadProblems.presenceOf(listed = true, unreadable = true, hasRecord = true, createdAtMillis = 0, now = 0))
        // 刚建: 记录还在异步写
        assertEquals(Presence.PENDING, DownloadProblems.presenceOf(listed = false, unreadable = false, hasRecord = false, createdAtMillis = 0, now = settle - 1))
        // 列表里一时没有而记录还在 (盘拔了、BT 还没恢复): 不算删
        assertEquals(Presence.UNREADABLE, DownloadProblems.presenceOf(listed = false, unreadable = false, hasRecord = true, createdAtMillis = 0, now = settle))
        assertEquals(Presence.GONE, DownloadProblems.presenceOf(listed = false, unreadable = false, hasRecord = false, createdAtMillis = 0, now = settle))
    }

    @Test
    fun `a torrent waiting for the torrent service has no problem`() {
        // 服务断开了、用户在通知里停了: 设备那边的事, 没进度够久、报失败、拿不到种子信息都不判
        val now = 10.hours.inWholeMilliseconds
        assertNull(DownloadProblems.problemOf(true, MediaCacheState.IN_PROGRESS, false, false, false, 0, stalledMillis = now, failedSince = 0, now = now, serviceAway = true))
        assertNull(DownloadProblems.problemOf(true, MediaCacheState.FAILED, false, false, false, 0, stalledMillis = 0, failedSince = 0, now = now, serviceAway = true))
        assertNull(DownloadProblems.problemOf(true, MediaCacheState.IN_PROGRESS, true, false, false, 0, stalledMillis = 0, failedSince = 0, now = now, serviceAway = true))
    }

    @Test
    fun `time without the torrent service is not counted and counting goes on once it is back`() {
        val watch = ProgressWatch()
        fun seen(at: Long, away: Boolean = false, info: Boolean = false) =
            watch.observe("a", 0.4f, failed = false, awaitingTorrentInfo = info, now = at, counting = !away && !info, serviceAway = away)
        assertEquals(0L, seen(0).stalledMillis)
        assertEquals(2 * minute, seen(2 * minute).stalledMillis)
        // 服务断开 1 小时: 不计
        assertEquals(2 * minute, seen(30 * minute, away = true).stalledMillis)
        assertEquals(2 * minute, seen(62 * minute, away = true).stalledMillis)
        // 连上了: 接着算
        assertEquals(3 * minute, seen(63 * minute).stalledMillis)

        // 等种子信息时服务断开: 那一段不算进等的时间
        val info = ProgressWatch()
        assertEquals(0L, info.observe("b", 0f, false, awaitingTorrentInfo = true, now = 0, counting = false).infoSince)
        assertEquals(0L, info.observe("b", 0f, false, awaitingTorrentInfo = true, now = 10 * minute, counting = false).infoSince)
        info.observe("b", 0f, false, awaitingTorrentInfo = false, now = 11 * minute, counting = false, serviceAway = true)
        info.observe("b", 0f, false, awaitingTorrentInfo = false, now = 71 * minute, counting = false, serviceAway = true)
        // 连上了: 断开的那一段 (连同看到断开前的那一拍) 不算, 起点往后挪了 61 分钟, 等的时间接着从 10 分钟算
        assertEquals(61 * minute, info.observe("b", 0f, false, awaitingTorrentInfo = true, now = 72 * minute, counting = false).infoSince)
    }

    @Test
    fun `an unknown progress after a restart neither resets nor takes the stored time`() {
        val stored = mapOf("bt" to StallRecord(110 * minute, mapOf("bt" to 0.4f)))
        val now = 10.hours.inWholeMilliseconds
        // 先读到说不准的进度 (BT 刚起来), 后来跟存下的一样: 接着算 110 分钟
        val same = ProgressWatch().apply { restore(stored) }
        assertEquals(110 * minute, same.observe("bt", null, false, false, now, counting = false).stalledMillis)
        assertEquals(StallRecord(110 * minute, mapOf("bt" to 0.4f)), same.records().getValue("bt"), "存下的还在")
        assertEquals(110 * minute, same.observe("bt", 0.4f, false, false, now + 1000).stalledMillis)
        // 先说不准, 后来变多了: 从零算
        val moved = ProgressWatch().apply { restore(stored) }
        moved.observe("bt", null, false, false, now, counting = false)
        assertEquals(0L, moved.observe("bt", 0.5f, false, false, now + 1000).stalledMillis)
        // 直接读到一样的 (原来就对的): 照旧
        assertEquals(110 * minute, ProgressWatch().apply { restore(stored) }.observe("bt", 0.4f, false, false, now + 1000).stalledMillis)
    }

    @Test
    fun `it is uncertain whether a download has a problem while it cannot be seen downloading`() {
        fun uncertain(
            state: MediaCacheState = MediaCacheState.IN_PROGRESS,
            awaitingInfo: Boolean = false,
            unreadable: Boolean = false,
            pausedForSpace: Boolean = false,
            progressKnown: Boolean = true,
            serviceAway: Boolean = false,
            problem: DownloadProblem? = null,
        ) = DownloadProblems.uncertain(true, state, awaitingInfo, unreadable, pausedForSpace, progressKnown, serviceAway, problem)
        // 在下、读得到、进度可信、没报问题: 说得准, 真没问题
        assertFalse(uncertain())
        // BT 服务没连上、读不到、进度还没读到可信的、在重新拿种子信息、没在下: 说不准
        assertTrue(uncertain(serviceAway = true))
        assertTrue(uncertain(unreadable = true))
        assertTrue(uncertain(progressKnown = false))
        assertTrue(uncertain(awaitingInfo = true))
        assertTrue(uncertain(pausedForSpace = true))
        assertTrue(uncertain(state = MediaCacheState.PAUSED))
        // 下完了、报了问题的说得准
        assertFalse(uncertain(state = MediaCacheState.COMPLETED))
        assertFalse(uncertain(problem = DownloadProblem.Stalled(0)))
        assertFalse(uncertain(awaitingInfo = true, problem = DownloadProblem.NoTorrentInfo(0)))
        assertFalse(uncertain(state = MediaCacheState.FAILED, problem = DownloadProblem.Failed(0)))
    }

    @Test
    fun `time without progress adds up by the whole torrent and an episode waiting behind a moving one is not counted`() {
        val watch = ProgressWatch()
        val torrent = "torrent:pack"
        // 一拍里看同一个种子的几份: 前面那集在动, 后面那集排着一直是 0
        fun tick(now: Long, front: Float, back: Float = 0f): Long {
            watch.observe("e1", front, false, false, now, group = torrent)
            watch.observe("e2", back, false, false, now, group = torrent)
            return watch.stalledOf(torrent)
        }
        assertEquals(0L, tick(0, front = 0.1f))
        // 后看的一份动了, 先看的那份没动: 整组这一拍不计
        watch.observe("e2", 0f, false, false, minute, group = torrent)
        watch.observe("e1", 0.2f, false, false, minute, group = torrent)
        assertEquals(0L, watch.stalledOf(torrent))
        assertEquals(0L, tick(3 * minute, front = 0.3f))
        // 整个种子都不动: 一拍只计一次
        assertEquals(minute, tick(4 * minute, front = 0.3f))
        assertEquals(2 * minute, tick(5 * minute, front = 0.3f))
        // 不是 BT 的另一份自己一组, 不跟着清
        watch.observe("web", 0.5f, false, false, 4 * minute)
        assertEquals(minute, watch.observe("web", 0.5f, false, false, 5 * minute).stalledMillis)

        // 重启: 读回来的按组, 那时各份的进度都在; 有一份变了整组从零算, 都没变的接着算
        val records = watch.records()
        assertEquals(StallRecord(2 * minute, mapOf("e1" to 0.3f, "e2" to 0f)), records.getValue(torrent))
        val same = ProgressWatch().apply { restore(records) }
        same.observe("e1", 0.3f, false, false, 10.hours.inWholeMilliseconds, group = torrent)
        same.observe("e2", 0f, false, false, 10.hours.inWholeMilliseconds, group = torrent)
        assertEquals(2 * minute, same.stalledOf(torrent))
        val moved = ProgressWatch().apply { restore(records) }
        moved.observe("e1", 0.3f, false, false, 10.hours.inWholeMilliseconds, group = torrent)
        moved.observe("e2", 0.1f, false, false, 10.hours.inWholeMilliseconds, group = torrent)
        assertEquals(0L, moved.stalledOf(torrent))
    }
}
