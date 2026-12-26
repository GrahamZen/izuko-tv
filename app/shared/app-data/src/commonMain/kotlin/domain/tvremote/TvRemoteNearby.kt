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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import me.him188.ani.app.data.repository.user.UserRepository
import me.him188.ani.app.domain.profile.UserProfiles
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

/** 局域网广播里找到的一台电视 (见 [TvRemoteDiscoveryProtocol]): 设备编号、名字、此刻的地址; [syncOnly] = 是只能同步的 iPhone 或 iPad. */
data class NearbyTv(val id: String, val name: String, val ip: String, val port: Int, val syncOnly: Boolean = false) {
    /** `IP:端口` */
    val hostPort: String get() = "$ip:$port"
}

/** 一轮查找的结果: 找到的电视, 与系统拦没拦着找 (iPhone、安卓 17 起的「本地网络」权限被拒时什么也找不到). */
data class NearbyScan(val tvs: List<NearbyTv>, val localNetworkDenied: Boolean)

/** 第一次连接还在进行时的样子 (见 [TvRemoteNearby.pair]). */
sealed interface TvPairingProgress {
    /** 电视上在显示配对码, 等手机输; [away] = 电视上的 Izuko 不在前台, 配对码看不到 */
    data class Waiting(val away: Boolean) : TvPairingProgress

    /** 交的配对码不对 (电视上的码每分钟换一个, 看着电视重新输) */
    data object WrongCode : TvPairingProgress
}

/** 第一次连接的结果 (见 [TvRemoteNearby.pair]). */
sealed interface TvPairingOutcome {
    /** 配对码对了: [root] 是控制台地址 (`http://IP:端口/token/`), 同扫码得到的 */
    data class Allowed(val root: String) : TvPairingOutcome

    /** 电视上取消了 (按了「取消」或返回) */
    data object Cancelled : TvPairingOutcome

    /** 5 分钟内没配上, 电视上收起了 (或请求被替掉了) */
    data object Expired : TvPairingOutcome

    /** 电视上正在跟另一台设备配对 */
    data object Busy : TvPairingOutcome

    data object Unreachable : TvPairingOutcome

    /** 电视上的 Izuko 没有配对接口 (更早的版本) */
    data object Outdated : TvPairingOutcome
}

/** 这台设备登着的 Bangumi 账号, 发起时报给电视, 电视上提示是不是同一个账号 (只是提示, 不免配对码). */
data class TvPairingAccount(val id: Int, val name: String)

/** [users] 此刻登着的 Bangumi 账号 (发起第一次连接时报给电视); 本地用户、没登录为 null. */
suspend fun pairingAccountOf(users: UserRepository): TvPairingAccount? {
    if (UserProfiles.current.isLocal) return null
    return users.selfInfoFlow.first()?.let { TvPairingAccount(it.id, it.nickname) }
}

/**
 * 附近的电视与第一次连接 (手机这一头; 约定与电视那一头见 docs/contributing/code/tv-rediscovery.md, 界面见 tv-remote.md「附近的电视」):
 * [scan] 在局域网广播里一轮一轮找 Izuko, [pair] 请电视显示配对码、交手机上输的码, 码对了拿到控制台地址 (之后同扫码连上).
 * [browser] 是平台的局域网广播查找, 没有时什么也找不到; [account] 取这台设备登着的 Bangumi 账号 (发起时报给电视);
 * [newClient] 建发请求用的客户端 (测试换成假的).
 */
