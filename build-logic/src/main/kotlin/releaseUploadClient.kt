/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout

/**
 * 传 release 附件用的客户端. GitHub 收完一个几十 MB 的包之后可能十几秒才回应, OkHttp 默认只等 10 秒就算超时,
 * 这里放宽到 [RELEASE_UPLOAD_SOCKET_TIMEOUT_MILLIS].
 */
internal fun releaseUploadClient(): HttpClient = HttpClient(OkHttp) {
    expectSuccess = true
    install(HttpTimeout) {
        socketTimeoutMillis = RELEASE_UPLOAD_SOCKET_TIMEOUT_MILLIS
    }
}

private const val RELEASE_UPLOAD_SOCKET_TIMEOUT_MILLIS = 5 * 60 * 1000L
