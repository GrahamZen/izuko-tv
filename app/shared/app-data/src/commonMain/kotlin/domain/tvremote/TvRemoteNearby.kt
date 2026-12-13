/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import io.ktor.client.HttpClient
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import me.him188.ani.app.platform.LanServiceBrowseCallback
import me.him188.ani.app.platform.LanServiceInfo
import me.him188.ani.app.platform.PlatformLanServiceBrowser
import me.him188.ani.utils.ktor.createDefaultHttpClient
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.coroutines.resume
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** 局域网广播里找到的一台电视 (见 [TvRemoteDiscoveryProtocol]): 设备编号、名字、此刻的地址. */
data class NearbyTv(val id: String, val name: String, val ip: String, val port: Int) {
    /** `IP:端口` */
    val hostPort: String get() = "$ip:$port"
}

/** 一轮查找的结果: 找到的电视, 与系统拦没拦着找 (iPhone 的「本地网络」权限被拒时什么也找不到). */
data class NearbyScan(val tvs: List<NearbyTv>, val localNetworkDenied: Boolean)

/** 第一次连接还在等时的样子 (见 [TvRemoteNearby.pair]). */
sealed interface TvPairingProgress {
    /** 正在把请求发给电视 */
    data object Asking : TvPairingProgress

    /** 电视上在问; [away] = 电视上的 Izuko 不在前台, 弹窗看不到 */
    data class Waiting(val away: Boolean) : TvPairingProgress
}

/** 第一次连接的结果 (见 [TvRemoteNearby.pair]). */
sealed interface TvPairingOutcome {
    /** 电视上允许了: [root] 是控制台地址 (`http://IP:端口/token/`), 同扫码得到的 */
    data class Allowed(val root: String) : TvPairingOutcome

    data object Denied : TvPairingOutcome

    /** 电视上一直没人答 (或请求被替掉了) */
    data object Expired : TvPairingOutcome

    /** 电视上正在问另一台设备 */
    data object Busy : TvPairingOutcome

    data object Unreachable : TvPairingOutcome

    /** 电视上的 Izuko 没有配对接口 (更早的版本) */
    data object Outdated : TvPairingOutcome
}

/**
 * 附近的电视与第一次连接 (手机这一头; 约定与电视那一头见 docs/contributing/code/tv-rediscovery.md, 界面见 tv-remote.md「附近的电视」):
 * [scan] 在局域网广播里一轮一轮找 Izuko, [pair] 请电视上允许这台手机连接, 允许了拿到控制台地址 (之后同扫码连上).
 * [browser] 是平台的局域网广播查找, 没有时什么也找不到; [newClient] 建发请求用的客户端 (测试换成假的).
 */
