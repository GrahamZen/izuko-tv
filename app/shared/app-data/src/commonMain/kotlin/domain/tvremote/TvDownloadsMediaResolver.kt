/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.io.IOException
import me.him188.ani.app.domain.media.player.data.MediaDataProvider
import me.him188.ani.app.domain.media.resolver.EpisodeMetadata
import me.him188.ani.app.domain.media.resolver.HttpStreamingMediaDataProvider
import me.him188.ani.app.domain.media.resolver.MediaResolutionException
import me.him188.ani.app.domain.media.resolver.MediaResolver
import me.him188.ani.app.domain.media.resolver.ResolutionFailures
import me.him188.ani.app.domain.media.resolver.UnsupportedMediaException
import me.him188.ani.app.domain.media.resolver.toMediampMediaExtraFiles
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaExtraFiles
import me.him188.ani.datasources.api.Subtitle
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.time.Duration.Companion.seconds

/**
 * 播放配对的电视上下好的视频 ([TvDownloadedMedia]): 起播时向电视要这份文件的地址, 连同旁边的外挂字幕交给播放器。
 * 电视换了 IP ([TvRemoteLink] 找回来后 [TvRemoteConsole.root] 就是新的)、换了口令都照此刻的取。
 * 查询会话按条目复用, 切集时电视可能已经关了: 刚试过连不上的 ([TvDownloadsMediaSource.JUST_FAILED]) 直接算网络错误, 换别的源。
 *
 * 必须排在 HttpStreamingMediaResolver 前面, 后者会接下所有 `ResourceLocation.HttpStreamingFile`。
 */
class TvDownloadsMediaResolver(
    private val console: (tv: String) -> TvRemoteConsole?,
) : MediaResolver {
    constructor(link: TvRemoteLink) : this(link::downloadsConsole)

    override fun supports(media: Media): Boolean = TvDownloadedMedia.refOf(media) != null

    override suspend fun resolve(media: Media, episode: EpisodeMetadata): MediaDataProvider<*> {
        val ref = TvDownloadedMedia.refOf(media) ?: throw UnsupportedMediaException(media)
        val console = console(ref.tv) ?: throw MediaResolutionException(ResolutionFailures.NO_MATCHING_RESOURCE)
        val downloads = try {
            if (console.recentlyUnreachable(TvDownloadsMediaSource.JUST_FAILED)) throw IOException("The TV at ${console.host} was unreachable a moment ago")
            console.downloadsOf(ref.subjectId, RESOLVE_TIMEOUT)
        } catch (e: IOException) {
            logger.warn { "Cannot play ${media.mediaId} from the TV: ${e.message}" }
            throw MediaResolutionException(ResolutionFailures.NETWORK_ERROR, e)
        }
        // 查出来之后在电视上删掉了
        val file = downloads?.files?.firstOrNull { it.id == ref.fileId } ?: throw MediaResolutionException(ResolutionFailures.NO_MATCHING_RESOURCE)
        return HttpStreamingMediaDataProvider(
            uri = console.downloadUrl(downloads.key, file.path),
            originalTitle = media.originalTitle,
            extraFiles = MediaExtraFiles(
                file.subtitles.map { Subtitle(console.downloadUrl(downloads.key, it.url), it.mimeType, it.language, it.label) },
            ).toMediampMediaExtraFiles(),
        )
    }

    private companion object {
        private val logger = logger<TvDownloadsMediaResolver>()
        private val RESOLVE_TIMEOUT = 5.seconds
    }
}
