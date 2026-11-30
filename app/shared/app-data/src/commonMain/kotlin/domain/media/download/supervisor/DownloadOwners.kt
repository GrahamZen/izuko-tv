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
import me.him188.ani.utils.io.SystemPath
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days

/**
 * 下载监督记的归属 (存 [FILE_NAME]): 哪一份下载是谁要的、同一条资源连着建不成几次. 没记的下载归 [DownloadOwner.Other].
 *
 * 单存一份, 不写进缓存的元数据: 下载与它的持久记录都没了以后, 还要认得出那一份是谁的 ([Presence.GONE]).
 * 清理不等用的人回话:
 * - [Presence.GONE] 的留 [KEEP_GONE] 自动清 ([reconcile]);
 * - 取消、删掉当场清 ([forget]);
 * - 同一个人同一集新建了一份 ([recorded]), 那一集已经没了的几条一起清掉.
 * 建不成的次数也留 [KEEP_GONE].
 */
class DownloadOwners internal constructor(private val store: Store) {
    internal interface Store {
        suspend fun read(): DownloadOwnersState?
        suspend fun write(state: DownloadOwnersState): Boolean
    }

    private val lock = Mutex()
    private val mutableState = MutableStateFlow<DownloadOwnersState?>(null)

    /** 记的 (第一次收时读盘) */
    internal val state: Flow<DownloadOwnersState> = flow {
        load()
        emitAll(mutableState.filterNotNull())
    }

    /** [cacheId] 是谁的 */
    suspend fun ownerOf(cacheId: String): DownloadOwner = loaded().copies[cacheId]?.owner ?: DownloadOwner.Other

    /** 建好了 [cacheId]: 记下归属, 清掉同一个人同一集已经没了的几条与这条资源建不成的次数 */
    internal suspend fun recorded(cacheId: String, copy: OwnedCopy) = update { state ->
        state.copy(
            copies = state.copies.filterNot { (id, owned) ->
                id == cacheId || (owned.goneSinceMillis != null && owned.owner == copy.owner && owned.subjectId == copy.subjectId && owned.episodeId == copy.episodeId)
            } + (cacheId to copy),
            attempts = state.attempts.filterNot { it.isFor(copy.owner, copy.subjectId, copy.episodeId, copy.mediaId) },
        )
    }

    /** 不再记 [cacheId] (取消了、删了) */
    internal suspend fun forget(cacheId: String) = update { state ->
        if (cacheId in state.copies) state.copy(copies = state.copies - cacheId) else state
    }

    /** 同一个人、同一集、同一条资源又建不成一次; 给出连着建不成的次数 */
    internal suspend fun failedAttempt(owner: DownloadOwner, subjectId: Int, episodeId: Int, mediaId: String, now: Long): Int {
        var attempts = 0
        update { state ->
            val previous = state.attempts.firstOrNull { it.isFor(owner, subjectId, episodeId, mediaId) }
            attempts = (previous?.attempts ?: 0) + 1
            state.copy(
                attempts = state.attempts.filterNot { it === previous } + CreateAttempts(owner, subjectId, episodeId, mediaId, attempts, now),
            )
        }
        return attempts
    }

    /**
     * 照此刻看到的对一遍: [gone] 里的记下从几点没了 (又出现了的不算没了), 没了超过 [KEEP_GONE] 的清掉;
     * 建不成的次数超过 [KEEP_GONE] 没再试的也清掉.
     */
    internal suspend fun reconcile(gone: Set<String>, now: Long) = update { state ->
        val keep = KEEP_GONE.inWholeMilliseconds
        val copies = state.copies.mapValues { (id, copy) ->
            when {
                id !in gone -> if (copy.goneSinceMillis == null) copy else copy.copy(goneSinceMillis = null)
                copy.goneSinceMillis == null -> copy.copy(goneSinceMillis = now)
                else -> copy
            }
        }.filterValues { it.goneSinceMillis == null || now - it.goneSinceMillis < keep }
        state.copy(copies = copies, attempts = state.attempts.filter { now - it.lastAtMillis < keep })
    }

    private suspend fun loaded(): DownloadOwnersState {
        load()
        return mutableState.value ?: DownloadOwnersState()
    }

    private suspend fun load() {
        if (mutableState.value != null) return
        lock.withLock {
            if (mutableState.value == null) mutableState.value = store.read() ?: DownloadOwnersState()
        }
    }

    private suspend fun update(transform: (DownloadOwnersState) -> DownloadOwnersState) {
        load()
        lock.withLock {
            val current = mutableState.value ?: DownloadOwnersState()
            val next = transform(current)
            if (next == current) return
            mutableState.value = next
            store.write(next)
        }
    }

    companion object {
        const val FILE_NAME = "download_owners.json"

        /** 没了的那几条、建不成的次数至多留这么久 */
        val KEEP_GONE: Duration = 30.days

        /** 换电视时这个文件不搬: 缓存不跟着搬 */
        val deviceMigrationRules: DeviceMigrationFileRules = DeviceMigrationFileRules(listOf(DataFileRule.Excluded(FILE_NAME)))

        internal fun inFile(file: SystemPath): DownloadOwners = DownloadOwners(FileDownloadOwnersStore(file))
    }
}

/**
 * 记的: 各份下载的归属 ([copies], 键是 cacheId) 与建不成的次数 ([attempts]).
 */
@Serializable
internal data class DownloadOwnersState(
    val copies: Map<String, OwnedCopy> = emptyMap(),
    val attempts: List<CreateAttempts> = emptyList(),
)

/**
 * 一份记了归属的下载: 谁的、哪一集哪一条资源、几点建的; [goneSinceMillis] 第一次看到它没了 ([Presence.GONE]) 的时刻, 还在为 null.
 */
@Serializable
internal data class OwnedCopy(
    val owner: DownloadOwner,
    val subjectId: Int,
    val episodeId: Int,
    val mediaId: String,
    val createdAtMillis: Long,
    val goneSinceMillis: Long? = null,
)

/** 同一个人、同一集、同一条资源连着建不成的次数, 最近一次在 [lastAtMillis] */
@Serializable
internal data class CreateAttempts(
    val owner: DownloadOwner,
    val subjectId: Int,
    val episodeId: Int,
    val mediaId: String,
    val attempts: Int,
    val lastAtMillis: Long,
) {
    fun isFor(owner: DownloadOwner, subjectId: Int, episodeId: Int, mediaId: String): Boolean =
        this.owner == owner && this.subjectId == subjectId && this.episodeId == episodeId && this.mediaId == mediaId
}

private class FileDownloadOwnersStore(file: SystemPath) : DownloadOwners.Store {
    private val json = JsonUserDataFile(file, DownloadOwnersState.serializer())
    override suspend fun read(): DownloadOwnersState? = json.read()
    override suspend fun write(state: DownloadOwnersState): Boolean = json.write(state)
}
