/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download

import kotlinx.coroutines.flow.first
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.episode.displayName
import me.him188.ani.app.data.persistent.database.dao.TorrentCacheEpisodeEntity
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.media.cache.engine.TorrentMediaCacheEngine
import me.him188.ani.app.domain.media.cache.engine.TorrentVideoFile
import me.him188.ani.app.domain.media.cache.isFinished
import me.him188.ani.app.domain.media.cache.library.LibraryCopyChange
import me.him188.ani.app.domain.media.cache.library.LibraryMediaCacheStorage
import me.him188.ani.app.domain.media.cache.library.LibraryReassignResult
import me.him188.ani.app.domain.media.cache.library.LibraryReassignment
import me.him188.ani.app.domain.media.cache.library.libraryPathInTorrentOf
import me.him188.ani.app.domain.media.cache.library.reassignCopies
import me.him188.ani.app.domain.media.cache.mediaCacheKey
import me.him188.ani.app.domain.media.cache.storage.EpisodeRecordChange
import me.him188.ani.app.domain.media.cache.storage.MediaCacheStorage
import me.him188.ani.app.domain.media.cache.storage.TorrentMediaCacheStorage
import me.him188.ani.app.domain.media.selection.TitleEpisodes
import me.him188.ani.app.domain.media.selection.titleEpisodesOf
import me.him188.ani.app.domain.media.selection.torrentHashOf
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.topic.titles.RawTitleParser
import me.him188.ani.datasources.api.topic.titles.parse
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/**
 * 换文件、认集时一集本机这条资源下好的那一份被换下来, 要问用户它其实是哪一集 (订阅设计 O10b).
 * 没下完的不问 (换下来就丢掉), 只问下好的.
 */
sealed interface DisplacedCopy {
    /** 种子目录里的: 取的是种子里的 [path] */
    data class InTorrent(val path: String) : DisplacedCopy

    /**
     * 搬进片库的: [path] 从种子目录搬进片库时记下的它在种子里的路径; 没记的 (片库里原有的、外面放进去的) 为 null, 认不出是种子里的哪个文件
     */
    data class InLibrary(val path: String?) : DisplacedCopy

    /** 网盘的: 不能认给别的集 (一开始那一集的是网盘那份时只能删了再下, 往下某一环的那一集不能选) */
    data object CloudOnly : DisplacedCopy
}

/**
 * 被换下来的那一份能认给的一集 [episode]:
 * [asksNext] 这一集本机已有这条资源下好的一份, 选了接着问那一份是哪一集; [blocked] 这一集这条资源下好的那一份在网盘, 不能选;
 * [namedLikeIt] 被换下来的那个文件的名字像这一集;
 * [backToStart] 这一项是一开始那一集: 被换下来的是片库里的一份, 照搬进片库时记下的路径就是一开始那一集挑的文件,
 * 选了把它认回给一开始那一集 (改名给它, 不再从种子取那个文件), 链到此结束 (见 [EpisodeFileChain.lastToStart]).
 */
data class HandoverChoice(
    val episode: EpisodeInfo,
    val asksNext: Boolean,
    val blocked: Boolean,
    val namedLikeIt: Boolean,
    val backToStart: Boolean = false,
)

/** 认集一开始那一集 [episode] 与用户给它挑的种子里的文件 [newFile] (候选里要不要有「认回给它」那一项照它, 见 [handoverChoices]) */
data class HandoverStart(val episode: EpisodeInfo, val newFile: String)

/**
 * 换文件连同认集一次办的一串: 第 [key] 集改取种子里的 [newFile]; 它换下来的那一份认给 [handovers] 的第一集, 那一集换下来的认给第二集, 依此类推;
 * [deleteLast] 最后换下来的那一份删掉 (用户选了「不属于任何一集」). [handovers] 为空且 [deleteLast] = 不认就删.
 * [lastToStart] 最后换下来的那一份 (片库里的, 记下的路径就是 [newFile]) 认回给第 [key] 集: 这一集改名得到它, 不再从种子取 [newFile]; 不与 [deleteLast] 同时.
 */
data class EpisodeFileChain(
    val key: MediaCacheKey,
    val newFile: String,
    val handovers: List<EpisodeInfo>,
    val deleteLast: Boolean,
    val lastToStart: Boolean = false,
)

/** 认集一串办得怎样 (见 [changeEpisodeFiles]) */
enum class EpisodeFileChainOutcome {
    /** 办成了 */
    DONE,

