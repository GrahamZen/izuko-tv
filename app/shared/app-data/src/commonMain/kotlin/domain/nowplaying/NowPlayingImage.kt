/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.nowplaying

import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.domain.foundation.HttpClientProvider
import me.him188.ani.app.domain.foundation.get
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private val logger = logger("NowPlayingImage")

/**
 * 系统「正在播放」控件 (iOS 的控制中心与锁屏、安卓的媒体通知) 上那张图: 经应用的网络客户端取 (TMDB、Bangumi 的图照应用配的线路走),
 * 至多等 [timeout]; 取不到 (连不上、不是 2xx、超时) 时 null。遥控电视 (TvRemoteNowPlayingCard) 与本机播放 (iOS 的 IosLocalNowPlaying) 共用。
 */
suspend fun fetchNowPlayingImage(url: String, timeout: Duration = NOW_PLAYING_IMAGE_TIMEOUT): ByteArray? = try {
    withTimeoutOrNull(timeout) {
        GlobalKoin.get<HttpClientProvider>().get().use {
            val response = get(url)
            if (response.status.isSuccess()) response.readRawBytes() else null
        }
    }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    logger.info { "Now playing image not loaded: ${e.message}" }
    null
}

private val NOW_PLAYING_IMAGE_TIMEOUT = 15.seconds
