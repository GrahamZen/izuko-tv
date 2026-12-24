/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.download.DownloadEpisodeOption
import me.him188.ani.app.tools.Progress
import me.him188.ani.app.tools.toProgress
import me.him188.ani.app.ui.download.components.DownloadItem
import me.him188.ani.app.ui.download.components.DownloadStatus
import me.him188.ani.app.ui.download.subject.DownloadRequestUiState
import me.him188.ani.app.ui.download.subject.EpisodeDownloadItem
import me.him188.ani.app.ui.download.subject.SubjectDownloadListItem
import me.him188.ani.app.ui.download.subject.SubjectDownloadsUiState
import me.him188.ani.app.ui.episode.share.MediaShareData
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.FileSize
import me.him188.ani.datasources.api.topic.FileSize.Companion.megaBytes
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.httpdownloader.DownloadRejection

class TvRemoteDownloadsTest {
    private val media = createTestDefaultMedia(
        mediaId = "pack",
        mediaSourceId = "a",
        originalUrl = "https://example.com/pack",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:1"),
        originalTitle = "Pack 01-12",
        publishedTime = 123,
        properties = createTestMediaProperties(alliance = "group", resolution = "1080P", subtitleLanguageIds = listOf("CHS")),
        episodeRange = EpisodeRange.range(1, 12),
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.BitTorrent,
    )

    private val running = DownloadItem(
        subjectId = 1,
        episodeId = 11,
        id = "cache-1",
        sort = EpisodeSort(1),
        subjectName = "Show",
        displayName = "First",
        creationTime = 1000,
        stats = DownloadItem.Stats(downloadSpeed = 3.megaBytes, progress = 0.25f.toProgress(), totalSize = 400.megaBytes),
        status = DownloadStatus.IN_PROGRESS,
        mediaSourceId = "a",
        originMediaId = "pack",
        engineKey = null,
        subjectCollectionType = UnifiedCollectionType.DOING,
        waitingForPlayback = true,
        problem = DownloadItem.Problem(DownloadItem.Problem.Kind.entries.first(), 77),
    )

    private val fresh = running.copy(
        id = "cache-2",
        episodeId = 12,
        sort = EpisodeSort("SP"),
        creationTime = null,
        stats = DownloadItem.Stats(downloadSpeed = FileSize.Unspecified, progress = Progress.Unspecified, totalSize = FileSize.Unspecified),
        status = DownloadStatus.entries.last(),
        mediaSourceId = null,
        originMediaId = null,
        waitingForPlayback = false,
        problem = null,
    )

    private val state = SubjectDownloadsUiState(
        title = "Show",
        items = listOf(
            SubjectDownloadListItem.Download(running),
            SubjectDownloadListItem.Episode(
                EpisodeDownloadItem(13, EpisodeSort("2.5"), "Two and half", UnifiedCollectionType.DONE, hasPublished = true, originalTitle = "Original"),
            ),
            SubjectDownloadListItem.Download(fresh),
        ),
        downloads = listOf(running, fresh),
        totalEpisodes = 12,
        episodesLoading = false,
        downloadsLoading = false,
        request = DownloadRequestUiState(setOf(13), busy = true, canCancel = true, awaitingTorrentService = true),
    )

    /** 电视写出去再在手机上读回来 (中间过一遍字符串, 同局域网上传的那样) */
    private fun roundTrip(dialog: TvRemoteDownloads.Dialog? = null): TvRemoteDownloads {
        val text = TvRemoteDownloadsCodec.encode(TvRemoteDownloads(state, mapOf("a" to "Source A"), failedOperations = 2, dialog)).toString()
        return TvRemoteDownloadsCodec.decode(Json.parseToJsonElement(text).jsonObject)
    }

    @Test
    fun `downloads come back as the same page state`() {
        val back = roundTrip()
        assertEquals(state, back.state)
        assertEquals(mapOf("a" to "Source A"), back.sourceNames)
        assertEquals(2, back.failedOperations)
        assertNull(back.dialog)
    }

    @Test
    fun `loading and failed flags come back`() {
        val loading = SubjectDownloadsUiState(downloadsFailed = true)
        val text = TvRemoteDownloadsCodec.encode(TvRemoteDownloads(loading, emptyMap(), 0, null)).toString()
        assertEquals(loading, TvRemoteDownloadsCodec.decode(Json.parseToJsonElement(text).jsonObject).state)
    }

