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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * 一份下载的问题与在不在怎么判 (纯函数), 门槛都在这里.
 * 起点只在这个进程里算: 进程重启后从这次看到它起算, 不把重启前的没动算进去.
 */
object DownloadProblems {
    /** BT 等种子信息至多等这么久, 从建好与这次进程起来两者较晚的那一刻算 */
    val NO_TORRENT_INFO_AFTER: Duration = 30.minutes

    /** BT 进度这么久没动算卡住 */
    val STALLED_AFTER_BT: Duration = 2.hours

    /** 别的 (在线、网盘) 进度这么久没动算卡住 */
    val STALLED_AFTER_OTHER: Duration = 30.minutes

    /** 刚建这么久内下载列表里还没有不算没了: 记录是异步写的 */
    val SETTLE: Duration = 2.minutes

    /** 同一条资源连着建这么多次不成, 要的人该换一条了 */
    const val CREATE_ATTEMPTS = 3

    /**
     * 一份在下载列表里的下载此刻的问题; 没有为 null. 下完的、读不到的、因空间停着的、暂停着的 (用户或播放让路) 不判卡住.
     *
     * @param infoSince 这次进程里第一次看到它在等种子信息的那一刻
     * @param progressSince 这次进程里进度最近一次变 (或第一次看到) 的那一刻
     * @param failedSince 这次进程里第一次看到它报失败的那一刻
     */
    fun problemOf(
        bt: Boolean,
        state: MediaCacheState,
        awaitingTorrentInfo: Boolean,
        unreadable: Boolean,
        pausedForSpace: Boolean,
        infoSince: Long,
        progressSince: Long,
        failedSince: Long,
        now: Long,
    ): DownloadProblem? {
        if (unreadable || state == MediaCacheState.COMPLETED) return null
        if (state == MediaCacheState.FAILED) return DownloadProblem.Failed(failedSince)
        if (bt && awaitingTorrentInfo) {
            return DownloadProblem.NoTorrentInfo(infoSince).takeIf { now - infoSince >= NO_TORRENT_INFO_AFTER.inWholeMilliseconds }
        }
        if (pausedForSpace || state != MediaCacheState.IN_PROGRESS) return null
        val stalledAfter = if (bt) STALLED_AFTER_BT else STALLED_AFTER_OTHER
        return DownloadProblem.Stalled(progressSince).takeIf { now - progressSince >= stalledAfter.inWholeMilliseconds }
    }

    /**
     * 一份记了归属的下载在不在.
     *
     * @param listed 在下载列表里
     * @param unreadable 在列表里, 所在的盘读不到
     * @param hasRecord 持久记录 (缓存元数据) 还在
     * @param createdAtMillis 建好、记下归属的那一刻
     */
    fun presenceOf(listed: Boolean, unreadable: Boolean, hasRecord: Boolean, createdAtMillis: Long, now: Long): Presence = when {
        listed -> if (unreadable) Presence.UNREADABLE else Presence.PRESENT
        now - createdAtMillis < SETTLE.inWholeMilliseconds -> Presence.PENDING
        hasRecord -> Presence.UNREADABLE
        else -> Presence.GONE
    }
}

/** 各份下载在这个进程里进度最近一次变、第一次看到报失败、第一次看到等种子信息的时刻 (判问题用, 只放内存) */
internal class ProgressWatch {
    private class Seen(val progress: Float, val since: Long, val failedSince: Long?, val infoSince: Long?)

    /** 一份下载各项的起点, 见 [DownloadProblems.problemOf] 的同名参数; 此刻不是那样的为此刻 */
    data class Since(val progressSince: Long, val failedSince: Long, val infoSince: Long)

    private val seen = HashMap<String, Seen>()

    /** 看到 [cacheId] 此刻是 [progress] (报失败为 [failed], 在等种子信息为 [awaitingTorrentInfo]) */
    fun observe(cacheId: String, progress: Float, failed: Boolean, awaitingTorrentInfo: Boolean, now: Long): Since {
        val previous = seen[cacheId]
        val since = if (previous == null || previous.progress != progress) now else previous.since
        val failedSince = if (failed) previous?.failedSince ?: now else null
        val infoSince = if (awaitingTorrentInfo) previous?.infoSince ?: now else null
        seen[cacheId] = Seen(progress, since, failedSince, infoSince)
        return Since(since, failedSince ?: now, infoSince ?: now)
    }

    /** 只留 [present] 里的: 不在了的不再记 */
    fun retain(present: Set<String>) {
        seen.keys.retainAll(present)
    }
}
