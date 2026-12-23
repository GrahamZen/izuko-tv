/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.engine

import me.him188.ani.app.domain.media.DisguisedContainerException
import me.him188.ani.app.domain.media.DisguisedContainers
import me.him188.ani.app.domain.media.avPlayerCannotOpen
import me.him188.ani.app.domain.media.range.MediaFormat
import me.him188.ani.app.domain.media.resolver.UnsupportedMediaException
import me.him188.ani.app.platform.PlaybackRequestHints
import me.him188.ani.datasources.api.Media
import me.him188.ani.utils.httpdownloader.DownloadOptions
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.openani.mediamp.source.UriMediaData

/**
 * 缓存网盘视频时认出名不副实的文件: 写着 `.mp4`, 里面是 iOS 的播放器放不了的 MKV (见 [DisguisedContainers]), 原样下完也不能离线看.
 *
 * 建下载时本来就要探一次范围, 顺便多要开头几个字节来认 ([DownloadOptions.acceptHead]), 不多发请求.
 * 只管解析器给了并发提示的 (网盘的), 同播放时的判断 (见 ParallelRangePlayback).
 *
 * @param enabled 只有 iOS 要认, 别的平台的播放器都能放
 */
internal class CacheContainerCheck(private val enabled: Boolean) {
    /**
     * 用 [attempt] 建缓存 (里面解析地址、开始下载). 认出名不副实时记下来再建一次: 解析器改取转码流, 转码后颜色会错的报不支持.
     * @throws UnsupportedMediaException 没有转码流可换, 拿到的还是原文件
     */
    suspend fun <R> create(media: Media, attempt: suspend (Head) -> R): R {
        repeat(if (media.mediaId in DisguisedContainers) 1 else 2) {
            try {
                return attempt(Head())
            } catch (e: DisguisedContainerException) {
                logger.info { "Not caching the original file of ${media.mediaId}: ${e.message}" }
                DisguisedContainers.mark(media.mediaId)
            }
        }
        throw UnsupportedMediaException(media)
    }

    /** 建一次下载时看文件的开头. */
    inner class Head {
        private var refused: MediaFormat? = null

        /** 给 [DownloadOptions.acceptHead]; 请求头是 [headers] 的不用认时为 null */
        fun acceptorFor(headers: Map<String, String>): ((ByteArray) -> Boolean)? {
            if (!enabled || PlaybackRequestHints.connectionsOf(headers) == null) return null
            return { head ->
                val format = MediaFormat.sniff(head, url = "", upstreamType = null)
                refused = format.takeIf { avPlayerCannotOpen(".${it.extension}") }
                refused == null
            }
        }

        /** 下载没建成时调用: 是因为 [acceptorFor] 不要这个文件就抛 [DisguisedContainerException] */
        fun throwIfRefused() {
            refused?.let { throw DisguisedContainerException(it.mimeType) }
        }
    }

    /**
     * 用 [resolve] 给下到一半的缓存换新地址, 原来的请求头是 [oldHeaders]. 下的是转码流、换来的却是原文件时 (应用重启过, [DisguisedContainers] 只在内存里)
     * 记下来再解析一次: 两者大小不同, 拿原文件的地址接不上.
     */
    suspend fun refresh(mediaId: String, oldHeaders: Map<String, String>, resolve: suspend () -> UriMediaData?): UriMediaData? {
        val fresh = resolve() ?: return null
        if (!enabled || !isTranscoded(oldHeaders) || isTranscoded(fresh.headers)) return fresh
        DisguisedContainers.mark(mediaId)
        return resolve()
    }

    private fun isTranscoded(headers: Map<String, String>) = PlaybackRequestHints.PARALLEL_DOWNLOAD_HEADER in headers

    private companion object {
        private val logger = logger<CacheContainerCheck>()
    }
}
