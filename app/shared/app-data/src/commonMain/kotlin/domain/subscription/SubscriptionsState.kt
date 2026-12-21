/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

/**
 * 订阅的两层 (产品设计规则 13), 一次读写看到的: 整机的 [device] (订阅着的作品与它们的版本, 所有用户档看到的一样) 与当前用户档自己的 [profile]
 * (只有跟着这个人的: 收藏联动看到的、收藏通知、留着的新剧集通知).
 */
data class SubscriptionsState(
    val device: SubscriptionStoreState,
    val profile: SubscriptionProfileState,
) {
    /** 订阅着的作品 */
    val subjects: Map<Int, SubscribedSubject> by lazy {
        device.subjects.mapValues { (id, sub) -> SubscribedSubject(id, sub, selectionOf(id)) }
    }

    /** [subjectId] 版本那一份; 订着而还没有的 (刚订上、还没写过) 是一份空的自动版本 */
    fun selectionOf(subjectId: Int): SubjectSelection =
        device.selections[subjectId] ?: SubjectSelection(SubscribedVersion(createdAtMillis = device.subjects[subjectId]?.subscribedAtMillis ?: 0))

    /**
     * 照此刻已经不成立的去掉、该有的补上 (每次写都过一遍; 都还成立时返回自己):
     * - 当前用户档的收藏通知里照此刻的订阅已经不用问的 ([CollectionAsk.stillAsked]);
     * - 整机的 [SubscriptionStoreState.selections]: 不订了的去掉, 订着而还没有的补一份空的自动版本;
     * - 每集记录里什么都没记的去掉.
     */
    internal fun normalized(): SubscriptionsState {
        val asks = profile.asks.filter { (id, ask) -> ask.stillAsked(subjects[id]) }
        val selections = device.selections.filterKeys { it in device.subjects } +
            device.subjects.filterKeys { it !in device.selections }.mapValues { (_, sub) -> SubjectSelection(SubscribedVersion(createdAtMillis = sub.subscribedAtMillis)) }
        val subjects = device.subjects.mapValues { (_, sub) ->
            if (sub.episodes.values.none { it.isEmpty }) sub else sub.copy(episodes = sub.episodes.filterValues { !it.isEmpty })
        }
        val nextProfile = if (asks.size == profile.asks.size) profile else profile.copy(asks = asks)
        val nextDevice = if (selections == device.selections && subjects == device.subjects) device
        else device.copy(selections = selections, subjects = subjects)
        return if (nextProfile === profile && nextDevice === device) this else copy(device = nextDevice, profile = nextProfile)
    }
}
