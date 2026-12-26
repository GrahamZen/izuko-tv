/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.data.persistent.JsonUserDataFile
import me.him188.ani.app.domain.subscription.SubscriptionSync
import me.him188.ani.app.domain.subscription.SyncedSubscriptions
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/** 收起来的一个账号的播放记录与订阅 */
@Serializable
internal data class TvSyncShelvedWatching(
    val history: List<EpisodeHistory> = emptyList(),
    val subscriptions: SyncedSubscriptions = SyncedSubscriptions(),
)

/**
 * 这个用户档的播放记录与订阅是哪个 Bangumi 账号的 (记在 [ledger]): 同步过之后换了账号时, 把上一个账号的收进 [shelfFile], 登录回去时放回来,
 * 不会同步给新账号。观看数据以外的同样, 见 TvSyncItems。
 */
internal class TvSyncWatchingOwner(
    private val ledger: TvSyncLedger,
    shelfFile: SystemPath,
    private val subscriptions: SubscriptionSync,
    /** 本机全部播放记录, 含墓碑 */
    private val readHistory: suspend () -> List<EpisodeHistory>,
    private val clearHistory: suspend () -> Unit,
    private val mergeHistory: suspend (List<EpisodeHistory>) -> Unit,
) {
    private val logger = logger<TvSyncWatchingOwner>()
    private val shelf = JsonUserDataFile(shelfFile, MapSerializer(Int.serializer(), TvSyncShelvedWatching.serializer()))
    private val lock = Mutex()

    /**
     * 这个用户档此刻是 [identity]。换了 Bangumi 账号时换成他的: 开着自动下载的订阅留在这台设备上 (取消会删掉没下完的), 算新账号的。
     * 返回 false = 没收成, 先别同步。
     *
     * @param begin 要同步了, 还没有主人就归他; false = 只是登录了, 没同步过的不管
     */
    suspend fun claim(identity: TvSyncIdentity, begin: Boolean): Boolean = lock.withLock {
        val id = identity.bangumiId
        val owner = ledger.owner()
        when {
            owner == id -> {}
            // 本地用户改成 Bangumi 用户、改回来: 还是那个人
            owner == null || id == null -> if (begin) ledger.setOwner(id)
            else -> return@withLock withContext(NonCancellable) { switch(from = owner, to = id) }
        }
        true
    }

    private suspend fun switch(from: Int, to: Int): Boolean {
        val shelved = shelf.read().orEmpty()
        val subscribed = subscriptions.read()
        if (shelf.readFailed || subscribed == null) return false
        // 上一次收到一半应用没了: 已经收起来的并进去
        val kept = shelved[from]
        val history = readHistory()
        val leaving = TvSyncShelvedWatching(
            history = (history + newerHistory(history, kept?.history.orEmpty())).associateBy { it.episodeId }.values.toList(),
            subscriptions = subscribed.copy(subjects = (subscribed.subjects + kept?.subscriptions?.subjects.orEmpty()).distinctBy { it.subjectId }),
        )
        if (!shelf.write(shelved + (from to leaving))) return false
        clearHistory()
        subscriptions.leave()
        ledger.startOver(to)
        val returning = shelved[to]
        logger.info { "TV sync: the account on this device changed, ${leaving.history.size} records set aside, ${returning?.history?.size ?: 0} put back" }
        if (returning != null) {
            mergeHistory(returning.history)
            subscriptions.merge(returning.subscriptions.copy(first = true))
            shelf.write(shelved + (from to leaving) - to)
        }
        return true
    }
}