    /** 问完以后本机这几集变了 (多了、少了、下完了一份): 什么都没动, 重新问 */
    STALE,

    /** 链里有一集正在播放 (含退出播放页后保留着的播放会话): 什么都没动 */
    PLAYING,

    /** 链里片库那几份有一份正在搬: 什么都没动 */
    LIBRARY_MOVING,

    /**
     * 一开始那一集换下来的那一份只能删 (网盘的; 或片库的而用户选了「不属于任何一集」): 什么都没动, 调用方照「删除并下载」删掉它
     * (这一集的一份下载没了, 由订阅那头记账)
     */
    NEEDS_DELETE,

    /** 没办成 (那几集正在恢复或新建、恢复新的一份出错、片库改名出错): 已还原 */
    FAILED,
}

/**
 * [outcome] 为 [EpisodeFileChainOutcome.DONE] 时: [assigned] 被认上、现在有这条资源下好的一份的那几集 (认回给一开始那一集的, 它排最后);
 * [dropped] 原来那一份没下完、照规矩丢掉换成被认上的那几集
 */
data class EpisodeFileChainResult(
    val outcome: EpisodeFileChainOutcome,
    val assigned: List<MediaCacheKey> = emptyList(),
    val dropped: List<MediaCacheKey> = emptyList(),
)

/**
 * 第 [key] 集改取种子里的 [incoming] 时被换下来、要问是哪一集的那一份; 不用问为 null: 本机没有这条资源的一份、那一份没下完 (换下来就丢掉)、
 * 它取的就是 [incoming] 或链里已经有主的文件 ([claimed]: 一开始那一集挑的文件与往下已经认出去的 [DisplacedCopy.InTorrent.path])、
 * 它取的文件还有别的集取着. [incoming]: 一开始那一集是用户挑的文件; 往下每一环是上一环 [DisplacedCopy.InTorrent.path]
 * (上一环是片库那份时为 null). 只读本机, 不联网
 */
suspend fun MediaDownloadManager.displacedCopyOf(key: MediaCacheKey, incoming: String?, claimed: Set<String> = emptySet()): DisplacedCopy? =
    displacedOf(copyOf(key, resourceOf(key.mediaId)), incoming, claimed, key.mediaId)

/**
 * [episodes] (这部作品的全部分集, 含 SP) 里 [displaced] (这条资源 [mediaId] 换下来的那一份) 能认给的: 去掉 [chain] 里的集 (一开始那一集与已经认过的),
 * 文件名像的排在前面 (照 [listing], 长按取到的种子里的视频; 片库那份照搬进来时记下的路径认是哪个文件, 没记的没有像的), 其余照 [episodes] 的先后.
 * [claimed] 链里已经有主的文件 (同 [displacedCopyOf]); [start] 一开始那一集与它挑的文件: [displaced] 是片库里的一份、记下的路径就是那个文件时,
 * 最前面多一项认回给它 ([HandoverChoice.backToStart]). 每一集本机这条资源的一份照种子认 (见 [displacedCopyOf]). 只读本机, 不联网
 */
suspend fun MediaDownloadManager.handoverChoices(
    mediaId: String,
    subjectId: Int,
    displaced: DisplacedCopy,
    episodes: List<EpisodeInfo>,
    chain: Set<Int>,
    listing: List<TorrentVideoFile>?,
    claimed: Set<String> = emptySet(),
    start: HandoverStart? = null,
): List<HandoverChoice> {
    val named = namedEpisodeOf(displaced, episodes, listing)
    val incoming = (displaced as? DisplacedCopy.InTorrent)?.path
    val taken = if (incoming == null) claimed else claimed + incoming
    val resource = resourceOf(mediaId)
    val choices = episodes.filter { it.episodeId !in chain }.map { episode ->
        val next = displacedOf(copyOf(MediaCacheKey(mediaId, subjectId.toString(), episode.episodeId.toString()), resource), incoming, taken, mediaId)
        HandoverChoice(
            episode = episode,
            asksNext = next is DisplacedCopy.InTorrent || next is DisplacedCopy.InLibrary,
            blocked = next == DisplacedCopy.CloudOnly,
            namedLikeIt = episode.episodeId == named,
        )
    }.sortedByDescending { it.namedLikeIt }
    // 链里已经认过一环 (问的不是一开始那一集自己那份) 才能认回给它
    val backToStart = start?.takeIf { displaced is DisplacedCopy.InLibrary && chain.size > 1 && displaced.path == it.newFile }
        ?.let { HandoverChoice(it.episode, asksNext = false, blocked = false, namedLikeIt = false, backToStart = true) }
    return listOfNotNull(backToStart) + choices
}

