/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.foundation

import io.ktor.client.request.HttpRequestBuilder
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.takeFrom
import me.him188.ani.app.platform.DevSwitches

/**
 * 把应用发的请求转给电脑上的假服务器 ([DevSwitches.fakeServer], 默认空 = 不转): 假服务器照原样替应用去取, 只改要造的那几处
 * (作品的开播日期、分集、站上有没有资源、站点拒绝访问等), 应用这边从联网到通知都走真的.
 *
 * 路径与参数不变, 原来的协议与域名写在 [ORIGIN_HEADER] 里. 在 [DebugNetworkHooks] 里面一层 (最后一步), 那里拦截与记下的仍是原地址.
 * 播放器、WebView 与 BT 服务自己发的请求不经这里; 本机与局域网的地址不转.
 */
object DebugFakeServer {
    /** 原来的协议与域名, 如 `https://api.bgm.tv` */
    const val ORIGIN_HEADER = "X-Izuko-Origin"

    internal suspend fun <T> send(request: HttpRequestBuilder, execute: suspend (HttpRequestBuilder) -> T): T {
        val server = DevSwitches.fakeServer.value
        if (server.isEmpty() || !goesThrough(request.url)) return execute(request)
        val original = request.url.build()
        val target = Url(server)
        request.url.protocol = target.protocol
        request.url.host = target.host
        request.url.port = target.port
        request.headers[ORIGIN_HEADER] = originOf(original)
        return try {
            execute(request)
        } finally {
            // 外层 (跳转、重试、日志) 照原地址接着办
            request.url.takeFrom(original)
            request.headers.remove(ORIGIN_HEADER)
        }
    }

    internal fun goesThrough(url: URLBuilder): Boolean =
        (url.protocol == URLProtocol.HTTP || url.protocol == URLProtocol.HTTPS) && !isLocal(url.host)

    private fun isLocal(host: String): Boolean = host == "localhost" || LOCAL_ADDRESS.matches(host)

    private fun originOf(url: Url): String = buildString {
        append(url.protocol.name).append("://").append(url.host)
        if (url.port != url.protocol.defaultPort) append(':').append(url.port)
    }

    private val LOCAL_ADDRESS = Regex("""(127|10)(\.\d+){3}|192\.168(\.\d+){2}|172\.(1[6-9]|2\d|3[01])(\.\d+){2}|\[?::1]?""")
}
