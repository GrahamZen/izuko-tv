/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.debugconsole

import io.ktor.client.HttpClient
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.domain.foundation.HttpClientProvider
import me.him188.ani.app.domain.foundation.ScopedHttpClientUserAgent
import me.him188.ani.app.domain.foundation.get
import me.him188.ani.app.domain.media.resolver.EpisodeMetadata
import me.him188.ani.app.domain.media.resolver.MediaResolver
import me.him188.ani.app.domain.media.selector.UnsafeOriginalMediaAccess
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.platform.PlaybackRequestHints
import me.him188.ani.app.ui.remote.socket.LanSocketRequest
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.openani.mediamp.source.UriMediaData
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToLong
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * `api/debug/drive-speed` ([run]): 在这台设备上量一条网盘直链最多能下多快, 只读进内存、不写盘.
 *
 * 照播放的路子解析播放页候选里的一个 (同 `api/debug/resolve`), 再让 `n` 条连接同时按 `chunk` 一块块要字节范围, 量 `seconds` 秒,
 * 回总速度、每 5 秒的速度、每条连接的速度 (最慢 / 中位 / 最快)、各状态码与出错的次数.
 * 网盘按连接限速, 总速度随连接数涨; 涨不上去时卡的是这台设备 (CPU、网络), 或者几条连接被合成了一条:
 * - `mode=separate` (默认): 每条连接一个独立的 HTTP 客户端, 同播放的本机代理 (见 ParallelRangePlayback) ——
 *   iOS 的 NSURLSession 碰上 HTTP/2 会把同一个会话里的请求挤进一条连接, 每个客户端一个会话才各是一条;
 * - `mode=shared`: 全部共用一个客户端, 同缓存下载. 拿来与 separate 对比, 看同时下的几段是不是挤在了一条连接上.
 *
 * 参数: `id` 候选的 mediaId (必填, 见 `api/player` 的候选); `n` 同时几个请求 (默认 8, 1~48); `chunk` 每块多少 MiB (默认 4, 0.25~32);
 * `seconds` 量多久 (默认 20, 5~120); `start` 从文件第几 MiB 处开始 (默认文件的 1/4 处, 避开别处刚读过的开头).
 * BT、本机缓存和网盘分享里的文件 (解析会先转存进自己的网盘) 不测. 回应里不放 Cookie 与直链的参数.
 */
@OptIn(UnsafeOriginalMediaAccess::class, ExperimentalAtomicApi::class)
internal object DebugConsoleDriveSpeed {
    private val logger = logger<DebugConsoleDriveSpeed>()

