/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.ktor

import io.ktor.client.plugins.api.createClientPlugin
import kotlin.concurrent.Volatile

/**
 * 发往局域网的请求先过的一道门: 安卓 17 起系统默认拦着应用连局域网 (「本地网络」权限), 局域网里的媒体库 (Emby / Jellyfin、WebDAV)、
 * 连电视都要它; 第一次要连时向用户要 (安卓的实现见 application 的 AndroidLocalNetworkAccess, 安卓应用启动时装上 [gate])。
 * 没装 (别的平台) 时什么都不做。门的结果不改请求: 被拒了照常发, 系统拦下、请求失败, 由各处原来的「连不上」处理。
 */
object LocalNetworkGate {
    @Volatile
    var gate: (suspend () -> Boolean)? = null
}

/** 装在 [createDefaultHttpClient] 与网盘的客户端上: 发往局域网 ([isLocalNetworkHost]) 的请求先过 [LocalNetworkGate.gate] */
val LocalNetworkGatePlugin = createClientPlugin("LocalNetworkGate") {
    onRequest { request, _ ->
        val gate = LocalNetworkGate.gate ?: return@onRequest
        if (isLocalNetworkHost(request.url.host)) gate()
    }
}

/**
 * [host] 在局域网里: 私有 IPv4 (10/8、172.16/12、192.168/16)、链路本地 (169.254/16、IPv6 fe80::/10)、IPv6 唯一本地 (fc00::/7)、
 * `.local` 与不带点的主机名 (如 `nas`, 由局域网里的 DNS 解析)。本机 (localhost、127/8、::1) 不算: 系统不拦。
 */
fun isLocalNetworkHost(host: String): Boolean {
    val h = host.trim().removePrefix("[").removeSuffix("]").lowercase()
    if (h.isEmpty() || h == "localhost") return false
    if (':' in h) {
        // IPv6
        if (h == "::1") return false
        val first = h.substringBefore(':').toIntOrNull(16) ?: return false
        return first and 0xFE00 == 0xFC00 || first and 0xFFC0 == 0xFE80
    }
    val parts = h.split('.')
    if (parts.size == 4 && parts.all { p -> p.toIntOrNull()?.let { it in 0..255 } == true }) {
        val (a, b) = parts.map { it.toInt() }
        return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254)
    }
    return h.endsWith(".local") || '.' !in h
}
