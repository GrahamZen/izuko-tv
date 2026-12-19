/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache

import kotlinx.atomicfu.atomic
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import me.him188.ani.app.domain.media.cache.engine.TorrentMediaCacheEngine
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.tools.Progress
import me.him188.ani.app.tools.toProgress
import me.him188.ani.app.torrent.api.TorrentSession
import me.him188.ani.app.torrent.api.files.TorrentFileEntry
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.topic.FileSize
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.utils.platform.annotations.TestOnly
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.absoluteValue

/**
 * 表示一个进行中的 [Media] 缓存.
 *
 * [MediaCache] 有状态,
 *
 * 可能有用的属性:
 * - 该媒体的实际存储位置: [origin] 的 [Media.download]
 */
interface MediaCache {
    /**
     * 唯一缓存 id
     */
    val cacheId: String
        get() {
            return calculateCacheId(
                origin.mediaId,
                metadata,
            )
        }

    /**
     * Original media that is being cached.
     */
    val origin: Media

    /**
     * 缓存元数据.
     */
    val metadata: MediaCacheMetadata

    val state: Flow<MediaCacheState>

    val canPlay: Flow<Boolean>
        get() = flowOf(true)

    /**
     * 引擎的内部状态, 供详情页诊断. 不提供诊断信息的实现为 `null`.
     */
    val downloaderStatus: Flow<DownloaderStatus?>
        get() = flowOf(null)

    /**
     * 正处在"下完了但还在合并"的阶段. 只有 web (m3u8) 缓存有这一步, 其余恒为 false.
     *
     * **纯展示用**: [state] 在这期间仍是 [MediaCacheState.IN_PROGRESS], 进度也已经是 100% ——
     * 界面上就是一条一动不动的"下载中 100%", 而合并一集要几十秒 (整集完整读一遍再写一遍),
     * 用户只会以为卡死了 (真机上真的这么问过). 这个标志让那一段有话可说.
     *
     * 不给 [MediaCacheState] 加成员是刻意的: 那是个被到处 `when` 穷举的状态机 (含 BT 缓存与
     * 持久化), 为一句提示动它不划算.
     */
    val isMerging: Flow<Boolean>
        get() = flowOf(false)

    /**
     * 合并阶段的进度: 不在合并时为 `null`; 合并中为估计值, 估不出来时为 [Progress.Unspecified].
     *
     * **只是估计, 纯展示用**: 算法由实现决定 (web 缓存按输出文件已写的字节数估), 界面拿它显示"合并到哪了",
     * 完成与否只看 [state]. 默认实现只跟随 [isMerging], 不给估计值.
     */
    val mergeProgress: Flow<Progress?>
        get() = isMerging.map { merging -> if (merging) Progress.Unspecified else null }

    /**
     * 传输停着在等 BT 服务连上. 只有没下完的 BT 缓存会这样 (服务冷启动要十几秒), 其余恒为 false.
     *
     * **纯展示用**, 同 [isMerging]: 这段时间进度一动不动, 界面据此说明在等什么.
     */
    val isAwaitingTorrentService: Flow<Boolean>
        get() = flowOf(false)

    /**
     * BT 还在获取种子信息 (文件列表), 还不知道下哪个文件; 没人做种时一直这样. 其余恒为 false.
     * **纯展示用**, 同 [isAwaitingTorrentService].
     */
    val isAwaitingTorrentInfo: Flow<Boolean>
        get() = flowOf(false)

    /**
     * BT: 种子里没有这一集的文件, [state] 报失败. 其余恒为 false. 下载监督照它写原因 ([me.him188.ani.app.domain.media.download.supervisor.DownloadProblem.Failed]).
     */
    val isEpisodeMissing: Flow<Boolean>
        get() = flowOf(false)

    /**
     * 正给播放让路, 文件停着 (见 [me.him188.ani.app.domain.media.download.TorrentPlaybackYield]); 不算暂停, [state] 照「下载中」. 只有 BT 缓存会这样, 其余恒为 false.
     * 下载监督照它不把这段计进没进度.
     */
    val isYieldingForPlayback: Flow<Boolean>
        get() = flowOf(false)

    /** 缓存所在的盘没接上 (见 [me.him188.ani.app.domain.media.cache.location.UnavailableMediaCache]) */
    val isLocationUnavailable: Boolean
        get() = false

    /** 缓存放在哪个位置 (见 [me.him188.ani.app.domain.media.cache.location.MediaCacheLocation.id]), `null` = 内部存储 */
    val locationId: String?
        get() = null

