/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.network.SeriesGraphTableRepository
import me.him188.ani.app.domain.media.download.supervisor.DownloadSupervisor
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.query.QueryCenter
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.asLookup
import me.him188.ani.app.domain.subscription.coordinator.SubscriptionCoordinator
import org.koin.core.Koin
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * [debugSubscriptionCleanSlate] 做了什么: 删了缓存的作品 [series] (这几部与同系列的), 删了几份 [deleted];
 * [notDeleted] 份没删成 (限时内没在下载列表里恢复出来, 或删不掉), 不为 0 时这一次不算干净, 稍后再来一次.
 */
data class CleanSlate(val series: Set<Int>, val deleted: Int, val notDeleted: Int)

/**
 * 调试 (控制台测订阅用): 每一轮订阅测试从干净状态开始 —— 订阅全清、协调器记的与查询中心存着的结果全清, 本机缓存只删 [subjectIds] 与它们同系列的作品
 * (前传 / 续集一路走完, 照本机的系列关系表).
 *
 * 要删哪几份照下载监督列的各份定 (持久记录还在、下载列表里一时没有的也在里面, 见 [Presence]); 刚启动时各存储还在恢复,
 * 下载列表里一时没有, 就等它们出来再删 (至多 [timeout]).
 */
suspend fun debugSubscriptionCleanSlate(koin: Koin, subjectIds: Set<Int>, timeout: Duration = CLEAN_WAIT): CleanSlate {
    koin.get<SubscriptionCoordinator>().debugReset()
    koin.get<SubscriptionCommands>().debugClear(null)
    koin.get<QueryCenter>().forget(null)
    val lookup = koin.get<SeriesGraphTableRepository>().current()?.asLookup()
    val series = HashSet(subjectIds)
    val pending = ArrayDeque(subjectIds)
    while (pending.isNotEmpty() && lookup != null) {
        val id = pending.removeFirst()
        val edges = lookup.edgesOf(id) ?: continue
        for (node in edges.prequels + edges.sequels) if (series.add(node.id)) pending += node.id
    }
    val supervisor = koin.get<DownloadSupervisor>()
    val downloads = supervisor.downloads.filterNotNull()
    val records = withTimeoutOrNull(timeout) { downloads.first() }.orEmpty()
        .filter { it.subjectId in series && it.presence != Presence.GONE }
        .mapTo(HashSet()) { it.cacheId }
    val (deleted, notDeleted) = deleteOnceListed(
        records,
        downloads.map { list -> list.filter { it.presence == Presence.PRESENT } },
        isWanted = { it.subjectId in series },
        keyOf = { it.cacheId },
        delete = { supervisor.deleteNow(it.cacheId, it.key) },
        timeout = timeout,
    )
    return CleanSlate(series, deleted, notDeleted)
}

/**
 * 删掉 [listed] (下载列表) 里 [isWanted] 的每一份, 并等 [records] (照持久记录要删的那几份, 按 [keyOf]) 都在列表里出来删掉, 至多 [timeout].
 * 返回 (删了几份, 没删成几份: 限时内没出来的与删不掉的).
 */
internal suspend fun <T> deleteOnceListed(
    records: Set<String>,
    listed: Flow<List<T>>,
    isWanted: (T) -> Boolean,
    keyOf: (T) -> String,
    delete: suspend (T) -> Boolean,
    timeout: Duration,
): Pair<Int, Int> {
    val remaining = HashSet(records)
    val handled = HashSet<String>()
    var deleted = 0
    var failed = 0
    withTimeoutOrNull(timeout) {
        listed.first { list ->
            for (item in list) {
                val key = keyOf(item)
                if (!isWanted(item) || !handled.add(key)) continue
                if (delete(item)) deleted++ else failed++
                remaining.remove(key)
            }
            remaining.isEmpty()
        }
    }
    return deleted to failed + remaining.size
}

/** 清空时等缓存恢复出来至多这么久 */
private val CLEAN_WAIT: Duration = 45.seconds
