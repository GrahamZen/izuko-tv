/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import me.him188.ani.app.data.persistent.JsonFileCache
import me.him188.ani.utils.io.SystemPath

/**
 * 跟一台电视同步到哪了 (手机记, 每台电视按控制台地址一条): 那时电视是哪个用户 [tvProfileId], 电视上次回的时间点 [down] (电视的钟, 下次带上),
 * 上次发给它时本机的时间点 [up] (本机的钟, 之后变过的下次再发); [downloading] 是那时电视上开着自动下载的订阅 (作品), 手机上取消订阅时照它写清楚后果。
 */
@Serializable
data class TvSyncPeer(
    val tvProfileId: Int? = null,
    val down: Long? = null,
    val up: Long? = null,
    val downloading: Set<Int> = emptySet(),
)

@Serializable
internal data class TvSyncLedgerData(
    /** 这个用户档的观看数据是哪个 Bangumi 账号的 (见 [TvSyncStore.claim]); 没同步过、本地用户为 null */
    val owner: Int? = null,
    /** 从对方合进来的那几集: 集 → 合进来的时刻 (本机的钟), 见 [changedSince] */
    val mergedAt: Map<Int, Long> = emptyMap(),
    /** 手机这边: 控制台地址 → 跟那台电视同步到哪 */
    val peers: Map<String, TvSyncPeer> = emptyMap(),
)

/**
 * 同步的账本 (这个用户一份, 存在数据目录的一个小文件里; 两边都有): 哪几集是从对方合进来的、什么时候 (算「本机什么时候变的」用,
 * 见 [changedSince]), 手机这边再记跟每台电视同步到哪 ([TvSyncPeer])。见 docs/contributing/code/tv-sync.md。
 */
class TvSyncLedger(file: SystemPath) {
    private val cache = JsonFileCache(file, TvSyncLedgerData.serializer())
    private val mutex = Mutex()
    private var loaded: TvSyncLedgerData? = null

    private suspend fun data(): TvSyncLedgerData = loaded ?: (cache.read() ?: TvSyncLedgerData()).also { loaded = it }

    suspend fun owner(): Int? = mutex.withLock { data().owner }

    suspend fun setOwner(owner: Int?) = mutex.withLock {
        val next = data().copy(owner = owner)
        cache.write(next)
        loaded = next
    }

    /** 换成 [owner] 的观看数据了: 跟谁同步到哪都重新记 */
    suspend fun startOver(owner: Int) = mutex.withLock {
        val next = TvSyncLedgerData(owner)
        cache.write(next)
        loaded = next
    }

    suspend fun mergedAt(): Map<Int, Long> = mutex.withLock { data().mergedAt }

    /** [episodeIds] 这几集刚从对方合进来, 时刻 [at] (本机的钟) */
    suspend fun recordMerged(episodeIds: Collection<Int>, at: Long) {
        if (episodeIds.isEmpty()) return
        mutex.withLock {
            val current = data()
            val next = current.copy(mergedAt = current.mergedAt + episodeIds.associateWith { at })
            cache.write(next)
            loaded = next
        }
    }

    suspend fun peer(key: String): TvSyncPeer? = mutex.withLock { data().peers[key] }

    suspend fun peers(): Collection<TvSyncPeer> = mutex.withLock { data().peers.values }

    /** 记下跟 [key] 那台电视同步到哪; null = 忘掉 (下次全部重来) */
    suspend fun setPeer(key: String, peer: TvSyncPeer?) {
        mutex.withLock {
            val current = data()
            val next = current.copy(peers = if (peer == null) current.peers - key else current.peers + (key to peer))
            cache.write(next)
            loaded = next
        }
    }
}

/**
 * 本机的播放记录变了 (存了进度、删了记录): 播放记录仓库的 `onDirtyChanged` 接到这里 (同上游接到它的播放记录同步器),
 * 手机这边连着电视时据此隔一会儿合成一次同步 (见 docs/contributing/code/tv-sync.md)。
 */
object TvSyncEvents {
    private val _historyChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val historyChanged: SharedFlow<Unit> = _historyChanged.asSharedFlow()

    fun onHistoryChanged() {
        _historyChanged.tryEmit(Unit)
    }
}
