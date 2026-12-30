/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.MediaProperties
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * 电视上某一部下好的视频 (`POST api/phone/library`, 电视那边见 ui-tv 的 RemotePhoneLibrary): 手机把它们当数据源用
 * ([TvDownloadsMediaSource]), 见 docs/contributing/code/tv-remote.md「从电视播下好的文件」。
 *
 * @property key 取文件用的口令: 文件在 `http://IP:端口/<key>/` 下 ([TvDownloadedFile.path] 接在后面)。它只能取下好的视频与字幕;
 *   播放地址会进日志、能被用户复制出去, 所以里面不放控制台的 token。
 */
@Serializable
data class TvDownloads(
    val key: String,
    val files: List<TvDownloadedFile>,
) {
    companion object {
        const val PATH = "api/phone/library"
        const val FIELD_SUBJECT = "subject"

        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }
}

/**
 * @property id 电视上这份下载的编号
 * @property episodeId 哪一集 (Bangumi 剧集编号), [sort] 是下载时记的集号
 * @property title 资源原来的标题
 * @property pageUrl 资源原来的网页, 不是网页的为空
 * @property path 文件的地址, 相对 [TvDownloads.key] 那一段; 末尾带着文件名, 播放器与 [extension] 照它认容器
 */
@Serializable
data class TvDownloadedFile(
    val id: String,
    val episodeId: String,
    val sort: EpisodeSort,
    val title: String,
    val path: String,
    val extension: String,
    val properties: MediaProperties,
    val publishedTime: Long = 0,
    val pageUrl: String = "",
    val subtitles: List<TvDownloadedSubtitle> = emptyList(),
)

/** @property url 电视上的字幕文件是相对地址 (同 [TvDownloadedFile.path]), 网上的是完整地址 */
@Serializable
data class TvDownloadedSubtitle(
    val url: String,
    val mimeType: String? = null,
    val language: String? = null,
    val label: String? = null,
)

/**
 * 问这台电视 [subjectId] 下好了哪些。电视上的 Izuko 没有这个接口时为 null。
 *
 * @throws IOException 连不上, 或电视答不上来
 */
internal suspend fun TvRemoteConsole.downloadsOf(subjectId: String, timeout: Duration): TvDownloads? {
    // 出错时里面会重试一次; 多留半秒, 到点没回的由里面记成连不上
    val (status, body) = withTimeoutOrNull(timeout + 500.milliseconds) {
        postForStatus(TvDownloads.PATH, TvDownloads.FIELD_SUBJECT to subjectId, timeout = timeout)
    } ?: throw IOException("The TV at $host is unreachable")
    if (status == HttpStatusCode.NotFound.value) return null
    if (body == null) throw IOException("The TV at $host answered $status")
    return try {
        TvDownloads.json.decodeFromString(TvDownloads.serializer(), body)
    } catch (e: SerializationException) {
        throw IOException("The TV at $host gave an unreadable answer", e)
    }
}

/** 电视给的地址 [path] ([TvDownloadedFile.path] / [TvDownloadedSubtitle.url]) 的完整地址; 控制台的 token 不在里面 */
internal fun TvRemoteConsole.downloadUrl(key: String, path: String): String =
    if (path.startsWith("http://") || path.startsWith("https://")) path
    else root.trimEnd('/').substringBeforeLast('/') + "/" + key + "/" + path