    @Test
    fun `each step of adding a download comes back`() {
        assertEquals(TvRemoteDownloads.Dialog.Picking(13), roundTrip(TvRemoteDownloads.Dialog.Picking(13)).dialog)

        val options = listOf(
            DownloadEpisodeOption(13, EpisodeSort(1), "First", DownloadEpisodeOption.Availability.AVAILABLE, "Pack 01-12", isCurrent = true),
            DownloadEpisodeOption(14, EpisodeSort(2), "Second", DownloadEpisodeOption.Availability.ALREADY_DOWNLOADED, null, isCurrent = false),
        )
        val episodes = assertIs<TvRemoteDownloads.Dialog.Episodes>(roundTrip(TvRemoteDownloads.Dialog.Episodes(13, media, options)).dialog)
        assertEquals(13, episodes.episodeId)
        assertEquals(media, episodes.chosen)
        assertEquals(options, episodes.options)

        val failed = assertIs<TvRemoteDownloads.Dialog.Failed>(roundTrip(TvRemoteDownloads.Dialog.Failed(DownloadRejection.REGION_DENIED, unsupported = false)).dialog)
        assertEquals(DownloadRejection.REGION_DENIED, failed.rejection)
        assertEquals(false, failed.unsupported)
    }

    @Test
    fun `picker carries the request next to the candidates`() {
        val request = MediaFetchRequest(
            subjectId = "1",
            episodeId = "13",
            subjectNames = listOf("Show", "Other name"),
            episodeSort = EpisodeSort(2),
            episodeName = "Second",
        )
        val sources = TvRemoteSourcesCodec.encode(emptyList(), selected = null, sources = emptyList(), fullSearch = null)
        val text = TvRemoteDownloadsCodec.encodePicker(sources, request).toString()
        assertEquals(request, TvRemoteDownloadsCodec.decodePicker(Json.parseToJsonElement(text).jsonObject).request)
        assertNull(TvRemoteDownloadsCodec.decodePicker(TvRemoteDownloadsCodec.encodePicker(sources, null)).request)
    }

    @Test
    fun `the page says it is on the TV and shows a retry while the TV is unreachable`() {
        val loading = tvDownloadsUiState(null, TvRemoteDownloadsClient.Status.LOADING, "TV")
        assertEquals("TV", loading.title)
        assertTrue(loading.episodesLoading && !loading.episodesFailed)

        val unreachable = tvDownloadsUiState(null, TvRemoteDownloadsClient.Status.UNREACHABLE, "TV")
        assertTrue(unreachable.episodesFailed && !unreachable.episodesLoading && !unreachable.downloadsLoading)

        val stale = tvDownloadsUiState(state, TvRemoteDownloadsClient.Status.UNREACHABLE, "TV")
        assertEquals("TV · Show", stale.title)
        assertEquals(state.items, stale.items)
        assertTrue(stale.episodesFailed)
    }

    @Test
    fun `share links are the selected candidate and the address being played`() {
        fun tvState(selectedId: String, download: ResourceLocation?) = tvShareDataOf(
            Json.parseToJsonElement(
                buildJsonObject {
                    put("selectedId", selectedId)
                    encodeShareDownload(download)?.let { put(KEY_DOWNLOAD, it) }
                    putJsonArray("groups") {
                        for (id in listOf("a", "b")) addJsonObject {
                            putJsonArray("items") {
                                addJsonObject {
                                    put("id", id)
                                    put("url", "https://example.com/$id")
                                }
                            }
                        }
                    }
                }.toString(),
            ).jsonObject,
        )

        val magnet = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:1")
        assertEquals(MediaShareData("https://example.com/b", magnet), tvState("b", magnet))
        val stream = ResourceLocation.HttpStreamingFile("https://example.com/a.m3u8")
        assertEquals(stream, tvState("a", stream).download)
        // 只有在电视上才打得开的不给
        assertNull(tvState("a", ResourceLocation.LocalFile("/storage/emulated/0/a.mkv")).download)
        assertNull(tvState("a", ResourceLocation.HttpStreamingFile("http://127.0.0.1:8080/a")).download)
        assertNull(tvState("a", ResourceLocation.HttpStreamingFile("http://localhost:8080/a")).download)
        // 选中的不在列表里 (被排除的) 只少来源网页; 什么都没选
        assertEquals(MediaShareData(null, magnet), tvState("gone", magnet))
        assertEquals(MediaShareData(null, null), tvShareDataOf(JsonObject(emptyMap())))
        // 认不出的写法 (更新的电视) 只少这一条
        assertNull(tvShareDataOf(JsonObject(mapOf(KEY_DOWNLOAD to JsonPrimitive("?")))).download)
    }
}