/**
 * 一次办完一串认集 [chain] (订阅设计 O10b): 照现在的本机重算这一串 (每一集原来那一份、换下来要问的那一份), 跟问的时候对不上就什么都不动 ([EpisodeFileChainOutcome.STALE]).
 * - 一开始那一集: 原来那份在种子目录里的改取 [EpisodeFileChain.newFile] (这条资源别的集已经下好它的照那份, 当场就是下好的; 不然回到没下完);
 *   在片库里的认给下一集, 链末在同一种子目录里已经下好了所选文件的直接接给起点, 否则由调用方照新文件下; 本机没有的不动.
 *   最后一份认回给它的 ([EpisodeFileChain.lastToStart]) 改名得到那一份,
 *   种子目录里它原来那份的记录去掉, 不从种子取新文件.
 * - 往下每一集: 改成上一环换下来的那一份 (种子目录里的: 照它的记录, 下好的当场就是下好的; 片库里的: 改名认给这一集); 这一集原来没下完的那一份丢掉,
 *   原来下好的那一份认给再下一集, 最后一环的删掉 ([EpisodeFileChain.deleteLast]). 别的资源的那几份不动.
 * - 种子目录里换下来、没有哪一集取着的文件当场在引擎后台丢数据; 片库里删掉的那几份连说明文件、字幕删.
 * 片库那几份先改名, 种子目录那几集的记录再一次改完 (先建被认上的, 再改指一开始那一集, 见 [TorrentMediaCacheStorage.changeEpisodeRecords]);
 * 记录那一步没办成时片库改的名改回去
 */
