/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import me.him188.ani.app.domain.media.cache.EpisodeCacheStatus
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngineKey
import me.him188.ani.app.domain.media.cache.engine.MediaStats
import me.him188.ani.app.domain.media.cache.engine.sum
import me.him188.ani.app.domain.media.cache.mediaCacheKey
import me.him188.ani.app.domain.media.cache.storage.MediaCacheStorage
import me.him188.ani.app.domain.media.player.PlaybackActivity
import me.him188.ani.app.domain.media.resolver.EpisodeMetadata
import me.him188.ani.app.ui.foundation.HasBackgroundScope
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.utils.coroutines.flows.flowOfEmptyList
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import me.him188.ani.utils.logging.warn

private val logger = logger<MediaDownloadManager>()

/**
 * 聚合各 [MediaCacheStorage] 的持久化下载, 为每条记录维持稳定的 [MediaDownload] 实例, 提供创建、删除与查询入口. 与应用同生命周期.
 */
class MediaDownloadManager(
    val storages: List<MediaCacheStorage>,
    override val backgroundScope: CoroutineScope,
    /** 正在播放什么; 给了就让正在播的那一集的缓存等播放结束, 见 [waitingForPlayback]; 认集时在播的那几集不动 (见 changeEpisodeFiles). */
    internal val playbackActivity: PlaybackActivity? = null,
) : HasBackgroundScope {
    // 要在 loadedDownloads 之前初始化: 它 Eagerly 收集, 构造 MediaDownload 时就要用到
    private val _waitingForPlayback = MutableStateFlow<Set<String>>(emptySet())

    /**
     * 因为正在播放同一集而停下、等播放结束再接着下的下载 id.
     *
     * 播放器直接从网上拉流, 同一集再缓存等于同一个文件下两遍、互抢网速, 所以这一集的缓存 (新加的与本来在下的) 先停下,
     * 不在放这一集了 (退出、播完、出错或换集) 就接着下; 暂停时仍排着. 只管 HTTP 缓存: BT 缓存本身就是播放的数据来源.
     * 只恢复由这里停下的; 用户在播放期间手动继续的, 会再被停下 (排在播放之后).
     */
    val waitingForPlayback: StateFlow<Set<String>> = _waitingForPlayback.asStateFlow()

    /**
     * 每个存储都给出首个列表后才有首个元素. 存储在启动时异步恢复记录, 恢复完成前列表可能为空.
     * 同一条记录 (同一资源、作品、分集, [MediaCacheKey]) 在几个存储里都有时只保留注册顺序靠前的一个; 离开列表的实例在此 [MediaDownload.close].
     * 不按展示用的 id ([MediaCache.cacheId], 哈希拼出来的, 会撞) 去重: 两份不同的下载 id 撞了照样都列出.
     */
    private val loadedDownloads: SharedFlow<List<MediaDownload>> = storages
        .map { storage -> storage.listFlow.map { caches -> storage to caches } }
        .let { flows -> if (flows.isEmpty()) flowOf(emptyList()) else combine(flows) { it.toList() } }
        .scan(emptyList<MediaDownload>()) { previous, entries ->
            val existing = previous.associateBy { it.cache }
            // 旧数据可能在多个存储中有同一记录, 先按记录的完整身份去重, 避免为被丢弃的记录构造永不关闭的实例.
            val next = entries
                .flatMap { (storage, caches) -> caches.map { cache -> storage to cache } }
                .distinctBy { (_, cache) -> cache.mediaCacheKey }
                .map { (storage, cache) -> existing[cache] ?: MediaDownload(cache, storage, backgroundScope, _waitingForPlayback) }
            val retained = next.toHashSet()
            previous.forEach { download -> if (download !in retained) download.close() }
            next
        }
        .drop(1)
        .shareIn(backgroundScope, SharingStarted.Eagerly, replay = 1)

    /**
     * 供同步读取, 比 [snapshots] 晚一个 dispatch; 存储给出首个列表前为空.
     */
    val downloads: StateFlow<List<MediaDownload>> =
        loadedDownloads.stateIn(backgroundScope, SharingStarted.Eagerly, emptyList())

    /** 各存储都给出首个列表以后的下载列表 (同 [snapshots] 的时机): 还在读的时候不出, 不会被当成「一份都没有」 */
    val loaded: Flow<List<MediaDownload>> get() = loadedDownloads

    /** 启动时还在从持久记录里恢复的存储的引擎 (见 [MediaCacheStorage.restoring]): 这几个引擎记录里有、列表里还没有的那几份是还没恢复出来, 不是读不到 */
    val restoringEngines: Flow<Set<MediaCacheEngineKey>> =
        if (storages.isEmpty()) flowOf(emptySet())
        else combine(storages.map { storage -> storage.restoring.map { restoring -> storage.engine.engineKey.takeIf { restoring } } }) { keys ->
            keys.filterNotNullTo(HashSet())
        }.distinctUntilChanged()

    init {
        if (playbackActivity != null) yieldToPlayback(playbackActivity)
        // 播放跟不上时别的 BT 下载停下让路
        if (playbackActivity != null) TorrentPlaybackYield.of(loadedDownloads, playbackActivity).start(backgroundScope)
    }

    private fun yieldToPlayback(playbackActivity: PlaybackActivity) {
        // 只让给眼前在播的那一集: TV 退出播放页后保留着的会话 (暂停着, current 仍是那一集) 不算在播
        val playingEpisode = combine(playbackActivity.current, playbackActivity.onScreen) { playback, onScreen ->
            playback?.takeIf { onScreen }?.let { it.subjectId.toString() to it.episodeId.toString() }
        }.distinctUntilChanged()
        val httpDownloadStates = loadedDownloads.flatMapLatest { list ->
            val http = list.filter { it.engineKey == MediaCacheEngineKey.WebM3u }
            if (http.isEmpty()) flowOf(emptyList()) else combine(http.map { d -> d.cache.state.map { d to it } }) { it.toList() }
        }
        backgroundScope.launch {
            combine(playingEpisode, httpDownloadStates) { playing, states -> playing to states }.collect { (playing, states) ->
                fun MediaDownload.isPlaying() =
                    playing != null && metadata.subjectId == playing.first && metadata.episodeId == playing.second
                for ((download, state) in states) {
                    if (state == MediaCacheState.IN_PROGRESS && download.isPlaying()) {
                        logger.info { "Pausing download ${download.id} while its episode is playing" }
                        _waitingForPlayback.update { it + download.id }
                        download.pause()
                    }
                }
                // 不在播这一集了 (或记录已删): 由这里停下的接着下
                val done = _waitingForPlayback.value.filter { id -> states.none { (d, _) -> d.id == id && d.isPlaying() } }
                for (id in done) {
                    _waitingForPlayback.update { it - id }
                    states.firstOrNull { (d, _) -> d.id == id }?.first?.let { download ->
                        logger.info { "Resuming download ${download.id} after playback" }
                        download.resume()
                    }
                }
            }
        }
    }

    fun downloadsForSubject(subjectId: Int): Flow<List<MediaDownload>> {
        val subjectKey = subjectId.toString()
        return loadedDownloads.map { list -> list.filter { it.metadata.subjectId == subjectKey } }.distinctUntilChanged()
    }

    /**
     * 各存储给出首个列表后才输出.
     * @param subjectId 为 `null` 时观察全部
     */
    fun snapshots(subjectId: Int? = null): Flow<List<DownloadSnapshot>> {
        val source = if (subjectId == null) loadedDownloads else downloadsForSubject(subjectId)
        return source.flatMapLatest { it.combineSnapshots() }
            .distinctUntilChanged()
    }

    /**
     * 所有存储的传输统计之和.
     */
    val overallStats: Flow<MediaStats> =
        if (storages.isEmpty()) flowOf(MediaStats.Zero) else storages.map { it.stats }.sum()

    /**
     * [episodeId] 这一集里当前**不能播放**的缓存所对应的
     * [me.him188.ani.datasources.api.CachedMedia.mediaId], 实时更新.
     *
     * 用途: 选源菜单要把这些缓存显示成"不可用"而不是直接藏掉 (藏掉的话用户看不出"我明明缓存过").
     * 判据统一用 [MediaCache.canPlay] —— BT 缓存边下边播, 恒为 true; web (m3u8) 缓存只有下完才为 true.
     *
     * **按剧集收窄**: 合集资源 (一个种子覆盖多集) 会让不同集的缓存共用同一个 origin.mediaId. 若跨集聚合,
     * 某一集没下完就会把另一集已下完的那份也标成不可用. 选源菜单本来就只关心当前这一集, 收窄即可.
     * id 拼法是 `storageId:origin.mediaId:episodeId`, 与存储列出的缓存候选一样 (它们带着这一集的
     * [me.him188.ani.datasources.api.CachedMedia.cacheEpisodeId], 见 MediaCacheStorage 的 `forRecord`); 拼得不一样,
     * 筛选就认不出哪条没下完, 没下完的 web 缓存会被自动选中、起播时 FileNotFoundException.
     *
     * 之所以必须"实时": 选源菜单的资源列表是一次性快照 (见 MediaSourceMediaFetcher 的
     * runningFold + distinctBy), 下载完成后重新 fetch 也会因 mediaId 相同而被丢弃 —— 只能靠这条流
     * 让 MediaSelectorContext 变化, 从而让筛选重算, 警告当场消失.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun unplayableCacheMediaIds(subjectId: Int, episodeId: Int): Flow<Set<String>> {
        val subjectIdString = subjectId.toString()
        val episodeIdString = episodeId.toString()
        val flows = storages.map { storage ->
            storage.listFlow
                .map { caches ->
                    caches.filter {
                        it.metadata.subjectId == subjectIdString && it.metadata.episodeId == episodeIdString
                    }
                }
                .distinctUntilChanged()
                .flatMapLatest { caches ->
                    if (caches.isEmpty()) return@flatMapLatest flowOf(emptyList())
                    combine(
                        caches.map { cache ->
                            cache.canPlay.map { canPlay ->
                                // 拼法必须与 CachedMedia.mediaId 一致 (见上)
                                "${storage.mediaSourceId}:${cache.origin.mediaId}:${cache.metadata.episodeId}" to canPlay
                            }
                        },
                    ) { it.toList() }
                }
        }
        return if (flows.isEmpty()) flowOf(emptySet())
        else combine(flows) { perStorage ->
            // **一个 id 可能对应多条缓存, 有一条能播就算能播**: 所有本地缓存 storage 共用
            // `local-file-system` 作 mediaSourceId, 而这个 id 只由它和 origin.mediaId 拼成,
            // 不含引擎 —— 同一个磁力资源在开了 PikPak 时两个引擎都 supports, 可以各存一份.
            // 按"有一条不能播就算不能播"取并集的话, 已经下完的那份会被没下完的那份连坐标成
            // 不可用, 自动选源也跟着跳过它, 用户看到的是"我明明缓存好了却用不了".
            // 反过来最坏是选中一条坏的, 那会当场报错并自动换源 —— 响的错好过哑的错.
            val playableById = mutableMapOf<String, Boolean>()
            perStorage.forEach { list ->
                list.forEach { (id, canPlay) ->
                    playableById[id] = (playableById[id] ?: false) || canPlay
                }
            }
            playableById.filterValues { !it }.keys.toMutableSet()
        }
            // 防御性收窄: 上游任何一条缓存状态流多发一次重复值, 都会让 MediaSelectorContext
            // 重新 emit, 从而让整条筛选+排序流水线空转重算 (缓存时界面会明显变卡)
            .distinctUntilChanged()
    }

    /**
     * 某一集的下载状态: 有完成的为 [EpisodeCacheStatus.Cached], 否则有进行中或暂停的为 [EpisodeCacheStatus.Caching].
     * 直接观察 [MediaCache.state] 与 [MediaCache.fileStats], 不计算速度: 剧集列表会为每一集调用本方法.
     */
    fun downloadStatusForEpisode(subjectId: Int, episodeId: Int): Flow<EpisodeCacheStatus> {
        val subjectKey = subjectId.toString()
        val episodeKey = episodeId.toString()
        return loadedDownloads
            .map { list -> list.filter { it.metadata.subjectId == subjectKey && it.metadata.episodeId == episodeKey } }
            .distinctUntilChanged()
            .flatMapLatest { matching ->
                if (matching.isEmpty()) {
                    flowOf(EpisodeCacheStatus.NotCached)
                } else {
                    combine(
                        matching.map { download -> download.cache.episodeProgress() },
                    ) { progresses -> progresses.toEpisodeCacheStatus() }
                }
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)
    }

    /**
     * 按注册顺序取第一个支持该资源的存储; BT 资源由 [selectTorrentStorage] 决定, 一个种子只归一个引擎.
     * @throws UnsupportedOperationException 没有存储支持该资源
     */
    suspend fun defaultStorageFor(media: Media): MediaCacheStorage {
        val storage = if (media.kind == MediaSourceKind.BitTorrent) {
            selectTorrentStorage(storages, media)
        } else {
            storages.firstOrNull { it.engine.supports(media) }
        }
        return storage
            ?: throw UnsupportedOperationException("No download storage supports media ${media.mediaId}")
    }

    /**
     * 在 [storage] 中创建并持久化下载; 任一存储已有同一资源同一集的记录时直接返回该记录. 传输由引擎异步进行.
     * @param storage 为 `null` 时取 [defaultStorageFor]; 默认参数不能调用 suspend 函数.
     */
    suspend fun createDownload(
        media: Media,
        metadata: MediaCacheMetadata,
        episodeMetadata: EpisodeMetadata,
        storage: MediaCacheStorage? = null,
    ): MediaCache {
        val storage = storage ?: defaultStorageFor(media)
        for (other in storages) {
            if (other === storage) continue
            other.listFlow.first().firstOrNull { it.isSameMediaAndEpisode(media, metadata) }?.let { return it }
        }
        sameTorrentCopyFor(media, metadata, episodeMetadata)?.let { return it }
        return storage.cache(media, metadata, episodeMetadata)
    }

    /**
     * 基于 [downloads] 的当前值, 比存储滞后一个 dispatch; 需要与存储一致时用 [findCaches].
     */
    fun findDownload(id: String): MediaDownload? {
        val matched = downloads.value.filter { it.id == id }
        if (matched.size > 1) {
            // 展示用的 id 撞了 (两份不同的下载): 认不清是哪一份, 一份都不动
            logger.warn { "Download id $id matches ${matched.size} different downloads, not acting on any of them" }
            return null
        }
        return matched.singleOrNull()
    }

    /**
     * 按实例查找, 语义同 [findDownload].
     */
    fun downloadOf(cache: MediaCache): MediaDownload? = downloads.value.firstOrNull { it.cache === cache }

    /**
     * 直接读取各存储的当前记录, 与刚完成的创建或删除一致.
     */
    suspend fun findCaches(filter: (MediaCache) -> Boolean): List<MediaCache> =
        storages.flatMap { it.listFlow.first() }.filter(filter)

    /**
     * 连同别的存储里同一集同一资源的记录一起删 (列表按 id 去重, 见 [deleteEveryCopy]).
     * 返回 `false` 表示记录已不存在.
     */
    suspend fun delete(download: MediaDownload): Boolean = deleteEveryCopy(storages, download.cache, download.storage)

    /**
     * 记录尚未出现在 [downloads] 中时直接交给各存储处理.
     */
    suspend fun deleteDownload(cache: MediaCache): Boolean {
        downloadOf(cache)?.let { return delete(it) }
        return deleteEveryCopy(storages, cache, listedIn = null)
    }

    private fun List<MediaDownload>.combineSnapshots(): Flow<List<DownloadSnapshot>> =
        if (isEmpty()) flowOfEmptyList() else combine(map { it.snapshot }) { it.toList() }

    companion object {
        /**
         * 本地数据源不允许有多个实例. 必须是 Factory:MediaSource:Instance = 1:1:1 的关系.
         */
        const val LOCAL_FS_MEDIA_SOURCE_ID = "local-file-system"
    }
}