    /**
     * Returns the [CachedMedia] instance for this cache.
     * The instance is cached so this function will immediately return the cached instance after the first successful call.
     */
    suspend fun getCachedMedia(): CachedMedia

    /**
     * @see TorrentFileEntry.Stats
     * @see TorrentMediaCacheEngine.TorrentMediaCache.fileStats
     */
    data class FileStats(
        val totalSize: FileSize,
        /**
         * 已经下载成功的字节数.
         *
         * @return `0L`..[TorrentFileEntry.length]
         * @see TorrentFileEntry.Stats.downloadedBytes
         */
        val downloadedBytes: FileSize,
        /**
         * 已完成比例.
         *
         * @return `0f`..`1f`, 在未开始下载时, 该值为 [Progress.Unspecified].
         */
        val downloadProgress: Progress = if (totalSize.isUnspecified || downloadedBytes.isUnspecified) {
            Progress.Unspecified
        } else {
            if (totalSize.inBytes == 0L) {
                0f.toProgress()
            } else {
                (downloadedBytes.inBytes.toFloat() / totalSize.inBytes).toProgress()
            }
        },

        // 没有上传信息
        // hint: 要获取下载速度: downloadedBytes.sampleWithInitial(1000).averageRate()
    ) {
        /**
         * 下载是否已经完成.
         *
         * 在刚创建时, [MediaCache] 可能需要时间扫描已经下载的文件状态.
         * 在扫描完成前, 即使文件已经下载成功, 该值也为 `false`.
         */
        val isDownloadFinished: Boolean get() = downloadProgress.isFinished

        companion object {
            val Unspecified =
                FileStats(
                    FileSize.Unspecified,
                    FileSize.Unspecified,
                    Progress.Unspecified,
                )
        }
    }

    /**
     * 当前文件的下载状态.
     */
    val fileStats: Flow<FileStats>

    /**
     * 所属的 [Media] 的下载状态, 也就是会包含其他剧集的下载状态.
     *
     * 注意, 所有属性都需要检查 Unspecified
     *
     * @see sessionStats
     * @see TorrentSession.Stats
     * @see TorrentMediaCacheEngine.TorrentMediaCache.sessionStats
     */
    data class SessionStats(
        /**
         * 所有请求了的文件的大小
         */
        val totalSize: FileSize,
        /**
         * 已经下载成功的字节数.
         *
         * @return `0L`..[TorrentFileEntry.length]
         */
        val downloadedBytes: FileSize,
        /**
         * 下载速度, 每秒. 对于不支持下载的缓存, 该值为 [FileSize.Zero].
         *
         * 为单个文件的下载速度.
         *
         * - 若 emit [FileSize.Unspecified], 表示上传速度未知. 这只会在该缓存正在上传, 但无法知道具体速度时出现.
         * - 若 emit [FileSize.Zero], 表示上传速度真的是零.
         */
        val downloadSpeed: FileSize,
        /**
         * 已经上传成功的字节数.
         *
         * @return `0L`..INF
         */
        val uploadedBytes: FileSize,
        /**
         * 上传速度, 每秒. 对于不支持上传的缓存, 该值为 [FileSize.Zero].
         *
         * 注意, 这实际上是整个 media 的下载速度.
         *
         * - 若 emit [FileSize.Unspecified], 表示上传速度未知. 这只会在该缓存正在上传, 但无法知道具体速度时出现.
         * - 若 emit [FileSize.Zero], 表示上传速度真的是零.
         */
        val uploadSpeed: FileSize,
        /**
         * Bytes per second.
         */
        val downloadProgress: Progress,
    ) {
        companion object {
            val Unspecified =
                SessionStats(
                    FileSize.Unspecified,
                    FileSize.Unspecified,
                    FileSize.Unspecified,
                    FileSize.Unspecified,
                    FileSize.Unspecified,
                    Progress.Unspecified,
                )
        }
    }

    /**
     * 该文件所属的 [Media] 的下载状态, 也就是会包含其他剧集的下载状态.
     *
     * 因为每个 [MediaCache] 只对应单个文件 (剧集), 而 [Media] 可能包含多个文件 (剧集).
     */
    val sessionStats: Flow<SessionStats>

    /**
     * 请求暂停下载.
     *
     * 若当前状态不支持暂停, 例如已经被删除, 则忽略本次请求, 不会抛出异常.
     */
    suspend fun pause()

    /**
     * 从引擎中关闭此缓存任务, 关闭后不能再开启.
     *
     * 此函数会等待此资源完全关闭并释放资源后返回.
     *
     * 若当前状态不支持暂停, 例如已经被删除, 则忽略本次请求, 不会抛出异常.
     */
    suspend fun close()

