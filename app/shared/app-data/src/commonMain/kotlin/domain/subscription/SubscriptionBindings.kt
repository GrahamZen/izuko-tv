/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.serialization.Serializable
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/** 上次看到的一部作品的收藏: 状态 [type] 与它改的时刻 [atMillis] (同步进来的是库里的更新时间, 本应用里改的是改的那一刻的本机时刻) */
@Serializable
data class SeenCollection(val type: UnifiedCollectionType, val atMillis: Long)

/**
 * 一个用户档上次看到的收藏 (收藏是按用户档的, 换了档要从头看): 番 → [SeenCollection] ([at]); [sinceMillis] = 这个档开始看这个账号的收藏的时刻
 * (头一回打开、换了账号): 那以前改的收藏不论分几批、哪一批先同步进来, 都只记下看到的, 不动作. 还没开始看为 null.
 */
@Serializable
data class SeenCollections(
    val at: Map<Int, SeenCollection> = emptyMap(),
    val sinceMillis: Long? = null,
) {
    /**
     * 同步进来的 [status] 是一次新的收藏改动: 这一部没看到过而改得比开始看的时刻 ([sinceMillis]) 晚, 或比上次看到的改得晚 (更新时间更大) 而且状态不一样.
     * 库里同一行因为别的写入又发了一遍 (时刻没变、或比记着的旧) 不算; 只改了评分、短评 (状态一样) 也不算. 还没开始看时都不算.
     */
    fun changes(status: CollectionStatus): Boolean {
        val since = sinceMillis ?: return false
        val seen = at[status.subjectId] ?: return status.updatedAtMillis > since
        return status.type != seen.type && status.updatedAtMillis > seen.atMillis
    }

    /**
     * 记下同步进来的收藏: 新的改动 ([changes]) 与没见过的记下状态与时刻; 状态一样的照库里的时刻记 (本机记下的时刻换成 Bangumi 的,
     * 之后别处的改动照同一个钟比); 比记着的旧、状态又不一样的 (库里重发的旧行) 不动. 还没开始看的从 [now] 开始看. 都没变时返回自己.
     */
    fun withSeen(statuses: List<CollectionStatus>, now: Long): SeenCollections {
        val next = HashMap(at)
        for (status in statuses) {
            val seen = next[status.subjectId]
            val keep = seen != null && !changes(status) && (seen.type != status.type || seen.atMillis == status.updatedAtMillis)
            if (!keep) next[status.subjectId] = SeenCollection(status.type, status.updatedAtMillis)
        }
        val since = sinceMillis ?: now
        return if (next == at && sinceMillis == since) this else SeenCollections(next, since)
    }

    /** 本应用里把 [subjectId] 的收藏改成 [type] (在 [atMillis]): 照记 (不比时刻), 后台盯收藏的那边不当成同步进来的再办一次 */
    fun withNoted(subjectId: Int, type: UnifiedCollectionType, atMillis: Long): SeenCollections {
        val noted = SeenCollection(type, atMillis)
        return if (at[subjectId] == noted) this else copy(at = at + (subjectId to noted))
    }
}

/** 收藏联动提示做的事 (见 [SubscriptionBindings.actionFor]; 收藏通知的两侧) */
enum class SubscriptionBindingAction { SUBSCRIBE, UNSUBSCRIBE }

/**
 * 收藏联动的两张清单 (整台电视一份): 一部作品的收藏改成 [subscribeOn] 里的状态时提示订阅它, 改成 [unsubscribeOn] 里的时提示取消订阅
 * (记进收藏通知, 订不订由用户定; 两张清单互斥, 默认都空).
 * 收藏照当前用户档的: 只对勾上之后改的状态生效 (收藏的更新时间晚于这个状态勾上的时刻), 而且是这个档的一次新的改动 (上次看到的记在这个档自己的数据里,
 * [SubscriptionProfileState.seen]). 怎么办见 [CollectionBindings].
 *
 * @property subscribeOn 状态 → 勾上的时刻
 * @property unsubscribeOn 状态 → 勾上的时刻
 */
@Serializable
data class SubscriptionBindings(
    val subscribeOn: Map<UnifiedCollectionType, Long> = emptyMap(),
    val unsubscribeOn: Map<UnifiedCollectionType, Long> = emptyMap(),
) {
    val isEmpty: Boolean get() = subscribeOn.isEmpty() && unsubscribeOn.isEmpty()

    /**
     * 一部番的收藏 [status] 按联动该做什么 (这个档上次看到的是 [seen]); null = 不动 (这个状态没勾、勾上之前改的、不是一次新的改动).
     * [inApp] = 在这台电视上正在改 (只看状态和上次看到的一不一样: 本机的时刻和 Bangumi 记的更新时间不在一个钟上).
     */
    fun actionFor(seen: SeenCollections, status: CollectionStatus, inApp: Boolean = false): SubscriptionBindingAction? {
        if (if (inApp) seen.at[status.subjectId]?.type == status.type else !seen.changes(status)) return null
        subscribeOn[status.type]?.let { checkedAt -> if (status.updatedAtMillis > checkedAt) return SubscriptionBindingAction.SUBSCRIBE }
        unsubscribeOn[status.type]?.let { checkedAt -> if (status.updatedAtMillis > checkedAt) return SubscriptionBindingAction.UNSUBSCRIBE }
        return null
    }

    /**
     * 两张清单整个换成 [subscribe] 与 [unsubscribe] (引导里一次设好的; 两边都有的状态算订阅那边; 提示订阅那张不收「取消收藏」, 见 [withChecked]):
     * 原来就勾着、还在同一张里的保留勾上的时刻, 新勾的记成 [now].
     */
    fun withLists(subscribe: Set<UnifiedCollectionType>, unsubscribe: Set<UnifiedCollectionType>, now: Long): SubscriptionBindings {
        val subscribing = subscribe - UnifiedCollectionType.NOT_COLLECTED
        return copy(
            subscribeOn = subscribing.associateWith { subscribeOn[it] ?: now },
            unsubscribeOn = (unsubscribe - subscribing).associateWith { unsubscribeOn[it] ?: now },
        )
    }

    /**
     * [type] 勾上 / 去掉: 勾上 [subscribe] 那一张时从另一张去掉 (两张互斥), 记下勾上的时刻 [now]. 提示订阅那张勾「取消收藏」不记 (取消了收藏的作品不在导入收藏里, 通知里订不了; 只有提示取消订阅那张能勾它).
     */
    fun withChecked(type: UnifiedCollectionType, subscribe: Boolean, checked: Boolean, now: Long): SubscriptionBindings = when {
        checked && subscribe && type == UnifiedCollectionType.NOT_COLLECTED -> this
        !checked && subscribe -> copy(subscribeOn = subscribeOn - type)
        !checked -> copy(unsubscribeOn = unsubscribeOn - type)
        subscribe -> copy(subscribeOn = subscribeOn + (type to now), unsubscribeOn = unsubscribeOn - type)
        else -> copy(unsubscribeOn = unsubscribeOn + (type to now), subscribeOn = subscribeOn - type)
    }
}
