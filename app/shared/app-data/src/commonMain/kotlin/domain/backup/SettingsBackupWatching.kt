/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.domain.backup

import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.subscription.SyncedSubscriptions
import me.him188.ani.app.domain.tvremote.TvSyncIdentity
import me.him188.ani.app.domain.tvremote.TvSyncStore
import me.him188.ani.app.domain.tvremote.sync.TvSyncItems

/** 设置备份读写观看数据 (播放记录与订阅), 规则同手机与电视之间的同步, 只是只添加 */
interface SettingsBackupWatching {
    /**
     * 登录了 [bangumiId] 这个账号: 上一个账号的播放记录、订阅与同步的别的内容收起来, 之后写进来的才算这个账号的
     * (同 TvSyncAccountFollower, 它晚一点才收到登录的变化). 没收成为 false
     */
    suspend fun switchAccount(bangumiId: Int): Boolean

    /** 全部播放记录, 含删掉的 */
    suspend fun readHistory(): List<EpisodeHistory>

    /** 同一集留较新的那边 */
    suspend fun mergeHistory(incoming: List<EpisodeHistory>)

    /** 这个用户的订阅; 一时读不出来为 null */
    suspend fun readSubscriptions(): SyncedSubscriptions?

    /** 订上这台还没订的; 写不进为 false */
    suspend fun addSubscriptions(incoming: SyncedSubscriptions): Boolean
}

class TvSyncStoreWatching(private val store: TvSyncStore, private val items: TvSyncItems) : SettingsBackupWatching {
    override suspend fun switchAccount(bangumiId: Int): Boolean {
        val identity = TvSyncIdentity(local = false, bangumiId = bangumiId, profileId = UserProfiles.currentId)
        return store.claim(identity, begin = false) && items.claim(identity, begin = false) != null
    }

    override suspend fun readHistory(): List<EpisodeHistory> = store.readHistory()
    override suspend fun mergeHistory(incoming: List<EpisodeHistory>) {
        store.mergeHistory(incoming)
    }

    override suspend fun readSubscriptions(): SyncedSubscriptions? = store.subscriptions.read()
    override suspend fun addSubscriptions(incoming: SyncedSubscriptions): Boolean = store.subscriptions.addAll(incoming)
}
