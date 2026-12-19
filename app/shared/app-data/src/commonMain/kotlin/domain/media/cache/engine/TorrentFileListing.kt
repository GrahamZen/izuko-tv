/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.engine

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.models.episode.displayName
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.media.cache.library.libraryPathInTorrentOf
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.download.localCopyOf
import me.him188.ani.app.domain.media.download.selectTorrentStorage
import me.him188.ani.app.domain.media.download.torrentHeldHereOf
import me.him188.ani.app.domain.media.resolver.TorrentMediaResolver
import me.him188.ani.app.domain.media.resolver.TorrentVideoOrder
import me.him188.ani.app.domain.media.resolver.WholeSeasonPack
import me.him188.ani.app.domain.media.selection.TitleEpisodes
import me.him188.ani.app.domain.media.selection.titleEpisodesOf
import me.him188.ani.app.torrent.api.TorrentSession
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.titles.RawTitleParser
import me.him188.ani.datasources.api.topic.titles.parse
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** 种子里的一个文件: 种子里的完整路径 [path] (含文件夹, 同 TorrentFileEntry.pathInTorrent) 与大小 [size] */
data class ListedTorrentFile(val path: String, val size: Long)

/** 长按一条 BT 资源时它种子里的文件 (见 [TorrentFileListing.files]) */
sealed interface TorrentFilesState {
    /** 正在获取种子信息 */
    data object Fetching : TorrentFilesState

    /**
     * 取到了: 种子里的视频 [files] (照建缓存挑文件的先后: 黑名单词的在后, 同一档大的在前);
     * [defaultPath] 建缓存会取的那个 (这一集本机已有这条资源的一份时是它取的那个, 否则照平常的挑法, 同播放); 没有视频为 null,
     * 没写集数的整包里对不上这一集、视频数又不够的也为 null (建了报没有这一集, 见 [WholeSeasonPack]);
     * [cachedPath] 这一集本机这条资源的那一份取的那个 (见 [TorrentFileSource.copyFileOf]): BT 缓存照它的记录; 搬进片库的照搬进来时记下的路径;
     * 本机没有、片库里那份没记路径 (原有的、外面放进去的, 认不出) 为 null.
     * 一个都对不上这一集时 ([TorrentVideoFile.matches] 都为 false) 平常的挑法退到第一个视频, 界面写没找到本集对应的文件
     */
    data class Listed(val files: List<TorrentVideoFile>, val defaultPath: String?, val cachedPath: String?) : TorrentFilesState

    /** 取不到种子信息: 等满 [TorrentFileListing.FETCH_TIMEOUT] 没拿到、取的时候出错、不是 BT 资源、没有 BT 引擎 */
    data object Unavailable : TorrentFilesState
}

/**
 * 种子里的一个视频: 路径 [path] (「更换」时原样交回, 见 EpisodeMetadata.fileInTorrent)、大小 [size]、文件名里认出的集数 [episodes];
 * [matches] 照平常的挑法 (分集名、解析出的集号、SxxEyy、文件名里的数字) 对得上这一集 (可能有好几个)
 */
data class TorrentVideoFile(val path: String, val size: Long, val episodes: TitleEpisodes, val matches: Boolean)

/**
 * 长按「更换资源」列表里的一条 BT 资源时取它种子里的文件 (只取种子信息、不下载), 标出建缓存会取的那个; 用户在弹窗里换的那个文件交给建缓存
 * (EpisodeMetadata.fileInTorrent). 只在长按时取那一条; 取到的按资源记在内存里, 这个进程里同一条不再取; 取不到的不记, 下次长按再取.
 * 同一条资源正在取时后来要的等那一次、不另开会话; 等的都走了再过 [LINGER] 那一次停下、收掉会话 (界面重组时先走一个再来一个, 接着等同一次).
 * 种子怎么取、会话怎么开关见 [TorrentFileSource] 与 [withTorrentInfoSession].
 *
 * @param scope 正在取的那一次在这里跑 (要的人共用)
 */
