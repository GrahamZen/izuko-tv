/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote.sync

import kotlinx.serialization.Serializable
import me.him188.ani.app.domain.tvremote.TvSyncIdentity

/**
 * 观看数据以外的内容跟着账号走 (docs/contributing/code/tv-sync.md「跟着账号走」): 一个账号有一份, 登录它的每台设备各存一份副本, 碰上就补齐。
 * 这是那一份的说明, 每台设备都存着, 每次同步取齐 ([joined]); 没有 = 这个账号还没开启过。
 *
 * @property since 什么时候开启的: 几台设备各自开启过、后来才碰上时, 都没再改过的照早开启的那一份
 * @property chosen 最近一次在某台设备上保存的勾选 ([TvSyncItem.code]; 含这个版本不认识的): 每台设备同步哪几项是各自的 ([TvSyncItems.chosen]),
 *   新设备第一次同步时照这一份勾上
 * @property chosenAt 那一次是什么时候
 */
@Serializable
data class TvSyncAccount(val since: Long, val chosen: List<String>, val chosenAt: Long) {
    val items: Set<TvSyncItem> get() = TvSyncItem.ofCodes(chosen)

    /** 有一台设备保存了 [items] 这几项 */
    fun choosing(items: Set<TvSyncItem>, now: Long): TvSyncAccount {
        val known = TvSyncItem.entries.map { it.code }
        return copy(chosen = items.map { it.code } + chosen.filter { it !in known }, chosenAt = maxOf(now, chosenAt + 1))
    }
}

/** 两台设备各记着的取齐: 勾选照后改的, 开启的时刻照早的 */
fun joined(a: TvSyncAccount?, b: TvSyncAccount?): TvSyncAccount? {
    if (a == null || b == null) return a ?: b
    return (if (b.chosenAt > a.chosenAt) b else a).copy(since = minOf(a.since, b.since))
}

/** 这台设备上的内容归谁: 哪个账号 ([key], 本地用户是它的名字), 用的是这台设备上哪个用户档 */
@Serializable
data class TvSyncOwner(val key: String, val profileId: Int) {
    val bangumi: Boolean get() = key.startsWith(BANGUMI)

    internal companion object {
        const val BANGUMI = "bangumi:"
        const val LOCAL = "local:"
    }
}

internal val TvSyncIdentity.owner: TvSyncOwner
    get() = TvSyncOwner(if (local) TvSyncOwner.LOCAL + name.trim().ifEmpty { "#$profileId" } else TvSyncOwner.BANGUMI + bangumiId, profileId)