suspend fun MediaDownloadManager.changeEpisodeFiles(chain: EpisodeFileChain): EpisodeFileChainResult {
    val key = chain.key
    val episodeIds = listOf(key.episodeId) + chain.handovers.map { it.episodeId.toString() }
    if (episodeIds.toSet().size != episodeIds.size) return EpisodeFileChainResult(EpisodeFileChainOutcome.STALE)
    playbackActivity?.currentValue?.let { playing ->
        if (playing.subjectId.toString() == key.subjectId && playing.episodeId.toString() in episodeIds) {
            return EpisodeFileChainResult(EpisodeFileChainOutcome.PLAYING)
        }
    }
    val keys = episodeIds.map { MediaCacheKey(key.mediaId, key.subjectId, it) }
    val resource = resourceOf(key.mediaId)
    val copies = keys.map { copyOf(it, resource) }
    val first = copies.first()
    if (first is LocalCopy.Elsewhere) return EpisodeFileChainResult(EpisodeFileChainOutcome.NEEDS_DELETE)
    if (first is LocalCopy.Torrent && first.path == chain.newFile) {
        // 取的就是它: 不用换
        return EpisodeFileChainResult(if (chain.handovers.isEmpty()) EpisodeFileChainOutcome.DONE else EpisodeFileChainOutcome.STALE)
    }

    // 每一环换下来要问的那一份; 改取的: 一开始是新文件, 往下是上一环换下来的那份的路径; 改取过的都算链里有主的
    val displaced = ArrayList<DisplacedCopy?>(keys.size)
    val claimed = HashSet<String>()
    var incoming: String? = chain.newFile
    for (copy in copies) {
        incoming?.let { claimed += it }
        val next = displacedOf(copy, incoming, claimed, key.mediaId)
        if (next == DisplacedCopy.CloudOnly) return EpisodeFileChainResult(EpisodeFileChainOutcome.STALE)
        displaced += next
        incoming = (next as? DisplacedCopy.InTorrent)?.path
    }
    // 前几环都有换下来的 (才往下问), 最后一环换下来的要么没有、要么删、要么 (片库里的) 认回给一开始那一集
    if (chain.handovers.indices.any { displaced[it] == null }) return EpisodeFileChainResult(EpisodeFileChainOutcome.STALE)
    val last = displaced.last()
    if (chain.deleteLast && chain.lastToStart) return EpisodeFileChainResult(EpisodeFileChainOutcome.STALE)
    // 认回给一开始那一集: 最后那一份是片库里的、记下的路径就是它挑的文件
    if (chain.lastToStart && (chain.handovers.isEmpty() || last !is DisplacedCopy.InLibrary || last.path != chain.newFile)) {
        return EpisodeFileChainResult(EpisodeFileChainOutcome.STALE)
    }
    if (last != null && !chain.deleteLast && !chain.lastToStart) return EpisodeFileChainResult(EpisodeFileChainOutcome.STALE)
    if (first is LocalCopy.Library && chain.handovers.isEmpty()) return EpisodeFileChainResult(EpisodeFileChainOutcome.NEEDS_DELETE)
    if (first == null) return EpisodeFileChainResult(EpisodeFileChainOutcome.DONE)

    // 第 index 集拿到 [from] 那一份: 分集照这一集, 建立时刻照那一份原来的 (同一个文件只是换了集)
    val metadataOf = { index: Int, from: MediaCache ->
        if (index == 0) first.cache.metadata.copy(creationTime = from.metadata.creationTime)
        else assignedMetadata(first.cache.metadata, chain.handovers[index - 1], from.metadata.creationTime)
    }
    val torrentChanges = ArrayList<EpisodeRecordChange>()
    val libraryChanges = ArrayList<LibraryCopyChange>()
    val assigned = ArrayList<MediaCacheKey>()
    val dropped = ArrayList<MediaCacheKey>()
    val cloudDrops = ArrayList<LocalCopy.Elsewhere>()
    if (first is LocalCopy.Torrent) {
        val origin = first.cache.origin
        torrentChanges += if (chain.lastToStart) {
            // 认回给它的是片库里那一份: 种子目录里这一集的记录去掉 (原来那份已经认给下一集)
            EpisodeRecordChange(origin, first.cache.metadata, null)
        } else {
            val record = first.record ?: TorrentCacheEpisodeEntity(mediaId = origin.mediaId, episodeId = key.episodeId)
            // 这个种子文件夹里别的集已经下好了这个文件: 照那份记的, 当场就是下好的
            val finished = first.engine.finishedRecordOf(origin.mediaId, chain.newFile)
            EpisodeRecordChange(
                origin,
                first.cache.metadata,
                record.copy(pathInTorrent = chain.newFile, completed = finished != null, downloadSize = finished?.downloadSize ?: 0),
            )
        }
    }
    for (index in 1 until keys.size) {
        val own = copies[index]
        when (val source = copies[index - 1]) {
            // 上一环换下来的那一份是种子目录里的: 这一集照它的记录, 记在它那个种子文件夹 (它的资源编号) 下 (下好的当场就是下好的);
            // 这一集原来那份在同一个种子的别的文件夹里 (别的站的编号) 的, 那份记录去掉
            is LocalCopy.Torrent -> {
                val origin = source.cache.origin
                torrentChanges += EpisodeRecordChange(origin, metadataOf(index, source.cache), checkNotNull(source.record).copy(episodeId = episodeIds[index]))
                if (own is LocalCopy.Torrent && own.cache.origin.mediaId != origin.mediaId) {
                    torrentChanges += EpisodeRecordChange(own.cache.origin, own.cache.metadata, null)
                }
                assigned += MediaCacheKey(origin.mediaId, key.subjectId, episodeIds[index])
            }

            // 片库里的: 改名认给这一集; 这一集在种子目录里原来那一份的记录去掉
            is LocalCopy.Library -> {
                libraryChanges += LibraryCopyChange(source.cache.origin.mediaId, source.cache.metadata, metadataOf(index, source.cache))
                if (own is LocalCopy.Torrent) torrentChanges += EpisodeRecordChange(own.cache.origin, own.cache.metadata, null)
                assigned += MediaCacheKey(source.cache.origin.mediaId, key.subjectId, episodeIds[index])
            }

            else -> return EpisodeFileChainResult(EpisodeFileChainOutcome.STALE)
        }
        when (own) {
            is LocalCopy.Torrent -> if (!own.finished) dropped += own.cache.mediaCacheKey
            is LocalCopy.Elsewhere -> {
                dropped += own.cache.mediaCacheKey
                cloudDrops += own
            }

            else -> {}
        }
    }
    // 起点在片库时没有种子记录可改指。链末因所选文件已有主 (claimed) 而免问的，
    // 要在同一批写入里给起点建好记录，才能移走链末的引用，避免把用户挑中的成片当成无人引用的文件。
    val tail = copies.last()
    if (first is LocalCopy.Library && tail is LocalCopy.Torrent && tail.finished &&
        tail.cache.origin.mediaId == key.mediaId && tail.path == chain.newFile
    ) {
        torrentChanges += EpisodeRecordChange(tail.cache.origin, metadataOf(0, tail.cache), checkNotNull(tail.record).copy(episodeId = key.episodeId))
        assigned += key
    }
    // 最后一环换下来的是片库那份: 删掉, 或认回给一开始那一集 (种子目录里的那份记录已经换成了别的, 文件没人取着就丢数据)
    if (last is DisplacedCopy.InLibrary && (chain.deleteLast || chain.lastToStart)) {
        val copy = (copies.last() as LocalCopy.Library).cache
        libraryChanges += LibraryCopyChange(copy.origin.mediaId, copy.metadata, if (chain.lastToStart) metadataOf(0, copy) else null)
        if (chain.lastToStart) assigned += MediaCacheKey(copy.origin.mediaId, key.subjectId, key.episodeId)
    }

    val reassignment: LibraryReassignment? = if (libraryChanges.isEmpty()) null else {
        val library = storages.filterIsInstance<LibraryMediaCacheStorage>().single()
        when (val result = library.reassignCopies(libraryChanges)) {
            is LibraryReassignResult.Done -> result.reassignment
            LibraryReassignResult.Moving -> return EpisodeFileChainResult(EpisodeFileChainOutcome.LIBRARY_MOVING)
            LibraryReassignResult.Missing -> return EpisodeFileChainResult(EpisodeFileChainOutcome.STALE)
            LibraryReassignResult.Failed -> return EpisodeFileChainResult(EpisodeFileChainOutcome.FAILED)
        }
    }
    if (torrentChanges.isNotEmpty()) {
        val torrent = copies.filterIsInstance<LocalCopy.Torrent>().first()
        if (!torrent.storage.changeEpisodeRecords(torrentChanges)) {
            reassignment?.undo()
            return EpisodeFileChainResult(EpisodeFileChainOutcome.FAILED)
        }
    }
    reassignment?.commit()
    // 网盘里没下完的那几份: 这几集改成了被认上的那一份, 网盘那份删掉
    for (drop in cloudDrops) drop.storage.deleteFirst { it.mediaCacheKey == drop.cache.mediaCacheKey }
    logger.info {
        "Episode files of ${key.mediaId}: episode ${key.episodeId} takes ${chain.newFile}, handed over to ${episodeIds.drop(1)}, " +
                "last deleted: ${chain.deleteLast}, last back to the start: ${chain.lastToStart}"
    }
    return EpisodeFileChainResult(EpisodeFileChainOutcome.DONE, assigned = assigned, dropped = dropped)
}

