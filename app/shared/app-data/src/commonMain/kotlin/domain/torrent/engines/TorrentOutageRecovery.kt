/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.torrent.engines

import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.platform.NetworkStatus
import me.him188.ani.app.platform.recoveries
import me.him188.ani.app.torrent.anitorrent.AnitorrentTorrentDownloader
import me.him188.ani.app.torrent.anitorrent.session.AnitorrentDownloadSession
import me.him188.ani.utils.ktor.ScopedHttpClient
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * 网断过又回来以后把 BT 重新连起来.
 *
 * libtorrent 自己缓不过来: 安卓上它收不到网络变化; 断网期间连不上的 peer 失败到上限 (anitorrent 设的 2 次) 后不再连,
 * 只有 tracker 再报一次才减一; 断网前好好的 tracker 要等它自己的间隔 (常见 30~60 分钟) 才再报到, 断网时到点报失败的越退越久 (最长一小时);
 * DHT 约 15 分钟查一次, 报回来的老 peer 也照样不连. 所以网回来以后种子常常一直 0 连接, 边下边播停在那里.
 *
 * 判出网回来了就 [reconnect]: 重开网络套接字, 把没下完的种子里 peer 的失败次数清零, 立刻向 tracker、DHT 与本地发现要 peer.
 * 判网回来了有两路:
 * - 系统报默认网络恢复 ([NetworkStatus.recoveries]): Wi-Fi、网线断了又连上.
 * - 外网恢复: 路由器连着而外网断了时系统照样说有网. 有种子在等数据 (没下完, 包括还在等种子信息的), 却连着 [STALL] 一个字节都没收到时,
 *   探一次外网 ([internetReachable]). 探不通记成外网断了, 之后每 [PROBE_INTERVAL] 再探; 探通了或又收到数据了就算回来了.
 *   第一次就探通的 (外网通着, 只是没人做种或对方不给) 这一段不再探, 收到数据以后重新算.
 *
 * 两次重新连至少隔 [MIN_RECONNECT_GAP], 免得网络来回跳时一直向 tracker 报到.
 * [reconnect] 返回 false (原生库做不了, 桌面端的上游原生库就是这样) 时不再管.
 */
