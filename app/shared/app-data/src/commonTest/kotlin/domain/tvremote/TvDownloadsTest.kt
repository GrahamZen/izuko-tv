/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.domain.media.resolver.EpisodeMetadata
import me.him188.ani.app.domain.media.resolver.HttpStreamingMediaDataProvider
import me.him188.ani.app.domain.media.resolver.MediaResolutionException
import me.him188.ani.app.domain.media.resolver.ResolutionFailures
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaProperties
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.FileSize
import me.him188.ani.utils.io.SystemPaths
import me.him188.ani.utils.io.createTempDirectory
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.resolve
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 配对的电视当数据源: 列出下好的 ([TvDownloadsMediaSource])、起播时取地址 ([TvDownloadsMediaResolver])、选源时怎么看它 ([TvDownloadedMedia]) */
class TvDownloadsTest {
    private val dir = SystemPaths.createTempDirectory("tv-downloads-test")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun cleanup() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        dir.deleteRecursively()
    }

    private val token = "abcd2345ef"
    private var files = listOf(file("a+b", episodeId = "102", sort = 27, extension = "mkv"))
    private val asked = mutableListOf<String?>()

    private fun file(id: String, episodeId: String, sort: Int, title: String = "Show 02 1080P", extension: String = "mp4") = TvDownloadedFile(
        id = id, episodeId = episodeId, sort = EpisodeSort(sort), title = title, path = "v/$id/video.$extension", extension = extension,
        properties = MediaProperties(null, null, emptyList(), "1080P", "Group", FileSize.Unspecified, null),
        subtitles = listOf(TvDownloadedSubtitle("s/$id/0/0.ass", label = "CHS"), TvDownloadedSubtitle("https://example.com/1.srt")),
    )

    private fun console(engine: MockEngine = tv()) = TvRemoteConsole("http://192.168.1.5:41894/$token/", HttpClient(engine) { install(HttpTimeout) })

    private fun tv() = MockEngine { request ->
        // 有一阵没来往时先问一句在不在
        if (request.url.encodedPath == "/${TvRemoteDiscoveryProtocol.PATH_WHOAMI}") return@MockEngine respond("{}")
        assertEquals("/$token/${TvDownloads.PATH}", request.url.encodedPath)
        asked += (request.body as FormDataContent).formData[TvDownloads.FIELD_SUBJECT]
        respond(TvDownloads.json.encodeToString(TvDownloads.serializer(), TvDownloads("filekey", files)))
    }

    private val query = MediaFetchRequest(
        subjectId = "12",
        episodeId = "101",
        subjectNames = listOf("Example Series"),
        episodeSort = EpisodeSort(1),
        episodeName = "",
        episodes = listOf(
            MediaFetchRequest.Episode("101", EpisodeSort(1), null, ""),
            MediaFetchRequest.Episode("102", EpisodeSort(2), null, ""),
        ),
        catalogSubjectName = "Example Series",
    )

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(20_000) { block() } }

    private suspend fun fetch(console: TvRemoteConsole? = console()): List<Media> =
        TvDownloadsMediaSource("tv1", "Living Room") { console }.fetch(query).results.toList().map { it.media }

    private suspend fun resolve(media: Media, console: TvRemoteConsole?) =
        TvDownloadsMediaResolver { tv -> console.takeIf { tv == "tv1" } }.resolve(media, EpisodeMetadata("", null, EpisodeSort(1)))

    @Test
    fun `every downloaded episode of the subject is a file on the home network`() = test {
        val media = fetch().single()
        assertEquals(listOf<String?>("12"), asked)
        assertEquals("izuko-tv:tv1:a+b", media.mediaId)
        assertEquals(MediaSourceLocation.Lan, media.location)
        assertEquals("Example Series", media.properties.subjectName)
        // 集号照手机上的剧集表
        assertEquals(EpisodeRange.single(EpisodeSort(2)), media.episodeRange)
        // 放不放得了照标题末尾的扩展名判断
        assertEquals("Show 02 1080P.mkv", media.originalTitle)
        assertEquals(TvDownloadedMedia.Ref("tv1", "12", "102", "a+b"), TvDownloadedMedia.refOf(media))
        assertTrue(TvDownloadedMedia.isFrom(media))
    }

    @Test
    fun `a title that already ends with the extension is kept`() = test {
        files = listOf(file("a", "101", 1, title = "Show 01.MKV", extension = "mkv"))
        assertEquals("Show 01.MKV", fetch().single().originalTitle)
    }

    @Test
    fun `an unreachable TV fails the query and an old one just has nothing`() = test {
        assertFailsWith<IOException> { fetch(console(MockEngine { throw IOException("connect failed") })) }
        assertFailsWith<IOException> { fetch(console(MockEngine { respond("", HttpStatusCode.InternalServerError) })) }
        assertFailsWith<IOException> { fetch(console(MockEngine { respond("<html></html>") })) }
        assertFailsWith<IOException> { fetch(console = null) }
        assertEquals(emptyList(), fetch(console(MockEngine { respond("", HttpStatusCode.NotFound) })))
    }

    @Test
    fun `a TV that was unreachable a moment ago is not asked again until it answers`() = test {
        var online = false
        var requests = 0
        val console = console(
            MockEngine {
                requests++
                if (!online) throw IOException("connect failed")
                respond(TvDownloads.json.encodeToString(TvDownloads.serializer(), TvDownloads("filekey", files)))
            },
        )
        assertFailsWith<IOException> { fetch(console) }
        val before = requests
        online = true
        assertFailsWith<IOException> { fetch(console) }
        assertEquals(before, requests)
        // 应用在前台时一直在问它的状态, 回了话就接着用
        console.appState()
        assertEquals(1, fetch(console).size)
    }

    @Test
    fun `the player gets an address without the console token`() = test {
        val media = fetch().single()
        val console = console()
        val data = assertIs<HttpStreamingMediaDataProvider>(resolve(media, console))
        assertEquals("http://192.168.1.5:41894/filekey/v/a+b/video.mkv", data.uri)
        assertEquals(
            listOf("http://192.168.1.5:41894/filekey/s/a+b/0/0.ass", "https://example.com/1.srt"),
            data.extraFiles.subtitles.map { it.uri },
        )
        assertFalse(token in media.download.uri || token in data.uri)
        // 电视换了 IP, 找回来以后同一条照样能播
        console.moveTo("http://192.168.1.9:41894/$token/")
        assertEquals("http://192.168.1.9:41894/filekey/v/a+b/video.mkv", assertIs<HttpStreamingMediaDataProvider>(resolve(media, console)).uri)
    }

    @Test
    fun `a file deleted on the TV or a TV that went away cannot be played`() = test {
        val media = fetch().single()
        val unreachable = console(MockEngine { throw IOException("connect failed") })
        assertEquals(ResolutionFailures.NETWORK_ERROR, assertFailsWith<MediaResolutionException> { resolve(media, unreachable) }.reason)
        assertEquals(ResolutionFailures.NO_MATCHING_RESOURCE, assertFailsWith<MediaResolutionException> { resolve(media, null) }.reason)
        files = emptyList()
        assertEquals(ResolutionFailures.NO_MATCHING_RESOURCE, assertFailsWith<MediaResolutionException> { resolve(media, console()) }.reason)
    }

    @Test
    fun `only the episode it was downloaded for can use it`() = test {
        val media = fetch().single()
        assertNull(TvDownloadedMedia.exclusionOf(media, EpisodeInfo(102, type = null, sort = EpisodeSort(2))))
        // 集号一样, 不是同一集 (特别篇的 02)
        assertIs<MediaExclusionReason.EpisodeMismatch>(TvDownloadedMedia.exclusionOf(media, EpisodeInfo(202, type = null, sort = EpisodeSort(2))))
    }

    @Test
    fun `each paired TV is a source and devices that only sync are not`() = test {
        val link = TvRemoteLink(
            dir.resolve("target.json"), dir.resolve("known.json"), dir.resolve("prefs.json"), scope,
            self = { null },
            newClient = { HttpClient(MockEngine { respond("", HttpStatusCode.NotFound) }) { install(HttpTimeout) } },
        )
        assertEquals(emptyList(), link.downloadSources().first())
        link.addSyncOnly("http://192.168.1.7:41895/$token/", "Tablet", "tablet")
        link.connect("http://192.168.1.6:41894/$token/", "Bedroom")
        link.connect("http://192.168.1.5:41894/$token/", "Living Room")
        val sources = link.downloadSources().first { it.isNotEmpty() }
        assertEquals(listOf("Living Room", "Bedroom"), sources.map { it.source.info.displayName })
        assertEquals("izuko-tv:192.168.1.5:41894", sources.first().mediaSourceId)
        assertEquals("http://192.168.1.5:41894/$token/", link.downloadsConsole("192.168.1.5:41894")?.root)
        assertNull(link.downloadsConsole("tablet"))
    }
}