/** 一集本机这条资源的那一份在哪 */
private sealed interface LocalCopy {
    val cache: MediaCache

    /**
     * 种子目录里的 (本机 BT 引擎); [record] 它的剧集记录. [finished] 它取的文件真下完了 (下完以后还在做种、分享率没到的也算, 见 [copyFileStateOf]):
     * 记录的完成标记要等做种结束才写, 不能拿它决定要不要问、能不能丢
     */
    class Torrent(
        val storage: TorrentMediaCacheStorage,
        val engine: TorrentMediaCacheEngine,
        override val cache: MediaCache,
        val record: TorrentCacheEpisodeEntity?,
        val finished: Boolean,
    ) : LocalCopy {
        val path: String? get() = record?.pathInTorrent?.takeIf { it.isNotEmpty() }
    }

    /** 搬进片库的 (都是下好的) */
    class Library(val storage: LibraryMediaCacheStorage, override val cache: MediaCache) : LocalCopy

    /** 别的存储里的 (网盘) */
    class Elsewhere(val storage: MediaCacheStorage, override val cache: MediaCache, val finished: Boolean) : LocalCopy
}

/** 认集照的那条资源: 资源编号 [mediaId], 它的种子 [hash] (照本机那一份的资源认; 认不出种子为 null, 只照编号) */
private class ChainResource(val mediaId: String, val hash: String?)

/** [mediaId] 这条资源: 种子照本机那几份里编号是它的那一份的资源认 */
private suspend fun MediaDownloadManager.resourceOf(mediaId: String): ChainResource {
    val origin = storages.firstNotNullOfOrNull { storage -> storage.listFlow.first().firstOrNull { it.origin.mediaId == mediaId }?.origin }
    return ChainResource(mediaId, origin?.let { torrentHashOf(it) })
}