private fun MediaCache.isSameMediaAndEpisode(media: Media, metadata: MediaCacheMetadata): Boolean =
    origin.mediaId == media.mediaId &&
            this.metadata.subjectId == metadata.subjectId &&
            this.metadata.episodeId == metadata.episodeId

/**
 * 单条记录的状态与文件统计, 供 [MediaDownloadManager.downloadStatusForEpisode] 汇总.
 */
private data class EpisodeProgress(
    val state: MediaCacheState,
    val fileStats: MediaCache.FileStats,
)

private fun MediaCache.episodeProgress(): Flow<EpisodeProgress> =
    combine(state, fileStats) { state, fileStats -> EpisodeProgress(state, fileStats) }

private fun Array<EpisodeProgress>.toEpisodeCacheStatus(): EpisodeCacheStatus {
    firstOrNull { it.state == MediaCacheState.COMPLETED }?.let {
        return EpisodeCacheStatus.Cached(totalSize = it.fileStats.totalSize)
    }
    firstOrNull { it.state == MediaCacheState.IN_PROGRESS || it.state == MediaCacheState.PAUSED }?.let {
        return EpisodeCacheStatus.Caching(progress = it.fileStats.downloadProgress, totalSize = it.fileStats.totalSize)
    }
    return EpisodeCacheStatus.NotCached
}
