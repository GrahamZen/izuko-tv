/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.httpdownloader

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.TypeConverters
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlin.jvm.JvmInline

/**
 * Interface for downloading HTTP media files, including HLS (m3u8) streams and regular media files (.mp4, .mkv, etc.).
 *
 * This interface handles:
 * - Management of multiple concurrent downloads
 * - Progress reporting via Flow for all downloads
 * - Pause/resume/cancel functionality for individual downloads
 * - Support for both HLS streams and regular media files using HTTP range requests
 */
interface HttpDownloader : AutoCloseable {
    /**
     * Flow of progress updates for all downloads.
     */
    val progressFlow: Flow<DownloadProgress>

    /**
     * Gets a flow of progress updates for a specific download.
     */
    fun getProgressFlow(downloadId: DownloadId): Flow<DownloadProgress>

    /**
     * Flow that emits the entire list of known download states.
     * These states remain until removed internally (e.g. upon close).
     */
    val downloadStatesFlow: Flow<List<DownloadState>>

    /**
     * 所有任务一共收到了多少字节, 含正在下的分段里已经收到的 (同 [DownloadProgress.downloadedBytes]), 算总下载速度用.
     */
    val receivedBytesFlow: Flow<Long>
        get() = downloadStatesFlow.map { list -> list.sumOf { it.downloadedBytes } }

    /**
     * Initialize this downloader. Should be called before starting downloads.
     *
     * This may load any persisted download states, but does NOT resume downloads.
     * You may need to call [resume] for each download [getActiveDownloadIds] to resume them.
     */
    suspend fun init()

    /**
     * Starts a new download and returns its initial download state.
     *
     * @param parentDirectory absolute path
     */
    suspend fun download(
        url: String,
        options: DownloadOptions = DownloadOptions(),
    ): DownloadId

    /**
     * Starts a new download with a specific ID.
     *
     * @return initial download state if the download job is newly created,
     *  or the snapshot state of the download job if job with [downloadId] already exists.
     */
    suspend fun downloadWithId(
        downloadId: DownloadId,
        url: String,
        options: DownloadOptions = DownloadOptions(),
    ): DownloadState?

    /**
     * Resumes a previously paused or failed download by ID.
     */
    suspend fun resume(downloadId: DownloadId): Boolean

    /**
     * Gets all currently active download IDs.
     */
    suspend fun getActiveDownloadIds(): List<DownloadId>

    /**
     * Pauses a specific download.
     */
    suspend fun pause(downloadId: DownloadId): Boolean

    /**
     * Pauses all active downloads.
     */
    suspend fun pauseAll(): List<DownloadId>

    /**
     * Cancels a specific download.
     */
    suspend fun cancel(downloadId: DownloadId): Boolean

    /**
     * Cancels all active downloads.
     */
    suspend fun cancelAll()

    /**
     * Removes a download, including any cached files owned by the downloader.
     */
    suspend fun remove(downloadId: DownloadId): Boolean

    /**
     * [downloadId] 那一条建任务时 ([downloadWithId] 返回 `null`) 视频地址那边明确拒绝的原因 (见 [DownloadRejection]); 不是被拒的、没有这一条为 `null`.
     * 只在内存里 (不进持久化的 [DownloadState]), [remove] 时一起清掉.
     */
    suspend fun creationRejectionOf(downloadId: DownloadId): DownloadRejection? = null

    /**
     * Gets the current state of a download by ID.
     */
    suspend fun getState(downloadId: DownloadId): DownloadState?

    /**
     * Gets states of all known downloads.
     */
    suspend fun getAllStates(): List<DownloadState>

    /**
     * 任务的文件已经被搬到 [location] 位置 (见 [DownloadState.location]), 改记下的位置. 任务正在下载或已经不在时不改, 返回 false.
     */
    suspend fun relocate(downloadId: DownloadId, location: String?): Boolean = false

    /**
     * Closes and releases all resources used by this downloader.
     */
    override fun close()
}

@JvmInline
@Serializable
value class DownloadId(val value: String) {
    override fun toString(): String = value
}

@Serializable
enum class DownloadErrorCode {
    NO_MEDIA_LIST,
    UNEXPECTED_ERROR,
}

@Serializable
data class DownloadError(
    val code: DownloadErrorCode,
    val technicalMessage: String? = null,
)

@Serializable
data class DownloadProgress(
    val downloadId: DownloadId,
    val url: String,
    val mediaType: MediaType,
    val totalSegments: Int,
    val downloadedSegments: Int,
    /**
     * 已经收到的字节: 下完的分段加上正在下的分段里已经到了的 (后者只在内存里, [DownloadState.downloadedBytes] 只算下完的).
     * 一段要下很久时 (网盘按连接限速) 进度与速度也能跟着动.
     */
    val downloadedBytes: Long,
    val totalBytes: Long, // -1 for unknown
    val status: DownloadStatus,
    val error: DownloadError? = null,
    /**
     * 分片或密钥下载最近一次失败的重试信息. 只在内存中保留, 分片成功或任务停止后为 `null`.
     */
    val lastSegmentFailure: SegmentFailure? = null,
)

@Serializable
data class SegmentFailure(
    /**
     * 失败的分片序号, 下载 HLS 密钥失败时为 `null`.
     */
    val segmentIndex: Int?,
    val attempt: Int,
    val maxAttempts: Int,
    val message: String,
    val timestampMillis: Long,
)

@Serializable
enum class DownloadStatus {
    INITIALIZING,
    DOWNLOADING,
    MERGING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELED
}

