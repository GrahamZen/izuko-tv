/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.foundation

import io.ktor.client.HttpClientConfig
import me.him188.ani.utils.ktor.ScopedHttpClient
import me.him188.ani.utils.ktor.engineHttp1Only
import me.him188.ani.utils.ktor.engineHttp1OnlyTakesEffect

/**
 * 同时发出的请求各占一条连接 (只用 HTTP/1.1, 见 [engineHttp1Only]). 给按连接限速的下载用 (缓存的分段下载):
 * 网盘下载节点支持 HTTP/2, 共享的 client 会把同时下的几段挤进一条连接, 开几路都只有一条连接的速度.
 *
 * 只作用于带这个特性借出的 client; 共享的默认 client 照旧多路复用.
 * iOS 上不起作用 (见 [engineHttp1OnlyTakesEffect]), 要各占一条连接得每路一个 client, 见 [separateConnectionLanes].
 */
val SeparateConnectionsFeature = ScopedHttpClientFeatureKey<Boolean>("SeparateConnections")

data object SeparateConnectionsFeatureHandler : ScopedHttpClientFeatureHandler<Boolean>(SeparateConnectionsFeature) {
    override fun applyToConfig(config: HttpClientConfig<*>, value: Boolean) {
        if (value) config.engineHttp1Only()
    }
}

/**
 * 缓存分段下载每路用的 client (见 KtorHttpDownloader 的 `segmentClient`), 配置同 [SeparateConnectionsFeature] 的 client.
 * 只用 HTTP/1.1 管用时一个 client 的各段已经各占一条连接, 返回 `null` (都用那一个);
 * 不管用时 (iOS 的 NSURLSession) 每路借一个独立的 client, 各自一个会话、一条连接 (同播放的本机代理 ParallelRangePlayback 的通道).
 * 「每个主机的并发上限」在 iOS 上不起作用, 拿它给每路一个不同的值, 在 client 池里各落一格.
 */
fun HttpClientProvider.separateConnectionLanes(): ((lane: Int) -> ScopedHttpClient)? =
    if (engineHttp1OnlyTakesEffect) {
        null
    } else {
        { lane -> get(maxRequestsPerHost = SEPARATE_CONNECTION_LANE_KEY_BASE + lane, separateConnections = true) }
    }

/** [separateConnectionLanes] 的「每个主机的并发上限」从这里起编号, 与播放代理的通道 (4096 起) 错开. */
private const val SEPARATE_CONNECTION_LANE_KEY_BASE = 12288
