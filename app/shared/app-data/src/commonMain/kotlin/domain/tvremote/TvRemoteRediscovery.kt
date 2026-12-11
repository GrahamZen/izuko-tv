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
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import me.him188.ani.app.data.repository.user.SettingsBackupFromDevice
import me.him188.ani.app.platform.LanServiceBrowseCallback
import me.him188.ani.app.platform.LanServiceInfo
import me.him188.ani.app.platform.PlatformLanServiceBrowser
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.coroutines.resume
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * 电视与手机之间「电视换了 IP 也找得回来」的约定 (电视那边见 ui-tv 的 TvRemoteDiscovery, 手机这边见 [TvRemoteRediscovery]):
 * 电视在局域网里广播 [SERVICE_TYPE], TXT 里写设备编号 [KEY_ID]、此刻的 IP [KEY_IP] 与端口 [KEY_PORT];
 * 控制台另有一个不带 token 的身份查询 [PATH_WHOAMI], 回 `{"app": "izuko", "id": 编号}`。两处都不带 token。
 */
object TvRemoteDiscoveryProtocol {
    const val SERVICE_TYPE = "_izuko._tcp"
    const val PATH_WHOAMI = "izuko-whoami"
    const val KEY_APP = "app"
    const val APP = "izuko"
    const val KEY_ID = "id"
    const val KEY_IP = "ip"
    const val KEY_PORT = "port"
}

/**
 * 手机记着的电视连不上了 (多半是电视换了 IP: 路由器按 DHCP 重新分配), 在局域网里找回它 ([find]); 找到了由 [TvRemoteLink] 原地改地址。
 * 控制台的端口与 token 都不变 (见 ui-tv 的 TvRemoteControl), 只有 IP 会变, 所以找的是「同一个端口、同一个 token、新的 IP」:
 *
 * 1. 局域网广播 ([PlatformLanServiceBrowser], 平台给得出时): 找 [BROWSE_WAIT], 设备编号对得上的 (不知道编号时是所有 Izuko) 按 TXT 里的地址验;
 * 2. 没找到再扫旧 IP 所在的那一段 (同一个 /24, 换 IP 多半还在这一段里): 每个地址先问身份 ([TvRemoteDiscoveryProtocol.PATH_WHOAMI], 不带 token),
 *    编号对得上才验; 同时问 [SCAN_PARALLELISM] 个, 每个最多等 [WHOAMI_TIMEOUT]。
 *
 * 「验」= 拿原来的 token 在新地址上读一次播放状态, 读得到才算: token 只发给已经认出是这台电视 (或至少是 Izuko) 的地址。
 * 找之前先在原地址上验一次: 只是一时没连上 (断了一下、电视刚醒) 时它还在原处, 回原地址, 不扫。
 */
object TvRemoteRediscovery {
    private val logger = logger("TvRemoteRediscovery")

    /**
     * 在局域网里找 [oldRoot] 那台电视 (设备编号 [tvId], 不知道时 null), 找到了回它的新地址 (同一个端口、token), 找不到回 null。
     * [browser] 是平台的局域网广播查找, 没有时只扫网段。
     */
    suspend fun find(oldRoot: String, tvId: String?, client: HttpClient, browser: PlatformLanServiceBrowser?): String? {
        val hostPort = SettingsBackupFromDevice.hostOf(oldRoot)
        val oldIp = hostPort.substringBeforeLast(':')
        val port = hostPort.substringAfterLast(':').toIntOrNull() ?: return null
        val tokenPath = oldRoot.substringAfter("://").substringAfter('/', "")
        fun rootAt(ip: String, port: Int) = "http://$ip:$port/$tokenPath"

        // 先看原地址: 刚才只是一时没连上 (断了一下、电视刚醒) 时还在原处, 不用找
        if (verify(oldRoot, client)) return oldRoot

        if (browser != null) {
            val services = browse(browser)
            val candidates = services
                .filter { service -> service.txt[TvRemoteDiscoveryProtocol.KEY_ID]?.let { tvId == null || it == tvId } == true }
                .flatMap { service ->
                    val servicePort = service.txt[TvRemoteDiscoveryProtocol.KEY_PORT]?.toIntOrNull() ?: service.port.takeIf { it > 0 } ?: port
                    listOfNotNull(service.txt[TvRemoteDiscoveryProtocol.KEY_IP], service.host).map { rootAt(it, servicePort) }
                }
                .distinct()
            logger.info { "LAN advertising: ${services.size} Izuko service(s), ${candidates.size} candidate address(es) for this TV" }
            for (candidate in candidates) {
                if (verify(candidate, client)) return candidate
            }
        }

        val prefix = ipv4Prefix(oldIp) ?: run {
            logger.info { "Not scanning: $oldIp is not an IPv4 address" }
            return null
        }
        logger.info { "Scanning $prefix.0/24 port $port for the TV" }
        return coroutineScope {
            val result = CompletableDeferred<String?>()
            val permits = Semaphore(SCAN_PARALLELISM)
            val jobs = (1..254).map { "$prefix.$it" }.filter { it != oldIp }.map { ip ->
                launch {
                    permits.withPermit {
                        if (result.isCompleted) return@withPermit
                        val id = whoami("$ip:$port", client, WHOAMI_TIMEOUT) ?: return@withPermit
                        if (tvId != null && id != tvId) return@withPermit
                        val candidate = rootAt(ip, port)
                        if (verify(candidate, client)) result.complete(candidate)
                    }
                }
            }
            val allDone = launch {
                jobs.joinAll()
                result.complete(null)
            }
            // 找到了就不用再问别的地址
            result.await().also {
                jobs.forEach { job -> job.cancel() }
                allDone.cancel()
            }
        }
    }

