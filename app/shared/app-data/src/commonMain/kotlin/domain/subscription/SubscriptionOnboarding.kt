/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/**
 * 订阅的引导与导入收藏: 走完引导 ([finishOnboarding])、看过第 1 页 ([markIntroduced]),
 * 导入收藏 ([importCollections], 记成 [SubscriptionOrigin.Import]). 引导里各步的设置改了当场存 (同设置页, 产品设计 §15「引导」), 不经这里.
 *
 * @param collectedSubjects 当前用户档本地记着的全部收藏 (最近改的在前), 导入收藏列它
 * @param series 本地系列关系图 (导入收藏的「续作」照它走主线; 还没读进来时等它, 读不成为 null)
 * @param hideNsfw 设置里隐藏 NSFW 没有 (「续作」不列这类)
 */
class SubscriptionOnboarding internal constructor(
    private val commands: SubscriptionCommands,
    private val reads: SubscriptionReads,
    private val collectedSubjects: () -> Flow<List<CollectedSubject>>,
    private val series: suspend () -> SeriesLookup? = { null },
    private val hideNsfw: () -> Flow<Boolean> = { flowOf(false) },
) {
    /** 走完跟踪版本的引导 (第 7 步的「完成」): 记下走完了、看过第 1 页; 此刻的订阅方式记成选定的 (见 [markIntroduced]) */
    suspend fun finishOnboarding() {
        commands.updateSettings { it.copy(onboarded = true, introduced = true, advanced = it.advancedOn) }
        logger.info { "Subscriptions: finished onboarding" }
    }

    /**
     * 记下看过引导的第 1 页 (跳过、在第 1 页按返回、走完播出提醒那条都算). 此刻的订阅方式一并记成选定的 ([SubscriptionSettings.advanced]):
     * 看引导本身不换档 (没切过的照「看过第 1 页」算高级订阅, 那一条只给升级上来时已经看过的).
     */
    suspend fun markIntroduced() = commands.updateSettings { it.copy(introduced = true, advanced = it.advancedOn) }


    /** 直接设走过引导没有 ([onboarded])、看过第 1 页没有 ([introduced]); null 的不变 (控制台测引导的入口用) */
    suspend fun setOnboardingState(onboarded: Boolean?, introduced: Boolean?) =
        commands.updateSettings { it.copy(onboarded = onboarded ?: it.onboarded, introduced = introduced ?: it.introduced) }

    /** 当前用户档本地记着的收藏里还没订阅的, 按导入收藏的列表排 (见 [importableCollections]), 订阅、收藏变了跟着变 */
    val importableFlow: Flow<List<CollectedSubject>>
        get() = combine(collectedSubjects(), reads.subscriptionsFlow) { collections, subjects -> importableCollections(collections, subjects.keys) }
            .distinctUntilChanged()

    /**
     * 导入收藏的「续作」(见 [importableSequels]): 收藏里在跟的系列主线上还没收藏、也没订阅的作品, 当前用户档的收藏、订阅、隐藏 NSFW 变了跟着变.
     * 本地系列关系图读不成时为空.
     */
    val importableSequelsFlow: Flow<List<SequelCandidate>>
        get() = combine(collectedSubjects(), reads.subscriptionsFlow, hideNsfw()) { collections, subjects, hide -> Triple(collections, subjects.keys, hide) }
            .distinctUntilChanged()
            .map { (collections, subscribed, hide) ->
                val lookup = series() ?: return@map emptyList()
                importableSequels(collections, subscribed, hide, PackedDate.now()) { id -> seriesMainLine(id, lookup::edgesOf) }
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)

    /** 收藏了的条目各是什么状态 */
    val collectionTypesFlow: Flow<Map<Int, UnifiedCollectionType>>
        get() = collectedSubjects().map { list -> list.associate { it.subjectId to it.type } }.distinctUntilChanged()

    /**
     * 把收藏里的 [subjectIds] 订阅上 (引导、设置里「导入收藏」), 同 [SubscriptionCommands.subscribe] (几百部也只写一次文件), 已经订阅着的不动.
     * 返回订上了几部.
     */
    suspend fun importCollections(subjectIds: Set<Int>): CollectionImportResult =
        CollectionImportResult(commands.subscribeAll(subjectIds, SubscriptionOrigin.Import).filterValues { it.subscribed }.keys)

    private companion object {
        val logger = logger<SubscriptionOnboarding>()
    }
}
