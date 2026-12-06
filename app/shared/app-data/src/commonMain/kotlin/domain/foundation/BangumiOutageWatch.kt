/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.foundation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.him188.ani.app.data.network.BangumiStatusReport
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis

/**
 * Bangumi 自己出了故障 (多个地区都连不上, 不是这台设备的网络): 哪几个域名、状态站说从什么时候起、状态页的地址.
 * [sinceMillis] 是第一次确认时状态站给的, 故障持续期间不变 (它是通知的时间, 变了会当成新的一条再提示一次).
 */
data class BangumiOutage(val hosts: Set<String>, val sinceMillis: Long?, val page: String)

/** 一次故障结束了 (状态站说那几个域名好了): 从什么时候起 (同 [BangumiOutage.sinceMillis], 不知道为 `null`)、这边确认好了的时刻. */
data class BangumiRecovery(val hosts: Set<String>, val sinceMillis: Long?, val recoveredAt: Long)

/**
 * 看 Bangumi 是不是自己出了故障, 结果在 [outage] (应用内通知「Bangumi 服务器故障」跟着它).
 *
 * - 平时什么都不问. 应用的一个 Bangumi 请求所有线路都失败 (都连不上, 或都回 5xx, 见 [BangumiRouteStats]) 时问一次状态站 ([fetchStatus]):
 *   最近 [FAILURE_WINDOW_MILLIS] 内失败过的域名在那边也挂着, 就记成故障. 一个就问: 内容大多走缓存, 故障时用户碰到的失败常常只有一两个
 *   (首页冷启动只有热门那一行要取); 状态站说的才算数, 问错了只多一个请求.
 * - 状态站说没事 = 是这台设备的网络或线路 (网络体检管), 不记; 接着失败的话至少隔 [CHECK_INTERVAL_MILLIS] 再问.
 * - 记着故障时每 [RECHECK_INTERVAL_MILLIS] 再问一次, 那边好了就清掉, 并在 [recoveries] 发一条 (「已恢复」的通知听它).
 *   状态站问不到时照旧记着, 超过 [STALE_AFTER_MILLIS] 没再确认就清掉, 不算恢复 (说不准的不说).
 */
class BangumiOutageWatch(
    stats: BangumiRouteStats,
    private val fetchStatus: suspend (now: Long) -> BangumiStatusReport?,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { currentTimeMillis() },
) {
    private val logger = logger<BangumiOutageWatch>()

    private val _outage = MutableStateFlow<BangumiOutage?>(null)

    /** 现在确认着的故障; 没有为 `null`. */
    val outage: StateFlow<BangumiOutage?> = _outage.asStateFlow()

    private val _recoveries = MutableSharedFlow<BangumiRecovery>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** 状态站说好了而清掉的故障, 每次一条. 问不到状态站、过久没确认而清掉的不在这里. */
    val recoveries: SharedFlow<BangumiRecovery> = _recoveries.asSharedFlow()

    private class Failure(val at: Long, val host: String)

    private val lock = Mutex()
    private val recent = ArrayDeque<Failure>()
    private var lastCheckAt: Long? = null
    private var confirmedAt: Long? = null
    private var checking = false
    private var recheck: Job? = null

    init {
        scope.launch {
            merge(
                stats.allFailed.map { Failure(it.at, it.host) },
                stats.serverErrors.map { Failure(it.at, it.host) },
            ).collect(::onFailure)
        }
    }

    private suspend fun onFailure(failure: Failure) {
        val hosts = lock.withLock {
            recent.addLast(failure)
            while (recent.isNotEmpty() && failure.at - recent.first().at > FAILURE_WINDOW_MILLIS) recent.removeFirst()
            if (checking || _outage.value != null) return
            if (lastCheckAt.let { it != null && failure.at - it < CHECK_INTERVAL_MILLIS }) return
            checking = true
            lastCheckAt = failure.at
            recent.mapTo(mutableSetOf()) { it.host }
        }
        scope.launch { check(hosts) }
    }

    /** 问一次状态站: [failing] 里在那边也挂着的记成故障, 都没挂就清掉. */
    private suspend fun check(failing: Set<String>) {
        val now = clock()
        val report = try {
            fetchStatus(now)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Bangumi status page check failed" }
            null
        }
        val confirmed = lock.withLock {
            checking = false
            val current = _outage.value
            if (report == null) {
                if (current != null && now - (confirmedAt ?: now) >= STALE_AFTER_MILLIS) {
                    logger.info { "Bangumi status page unreachable since the last confirmation, dropping the outage" }
                    _outage.value = null
                    confirmedAt = null
                } else {
                    logger.info { "Bangumi status page unreachable (failing: $failing)" }
                }
                return@withLock _outage.value != null
            }
            val down = report.downAmong(failing + current?.hosts.orEmpty())
            if (down == null) {
                if (current != null) {
                    logger.info { "Bangumi outage over according to ${report.page}" }
                    _recoveries.tryEmit(BangumiRecovery(current.hosts, current.sinceMillis, now))
                } else {
                    logger.info { "Bangumi requests to $failing are failing but ${report.page} says they are up: this device's network or route" }
                }
                _outage.value = null
                confirmedAt = null
                return@withLock false
            }
            if (current == null) logger.warn { "Bangumi outage confirmed by ${report.page}: ${down.hosts} down since ${down.sinceMillis}" }
            confirmedAt = now
            _outage.value = BangumiOutage(down.hosts, current?.sinceMillis ?: down.sinceMillis, report.page)
            true
        }
        if (confirmed) startRecheck()
    }

    private fun startRecheck() {
        if (recheck?.isActive == true) return
        recheck = scope.launch {
            while (true) {
                delay(RECHECK_INTERVAL_MILLIS)
                val hosts = lock.withLock {
                    val current = _outage.value ?: return@launch
                    val now = clock()
                    current.hosts + recent.filter { now - it.at <= RECHECK_INTERVAL_MILLIS }.map { it.host }
                }
                check(hosts)
            }
        }
    }

    companion object {
        const val FAILURE_WINDOW_MILLIS = 2 * 60_000L
        const val CHECK_INTERVAL_MILLIS = 5 * 60_000L
        const val RECHECK_INTERVAL_MILLIS = 10 * 60_000L
        const val STALE_AFTER_MILLIS = 30 * 60_000L
    }
}