class TvRemoteNearby(
    private val browser: () -> PlatformLanServiceBrowser?,
    private val account: suspend () -> TvPairingAccount? = { null },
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
     * 请 [tv] 显示配对码, 让这台手机 (名字 [deviceName], 写在电视上配对码上面) 连接: 发起时报这台设备登着的 Bangumi 账号 ([account]);
     * 之后一边每 [POLL_INTERVAL] 问一次请求还在不在 (经 [onProgress] 说电视上的 Izuko 在不在前台; 电视上取消、过期了跟着结束),
     * 一边把 [codes] 里来的码 (手机上输满 4 位) 交给电视: 不对经 [onProgress] 说 [TvPairingProgress.WrongCode], 电视让等一会儿就等完再交一次。
     * 最多等 [PAIR_TIMEOUT]。协程被取消 (手机上点了取消) 时撤回请求, 电视上的配对码跟着收起。
     */
    suspend fun pair(
        tv: NearbyTv,
        deviceName: String,
        codes: ReceiveChannel<String>,
        onProgress: (TvPairingProgress) -> Unit,
    ): TvPairingOutcome {
        val base = "http://${tv.hostPort}/"
        val self = withTimeoutOrNull(ACCOUNT_WAIT) { account() }
        val askParams = buildList {
            add(TvRemoteDiscoveryProtocol.PARAM_CLIENT to clientId)
            add(TvRemoteDiscoveryProtocol.PARAM_DEVICE to deviceName)
            if (self != null) {
                add(TvRemoteDiscoveryProtocol.PARAM_ACCOUNT_ID to self.id.toString())
                add(TvRemoteDiscoveryProtocol.PARAM_ACCOUNT_NAME to self.name)
            }
        }
        // 从发起那一下就算在内: 发起的回包丢了、还没回手机上就取消了, 电视上可能已经记下、整屏显示着配对码, 也要撤回 (撤回按发起方编号, 用不着请求编号)
        var ending: Ending? = null
        try {
            val (askStatus, asked) = get(base + TvRemoteDiscoveryProtocol.PATH_PAIR, *askParams.toTypedArray())
                ?: return TvPairingOutcome.Unreachable
            if (askStatus == HttpStatusCode.NotFound || askStatus == HttpStatusCode.MethodNotAllowed) {
                ending = Ending(TvPairingOutcome.Outdated, settled = true)
                return TvPairingOutcome.Outdated
            }
            if (asked == null) return TvPairingOutcome.Unreachable
            if (asked.string(TvRemoteDiscoveryProtocol.KEY_STATE) == TvRemoteDiscoveryProtocol.STATE_BUSY) {
                // 电视在跟别的设备配, 没记下这一台, 不用撤
                ending = Ending(TvPairingOutcome.Busy, settled = true)
                return TvPairingOutcome.Busy
            }
            val request = asked.string(TvRemoteDiscoveryProtocol.KEY_REQUEST) ?: return TvPairingOutcome.Unreachable
            logger.info { "Asked ${tv.hostPort} to show a pairing code" }

            ending = withTimeoutOrNull(PAIR_TIMEOUT) {
                coroutineScope {
                    val done = CompletableDeferred<Ending>()
                    val watching = launch { done.complete(watchRequest(base, request, onProgress)) }
                    val submitting = launch { done.complete(submitCodes(base, request, codes, onProgress)) }
                    done.await().also {
                        watching.cancel()
                        submitting.cancel()
                    }
                }
            } ?: Ending(TvPairingOutcome.Expired, settled = false)
            val outcome = ending.outcome
            logger.info { "Pairing with ${tv.hostPort} ended: ${outcome::class.simpleName}" }
            return outcome
        } finally {
            // 手机上取消了 (或手机这边等过了头、电视连不上了): 撤回, 电视上的配对码收起
            if (ending?.settled != true) {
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

    /** [pair] 的结局; [settled] = 电视那边已经有了结局 (不用撤回). */
    private class Ending(val outcome: TvPairingOutcome, val settled: Boolean)

    /** 每 [POLL_INTERVAL] 问一次 [request] 还在不在, 直到电视说有了结局, 或连着 [MAX_POLL_FAILURES] 次连不上. */
    private suspend fun watchRequest(base: String, request: String, onProgress: (TvPairingProgress) -> Unit): Ending {
        var failures = 0
        while (true) {
            val answer = get(base + TvRemoteDiscoveryProtocol.PATH_PAIR_RESULT, TvRemoteDiscoveryProtocol.PARAM_REQUEST to request)?.second
            if (answer == null) {
                // 一时没连上 (电视切换网络、刚好在忙) 接着问, 连着几次都不行才算连不上
                if (++failures >= MAX_POLL_FAILURES) return Ending(TvPairingOutcome.Unreachable, settled = false)
            } else {
                failures = 0
                endingOf(base, answer)?.let { return it }
                onProgress(TvPairingProgress.Waiting(away = answer.bool(TvRemoteDiscoveryProtocol.KEY_AWAY) == true))
            }
            delay(POLL_INTERVAL)
        }
    }

    /** 把 [codes] 里来的码一个一个交给电视, 直到电视说有了结局 (码对了也是结局). */
    private suspend fun submitCodes(
        base: String,
        request: String,
        codes: ReceiveChannel<String>,
        onProgress: (TvPairingProgress) -> Unit,
    ): Ending {
        for (code in codes) {
            while (true) {
                val answer = get(
                    base + TvRemoteDiscoveryProtocol.PATH_PAIR_CODE,
                    TvRemoteDiscoveryProtocol.PARAM_REQUEST to request,
                    TvRemoteDiscoveryProtocol.PARAM_CODE to code,
                )?.second
                when {
                    // 一时没连上: 接着交; 一直连不上由 watchRequest 收场
                    answer == null -> delay(POLL_INTERVAL)

                    answer.string(TvRemoteDiscoveryProtocol.KEY_STATE) == TvRemoteDiscoveryProtocol.STATE_WRONG -> {
                        onProgress(TvPairingProgress.WrongCode)
                        break
                    }

                    // 电视说已经配上了却没带 token (上一次交码的回包丢了、重交时请求已经结束): 等问结果那边带着 token 的
                    answer.string(TvRemoteDiscoveryProtocol.KEY_STATE) == TvPairingState.Allowed.code &&
                        answer.string(TvRemoteDiscoveryProtocol.KEY_TOKEN) == null -> awaitCancellation()

                    // 刚输错过, 电视这一会儿不收: 等完再交这一个
                    answer.string(TvRemoteDiscoveryProtocol.KEY_STATE) == TvRemoteDiscoveryProtocol.STATE_WAIT ->
                        delay((answer.long(TvRemoteDiscoveryProtocol.KEY_RETRY_AFTER) ?: RETRY_AFTER_FALLBACK).coerceIn(RETRY_AFTER_RANGE))

                    else -> endingOf(base, answer)?.let { return it } ?: break
                }
            }
        }
        awaitCancellation()
    }

    /** 电视回的 `state` 是结局时的 [Ending]; 还在等 (`waiting`) 为 null. */
    private fun endingOf(base: String, answer: JsonObject): Ending? =
        when (TvPairingState.ofCode(answer.string(TvRemoteDiscoveryProtocol.KEY_STATE))) {
            TvPairingState.Waiting -> null
            TvPairingState.Allowed -> {
                val token = answer.string(TvRemoteDiscoveryProtocol.KEY_TOKEN)
                Ending(if (token != null) TvPairingOutcome.Allowed("$base$token/") else TvPairingOutcome.Unreachable, settled = true)
            }

            TvPairingState.Denied -> Ending(TvPairingOutcome.Cancelled, settled = true)
            TvPairingState.Expired, TvPairingState.Unknown, null -> Ending(TvPairingOutcome.Expired, settled = true)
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
    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

    companion object {
        /** 广播里的 Izuko 转成 [NearbyTv]: 没有设备编号的不认; 地址取 TXT 里电视自己写的, 没写再用平台解析出来的. 同一编号只留一条. */
        fun nearbyTvsOf(services: List<LanServiceInfo>): List<NearbyTv> = services.mapNotNull { service ->
            val id = service.txt[TvRemoteDiscoveryProtocol.KEY_ID]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val ip = service.txt[TvRemoteDiscoveryProtocol.KEY_IP] ?: service.host ?: return@mapNotNull null
            val port = service.txt[TvRemoteDiscoveryProtocol.KEY_PORT]?.toIntOrNull() ?: service.port.takeIf { it > 0 } ?: return@mapNotNull null
            NearbyTv(
                id, service.txt[TvRemoteDiscoveryProtocol.KEY_NAME].orEmpty(), ip, port,
                syncOnly = service.txt[TvRemoteDiscoveryProtocol.KEY_KIND] == TvRemoteDiscoveryProtocol.KIND_SYNC,
            )
        }.distinctBy { it.id }.sortedBy { it.name.ifBlank { it.ip } }

        private const val HEX = "0123456789abcdef"
        private val BROWSE_WAIT = 2500.milliseconds
        private val SCAN_INTERVAL = 4.seconds
        private val POLL_INTERVAL = 1.seconds
        private val REQUEST_TIMEOUT = 4.seconds
        private val CANCEL_TIMEOUT = 2.seconds

        /** 手机这边最多等多久 (电视上发起后 5 分钟没配上就收起, 这里多留一点) */
        private val PAIR_TIMEOUT = 315.seconds

        /** 取这台设备登着的账号最多等多久 (刚启动时登录状态还没定下来); 等不到就不报 */
        private val ACCOUNT_WAIT = 3.seconds
        private const val RETRY_AFTER_FALLBACK = 1_000L
        private val RETRY_AFTER_RANGE = 100L..5_000L
        private const val MAX_POLL_FAILURES = 5
    }
}
