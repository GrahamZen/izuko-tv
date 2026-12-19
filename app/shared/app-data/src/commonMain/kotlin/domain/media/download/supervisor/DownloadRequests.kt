/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download.supervisor

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import me.him188.ani.app.data.persistent.JsonUserDataFile
import me.him188.ani.app.domain.devicemigration.DataFileRule
import me.him188.ani.app.domain.devicemigration.DeviceMigrationFileRules
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.utils.httpdownloader.DownloadRejection
import me.him188.ani.utils.io.SystemPath

/**
 * 下载那边记的 (存 [FILE_NAME]): 各条请求、请求建的各份.
 * 下载列表与缓存的持久记录里没有这些: 下载与它的持久记录都没了以后, 还要认得出那一份是谁的.
 *
 * - 请求按「一个人一集」一条 ([StoredRequest]); 换了资源、用户重挑是新的一回 ([StoredRequest.generation]), 建不成的次数从头数.
 * - 各份 ([OwnedCopy]) 记着是哪一回建的; 删成了的 ([Presence.GONE]) 当场不再记 (删了就不算谁的了), 读不到的 ([Presence.UNREADABLE]) 留着.
 * - 换电视时这个文件不搬 (缓存不跟着搬).
 */
class DownloadRequests internal constructor(private val store: Store) {
    internal interface Store {
        suspend fun read(): DownloadRequestsState?
        suspend fun write(state: DownloadRequestsState): Boolean

        /** 上一次 [read] 读出了错 (不是没有文件、不是内容读不懂): 不能当成空的 */
        val readFailed: Boolean get() = false
    }

    private val lock = Mutex()
    private val mutableState = MutableStateFlow<DownloadRequestsState?>(null)

    /** 内存里的改了而上一次写盘没写成: 下一次改时就算没变也再写 */
    private var dirty = false

    /** 记的 (第一次收时读盘) */
    internal val state: Flow<DownloadRequestsState> = flow {
        load()
        emitAll(mutableState.filterNotNull())
    }

    /** 此刻记的 (还没读时读一次) */
    internal suspend fun current(): DownloadRequestsState {
        load()
        return mutableState.value ?: DownloadRequestsState()
    }

    /** 此刻记的 (还没读时读一次); 读盘出了错、还没读成为 null (不拿空的当成记着的) */
    internal suspend fun loaded(): DownloadRequestsState? {
        load()
        return mutableState.value
    }

    /**
     * 照 [transform] 改一次 (改完的写盘; 写不进返回 false, 内存里照改完的, 下一次改时再写 —— 那一次就算没变也写, 写成了才算).
     * 读盘出了错 (不是没有文件) 时不改、返回 false, 下一次再读 (不拿空的当成记着的).
     */
    internal suspend fun update(transform: (DownloadRequestsState) -> DownloadRequestsState): Boolean {
        load()
        return lock.withLock {
            val current = mutableState.value ?: return@withLock false
            val next = transform(current)
            if (next == current && !dirty) return@withLock true
            mutableState.value = next
            store.write(next).also { dirty = !it }
        }
    }

    private suspend fun load() {
        if (mutableState.value != null) return
        lock.withLock {
            if (mutableState.value != null) return@withLock
            val read = store.read()
            // 读出错的不当成空的 (下一次再读); 没有文件、内容读不懂的从空的起
            if (read == null && store.readFailed) return@withLock
            mutableState.value = read ?: DownloadRequestsState()
        }
    }

    companion object {
        const val FILE_NAME = "download_requests.json"

        /** 换电视时这个文件不搬: 缓存不跟着搬 */
        val deviceMigrationRules: DeviceMigrationFileRules = DeviceMigrationFileRules(listOf(DataFileRule.Excluded(FILE_NAME)))

        internal fun inFile(file: SystemPath): DownloadRequests = DownloadRequests(FileDownloadRequestsStore(file))
    }
}

/**
 * 下载那边记的: 请求 [requests]、各份的归属 [copies] (键是 cacheId).
 */