class TorrentFileListing(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val source: suspend () -> TorrentFileSource?,
) {
    private val lock = SynchronizedObject()
    private val listed = HashMap<String, List<ListedTorrentFile>>()

    /** 按资源正在取 (或刚取完、还有人在等) 的那一次 */
    private val fetching = HashMap<String, SharedFlow<List<ListedTorrentFile>?>>()

    /** [media] (第 [subject] 部第 [episodeId] 集要的那一条) 种子里的文件; 收这个 flow 才取, 不收了 (关弹窗) 就不等了 */
    fun files(media: Media, subject: SubjectCollectionInfo?, episodeId: Int): Flow<TorrentFilesState> = flow {
        if (media.kind != MediaSourceKind.BitTorrent) {
            emit(TorrentFilesState.Unavailable)
            return@flow
        }
        val source = source() ?: run {
            emit(TorrentFilesState.Unavailable)
            return@flow
        }
        val files = synchronized(lock) { listed[media.mediaId] } ?: run {
            emit(TorrentFilesState.Fetching)
            fetchOf(media, source).first()
        }
        if (files == null) {
            emit(TorrentFilesState.Unavailable)
            return@flow
        }
        emit(listedOf(files, subject, episodeId, source.copyFileOf(media, episodeId.toString()), media.episodeRange))
    }

    /**
     * 已经取到过的 (这个进程里长按过的) [media] 种子里的文件, 不联网、不开会话 (列表打开时照它把对得上这一集的几个文件各列一行); 没取到过、不是 BT 资源为 null.
     * 这一集本机那一份取的哪个文件同 [files]
     */
    suspend fun known(media: Media, subject: SubjectCollectionInfo?, episodeId: Int): TorrentFilesState.Listed? {
        if (media.kind != MediaSourceKind.BitTorrent) return null
        val files = synchronized(lock) { listed[media.mediaId] } ?: return null
        return listedOf(files, subject, episodeId, source()?.copyFileOf(media, episodeId.toString()), media.episodeRange)
    }

    /** [media] 正在取的那一次; 没有时开一次. 等的都走了再过 [LINGER] 停下 (取消 [TorrentFileSource.files], 会话照 [withTorrentInfoSession] 收掉), 取到的结果跟着丢掉 */
    private fun fetchOf(media: Media, source: TorrentFileSource): Flow<List<ListedTorrentFile>?> = synchronized(lock) {
        fetching.getOrPut(media.mediaId) {
            flow { emit(fetch(media, source)) }
                .shareIn(scope, SharingStarted.WhileSubscribed(LINGER.inWholeMilliseconds, replayExpirationMillis = 0), replay = 1)
        }
    }

    private suspend fun fetch(media: Media, source: TorrentFileSource): List<ListedTorrentFile>? {
        val fetched = try {
            source.files(media, FETCH_TIMEOUT)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Listing the files of ${media.mediaId} failed" }
            null
        }
        return fetched?.also { synchronized(lock) { listed[media.mediaId] = it } }
    }

    companion object {
        /** 等种子信息至多这么久 (只有磁力链接、没人做种的可能一直取不到) */
        val FETCH_TIMEOUT: Duration = 2.minutes

        /** 要的都走了以后正在取的那一次再留这么久, 这期间又有人要就接着等它 */
        val LINGER: Duration = 2.seconds

        private val logger = logger<TorrentFileListing>()

        /**
         * 有缓存记录的由保存它的 BT 引擎取, 其余的照建下载的选择取. 这一集本机那一份照种子认 ([localCopyOf]: 别的站列出的同一个种子也算), 它取的文件照它的记录;
         * 搬进片库的照片库记下的种子里的路径, 没记的 (外面放进片库的) 不标
         */
        fun of(
            scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            downloadManager: () -> MediaDownloadManager,
        ): TorrentFileListing = TorrentFileListing(scope) {
            val manager = downloadManager()
            manager.storages
                .firstNotNullOfOrNull { it.engine as? TorrentMediaCacheEngine }
                ?.let { engine ->
                    object : TorrentFileSource {
                        override suspend fun files(media: Media, timeout: Duration): List<ListedTorrentFile>? {
                            val origin = manager.torrentHeldHereOf(media) ?: media
                            return manager.listingEngineOf(origin)?.torrentFilesOf(origin, timeout)
                        }

                        override suspend fun copyFileOf(media: Media, episodeId: String): String? {
                            val mediaId = manager.localCopyOf(media, subjectId = null, episodeId)?.origin?.mediaId ?: return null
                            return engine.recordedFileOf(mediaId, episodeId) ?: manager.libraryPathInTorrentOf(mediaId, episodeId)
                        }
                    }
                }
        }
    }
}

/**
 * PikPak 与本机引擎共享缓存表，但种子数据各有格式。即使缓存列表还没恢复，也要照持久记录的归属解码。
 * 已有记录的引擎不可用时不把它的数据交给其他引擎。没缓存过的照建下载的选择 ([selectTorrentStorage])：两个引擎给的路径可能差合集根目录，
 * 用户指定的是列表给出的完整路径，列文件与下载要是同一个引擎。
 */
internal suspend fun MediaDownloadManager.listingEngineOf(media: Media): TorrentMediaCacheEngine? =
    selectTorrentStorage(storages, media)?.engine as? TorrentMediaCacheEngine

