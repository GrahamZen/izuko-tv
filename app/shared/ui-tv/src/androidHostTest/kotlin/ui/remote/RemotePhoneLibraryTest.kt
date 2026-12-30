/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.TestMediaCache
import me.him188.ani.app.domain.tvremote.TvDownloadedFile
import me.him188.ani.app.domain.tvremote.TvDownloads
import me.him188.ani.app.ui.foundation.lan.LanFileAccess
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.foundation.lan.LanHttpResponse
import me.him188.ani.app.ui.foundation.lan.LanHttpServer
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.MediaExtraFiles
import me.him188.ani.datasources.api.MediaProperties
import me.him188.ani.datasources.api.Subtitle
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.datasources.api.topic.ResourceLocation
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 手机从电视播下好的文件 ([RemotePhoneLibrary]): 列哪些、取文件的地址认什么 */
class RemotePhoneLibraryTest {
    private val dir = File.createTempFile("phone-library", "").let { File(it.path + "-dir").apply { mkdirs() } }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val caches = mutableListOf<TestMediaCache>()
    private var awake = 0
    private var held = 0
    private val library = RemotePhoneLibrary(
        holdAwake = { block ->
            awake++
            held++
            try {
                block()
            } finally {
                awake--
            }
        },
        caches = { caches },
    )
    private val server = LanHttpServer(
        handler = { LanHttpResponse.bytes("console".toByteArray(), "text/plain") },
        token = "consoletoken",
        files = LanFileAccess("filekey", library::serve),
    ).also { s -> scope.launch { s.serve() } }

    @AfterTest
    fun tearDown() {
        server.close()
        scope.cancel()
        dir.deleteRecursively()
    }

    private val video = ByteArray(300_000) { (it % 251).toByte() }

    private fun add(
        name: String,
        subjectId: String = "12",
        episodeId: String = "101",
        state: MediaCacheState = MediaCacheState.COMPLETED,
        exists: Boolean = true,
        subtitles: List<Subtitle> = emptyList(),
    ): TestMediaCache {
        val file = File(dir, name)
        if (exists) file.writeBytes(video)
        val origin = DefaultMedia(
            mediaId = "origin-$name",
            mediaSourceId = "source",
            originalUrl = "https://example.com/$name",
            download = ResourceLocation.HttpStreamingFile("https://example.com/$name"),
            originalTitle = "Title $name",
            publishedTime = 5,
            properties = MediaProperties(null, null, listOf("CHS"), "1080P", "Group", 1.bytes, null),
            episodeRange = EpisodeRange.single(EpisodeSort(1)),
            location = MediaSourceLocation.Online,
            kind = MediaSourceKind.WEB,
        )
        val cache = TestMediaCache(
            CachedMedia(origin, "local", ResourceLocation.LocalFile(file.absolutePath), extraFiles = MediaExtraFiles(subtitles)),
            MediaCacheMetadata(
                subjectId = subjectId, episodeId = episodeId, subjectNames = listOf("Example+Series"), episodeSort = EpisodeSort(1), episodeName = "",
            ),
        )
        cache.state.value = state
        caches += cache
        return cache
    }

    private fun list(subjectId: String = "12"): List<TvDownloadedFile> {
        val json: JsonObject = library.list("filekey", LanHttpRequest("POST", TvDownloads.PATH, "", "subject=$subjectId".toByteArray()))
        val downloads = TvDownloads.json.decodeFromJsonElement(TvDownloads.serializer(), json)
        assertEquals("filekey", downloads.key)
        return downloads.files
    }

    private class Got(val code: Int, val type: String?, val body: ByteArray)

    private fun get(path: String, range: String? = null, method: String = "GET", prefix: String = "filekey"): Got {
        val c = URL("http://127.0.0.1:${server.port}/$prefix/$path").openConnection() as HttpURLConnection
        c.requestMethod = method
        if (range != null) c.setRequestProperty("Range", range)
        val code = c.responseCode
        val body = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
        return Got(code, c.contentType, body).also { c.disconnect() }
    }

    @Test
    fun `only finished files of the subject that are still there are listed`() {
        add("a 1.mkv")
        add("other.mkv", subjectId = "13")
        add("half.mkv", episodeId = "102", state = MediaCacheState.IN_PROGRESS)
        add("gone.mkv", episodeId = "103", exists = false)
        add("segments.m3u8", episodeId = "104")
        add("deleted.mkv", episodeId = "105").isDeleted.value = true
        val file = list().single()
        assertEquals("101", file.episodeId)
        assertEquals("Title a 1.mkv", file.title)
        assertEquals("mkv", file.extension)
        assertEquals("https://example.com/a 1.mkv", file.pageUrl)
        assertEquals(video.size.toLong(), file.properties.size.inBytes)
        assertEquals("1080P", file.properties.resolution)
    }

    @Test
    fun `a listed file is sent in ranges and keeps the TV awake while it is sent`() {
        add("a 1.mkv")
        val path = list().single().path
        assertContentEquals(video, get(path).body)
        val part = get(path, range = "bytes=1000-1999")
        assertEquals(206, part.code)
        assertEquals("video/x-matroska", part.type)
        assertContentEquals(video.copyOfRange(1000, 2000), part.body)
        assertEquals(200, get(path, method = "HEAD").code)
        assertEquals(2, held)
        assertEquals(0, awake)
    }

    @Test
    fun `the file key opens nothing but listed files and subtitles`() {
        add("a 1.mkv")
        val path = list().single().path
        assertEquals(404, get(path, prefix = "wrongkey").code)
        assertEquals(404, get("api/player").code)
        assertEquals(404, get("v/unknown/a.mkv").code)
        assertEquals(404, get(path.replaceFirst("v/", "x/")).code)
        assertEquals(404, get("").code)
        assertEquals("console", get("api/player", prefix = "consoletoken").body.decodeToString())
    }

    @Test
    fun `a file that was never listed is looked up and one deleted later is refused`() {
        val cache = add("a 1.mkv")
        val path = list().single().path
        // 电视重启过: 没列过也找得到
        val fresh = RemotePhoneLibrary(caches = { caches })
        val request = LanHttpRequest("GET", "v/${cache.cacheId}/a 1.mkv", "", ByteArray(0))
        assertEquals(200, fresh.serve(request).status)
        assertEquals(200, get(path).code)
        cache.isDeleted.value = true
        assertEquals(404, get(path).code)
        assertTrue(list().isEmpty())
    }

    @Test
    fun `subtitles next to the file are sent and online ones keep their address`() {
        val sub = File(dir, "0.ass").apply { writeText("[Script Info]") }
        add(
            "a.mp4",
            subtitles = listOf(
                Subtitle("https://example.com/1.srt"),
                Subtitle("file://${sub.absolutePath}", mimeType = "text/x-ssa", language = "zh", label = "CHS"),
                Subtitle("file://${dir.absolutePath}/missing.ass"),
            ),
        )
        val (online, local) = list().single().subtitles.also { assertEquals(2, it.size) }
        assertEquals("https://example.com/1.srt", online.url)
        assertEquals("CHS", local.label)
        assertEquals("text/x-ssa", local.mimeType)
        assertEquals("[Script Info]", get(local.url).body.decodeToString())
    }
}
