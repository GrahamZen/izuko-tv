/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download.supervisor

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import me.him188.ani.app.domain.media.cache.MediaCacheState
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * 一份下载的问题与在不在怎么判 (纯函数), 门槛都在这里.
 * 没进度照「应用开着时连着没进度累计了多久」算, BT 按整个种子算 (同一个种子里有一份在动, 排着队的几份都不算没进度; 见 [ProgressWatch];
 * 存盘, 重启后接着算, 应用被收掉的那段不算); 等种子信息、报失败的起点只在这个进程里算.
 */
object DownloadProblems {
    /** BT 等种子信息至多等这么久, 从建好与这次进程起来两者较晚的那一刻算 */
    val NO_TORRENT_INFO_AFTER: Duration = 30.minutes

    /** BT 进度这么久没动算卡住 (订阅建的 BT 照订阅设置, 见 [DownloadRequestPolicy.btStalledAfter]) */
    val STALLED_AFTER_BT: Duration = 2.hours

    /** 别的 (在线、网盘) 进度这么久没动算卡住 */
    val STALLED_AFTER_OTHER: Duration = 30.minutes

    /** 两次看之间至多计这么久没进度: 隔得更久是进程被冻住了 (系统休眠), 那段不算应用开着 */
    val STALL_GAP: Duration = 5.minutes

    /** 刚建这么久内下载列表里还没有不算没了: 记录是异步写的 */
    val SETTLE: Duration = 2.minutes

    /** 同一条资源连着建这么多次不成, 要的人该换一条了 */
    const val CREATE_ATTEMPTS = 3

    /**
     * 一份在下载列表里的下载此刻的问题; 没有为 null. 下完的、读不到的、因空间停着的、暂停着的 (用户或播放让路) 不判卡住;
     * BT 暂停着 (用户、空间) 也不判拿不到种子信息 (先看暂停, 再看等了多久; 继续以后从继续那一刻重新计, 见 [ProgressWatch.observe]);
     * 设备那边挡着的 ([serviceAway]: BT 服务没连上 (断开了、用户在通知里停了)、整机没网) 什么都不判 (好了接着算, 见 [ProgressWatch]).
     *
     * @param infoSince 这次进程里第一次看到它在等种子信息的那一刻
     * @param stalledMillis 应用开着时进度连着没动累计了多久, BT 是它所在的整个种子的 (见 [ProgressWatch]); 只是进度变了下载监督每一拍 ([DownloadSupervisor.TICK]) 才看一次, 至多晚一拍
     * @param failedSince 这次进程里第一次看到它报失败的那一刻
     * @param stalledAfter 没进度多久算卡住; null = 不限 (一直等)
     * @param settingHours [stalledAfter] 是照订阅设置给的时, 那一档是几小时 (记进 [DownloadProblem.Stalled.settingHours]); 别的为 null
     * @param serviceAway 设备那边挡着: BT 下载在等 BT 服务连上 (`DownloadSnapshot.awaitingTorrentService`), 或整机没网 (E11)
     * @param episodeMissing 报失败是因为种子里没有这一集的文件 (`DownloadSnapshot.episodeMissing`)
     */
    fun problemOf(
        bt: Boolean,
        state: MediaCacheState,
        awaitingTorrentInfo: Boolean,
        unreadable: Boolean,
        pausedForSpace: Boolean,
        infoSince: Long,
        stalledMillis: Long,
        failedSince: Long,
        now: Long,
        stalledAfter: Duration? = if (bt) STALLED_AFTER_BT else STALLED_AFTER_OTHER,
        settingHours: Int? = null,
        serviceAway: Boolean = false,
        episodeMissing: Boolean = false,
    ): DownloadProblem? {
        if (unreadable || serviceAway || state == MediaCacheState.COMPLETED) return null
        if (state == MediaCacheState.FAILED) return DownloadProblem.Failed(failedSince, episodeMissing)
        val paused = pausedForSpace || state == MediaCacheState.PAUSED
        if (bt && awaitingTorrentInfo && !paused) {
            return DownloadProblem.NoTorrentInfo(infoSince).takeIf { now - infoSince >= NO_TORRENT_INFO_AFTER.inWholeMilliseconds }
        }
        if (paused || state != MediaCacheState.IN_PROGRESS) return null
        val limit = stalledAfter ?: return null
        return DownloadProblem.Stalled(now - stalledMillis, settingHours).takeIf { stalledMillis >= limit.inWholeMilliseconds }
    }