/** 取种子里的文件的地方 (BT 缓存引擎, 见 [TorrentMediaCacheEngine.torrentFilesOf]) */
interface TorrentFileSource {
    /** [media] 种子里的文件, 只取种子信息不下载; 至多等 [timeout], 等不到为 null */
    suspend fun files(media: Media, timeout: Duration): List<ListedTorrentFile>?

    /**
     * 第 [episodeId] 集本机 [media] 这条资源 (照种子认, 别的站列出的同一个种子也算) 的那一份取的种子里的完整路径: BT 缓存照它的记录,
     * 搬进片库的照搬进来时记下的; 本机没有、片库里那份没记路径的为 null
     */
    suspend fun copyFileOf(media: Media, episodeId: String): String?
}

/** 照种子里的文件 [files] 写长按弹窗要的: 视频与先后、各自认出的集数与对不对得上第 [episodeId] 集、默认取哪个、本机那一份取的 [recorded]; [range] = 标题写的集数 */
internal fun listedOf(
    files: List<ListedTorrentFile>,
    subject: SubjectCollectionInfo?,
    episodeId: Int,
    recorded: String?,
    range: EpisodeRange?,
): TorrentFilesState.Listed {
    val videos = files.filterTo(ArrayList()) { file -> TorrentMediaResolver.DEFAULT_VIDEO_EXTENSIONS.any { file.path.endsWith(it, ignoreCase = true) } }
    TorrentVideoOrder.sort(videos, TorrentMediaResolver.BLACKLIST_WORDS, { path }, { size })
    val episodes = subject?.episodes?.map { it.episodeInfo }.orEmpty()
    val episode = episodes.firstOrNull { it.episodeId == episodeId }
    // 建缓存时比的分集名 (MediaCacheMetadata.episodeName, 即分集的显示名)
    val title = episode?.displayName?.takeIf { it.isNotBlank() }
    fun pick(candidates: List<ListedTorrentFile>, listingComplete: Boolean): ListedTorrentFile? = episode?.let {
        TorrentMediaResolver.selectVideoFileEntry(
            candidates, { fileNameOf(path) }, listOfNotNull(title), it.sort, it.ep, listingComplete = listingComplete, getSize = { size },
            expectedVideos = WholeSeasonPack.expectedVideos(range, it.sort, it.ep, subject?.subjectInfo?.totalEpisodes ?: 0),
        )
    }
    val default = recorded?.takeIf { path -> videos.any { it.path == path } } ?: pick(videos, listingComplete = true)?.path
    return TorrentFilesState.Listed(
        files = videos.map { file ->
            val range = RawTitleParser.getDefault().parse(fileNameOf(file.path).substringBeforeLast('.'), null).episodeRange
            TorrentVideoFile(file.path, file.size, titleEpisodesOf(range, episodes), matches = default != null && pick(listOf(file), listingComplete = false) != null)
        },
        defaultPath = default,
        cachedPath = recorded,
    )
}

private fun fileNameOf(path: String): String = path.substringAfterLast('/').substringAfterLast('\\')

/**
 * 开一个会话只拿种子信息 ([open]: 新加的种子默认不下载任何文件, 不开文件就不下数据), 用它做 [use] (读出文件列表、丢没有记录取着的文件的数据), 至多等 [timeout].
 * 等不到、会话被别处关了为 null.
 * 读文件列表在安卓上是阻塞着等 BT 服务、取消不掉, 放在 [blocking] 上另起, 不等它. 不管取到没有、取消 (关弹窗) 了都收会话:
 * 没有缓存在等这个种子 ([key]) 时关掉, 有文件开着的 (有缓存在下) 不关 (见 [TorrentSessionWaiters.closeIfNoneWaiting]); 关了以后阻塞的那一下跟着返回.
 * 这个会话不算等种子信息的缓存: 别的缓存关文件、删除不等它.
 */
internal suspend fun <T> withTorrentInfoSession(
    key: String,
    waiters: TorrentSessionWaiters,
    timeout: Duration,
    blocking: CoroutineContext,
    open: suspend () -> TorrentSession,
    use: suspend (TorrentSession) -> T,
): T? {
    val session = open()
    val reading = CoroutineScope(blocking).async { use(session) }
    try {
        return withTimeoutOrNull(timeout) {
            try {
                reading.await()
            } catch (e: CancellationException) {
                // 会话被别处关了 (删了这个种子的缓存): 照取不到; 是这边取消了的照常往外抛
                currentCoroutineContext().ensureActive()
                null
            }
        }
    } finally {
        reading.cancel()
        withContext(NonCancellable) { waiters.closeIfNoneWaiting(key, session) }
    }
}
