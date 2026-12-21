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
import me.him188.ani.utils.ktor.engineHttp1Only

/**
 * 同时发出的请求各占一条连接 (只用 HTTP/1.1, 见 [engineHttp1Only]). 给按连接限速的下载用 (缓存的分段下载):
 * 网盘下载节点支持 HTTP/2, 共享的 client 会把同时下的几段挤进一条连接, 开几路都只有一条连接的速度.
 *
 * 只作用于带这个特性借出的 client; 共享的默认 client 照旧多路复用.
 */
val SeparateConnectionsFeature = ScopedHttpClientFeatureKey<Boolean>("SeparateConnections")

data object SeparateConnectionsFeatureHandler : ScopedHttpClientFeatureHandler<Boolean>(SeparateConnectionsFeature) {
    override fun applyToConfig(config: HttpClientConfig<*>, value: Boolean) {
        if (value) config.engineHttp1Only()
    }
}
