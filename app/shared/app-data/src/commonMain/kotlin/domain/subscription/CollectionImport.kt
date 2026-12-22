/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/** 收藏里的一部番, 导入收藏的列表里一行 (见 [SubscriptionOnboarding.importCollections]). */
data class CollectedSubject(val subjectId: Int, val title: String, val type: UnifiedCollectionType)

/**
 * 导入收藏的列表怎么排: 按收藏状态 (在看、想看、搁置、看过、抛弃), 同一状态里照 [collections] 原来的先后 (最近改的在前).
 * 已经订阅着的 ([subscribed]) 不列.
 */
fun importableCollections(collections: List<CollectedSubject>, subscribed: Set<Int>): List<CollectedSubject> =
    collections.filter { it.subjectId !in subscribed && it.type in IMPORT_TYPE_ORDER }
        .sortedBy { IMPORT_TYPE_ORDER.indexOf(it.type) }

/** 导入收藏列的收藏状态, 按列表里的先后 */
val IMPORT_TYPE_ORDER: List<UnifiedCollectionType> = listOf(
    UnifiedCollectionType.DOING,
    UnifiedCollectionType.WISH,
    UnifiedCollectionType.ON_HOLD,
    UnifiedCollectionType.DONE,
    UnifiedCollectionType.DROPPED,
)

/**
 * 一次导入收藏的结果: 订上了的那几部 [subjectIds] (已经订阅着的不算; 同别的入口一样, 版本定下后进「已查到版本」, 下载照这一类的默认设置),
 * 一共 [subscribed] 部.
 */
data class CollectionImportResult(val subjectIds: Set<Int>) {
    val subscribed: Int get() = subjectIds.size
}