/** 第 [key] 集本机 [resource] 这条资源的一份: 先照编号, 再照种子 (别的站列出的同一个种子, 编号不同) */
private suspend fun MediaDownloadManager.copyOf(key: MediaCacheKey, resource: ChainResource): LocalCopy? {
    val sameEpisode = { cache: MediaCache -> cache.metadata.subjectId == key.subjectId && cache.metadata.episodeId == key.episodeId }
    val found = storages.firstNotNullOfOrNull { storage -> storage.listFlow.first().firstOrNull { it.mediaCacheKey == key }?.let { storage to it } }
        ?: resource.hash?.let { hash ->
            storages.firstNotNullOfOrNull { storage ->
                storage.listFlow.first().firstOrNull { sameEpisode(it) && torrentHashOf(it.origin) == hash }?.let { storage to it }
            }
        }
        ?: return null
    val (storage, cache) = found
    val engine = storage.engine as? TorrentMediaCacheEngine
    return when {
        storage is LibraryMediaCacheStorage -> LocalCopy.Library(storage, cache)
        storage is TorrentMediaCacheStorage && engine != null && !engine.engineKey.isCloud -> LocalCopy.Torrent(
            storage, engine, cache,
            record = engine.episodeRecordOf(cache.origin.mediaId, key.episodeId),
            finished = engine.fileStateOf(cache)?.downloaded == true,
        )

        else -> LocalCopy.Elsewhere(storage, cache, cache.isFinished())
    }
}

/**
 * [copy] 换下来要不要问. [incoming] 与 [claimed] 只对在 [baseMediaId] 那个种子文件夹里的算数: 同一个种子在别的文件夹里的那一份 (别的站的链接写法)
 * 是另一个文件, 不是链里那一个
 */
private suspend fun MediaDownloadManager.displacedOf(copy: LocalCopy?, incoming: String?, claimed: Set<String>, baseMediaId: String): DisplacedCopy? = when (copy) {
    null -> null
    is LocalCopy.Torrent -> {
        val path = copy.path
        val sameFolder = copy.cache.origin.mediaId == baseMediaId
        when {
            !copy.finished || path == null -> null
            sameFolder && (path == incoming || path in claimed) -> null
            copy.engine.isFileUsedByOthers(copy.cache.origin.mediaId, path, setOf(copy.cache.metadata.episodeId)) -> null
            else -> DisplacedCopy.InTorrent(path)
        }
    }

    is LocalCopy.Library -> DisplacedCopy.InLibrary(libraryPathInTorrentOf(copy.cache.origin.mediaId, copy.cache.metadata.episodeId))
    is LocalCopy.Elsewhere -> if (copy.finished) DisplacedCopy.CloudOnly else null
}

/**
 * 被换下来的那一份 [displaced] 是种子里的哪个文件 (完整路径, 认集弹窗每一环写问的是哪个文件): 种子目录里的照它取的;
 * 片库里的照搬进片库时记下的路径; 没记的 (片库里原有的、外面放进去的) 与网盘的为 null, 认不出
 */
fun torrentPathOf(displaced: DisplacedCopy): String? = when (displaced) {
    is DisplacedCopy.InTorrent -> displaced.path
    is DisplacedCopy.InLibrary -> displaced.path
    DisplacedCopy.CloudOnly -> null
}

/** 被换下来的那个文件的名字认出的那一集 (只认出一集时; 认不出是哪个文件的没有) */
private fun namedEpisodeOf(displaced: DisplacedCopy, episodes: List<EpisodeInfo>, listing: List<TorrentVideoFile>?): Int? {
    val path = torrentPathOf(displaced) ?: return null
    val named = listing?.firstOrNull { it.path == path }?.episodes ?: run {
        val fileName = path.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
        titleEpisodesOf(RawTitleParser.getDefault().parse(fileName, null).episodeRange, episodes)
    }
    return (named as? TitleEpisodes.Single)?.episode?.episodeId
}

/** 被认上的那一集的元数据: 同一部 ([from] 的作品信息), 分集照 [episode], 建立时刻 [creationTime] 照认给它的那一份原来的 */
private fun assignedMetadata(from: MediaCacheMetadata, episode: EpisodeInfo, creationTime: Long): MediaCacheMetadata = from.copy(
    episodeId = episode.episodeId.toString(),
    episodeSort = episode.sort,
    episodeEp = episode.ep,
    episodeName = episode.displayName,
    creationTime = creationTime,
    autoCached = false,
    paused = false,
)

private val logger = logger<MediaDownloadManager>()
