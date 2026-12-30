/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import io.ktor.http.decodeURLPart
import io.ktor.http.encodeURLParameter
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.domain.media.isFileContainerUnplayableOnThisPlatform
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation

/**
 * 配对的电视上下好的一份视频 ([TvDownloadedFile]) 对应的 [Media], 由 [TvDownloadsMediaSource] 给出, [TvDownloadsMediaResolver] 取到真正的地址。
 *
 * 播放地址是占位的 ([Ref]): 电视会换 IP, 口令也会变, 所以真正的地址起播时才向电视要。
 *
 * 各处对它的处理 (都是一行钩子):
 * - 自动选源: 有这一集就先播它 ([selectTvDownload]);
 * - 选源器: 哪一部哪一集电视记着, 不按标题与集号猜, 只看是不是这一集、这台放不放得了 ([exclusionOf]);
 * - 不记成这部番的来源: 手动选它不改偏好 (`DefaultMediaSelector.select`), 播起来也不记偏好源与播放线索
 *   (`ObserveWebMediaSourcePreferenceExtension` / `PlaybackLineageExtension`)、不交给一起看的房间 (`TogetherSourceHints`) ——
 *   它只在电视开着时才有, 记了会顶掉这台手机自己的来源。
 */
object TvDownloadedMedia {
    private const val SOURCE_ID_PREFIX = "izuko-tv:"
    private const val PLACEHOLDER = "https://izuko-tv.invalid/"

    /** 占位地址里的几项: 哪台电视 ([KnownTv.downloadsKey])、哪一部、哪一集、电视上那份下载的编号 */
    data class Ref(val tv: String, val subjectId: String, val episodeId: String, val fileId: String)

    fun sourceIdOf(tv: String): String = SOURCE_ID_PREFIX + tv

    fun isSource(mediaSourceId: String): Boolean = mediaSourceId.startsWith(SOURCE_ID_PREFIX)

    fun isFrom(media: Media): Boolean = isSource(media.mediaSourceId)

    fun refOf(media: Media): Ref? {
        val uri = (media.download as? ResourceLocation.HttpStreamingFile)?.uri?.takeIf { it.startsWith(PLACEHOLDER) } ?: return null
        val parts = uri.removePrefix(PLACEHOLDER).split('/')
        if (parts.size != 4) return null
        val (tv, subjectId, episodeId, fileId) = parts.map { it.decodeURLPart() }
        return Ref(tv, subjectId, episodeId, fileId)
    }

    fun create(tv: String, file: TvDownloadedFile, query: MediaFetchRequest): Media {
        val sourceId = sourceIdOf(tv)
        return DefaultMedia(
            mediaId = "$sourceId:${file.id}",
            mediaSourceId = sourceId,
            originalUrl = file.pageUrl,
            download = ResourceLocation.HttpStreamingFile(
                PLACEHOLDER + listOf(tv, query.subjectId, file.episodeId, file.id).joinToString("/") { it.encodeURLParameter() },
            ),
            originalTitle = titleOf(file),
            publishedTime = file.publishedTime,
            properties = file.properties.copy(subjectName = query.catalogSubjectName ?: query.subjectNameCN),
            // 集号照手机上这部的剧集表 (按剧集编号对), 表里没有的用电视下载时记的
            episodeRange = EpisodeRange.single(query.episodes.firstOrNull { it.episodeId == file.episodeId }?.sort ?: file.sort),
            location = MediaSourceLocation.Lan,
            kind = MediaSourceKind.WEB,
        )
    }

    /** 资源的标题, 末尾带上文件的扩展名: 这台设备放不放得了照它判断 (见 [isFileContainerUnplayableOnThisPlatform]) */
    private fun titleOf(file: TvDownloadedFile): String {
        val suffix = "." + file.extension
        return if (file.extension.isEmpty() || file.title.endsWith(suffix, ignoreCase = true)) file.title else file.title + suffix
    }

    /**
     * 这一集 [episode] (还不知道时为 null) 不能用 [media] ([isFrom]) 的原因, 能用时为 null。
     * 它在电视上已经挑过一遍, 字幕、字幕组这些设置不再筛它 (同本机的缓存)。
     */
    fun exclusionOf(media: Media, episode: EpisodeInfo?): MediaExclusionReason? = when {
        episode != null && refOf(media)?.episodeId != episode.episodeId.toString() -> MediaExclusionReason.EpisodeMismatch(media.episodeRange)
        media.isFileContainerUnplayableOnThisPlatform() -> MediaExclusionReason.UnsupportedByPlatformPlayer
        else -> null
    }
}