class TorrentOutageRecovery(
    private val activity: () -> BtActivity,
    private val systemRecoveries: Flow<Unit>,
    private val internetReachable: suspend () -> Boolean,
    private val reconnect: (reason: String) -> Boolean,
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) {
    /** 某一刻的 BT: 有没有种子在等数据 ([waiting]), 有没有在收数据 ([receiving]). */
    data class BtActivity(val waiting: Boolean, val receiving: Boolean)

    suspend fun run(): Unit = coroutineScope {
        val systemBack = Channel<Unit>(Channel.CONFLATED)
        val listener = launch { systemRecoveries.collect { systemBack.send(Unit) } }

        var lastReconnect: ComparableTimeMark? = null
        var stalledSince: ComparableTimeMark? = null
        var checkedThisStall = false
        var outageSince: ComparableTimeMark? = null
        var lastProbe: ComparableTimeMark? = null

        /** 返回还要不要接着管 */
        fun reconnectNow(reason: String): Boolean {
            val last = lastReconnect
            if (last != null && last.elapsedNow() < MIN_RECONNECT_GAP) {
                logger.info { "Not reconnecting torrents ($reason): did it ${last.elapsedNow().inWholeSeconds}s ago" }
                return true
            }
            lastReconnect = timeSource.markNow()
            if (reconnect(reason)) return true
            logger.warn { "The native torrent library cannot reconnect peers, not watching for network outages" }
            return false
        }

        while (true) {
            if (withTimeoutOrNull(TICK) { systemBack.receive() } != null) {
                if (!reconnectNow("the system network is back")) break
            }
            val now = timeSource.markNow()
            val bt = activity()
            val down = outageSince
            when {
                down != null -> {
                    val back = when {
                        bt.receiving -> "data is arriving again"
                        bt.waiting && (lastProbe?.elapsedNow() ?: Duration.INFINITE) >= PROBE_INTERVAL -> {
                            lastProbe = now
                            if (internetReachable()) "the internet answers again" else null
                        }

                        else -> null
                    }
                    if (back != null) {
                        logger.info { "Internet is back after ${down.elapsedNow().inWholeSeconds}s ($back)" }
                        outageSince = null
                        // 重新连过了: 这一段要是还收不到, 是没人做种, 不是断网
                        stalledSince = now
                        checkedThisStall = true
                        if (!reconnectNow(back)) break
                    }
                }

                !bt.waiting || bt.receiving -> {
                    stalledSince = null
                    checkedThisStall = false
                }

                else -> {
                    val since = stalledSince ?: now.also { stalledSince = it }
                    if (!checkedThisStall && now - since >= STALL) {
                        checkedThisStall = true
                        lastProbe = now
                        val stalledFor = (now - since).inWholeSeconds
                        if (internetReachable()) {
                            logger.info { "Torrents have received nothing for ${stalledFor}s but the internet answers: not an outage" }
                        } else {
                            outageSince = now
                            logger.info { "Torrents have received nothing for ${stalledFor}s and the internet does not answer: waiting for it to come back" }
                        }
                    }
                }
            }
        }
        listener.cancel()
    }

    companion object {
        private val logger = logger<TorrentOutageRecovery>()

        /** 多久看一次 BT 收没收到数据 */
        val TICK = 10.seconds

        /** 有种子在等数据却这么久没收到一个字节, 才去探外网通不通 */
        val STALL = 1.minutes

        /** 外网断着时多久再探一次 */
        val PROBE_INTERVAL = 30.seconds

        val MIN_RECONNECT_GAP = 30.seconds

        /** 一个地址最多等多久回话 */
        private val PROBE_TIMEOUT = 8.seconds

        /**
         * 判外网通不通的地址, 任一回了话 (HTTP 5xx 以下) 就算通: 网络体检测的同一组 (Bangumi 官方、阿里与 360 的加密 DNS),
         * 国内外都有答得上的, 不连新的第三方.
         */
        val PROBE_URLS = listOf(
            "https://api.bgm.tv/cdn-cgi/trace",
            "https://dns.alidns.com/resolve?name=bgm.tv&type=1",
            "https://doh.360.cn/resolve?name=bgm.tv&type=1",
        )

        /** 在 [scope] 里替 [downloader] 盯着; [scope] 结束就不再管. */
        fun launchFor(
            downloader: AnitorrentTorrentDownloader<*, *>,
            networkStatus: NetworkStatus,
            client: ScopedHttpClient,
            scope: CoroutineScope,
        ): Job {
            val recovery = TorrentOutageRecovery(
                activity = { downloader.btActivity() },
                systemRecoveries = networkStatus.recoveries,
                internetReachable = { client.answersAny(PROBE_URLS) },
                reconnect = { reason ->
                    val sessions = downloader.openSessions.value.values.filter { it.waitsForData() }
                    logger.info { "Reconnecting ${sessions.size} torrents waiting for data: $reason" }
                    downloader.reconnectAfterOutage(sessions)
                },
            )
            return scope.launch(CoroutineName("TorrentOutageRecovery")) { recovery.run() }
        }

        private fun AnitorrentDownloadSession.lastStats() = sessionStats.replayCache.lastOrNull()

        /** 没下完的 (还没有统计的是刚开始、还在等种子信息). 文件都暂停了的, libtorrent 报进度 1, 不算. */
        private fun AnitorrentDownloadSession.waitsForData() = lastStats()?.isDownloadFinished != true

        private fun AnitorrentTorrentDownloader<*, *>.btActivity(): BtActivity {
            val sessions = openSessions.value.values
            return BtActivity(
                waiting = sessions.any { it.waitsForData() },
                receiving = sessions.any { (it.lastStats()?.downloadSpeed ?: 0L) > 0L },
            )
        }

        private suspend fun ScopedHttpClient.answersAny(urls: List<String>): Boolean = coroutineScope {
            val anyAnswered = CompletableDeferred<Boolean>()
            val probes = urls.map { url -> launch { if (answers(url)) anyAnswered.complete(true) } }
            launch {
                probes.joinAll()
                anyAnswered.complete(false)
            }
            anyAnswered.await().also { coroutineContext.cancelChildren() }
        }

        private suspend fun ScopedHttpClient.answers(url: String): Boolean = withTimeoutOrNull(PROBE_TIMEOUT) {
            try {
                use { get(url).status.value < 500 }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ResponseException) {
                // 客户端开着 expectSuccess 时 4xx 也抛到这里, 那也是对方在回话
                e.response.status.value < 500
            } catch (_: Exception) {
                false
            }
        } ?: false
    }
}