    /**
     * 一份在下载列表里的下载此刻说不准有没有问题 ([problem] = [problemOf] 给的; 为 null 只是看不出来): 读不到的、BT 服务没连上的 ([serviceAway]),
     * 没在下的 (暂停着、因空间停着), 进度还没读到可信的 ([progressKnown] 为 false: 重启后、BT 刚连上统计还没出来), BT 在拿种子信息的
     * (BT 重连、应用重启后从头拿, 等够 [NO_TORRENT_INFO_AFTER] 才判). 报了问题的、下完了的不算.
     */
    fun uncertain(
        bt: Boolean,
        state: MediaCacheState,
        awaitingTorrentInfo: Boolean,
        unreadable: Boolean,
        pausedForSpace: Boolean,
        progressKnown: Boolean,
        serviceAway: Boolean,
        problem: DownloadProblem?,
    ): Boolean = when {
        problem != null -> false
        unreadable || serviceAway -> true
        state == MediaCacheState.COMPLETED -> false
        pausedForSpace || state != MediaCacheState.IN_PROGRESS -> true
        else -> !progressKnown || bt && awaitingTorrentInfo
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

/**
 * 各份下载判问题用的: 应用开着时进度连着没动累计了多久 (按 [stall group][observe] 记: BT 是整个种子, 别的是这一份自己; 存盘的那部分见 [records] / [restore]),
 * 这个进程里第一次看到报失败、第一次看到等种子信息、看着它下完的时刻.
 *
 * 没进度按整组算: 组里任一份进度一变整组清零; 组里有一份「该有进度」(在下、没因空间停着、没在等种子信息、没在给播放让路、BT 服务连着、整机有网、读得到)
 * 而进度跟上一次看到的一样时, 两次看之间的这段计进整组 (至多计 [DownloadProblems.STALL_GAP]). 同一个种子里一集一集下 (整季包按文件顺序下) 时,
 * 排在后面等着的几集进度不动, 但前面那集在动, 整组就不算没进度.
 *
 * 进程起来时读回存下的 (每组累计了多久、那时各份的进度): 一份头一回看到可信的进度时跟存下的那时的进度比, 变了算动了 (整组从零算), 一样的照存下的接着算
 * (被收掉的那段不算); 进度说不准的时候 (BT 刚起来、统计还没出来) 不比, 累计照旧. BT 服务没连上、整机没网的那段, 等种子信息的计时也停着 (好了接着算);
 * 暂停着的那段等种子信息不计, 继续以后从继续那一刻重新计.
 */
internal class ProgressWatch {
    private class Seen(
        /** 这一份在哪一组 */
        val group: String,
        /** 上一次看到的可信的进度; 还没看到过为 null */
        val progress: Float?,
        val observedAt: Long,
        val failedSince: Long?,
        val infoSince: Long?,
        val finished: Boolean,
        val finishedSince: Long?,
    )

    /** 一组 (一个种子, 或不是 BT 的一份) 没进度累计到哪了 */
    private class Group(
        var stalledMillis: Long,
        /** 读回来的那时各份的进度, 还没在这个进程里看到可信进度的那几份 */
        val storedParts: MutableMap<String, Float>,
        /** 最近一拍是哪一刻, 与它的上一拍 (这一组头一回看到的那一拍没有上一拍) */
        var tickAt: Long,
        var previousTickAt: Long? = null,
        /** 这一拍里已经计过 / 有一份动了 */
        var added: Boolean = false,
        var moved: Boolean = false,
    )

    /**
     * 一份下载各项的起点与累计, 见 [DownloadProblems.problemOf] 的同名参数; 此刻不是那样的起点为此刻.
     * [stalledMillis] 是看这一份时它那一组的累计; 同一拍里组里后看的几份还会改它, 一拍看完以后照 [stalledOf] 取.
     * [finishedSince] 是这个进程里看着它下完的时刻: 还没下完, 或头一回看到就已经下完了 (下完的时刻不知道) 为 null.
     */
    data class Since(val stalledMillis: Long, val failedSince: Long, val infoSince: Long, val finishedSince: Long? = null)

    private val lock = SynchronizedObject()
    private val seen = HashMap<String, Seen>()
    private val groups = HashMap<String, Group>()

    /** 存盘读回来的、这个进程里还没看到的组 */
    private val restored = HashMap<String, StallRecord>()

    /** 进程起来时读回存下的 (头一回看到那一组时照它接着算) */
    fun restore(records: Map<String, StallRecord>) = synchronized(lock) {
        for ((group, record) in records) if (group !in groups) restored[group] = record
    }

    /**
     * 看到 [cacheId] (在 [group] 那一组) 此刻是 [progress] (报失败为 [failed], 在等种子信息为 [awaitingTorrentInfo], 下完了为 [finished]);
     * [counting] = 此刻该有进度 (在下、没停着、没在等种子信息、读得到): 进度跟上一次一样时这一拍计进整组没进度;
     * [paused] = 暂停着 (用户、空间): 等种子信息不计时, 继续以后从那一刻重新计.
     * 同一拍 ([now] 相同) 看同一组的几份: 整组至多计一次, 有一份动了这一拍就不计.
     */
    fun observe(
        cacheId: String,
        progress: Float?,
        failed: Boolean,
        awaitingTorrentInfo: Boolean,
        now: Long,
        finished: Boolean = false,
        counting: Boolean = true,
        serviceAway: Boolean = false,
        paused: Boolean = false,
        group: String = cacheId,
    ): Since = synchronized(lock) {
        val previous = seen[cacheId]?.takeIf { it.group == group }
        val g = groups.getOrPut(group) {
            val stored = restored.remove(group)
            Group(stored?.stalledMillis ?: 0L, stored?.parts?.toMutableMap() ?: HashMap(), tickAt = now)
        }
        if (now != g.tickAt) {
            g.previousTickAt = g.tickAt
            g.tickAt = now
            g.added = false
            g.moved = false
        }
        val known = previous?.progress
        // 这个进程里头一回看到可信的进度: 跟读回来的那时的进度比 (读回来的没有这一份的不比)
        val baseline = known ?: if (progress != null) g.storedParts.remove(cacheId) else null
        when {
            // 进度说不准: 不跟什么比, 累计照旧 (不加)
            progress == null || baseline == null -> {}
            baseline != progress -> {
                g.stalledMillis = 0
                g.moved = true
            }
            // 跟这个进程里上一次看到的一样, 该有进度: 这一拍计进整组 (头一回看到可信的进度那一拍不计)
            known != null && counting && !g.added && !g.moved -> {
                val since = g.previousTickAt
                if (since != null) g.stalledMillis += (now - since).coerceIn(0, DownloadProblems.STALL_GAP.inWholeMilliseconds)
                g.added = true
            }
        }
        val failedSince = if (failed) previous?.failedSince ?: now else null
        val infoSince = when {
            // 暂停着不计 (继续以后从那一刻起算)
            paused -> null
            // BT 服务没连上的那段不算进等种子信息的时间: 起点往后挪
            serviceAway && previous?.infoSince != null -> previous.infoSince + (now - previous.observedAt).coerceAtLeast(0)
            awaitingTorrentInfo -> previous?.infoSince ?: now
            else -> null
        }
        val finishedSince = when {
            !finished || previous == null -> null
            previous.finished -> previous.finishedSince
            else -> now
        }
        seen[cacheId] = Seen(group, progress ?: known, now, failedSince, infoSince, finished, finishedSince)
        Since(g.stalledMillis, failedSince ?: now, infoSince ?: now, finishedSince)
    }

    /** [group] 那一组此刻没进度累计了多久 (一拍看完组里各份以后取) */
    fun stalledOf(group: String): Long = synchronized(lock) { groups[group]?.stalledMillis ?: restored[group]?.stalledMillis ?: 0L }

    /** 这个进程里见过 [cacheId] 下完 (最近一次看到时是下完的) */
    fun finished(cacheId: String): Boolean = synchronized(lock) { seen[cacheId]?.finished == true }

    /** 只留 [present] (下载列表里的各份) 看到的与它们的组; 读回来还没看到的组只留 [known] (还认得的组: 记了归属的、有持久记录的那几份的组) 里的 */
    fun retain(present: Set<String>, known: Set<String> = present) = synchronized(lock) {
        seen.keys.retainAll(present)
        val groupsSeen = seen.values.mapTo(HashSet()) { it.group }
        groups.keys.retainAll(groupsSeen)
        restored.keys.retainAll(known)
    }

    /** 要存的: 没进度累计着的各组 (组里还有没下完的), 连同各份那时的进度; 读回来、这个进程里还没看到的也在 */
    fun records(): Map<String, StallRecord> = synchronized(lock) {
        val members = seen.entries.groupBy({ it.value.group }, { it.key to it.value })
        restored + groups.mapNotNull { (group, g) ->
            val parts = members[group].orEmpty()
            if (g.stalledMillis <= 0 || parts.isNotEmpty() && parts.all { it.second.finished }) return@mapNotNull null
            val progress = g.storedParts + parts.mapNotNull { (cacheId, s) -> s.progress?.let { cacheId to it } }
            group to StallRecord(g.stalledMillis, progress)
        }
    }
}
