/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import android.annotation.SuppressLint
import android.content.Context
import android.os.PowerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.isFinished
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.tvremote.TvDownloadedFile
import me.him188.ani.app.domain.tvremote.TvDownloadedSubtitle
import me.him188.ani.app.domain.tvremote.TvDownloads
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.foundation.lan.LanHttpResponse
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.koin.mp.KoinPlatform
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/**
 * 配对的手机把这台电视当数据源 (手机那边见 app-data 的 TvDownloadsMediaSource, 设计见 docs/contributing/code/tv-remote.md「从电视播下好的文件」):
 * [list] 告诉它某一部下好了哪些, [serve] 把文件与旁边的外挂字幕原样发过去, 不解码、不转码。
 *
 * 只给下完的、文件还在的; 没下完的、盘没接上的不列。[serve] 走 [me.him188.ani.app.ui.foundation.lan.LanFileAccess], 只认这里列得出来的文件。
 */
internal class RemotePhoneLibrary(
    /** 正在发的时候别让电视睡 (见 [streamAwake]) */
    private val holdAwake: (block: () -> Unit) -> Unit = { it() },
    private val caches: () -> List<MediaCache> = { KoinPlatform.getKoin().get<MediaDownloadManager>().downloads.value.map { it.cache } },
) {
    private class Shared(val cache: MediaCache, val file: File, val media: CachedMedia)

    /** 编号 → 列出来过的文件. 播放器一集要很多次, 不必每次都去问下载引擎 */
    private val shared = ConcurrentHashMap<String, Shared>()

    /** [TvDownloads.PATH]. [key] 见 [TvDownloads.key] */
    fun list(key: String, request: LanHttpRequest): JsonObject {
        val subjectId = request.formFields()[TvDownloads.FIELD_SUBJECT].orEmpty()
        val files = runBlocking {
            caches().filter { it.metadata.subjectId == subjectId }.map { async { sharedOf(it) } }.awaitAll()
        }.filterNotNull()
        return TvDownloads.json.encodeToJsonElement(TvDownloads.serializer(), TvDownloads(key, files.map(::describe))).jsonObject
    }

    /** `v/<编号>/<文件名>` 是视频, `s/<编号>/<序号>/<文件名>` 是它的第几条外挂字幕; 文件名只给播放器认类型用 */
    fun serve(request: LanHttpRequest): LanHttpResponse {
        val parts = request.path.split('/')
        val target = parts.getOrNull(1)?.let(::find)
        return when {
            target == null -> LanHttpResponse.status(404, "Not Found")
            parts[0] == VIDEO -> awake(RemoteFileStream.serve(target.file, request))
            parts[0] == SUBTITLE -> parts.getOrNull(2)?.toIntOrNull()
                ?.let { target.media.extraFiles.subtitles.getOrNull(it)?.uri }
                ?.let(::localFileOf)
                ?.takeIf { it.isFile && it.length() <= MAX_SUBTITLE_BYTES }
                ?.let { LanHttpResponse.bytes(it.readBytes(), "application/octet-stream") }
                ?: LanHttpResponse.status(404, "Not Found")

            else -> LanHttpResponse.status(404, "Not Found")
        }
    }

    private fun awake(response: LanHttpResponse) = LanHttpResponse(
        response.status, response.reason, response.contentType, response.contentLength, response.extraHeaders, response.cacheControl,
    ) { out -> holdAwake { response.writeBody(out) } }

    private fun find(id: String): Shared? {
        shared[id]?.let { if (!it.cache.isDeleted.value && it.file.isFile) return it }
        return caches().firstOrNull { it.cacheId == id }?.let { runBlocking { sharedOf(it) } }
    }

    private suspend fun sharedOf(cache: MediaCache): Shared? {
        val id = cache.cacheId
        val found = try {
            if (cache.isDeleted.value || cache.isLocationUnavailable) null
            else withTimeoutOrNull(READ_TIMEOUT) {
                if (!cache.isFinished()) return@withTimeoutOrNull null
                val media = cache.getCachedMedia()
                val file = (media.download as? ResourceLocation.LocalFile)?.let { File(it.filePath) }
                // 没合并成一个文件的 m3u8 只是一份分片清单, 发过去放不了
                if (file == null || !file.isFile || file.extension.equals("m3u8", ignoreCase = true)) null else Shared(cache, file, media)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Cannot share the download $id with a phone" }
            null
        }
        if (found == null) shared.remove(id) else shared[id] = found
        return found
    }

    private fun describe(shared: Shared): TvDownloadedFile {
        val cache = shared.cache
        val origin = cache.origin
        val id = cache.cacheId
        return TvDownloadedFile(
            id = id,
            episodeId = cache.metadata.episodeId,
            sort = cache.metadata.episodeSort,
            title = origin.originalTitle,
            path = listOf(VIDEO, id, shared.file.name).joinToString("/", transform = ::encode),
            extension = shared.file.extension,
            properties = shared.media.properties.copy(size = shared.file.length().bytes),
            publishedTime = origin.publishedTime,
            pageUrl = origin.originalUrl.takeIf(::isHttp).orEmpty(),
            subtitles = shared.media.extraFiles.subtitles.mapIndexedNotNull { i, s ->
                val url = if (isHttp(s.uri)) s.uri else {
                    val file = localFileOf(s.uri)?.takeIf { it.isFile } ?: return@mapIndexedNotNull null
                    listOf(SUBTITLE, id, i.toString(), file.name).joinToString("/", transform = ::encode)
                }
                TvDownloadedSubtitle(url, s.mimeType, s.language, s.label)
            },
        )
    }

    private fun isHttp(url: String) = url.startsWith("http://") || url.startsWith("https://")

    private fun localFileOf(uri: String): File? =
        if (uri.startsWith("file:")) File(uri.removePrefix("file://").removePrefix("file:")) else null

    private fun encode(part: String): String = URLEncoder.encode(part, "UTF-8").replace("+", "%20")

    companion object {
        private const val VIDEO = "v"
        private const val SUBTITLE = "s"

        /** 再大就不是字幕了 */
        private const val MAX_SUBTITLE_BYTES = 8L shl 20

        /** 问一份下载在不在、文件在哪最多等这么久: 手机打开一集时在等 */
        private val READ_TIMEOUT = 1.seconds

        private val logger = logger<RemotePhoneLibrary>()

        /**
         * 手机在看时电视多半没人碰, 过一阵就自己休眠: 有文件在发时不让 CPU 睡。手机暂停着不读的连接由服务关掉
         * (见 LanHttpServer 的 isStreaming), 锁跟着放。
         */
        @SuppressLint("WakelockTimeout")
        fun streamAwake(context: Context): (block: () -> Unit) -> Unit {
            val lock = context.applicationContext.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "izuko:phone-library")
            return { block ->
                lock.acquire()
                try {
                    block()
                } finally {
                    lock.release()
                }
            }
        }
    }
}