    /**
     * 请求恢复下载.
     *
     * 若当前状态不支持恢复, 例如已经被删除, 则忽略本次请求, 不会抛出异常.
     */
    suspend fun resume()

    // Explicit user intent can promote an automatic playback record to a persistent download.
    suspend fun resumeByUser() = resume()

    /**
     * 该缓存的文件是否已经被删除. 删除后不可恢复.
     */
    val isDeleted: StateFlow<Boolean>

    /**
     * 删除的快速逻辑阶段: 移除本缓存在持久层的引用行. 不依赖外部服务, 必须能立即完成. 幂等.
     *
     * [closeAndDeleteFiles] 内部也会先执行本阶段; 单独提供是让 storage 在向调用方返回前
     * 同步完成逻辑删除 —— 慢速物理清理 (可能需要等待外部服务冷启动) 一旦被进程退出或
     * scope 取消截断, 残留的引用行会与已删除的 storage 记录永久失联.
     */
    suspend fun deletePersistedRows() {}

    /**
     * 尝试删除此 [MediaCache] 所涉及的文件.
     *
     * 注意! 你很可能需要使用 [MediaDownloadManager.deleteDownload]. 因为单独 [MediaCache.closeAndDeleteFiles] 并不会从 storage 中删除.
     *
     * 此函数必须关闭所有使用的资源, 清理潜在的缓存文件, 且不得抛出异常 (除非是 [CancellationException]).
     */
    suspend fun closeAndDeleteFiles()

    companion object {
        fun calculateCacheId(originMediaId: String, metadata: MediaCacheMetadata): String {
            val hash = (originMediaId.hashCode() * 31
                    + metadata.subjectId.hashCode() * 31
                    + metadata.episodeId.hashCode()).absoluteValue.toString()
            val subjectName = metadata.subjectNames.firstOrNull() ?: metadata.subjectId
            fun removeSpecials(value: String): String {
                return value.replace(Regex("""[-\\|/.,;'\[\]{}()=_ ~!@#$%^&*]"""), "")
            }
            return "${removeSpecials(subjectName)}-$hash"
        }
    }
}

/**
 * 缓存条目的内部稳定身份. 与面向日志/UI 的 [MediaCache.cacheId] 不同, 本类型不经过哈希或字符串拼接,
 * 可安全用于恢复去重、并发所有权和任务索引.
 */
@Serializable
data class MediaCacheKey(
    val mediaId: String,
    val subjectId: String,
    val episodeId: String,
) {
    constructor(mediaId: String, metadata: MediaCacheMetadata) : this(
        mediaId = mediaId,
        subjectId = metadata.subjectId,
        episodeId = metadata.episodeId,
    )
}

val MediaCache.mediaCacheKey: MediaCacheKey
    get() = MediaCacheKey(origin.mediaId, metadata)

suspend inline fun MediaCache.isFinished(): Boolean = state.first() == MediaCacheState.COMPLETED

enum class MediaCacheState {
    IN_PROGRESS,
    PAUSED,
    FAILED,
    COMPLETED,
}

open class TestMediaCache(
    val media: CachedMedia,
    override val metadata: MediaCacheMetadata,
    override val sessionStats: MutableStateFlow<MediaCache.SessionStats> =
        MutableStateFlow(
            MediaCache.SessionStats(
                0.bytes,
                0.bytes,
                0.bytes,
                0.bytes,
                0.bytes,
                0f.toProgress(),
            ),
        ),
    override val fileStats: MutableStateFlow<MediaCache.FileStats> =
        MutableStateFlow(
            MediaCache.FileStats(
                FileSize.Unspecified,
                FileSize.Unspecified,
                0f.toProgress(),
            ),
        ),
) : MediaCache {
    override val origin: Media get() = media.origin
    override val state: MutableStateFlow<MediaCacheState> = MutableStateFlow(
        MediaCacheState.IN_PROGRESS,
    )

    override suspend fun getCachedMedia(): CachedMedia = media

    private val resumeCalled = atomic(0)

    @TestOnly
    fun getResumeCalled() = resumeCalled.value

    override suspend fun pause() {
        state.value = MediaCacheState.PAUSED
        println("pause")
    }

    override suspend fun close() {
        println("close")
    }

    override suspend fun resume() {
        resumeCalled.incrementAndGet()
        state.value = MediaCacheState.IN_PROGRESS
        println("resume")
    }

    override val isDeleted: MutableStateFlow<Boolean> = MutableStateFlow(false)

    override suspend fun closeAndDeleteFiles() {
        println("delete called")
        isDeleted.value = true
    }
}