@Entity(
    tableName = "http_cache_download_state",
    primaryKeys = ["downloadId"],
    indices = [
        Index(value = ["downloadId"], unique = true),
    ],
)
@Serializable // saved in data store
data class DownloadState(
    @field:TypeConverters(DownloadIdConverter::class)
    val downloadId: DownloadId,
    val url: String,
    @ColumnInfo("path")
    @SerialName("outputPath")
    val relativeOutputPath: String,
    @field:TypeConverters(SegmentInfoListConverter::class)
    val segments: List<SegmentInfo>,
    val totalSegments: Int,
    val downloadedBytes: Long,
    val timestamp: Long,
    @field:TypeConverters(DownloadStatusConverter::class)
    val status: DownloadStatus,
    @Embedded(prefix = "error_")
    val error: DownloadError? = null,
    @SerialName("segmentCacheDir")
    @ColumnInfo("segmentDir")
    val relativeSegmentCacheDir: String,
    @field:TypeConverters(StringMapConverter::class)
    val requestHeaders: Map<String, String>,
    val mediaType: MediaType,
    /**
     * 文件放在哪个位置 (缓存可以放在外接盘上), [relativeOutputPath] 与 [relativeSegmentCacheDir] 相对那个位置的根目录.
     * `null` = 下载器的默认根目录 (数据库版本 29 之前的任务都在这里).
     */
    val location: String? = null,
)

@Serializable
enum class MediaType {
    M3U8, MP4, MKV;

    /**
     * The file extension for the output file of this media type.
     *
     * M3U8 segments are remuxed into a single MP4 file.
     */
    val outputFileExtension: String
        get() = when (this) {
            M3U8 -> ".mp4"
            MP4 -> ".mp4"
            MKV -> ".mkv"
        }
}

@Serializable
data class SegmentInfo(
    val index: Int,
    val url: String,
    val isDownloaded: Boolean,
    val byteSize: Long = -1,
    val durationSeconds: Float? = null,
    val title: String? = null,
    val isDiscontinuity: Boolean = false,
    val encryption: SegmentEncryptionInfo? = null,
    @SerialName("tempFilePath")
    val relativeTempFilePath: String,
    val rangeStart: Long? = null,
    val rangeEnd: Long? = null,
)

@Serializable
data class SegmentEncryptionInfo(
    val method: String,
    val keyUri: String,
    val iv: String? = null,
)

@Serializable
data class DownloadOptions(
    val maxConcurrentSegments: Int = 3,
    val segmentRetryCount: Int = 3,
    val connectTimeoutMs: Long = 30_000,
    val readTimeoutMs: Long = 30_000,
    val autoSaveIntervalMs: Long = 5_000,
    val headers: Map<String, String> = emptyMap(),
    val maxRetriesPerSegment: Int = 100,
    val baseRetryDelayMillis: Long = 1000L,
    /**
     * 整个下载 (含合并) 的吞吐上限 (字节/秒), null = 不限速.
     * 见 [me.him188.ani.utils.httpdownloader.ByteRateLimiter].
     *
     * **不跨续传保持**: 下载选项不落库, 断点续传时只能从 [DownloadState] 恢复 url 与请求头,
     * 这一项会退回默认值. 需要长期生效的限速应由调用方在每次发起时给, 或改为持久化.
     * m3u8 合并用的是 ffmpeg 的 -readrate, 与本项无关.
     */
    val maxBytesPerSecond: Long? = null,
    /** 新任务的文件放在哪个位置, 见 [DownloadState.location]; 只在新建任务时用, 已有任务沿用记下的位置 */
    val location: String? = null,
    /**
     * 同时下几段照实际速度自己调 ([SegmentConcurrency]), 从 [maxConcurrentSegments] 开始. 给按连接限速的下载 (网盘直链) 用:
     * 能开几路因设备与网络而异. 设了 [maxBytesPerSecond] 时不调.
     */
    val adaptiveConcurrency: Boolean = false,
    /**
     * 新建按范围下的任务时, 探范围那次请求顺便要文件开头 [ACCEPT_HEAD_BYTES] 个字节交给它看 (文件小时更少); 回 `false` 就不下,
     * [HttpDownloader.downloadWithId] 返回 `null`. 探不通时看不到, 照常下. 恢复已有的任务时没有这一项.
     */
    @Transient
    val acceptHead: ((head: ByteArray) -> Boolean)? = null,
) {
    companion object {
        const val ACCEPT_HEAD_BYTES = 16
    }
}

/**
 * 下载**完成后**输出文件的相对路径.
 *
 * 与 [DownloadState.relativeOutputPath] 的区别: m3u8 在合并分段那一步会把扩展名改成 `.mp4`,
 * 并把新路径写回 state. 也就是说下载途中读到的 [DownloadState.relativeOutputPath] 对 m3u8 来说
 * **不是**最终路径.
 *
 * 公开出来是因为有两个使用者: 下载器自己在合并后写回, 以及 `HttpMediaCacheEngine` 要在下载还没
 * 完成时就给出"将来文件会在哪" (选源菜单的资源列表是一次性快照, 见那里的注释). 两处必须同一份
 * 实现 —— 各写各的话, 哪天改了扩展名规则就会有一处悄悄指错.
 */
fun DownloadState.finalOutputRelativePath(): String {
    if (mediaType != MediaType.M3U8) return relativeOutputPath
    return relativeOutputPath.replaceAfterLast('.', "mp4", missingDelimiterValue = "$relativeOutputPath.mp4")
}
