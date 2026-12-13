/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import android.content.Context
import android.content.SharedPreferences
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.him188.ani.app.domain.tvremote.TvRemoteDiscoveryProtocol
import me.him188.ani.app.ui.foundation.lan.LanHttpResponse
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import java.util.UUID

/**
 * 让手机在局域网里找到这台设备: 第一次连接时列出来 (配对见 RemotePairing), 换了 IP 之后找回 (手机那边见 app-data 的 TvRemoteRediscovery); 设计见 docs/contributing/code/tv-rediscovery.md:
 *
 * - 设备编号 ([tvId]): 第一次起控制台时生成, 存在控制台那一份 SharedPreferences 里; 「重置地址」不换它 (换的只是 token)。
 *   同一台电视上的正式包与测试包各有各的 (各自的端口、各自的存储)。
 * - 身份查询 ([TvRemoteDiscoveryProtocol.PATH_WHOAMI], 不带 token): 只回「是 Izuko」与编号。手机扫网段时先问它, 编号对得上才拿 token 去验,
 *   token 不发给别的设备。
 * - 局域网广播 (mDNS / DNS-SD, 服务类型 [TvRemoteDiscoveryProtocol.SERVICE_TYPE]): TXT 里写编号、名字、此刻的 IP 与端口, 不写 token。
 *   控制台起来、拿到 IP 时登记 ([advertise]), IP 或端口变了重新登记, 控制台停下时撤掉 ([withdraw])。
 */
internal object TvRemoteDiscovery {
    private val logger = logger("TvRemoteDiscovery")

    private const val KEY_TV_ID = "tv_id"

    private var nsd: NsdManager? = null
    private var listener: NsdManager.RegistrationListener? = null

    /** 此刻登记着的 (IP, 端口); null = 没登记。 */
    private var advertised: Pair<String, Int>? = null

    /** 这台电视 (这个包) 的设备编号, 没有就生成一个存下。 */
    fun tvId(prefs: SharedPreferences): String =
        prefs.getString(KEY_TV_ID, null) ?: UUID.randomUUID().toString().replace("-", "").also {
            prefs.edit().putString(KEY_TV_ID, it).apply()
        }

    /** 身份查询的回答: `{"app": "izuko", "id": 编号}`。 */
    fun whoami(id: String): LanHttpResponse = LanHttpResponse.bytes(
        buildJsonObject {
            put(TvRemoteDiscoveryProtocol.KEY_APP, TvRemoteDiscoveryProtocol.APP)
            put(TvRemoteDiscoveryProtocol.KEY_ID, id)
        }.toString().toByteArray(),
        "application/json; charset=utf-8",
    )

    /** 在局域网里登记 (或按新的 [host] / [port] 重新登记); [host] 为 null (没连局域网) 时撤掉。 */
    @Synchronized
    fun advertise(context: Context, id: String, host: String?, port: Int) {
        if (host == null) {
            withdraw()
            return
        }
        if (advertised == host to port) return
        withdraw()
        val manager = nsd ?: (context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager).also { nsd = it }
        val info = NsdServiceInfo().apply {
            serviceName = "Izuko-${id.take(6)}"
            serviceType = TvRemoteDiscoveryProtocol.SERVICE_TYPE
            this.port = port
            setAttribute(TvRemoteDiscoveryProtocol.KEY_ID, id)
            setAttribute(TvRemoteDiscoveryProtocol.KEY_NAME, RemotePhonePlayback.deviceName(context))
            setAttribute(TvRemoteDiscoveryProtocol.KEY_IP, host)
            setAttribute(TvRemoteDiscoveryProtocol.KEY_PORT, port.toString())
        }
        val newListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                logger.info { "Advertising ${serviceInfo.serviceName} on the LAN at $host:$port" }
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                logger.info { "LAN advertising failed: $errorCode" }
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        try {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, newListener)
            listener = newListener
            advertised = host to port
        } catch (e: Exception) {
            logger.info { "LAN advertising failed: ${e::class.simpleName}: ${e.message}" }
        }
    }

    /** 撤掉局域网里的登记。 */
    @Synchronized
    fun withdraw() {
        val current = listener ?: return
        listener = null
        advertised = null
        runCatching { nsd?.unregisterService(current) }
    }
}