    /**
     * 问 [hostPort] (`IP:端口`) 上的控制台是不是 Izuko、设备编号是什么 (不带 token); 不是 Izuko (或旧版电视没有这个接口)、连不上时 null。
     */
    suspend fun whoami(hostPort: String, client: HttpClient, timeout: Duration = WHOAMI_TIMEOUT): String? = try {
        withTimeoutOrNull(timeout) {
            val response = client.get("http://$hostPort/${TvRemoteDiscoveryProtocol.PATH_WHOAMI}") {
                expectSuccess = false
                header(HttpHeaders.Connection, "close")
                timeout {
                    requestTimeoutMillis = timeout.inWholeMilliseconds
                    connectTimeoutMillis = timeout.inWholeMilliseconds
                }
            }
            if (!response.status.isSuccess()) return@withTimeoutOrNull null
            val json = runCatching { Json.parseToJsonElement(response.bodyAsText()).jsonObject }.getOrNull() ?: return@withTimeoutOrNull null
            val app = (json[TvRemoteDiscoveryProtocol.KEY_APP] as? JsonPrimitive)?.contentOrNull
            (json[TvRemoteDiscoveryProtocol.KEY_ID] as? JsonPrimitive)?.contentOrNull?.takeIf { app == TvRemoteDiscoveryProtocol.APP && it.isNotEmpty() }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** 拿 [root] 里的 token 读一次播放状态, 读得到 = 就是这台电视 (这个 token 只有它认)。 */
    private suspend fun verify(root: String, client: HttpClient): Boolean {
        val ok = TvRemoteConsole(root, client).player(previous = null) != null
        logger.info { "Checking ${SettingsBackupFromDevice.hostOf(root)}: ${if (ok) "it is the TV" else "no"}" }
        return ok
    }

    /** 局域网广播里的 Izuko, 找 [BROWSE_WAIT]。 */
    private suspend fun browse(browser: PlatformLanServiceBrowser): List<LanServiceInfo> = suspendCancellableCoroutine { continuation ->
        browser.browse(
            TvRemoteDiscoveryProtocol.SERVICE_TYPE,
            BROWSE_WAIT.inWholeMilliseconds,
            object : LanServiceBrowseCallback {
                override fun onFinished(services: List<LanServiceInfo>) {
                    if (continuation.isActive) continuation.resume(services)
                }
            },
        )
    }

    /** `a.b.c.d` 的前三段 (只认 IPv4); 不是 IPv4 时 null。 */
    internal fun ipv4Prefix(ip: String): String? {
        val parts = ip.split('.')
        if (parts.size != 4 || parts.any { it.toIntOrNull()?.let { n -> n in 0..255 } != true }) return null
        return parts.take(3).joinToString(".")
    }

    private val BROWSE_WAIT = 2500.milliseconds
    private val WHOAMI_TIMEOUT = 1.seconds
    private const val SCAN_PARALLELISM = 48
}