class TvRemoteNearby(
    private val browser: () -> PlatformLanServiceBrowser?,
    newClient: () -> HttpClient = { createDefaultHttpClient(bare = true) },
) {
    private val logger = logger<TvRemoteNearby>()

    private val client: HttpClient by lazy(newClient)

    /** 这台手机这次打开应用的发起方编号: 电视据此认「同一台手机又点了一次」, 替掉原来的请求而不是回忙 (见 [TvPairingBook]). */
    private val clientId: String = buildString { repeat(16) { append(HEX[Random.nextInt(16)]) } }

    /** 一直找, 每轮 (找 [BROWSE_WAIT]) 出一次结果, 两轮之间隔 [SCAN_INTERVAL]; 不收集就不找. */
    fun scan(): Flow<NearbyScan> = flow {
        while (true) {
            emit(browseOnce())
            delay(SCAN_INTERVAL)
        }
    }

    private suspend fun browseOnce(): NearbyScan {
        val b = browser() ?: return NearbyScan(emptyList(), localNetworkDenied = false)
        var denied = false
        val services = suspendCancellableCoroutine { continuation ->
            b.browse(
                TvRemoteDiscoveryProtocol.SERVICE_TYPE,
                BROWSE_WAIT.inWholeMilliseconds,
                object : LanServiceBrowseCallback {
                    override fun onFinished(services: List<LanServiceInfo>) {
                        if (continuation.isActive) continuation.resume(services)
                    }

                    override fun onLocalNetworkDenied() {
                        denied = true
                    }
                },
            )
        }
        return NearbyScan(nearbyTvsOf(services), localNetworkDenied = denied)
    }

    /**
     * 请 [tv] 允许这台手机 (名字 [deviceName], 写在电视的弹窗上) 连接: 发起后每 [POLL_INTERVAL] 取一次结果, 最多等 [PAIR_TIMEOUT];
     * 还在等时经 [onProgress] 说电视上的 Izuko 在不在前台。协程被取消 (手机上点了取消) 时撤回请求, 电视上的弹窗跟着收起。
     */
    suspend fun pair(tv: NearbyTv, deviceName: String, onProgress: (TvPairingProgress) -> Unit): TvPairingOutcome {
        onProgress(TvPairingProgress.Asking)
        val base = "http://${tv.hostPort}/"
        val (askStatus, asked) = get(
            base + TvRemoteDiscoveryProtocol.PATH_PAIR,
            TvRemoteDiscoveryProtocol.PARAM_CLIENT to clientId,
            TvRemoteDiscoveryProtocol.PARAM_DEVICE to deviceName,
        ) ?: return TvPairingOutcome.Unreachable
        if (askStatus == HttpStatusCode.NotFound || askStatus == HttpStatusCode.MethodNotAllowed) return TvPairingOutcome.Outdated
        if (asked == null) return TvPairingOutcome.Unreachable
        if (asked.string(TvRemoteDiscoveryProtocol.KEY_STATE) == TvRemoteDiscoveryProtocol.STATE_BUSY) return TvPairingOutcome.Busy
        val request = asked.string(TvRemoteDiscoveryProtocol.KEY_REQUEST) ?: return TvPairingOutcome.Unreachable
        logger.info { "Asked ${tv.hostPort} to allow pairing" }

        var settled = false
        try {
            val started = TimeSource.Monotonic.markNow()
            var failures = 0
            while (started.elapsedNow() < PAIR_TIMEOUT) {
                val answer = get(base + TvRemoteDiscoveryProtocol.PATH_PAIR_RESULT, TvRemoteDiscoveryProtocol.PARAM_REQUEST to request)
                    ?.second
                if (answer == null) {
                    // 一时没连上 (电视切换网络、刚好在忙) 接着问, 连着几次都不行才算连不上
                    if (++failures >= MAX_POLL_FAILURES) return TvPairingOutcome.Unreachable
                } else {
                    failures = 0
                    when (TvPairingState.ofCode(answer.string(TvRemoteDiscoveryProtocol.KEY_STATE))) {
                        TvPairingState.Waiting -> onProgress(TvPairingProgress.Waiting(away = answer.bool(TvRemoteDiscoveryProtocol.KEY_AWAY) == true))
                        TvPairingState.Allowed -> {
                            settled = true
                            val token = answer.string(TvRemoteDiscoveryProtocol.KEY_TOKEN) ?: return TvPairingOutcome.Unreachable
                            logger.info { "Pairing with ${tv.hostPort} allowed" }
                            return TvPairingOutcome.Allowed("$base$token/")
                        }

                        TvPairingState.Denied -> {
                            settled = true
                            return TvPairingOutcome.Denied
                        }

                        TvPairingState.Expired, TvPairingState.Unknown, null -> {
                            settled = true
                            return TvPairingOutcome.Expired
                        }
                    }
                }
                delay(POLL_INTERVAL)
            }
            return TvPairingOutcome.Expired
        } finally {
            // 手机上取消了 (或手机这边等过了头): 撤回, 电视上的弹窗收起
            if (!settled) {
                withContext(NonCancellable) {
                    withTimeoutOrNull(CANCEL_TIMEOUT) {
                        get(
                            base + TvRemoteDiscoveryProtocol.PATH_PAIR,
                            TvRemoteDiscoveryProtocol.PARAM_CLIENT to clientId,
                            TvRemoteDiscoveryProtocol.PARAM_CANCEL to "1",
                            timeout = CANCEL_TIMEOUT,
                        )
                    }
                }
                logger.info { "Pairing request to ${tv.hostPort} withdrawn" }
            }
        }
    }

    /** GET [url] (不带 token 的接口): 回状态码与 JSON (不是 JSON 或出错状态时 JSON 为 null); 连不上为 null. */
    private suspend fun get(url: String, vararg params: Pair<String, String>, timeout: Duration = REQUEST_TIMEOUT): Pair<HttpStatusCode, JsonObject?>? =
        try {
            withTimeoutOrNull(timeout) {
                val response = client.get(url) {
                    expectSuccess = false
                    for ((k, v) in params) parameter(k, v)
                    header(HttpHeaders.Connection, "close")
                    timeout {
                        requestTimeoutMillis = timeout.inWholeMilliseconds
                        connectTimeoutMillis = timeout.inWholeMilliseconds
                    }
                }
                val json = if (response.status.isSuccess()) {
                    runCatching { Json.parseToJsonElement(response.bodyAsText()).jsonObject }.getOrNull()
                } else {
                    null
                }
                response.status to json
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

    companion object {
        /** 广播里的 Izuko 转成 [NearbyTv]: 没有设备编号的不认; 地址取 TXT 里电视自己写的, 没写再用平台解析出来的. 同一编号只留一条. */
        fun nearbyTvsOf(services: List<LanServiceInfo>): List<NearbyTv> = services.mapNotNull { service ->
            val id = service.txt[TvRemoteDiscoveryProtocol.KEY_ID]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val ip = service.txt[TvRemoteDiscoveryProtocol.KEY_IP] ?: service.host ?: return@mapNotNull null
            val port = service.txt[TvRemoteDiscoveryProtocol.KEY_PORT]?.toIntOrNull() ?: service.port.takeIf { it > 0 } ?: return@mapNotNull null
            NearbyTv(id, service.txt[TvRemoteDiscoveryProtocol.KEY_NAME].orEmpty(), ip, port)
        }.distinctBy { it.id }.sortedBy { it.name.ifBlank { it.ip } }

        private const val HEX = "0123456789abcdef"
        private val BROWSE_WAIT = 2500.milliseconds
        private val SCAN_INTERVAL = 4.seconds
        private val POLL_INTERVAL = 1.seconds
        private val REQUEST_TIMEOUT = 4.seconds
        private val CANCEL_TIMEOUT = 2.seconds

        /** 手机这边最多等多久 (电视上一分钟没人答就收起, 这里多留一点) */
        private val PAIR_TIMEOUT = 75.seconds
        private const val MAX_POLL_FAILURES = 5
    }
}
