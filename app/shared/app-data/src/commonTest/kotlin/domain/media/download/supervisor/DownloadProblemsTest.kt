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
import kotlin.test.assertNull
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
        progressSince: Long = 0,
        now: Long,
    ) = DownloadProblems.problemOf(bt, state, awaitingInfo, unreadable, pausedForSpace, infoSince, progressSince, failedSince = 0, now)

    @Test
    fun `a torrent without its info counts from the later of creation and process start`() {
        // 建好在 0, 进程在第 20 分钟起来: 从第 20 分钟起等, 第 49 分钟还不算, 第 50 分钟算
        assertNull(problem(awaitingInfo = true, infoSince = 20 * minute, now = 49 * minute))
        assertEquals(DownloadProblem.NoTorrentInfo(20 * minute), problem(awaitingInfo = true, infoSince = 20 * minute, now = 50 * minute))
    }

    @Test
    fun `stalled after two hours for torrents and half an hour for the rest`() {
        assertNull(problem(progressSince = 0, now = 2.hours.inWholeMilliseconds - 1))
        assertEquals(DownloadProblem.Stalled(0), problem(progressSince = 0, now = 2.hours.inWholeMilliseconds))
        assertEquals(DownloadProblem.Stalled(0), problem(bt = false, progressSince = 0, now = 30 * minute))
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
    }

    @Test
    fun `after a restart the progress counts from when this process first saw it`() {
        val watch = ProgressWatch()
        // 进程起来后第一次看到: 从这一刻算
        assertEquals(100L, watch.observe("a", 0.5f, failed = false, awaitingTorrentInfo = false, now = 100).progressSince)
        assertEquals(100L, watch.observe("a", 0.5f, failed = false, awaitingTorrentInfo = false, now = 900).progressSince)
        // 进度动了: 重新算
        assertEquals(1000L, watch.observe("a", 0.6f, failed = false, awaitingTorrentInfo = false, now = 1000).progressSince)
        // 不在了的不再记, 再出现从头算
        watch.retain(emptySet())
        assertEquals(2000L, watch.observe("a", 0.6f, failed = false, awaitingTorrentInfo = false, now = 2000).progressSince)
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
}
