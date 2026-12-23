/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.torrent.service

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 起 BT 服务以后等它发出「起来了」的那条广播: 一段时间等不到就当没起来, 再起一次.
 *
 * BT 服务在独立进程里, 进程冷启动时要先起来才发广播. 用带死线的方式起 (应用在后台时只能这样) 而进程 10 秒内没变成前台服务, 系统把它当 ANR 杀掉,
 * 广播永远不来; 不限时等就一直停在那里, 直到别的什么再起它. 这里每一段等满还没结果就再起一次, 越隔越长 ([waits]), 起满次数就不再起, 一直等.
 * 再起照第一次的起法 (应用在前台时没有死线, 在后台时照旧带死线). 用户在通知里停了、前台服务在后台跑满了系统给的时长 (连接那边停下) 时,
 * 外面的协程被取消, 这里也就不再起.
 *
 * @param waits 第一次起了以后等多久, 之后每再起一次等多久; 起的次数至多是它的长度 (第一次 + 再起 `size - 1` 次)
 */
class TorrentServiceStartupRetry(
    private val waits: List<Duration> = WAITS,
    private val gate: TorrentServiceStartGate = TorrentServiceStartGate.Shared,
    private val clock: () -> Long = { currentTimeMillis() },
) {
    /**
     * 调 [start] 起服务 (起不成抛 [ServiceStartException]), 等 [started] 给出服务回的结果并返回它.
     * 再起之前问 [gate]: 别处 (订阅的再起) 刚起过的这一次不叠着起, 照旧往后等.
     */
    suspend fun startAndAwait(start: () -> Unit, started: Deferred<Boolean>): Boolean {
        gate.record(clock())
        start()
        for ((index, wait) in waits.withIndex()) {
            withTimeoutOrNull(wait) { started.await() }?.let { return it }
            if (index == waits.lastIndex) break
            if (gate.tryClaim(clock())) {
                logger.info { "Torrent service did not report its startup within $wait, starting it again (#${index + 1})" }
                start()
            } else {
                logger.info { "Torrent service did not report its startup within $wait; it was just started elsewhere, not starting it again" }
            }
        }
        logger.info { "Torrent service did not report its startup after ${waits.size} starts, waiting without starting it again" }
        return started.await()
    }

    companion object {
        /** 第一次起了等 30 秒, 之后再起 4 次, 分别等 1、2、5、5 分钟: 前后约 13 分半 */
        val WAITS: List<Duration> = listOf(30.seconds, 1.minutes, 2.minutes, 5.minutes, 5.minutes)
        private val logger = logger<TorrentServiceStartupRetry>()
    }
}

/**
 * 进程里各处起 BT 服务时共用的一道门: 刚起过 ([WINDOW] 以内) 就不叠着再起 (等着的那条广播是同一条, 起两次只是多冷启动一回).
 * 连接那边等启动广播超时再起、订阅的再起都经过它.
 */
class TorrentServiceStartGate(private val window: Duration = WINDOW) {
    @Volatile
    private var lastAt: Long = Long.MIN_VALUE

    /** 记下此刻 [now] 起了一次 (不论刚才有没有起过) */
    fun record(now: Long) {
        lastAt = now
    }

    /** 离上一次起满 [window] 了: 记下此刻并返回 true; 没满返回 false (这次别起) */
    fun tryClaim(now: Long): Boolean {
        val last = lastAt
        if (last != Long.MIN_VALUE && now - last < window.inWholeMilliseconds) return false
        lastAt = now
        return true
    }

    companion object {
        val WINDOW: Duration = 20.seconds

        /** 整个进程共用的那一道 */
        val Shared: TorrentServiceStartGate = TorrentServiceStartGate()
    }
}