@Serializable
internal data class DownloadRequestsState(
    val requests: List<StoredRequest> = emptyList(),
    val copies: Map<String, OwnedCopy> = emptyMap(),
) {
    fun requestOf(owner: DownloadOwner, episodeId: Int): StoredRequest? = requests.firstOrNull { it.request.owner == owner && it.request.episodeId == episodeId }

    /** [stored] 这一回建的那一份; 还没建为 null */
    fun copyOf(stored: StoredRequest): String? =
        copies.entries.firstOrNull { (_, copy) -> copy.owner == stored.request.owner && copy.episodeId == stored.request.episodeId && copy.generation == stored.generation }?.key

    /**
     * 交了 [request] 之后的样子, 此刻 [now], 新的一回记成 [generation]:
     * 同一个人同一集同一条资源、同一个请求编号 ([DownloadRequest.requestId]) 的是同一条 (别的几项照新交的); 换了资源、换了编号的顶替旧的.
     */
    fun submitted(request: DownloadRequest, generation: Long, now: Long): DownloadRequestsState {
        val existing = requestOf(request.owner, request.episodeId)
        val same = existing != null && existing.request.media.mediaId == request.media.mediaId && existing.request.requestId == request.requestId
        val stored = if (same) existing!!.copy(request = request) else StoredRequest(request, generation = generation, submittedAtMillis = now)
        val others = requests.filterNot { it.request.owner == request.owner && it.request.episodeId == request.episodeId }
        return copy(requests = others + stored)
    }

    /** 撤回 [owner] 的 [episodeIds] 那几集 (null = 全部) 的请求 */
    fun withdrawn(owner: DownloadOwner, episodeIds: Set<Int>?): DownloadRequestsState =
        copy(requests = requests.filterNot { it.request.owner == owner && (episodeIds == null || it.request.episodeId in episodeIds) })

    /**
     * [cacheId] 没了 (删掉了, 或已经不在了): 不再记它; 它是哪一条请求这一回建的, 那一条记成那一份没了 (不再建).
     */
    fun forgotten(cacheId: String): DownloadRequestsState {
        val owned = copies[cacheId]
        return copy(
            requests = if (owned == null) requests else requests.map {
                val built = it.request.owner == owned.owner && it.request.episodeId == owned.episodeId && it.generation == owned.generation
                if (built && !it.copyGone) it.copy(copyGone = true) else it
            },
            copies = copies - cacheId,
        )
    }

    /** [stored] 还没有这一回的那一份, 同一个人同一集同一条资源已经有一份 ([cacheId], 别的回建的): 认作这一回的 */
    fun adopted(stored: StoredRequest, cacheId: String): DownloadRequestsState {
        val owned = copies[cacheId] ?: return this
        return copy(
            copies = copies + (cacheId to owned.copy(generation = stored.generation, lineageKey = stored.request.lineageKey ?: owned.lineageKey, picked = stored.request.picked)),
        )
    }

    /**
     * 照此刻看到的对一遍: [gone] 里的 (删成了: 下载列表里没有、持久记录也没了; 缓存页、手机控制台、看过后删的都是) 不再记它的归属,
     * 同一集同一条再缓存 (同一个 cacheId) 是新的一份, 不认回去. 一条请求这一回建的那一份没了的, 记下那一份没了.
     */
    fun reconciled(gone: Set<String>, finished: Map<String, Long> = emptyMap()): DownloadRequestsState {
        val copies = copies.filterKeys { it !in gone }.mapValues { (id, copy) ->
            // 看着下完的时刻只记第一次
            finished[id]?.takeIf { copy.finishedAtMillis == null }?.let { copy.copy(finishedAtMillis = it) } ?: copy
        }
        val requests = requests.map { stored ->
            if (stored.copyGone) return@map stored
            val cacheId = copyOf(stored) ?: return@map stored
            if (cacheId !in gone) return@map stored
            stored.copy(copyGone = true)
        }
        return copy(
            requests = requests,
            copies = copies,
        )
    }
}

/**
 * 一条请求记着的: 请求本身 [request], 第几回 [generation] (同一个人同一集里递增), 这一回什么时候交的; 这一回连着建不成几次、最近一次的原因与时刻;
 * 这一回建的那一份没了没有 [copyGone] (没了不再建: 删的人不要它了);
 * 最近一次建不成时视频地址那边明确拒绝的原因 [rejection] (地区、权限、链接失效、证书; 别的为 null);
 * 连不上的从几点起 [unreachableSince] (头一回连不上的开始, 计过一回的是那一回完的时刻; 那以后外面没有一个数据源答上来过的不计进 [attempts]), 没有为 0.
 */
@Serializable
internal data class StoredRequest(
    val request: DownloadRequest,
    val generation: Long,
    val submittedAtMillis: Long,
    val attempts: Int = 0,
    val lastFailure: String? = null,
    val lastAttemptAtMillis: Long = 0,
    val copyGone: Boolean = false,
    val rejection: DownloadRejection? = null,
    val unreachableSince: Long = 0,
) {
    /** 跟 [other] 是同一个人同一集的同一回 */
    fun isGeneration(other: StoredRequest): Boolean =
        request.owner == other.request.owner && request.episodeId == other.request.episodeId && generation == other.generation
}

/**
 * 一份记了归属的下载: 谁的、哪一集哪一条资源、哪一回请求建的、几点建的;
 * [finishedAtMillis] 看着它下完的时刻 (见 [SupervisedDownload.finishedAtMillis]), 还没下完或不知道为 null;
 * [lineageKey] 建它的那条请求从哪一路下的 (见 [DownloadRequest.lineageKey]), 不知道为 null; [picked] 建它的那条请求是用户亲手挑的;
 * [borrowedSlot] 建它时借的名额 (见 [DownloadQueue.Admission]), 没借为 null.
 */
@Serializable
internal data class OwnedCopy(
    val owner: DownloadOwner,
    val subjectId: Int,
    val episodeId: Int,
    val mediaId: String,
    val generation: Long,
    val createdAtMillis: Long,
    val finishedAtMillis: Long? = null,
    val lineageKey: String? = null,
    val picked: Boolean = false,
    val borrowedSlot: String? = null,
) {
    /** 这一份的完整身份 (资源、作品、分集; 展示用的 cacheId 是哈希拼出来的, 会撞) */
    val key: MediaCacheKey get() = MediaCacheKey(mediaId, subjectId.toString(), episodeId.toString())

    /** [download] 就是这一份 (完整身份对得上, 不只是 cacheId 一样) */
    fun isOf(download: SupervisedDownload): Boolean =
        download.mediaId == mediaId && download.subjectId == subjectId && download.episodeId == episodeId
}

private class FileDownloadRequestsStore(file: SystemPath) : DownloadRequests.Store {
    private val json = JsonUserDataFile(file, DownloadRequestsState.serializer())
    override suspend fun read(): DownloadRequestsState? = json.read()
    override suspend fun write(state: DownloadRequestsState): Boolean = json.write(state)
    override val readFailed: Boolean get() = json.readFailed
}