    suspend fun run(request: LanSocketRequest): JsonObject {
        val id = request.params["id"] ?: return failure("give id")
        val vm = DebugConsolePlayer.vm ?: return failure("no playback session")
        val page = DebugConsolePlayer.page(vm) ?: return failure("player page state not ready")
        val media = DebugConsolePlayer.presentation(page).filteredCandidates.firstOrNull { it.original.mediaId == id }?.original
            ?: return failure("no candidate matched")
        if (media.kind == MediaSourceKind.BitTorrent || media.kind == MediaSourceKind.LocalCache) return failure("not a link: ${media.kind}")
        if (DebugConsoleProbes.DRIVE_SHARE_MARKER in media.download.uri) return failure("a file in a shared folder: resolving saves it into the drive first")
        val settings = Settings(
            connections = (request.int("n") ?: 8).coerceIn(1, MAX_CONNECTIONS),
            chunk = ((request.params["chunk"]?.toDoubleOrNull() ?: 4.0).coerceIn(0.25, 32.0) * MIB).roundToLong(),
            seconds = (request.int("seconds") ?: 20).coerceIn(5, 120),
            shared = request.params["mode"] == "shared",
            startMiB = request.params["start"]?.toDoubleOrNull(),
        )
        val ep = page.episodePresentation
        val episode = EpisodeMetadata(ep.title, null, EpisodeSort(ep.sort))
        return try {
            coroutineScope {
                val data = withTimeout(RESOLVE_TIMEOUT_MILLIS) {
                    GlobalKoin.get<MediaResolver>().resolve(media, episode).open(this@coroutineScope)
                }
                val result = if (data is UriMediaData) {
                    val headers = PlaybackRequestHints.strip(data.headers).filterKeys { !it.equals(HttpHeaders.Range, ignoreCase = true) }
                    measure(data.uri, headers, settings, data.headers[PlaybackRequestHints.PARALLEL_RANGE_HEADER])
                } else {
                    failure("not a direct link: ${data::class.simpleName}")
                }
                coroutineContext.cancelChildren()
                result
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            failure(DebugConsoleProbes.describe(e))
        }
    }

    private class Settings(val connections: Int, val chunk: Long, val seconds: Int, val shared: Boolean, val startMiB: Double?)

    private suspend fun measure(url: String, headers: Map<String, String>, settings: Settings, hintedConnections: String?): JsonObject {
        val n = settings.connections
        val chunk = settings.chunk
        val provider = GlobalKoin.get<HttpClientProvider>()
        // maxRequestsPerHost 不同就借到不同的客户端 (同 ParallelRangePlayback 的通道); 共用时只借一个
        val clients = List(if (settings.shared) 1 else n) { provider.get(ScopedHttpClientUserAgent.NONE, maxRequestsPerHost = CLIENT_KEY_BASE + it) }
        val fileLength = clients[0].use { lengthOf(this, url, headers) }
        val start = settings.startMiB?.let { (it * MIB).roundToLong() } ?: (fileLength / 4).coerceAtLeast(0)
        val cursor = AtomicLong(start / chunk * chunk)
        val received = AtomicLong(0L)
        val requests = AtomicInt(0)
        val perConnection = LongArray(n)
        val lock = Mutex()
        val statuses = mutableMapOf<Int, Int>()
        val errors = mutableMapOf<String, Int>()
        val windows = mutableListOf<Double>()
        val started = TimeSource.Monotonic.markNow()
        val deadline = started + settings.seconds.seconds

        coroutineScope {
            val sampler = launch {
                var last = 0L
                while (true) {
                    delay(WINDOW)
                    val now = received.load()
                    windows += (now - last).toDouble() / MIB / WINDOW.inWholeMilliseconds * 1000
                    last = now
                }
            }
            List(n) { lane ->
                launch(Dispatchers.IO_) {
                    clients[if (settings.shared) 0 else lane].use {
                        val buffer = ByteArray(BUFFER_BYTES)
                        while (deadline.hasNotPassedNow()) {
                            var from = cursor.fetchAndAdd(chunk)
                            if (fileLength > chunk) from %= (fileLength - chunk)
                            try {
                                requests.addAndFetch(1)
                                prepareGet(url) {
                                    expectSuccess = false
                                    with(DebugConsoleProbes) { applyHeaders(headers.toList()) }
                                    header(HttpHeaders.Range, "bytes=$from-${from + chunk - 1}")
                                    timeout {
                                        requestTimeoutMillis = REQUEST_TIMEOUT_MILLIS
                                        socketTimeoutMillis = SOCKET_TIMEOUT_MILLIS
                                    }
                                }.execute { response ->
                                    val code = response.status.value
                                    lock.withLock { statuses[code] = (statuses[code] ?: 0) + 1 }
                                    if (code !in 200..299) return@execute
                                    val channel = response.bodyAsChannel()
                                    while (deadline.hasNotPassedNow()) {
                                        val count = channel.readAvailable(buffer, 0, buffer.size)
                                        if (count < 0) break
                                        received.addAndFetch(count.toLong())
                                        perConnection[lane] += count
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                val kind = DebugConsoleProbes.describe(e).take(120)
                                lock.withLock { errors[kind] = (errors[kind] ?: 0) + 1 }
                                delay(ERROR_PAUSE)
                            }
                        }
                    }
                }
            }.joinAll()
            sampler.cancel()
        }

        val elapsedSeconds = started.elapsedNow().inWholeMilliseconds / 1000.0
        val rates = perConnection.map { it / MIB / elapsedSeconds }.sorted()
        val total = received.load() / MIB
        logger.info {
            "[DebugProbe] drive-speed ${DebugConsoleProbes.linkForReport(url)}: ${if (settings.shared) "shared" else "separate"} n=$n " +
                "chunk=${chunk / 1024} KiB, ${round2(total / elapsedSeconds)} MiB/s over ${round2(elapsedSeconds)} s, statuses $statuses, errors ${errors.values.sum()}"
        }
        return buildJsonObject {
            put("ok", true)
            put("uri", DebugConsoleProbes.linkForReport(url))
            put("mode", if (settings.shared) "shared" else "separate")
            put("connections", n)
            put("clients", clients.size)
            hintedConnections?.let { put("resolverConnections", it) }
            put("chunkMiB", round2(chunk / MIB))
            put("startMiB", round2(start / MIB))
            put("fileMiB", round2(fileLength / MIB))
            put("seconds", round2(elapsedSeconds))
            put("receivedMiB", round2(total))
            put("mibPerSecond", round2(total / elapsedSeconds))
            putJsonArray("windowsMiBPerSecond") { windows.forEach { add(round2(it)) } }
            putJsonObject("perConnectionMiBPerSecond") {
                put("min", round2(rates.first()))
                put("median", round2(rates[rates.size / 2]))
                put("max", round2(rates.last()))
            }
            put("requests", requests.load())
            putJsonObject("statuses") { statuses.forEach { (code, count) -> put(code.toString(), count) } }
            putJsonObject("errors") { errors.forEach { (kind, count) -> put(kind, count) } }
        }
    }

    /** 文件多长: 要第一个字节, 从 Content-Range 读总长; 读不出来时为 -1 (不绕回开头). */
    private suspend fun lengthOf(client: HttpClient, url: String, headers: Map<String, String>): Long =
        client.prepareGet(url) {
            expectSuccess = false
            with(DebugConsoleProbes) { applyHeaders(headers.toList()) }
            header(HttpHeaders.Range, "bytes=0-0")
            timeout { requestTimeoutMillis = REQUEST_TIMEOUT_MILLIS }
        }.execute { response ->
            response.headers[HttpHeaders.ContentRange]?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: -1L
        }

    private fun round2(value: Double): Double = (value * 100).roundToLong() / 100.0

    private fun failure(message: String): JsonObject =
        JsonObject(mapOf("ok" to JsonPrimitive(false), "message" to JsonPrimitive(message)))

    private const val MIB = 1024.0 * 1024
    private const val MAX_CONNECTIONS = 48
    private const val BUFFER_BYTES = 64 * 1024

    /** 借客户端用的 maxRequestsPerHost 起点, 与播放代理的通道 (4096 起) 错开, 不共用它们的连接. */
    private const val CLIENT_KEY_BASE = 8192
    private const val RESOLVE_TIMEOUT_MILLIS = 60_000L
    private const val REQUEST_TIMEOUT_MILLIS = 120_000L
    private const val SOCKET_TIMEOUT_MILLIS = 15_000L
    private val WINDOW = 5.seconds
    private val ERROR_PAUSE = 500.milliseconds
}
