/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import kotlin.coroutines.cancellation.CancellationException

/**
 * iPhone 原生常驻条那张图的地址: 那一集的剧照, 没有就整部的背景图 (同动作面板那张卡), 再没有用 [rememberTouchPhoneArtworkFallback];
 * 要打码的作品不给图 (原生那边画占位)。
 */
@Composable
internal fun rememberTouchPhoneNowPlayingArtwork(nowPlaying: TouchPhoneNowPlaying): String? {
    val tmdb = remember { GlobalKoin.get<TmdbImageService>() }
    val stillUrl = rememberTvPlayingEpisodeStill(nowPlaying.subjectId, nowPlaying.episodeId)
    val fallback = rememberTouchPhoneArtworkFallback(nowPlaying.subjectId, nowPlaying.posterUrl)
    if (rememberNsfwPolicy().obscuresOwned(nowPlaying.subjectId)) return null
    return stillUrl ?: tmdb.peekBackdropUrl(nowPlaying.subjectId) ?: fallback
}

/**
 * 常驻条那张图在剧照与内存里的背景图都没有时用什么。翻到更早的播放记录多半是这样: 这次打开后没进过那部, 条目信息与背景图都不在内存里,
 * 剧照查不了。依次: 背景图的持久缓存、对应表 (按条目 id 查, 不按名字搜), 都没有用海报 [posterUrl] (空 = 没有)。
 * 查完之前是 null (先空着, 不闪一下海报再换成背景图); 换了一部先回到 null, 不留上一部的图。
 */
@Composable
internal fun rememberTouchPhoneArtworkFallback(subjectId: Int, posterUrl: String): String? {
    val tmdb = remember { GlobalKoin.get<TmdbImageService>() }
    val fallback by produceState<String?>(null, subjectId, posterUrl) {
        value = null
        val backdrop = try {
            tmdb.peekCachedBackdropUrl(subjectId) ?: run {
                tmdb.prefetchBackdropFromMap(subjectId)
                tmdb.peekBackdropUrl(subjectId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 对应表那一步要走网络, 没取到就用海报
            null
        }
        value = backdrop ?: posterUrl.ifBlank { null }
    }
    return fallback
}
