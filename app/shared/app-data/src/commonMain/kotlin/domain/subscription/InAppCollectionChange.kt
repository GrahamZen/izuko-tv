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
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.koin.mp.KoinPlatformTools
import kotlin.coroutines.cancellation.CancellationException

private val logger = logger("InAppCollectionChange")

/**
 * 本应用里把 [subjectId] 的收藏改成 [type] (null = 删除收藏) 时套在改收藏 ([change]) 外面, 改收藏的用例里一行: 改成了以后交给收藏联动
 * ([CollectionBindings.collectionChanged]: 照清单记进收藏通知, 不替你订阅或取消; 这台设备的界面上套了 [CollectionBindings.askHere] 的不记,
 * 交回界面当场问); 改收藏出错时不记. 改的这一会儿后台盯收藏的那边不看这一部 ([CollectionBindings.changingHere]: 先改的本地、改不成会改回,
 * 那一刻的临时状态不当成别处的改动). 订阅没起来时只改收藏.
 */
suspend fun <T> withInAppCollectionChange(subjectId: Int, type: UnifiedCollectionType?, change: suspend () -> T): T {
    val bindings = bindingsOrNull() ?: return change()
    return bindings.changingHere(subjectId) {
        val result = change()
        try {
            bindings.collectionChanged(subjectId, type ?: UnifiedCollectionType.NOT_COLLECTED)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 收藏已经改成了, 不跟着报错: 后台盯收藏的那边看到这一改照新的改动记
            logger.warn(e) { "Subscriptions: noting the collection change of subject $subjectId failed" }
        }
        result
    }
}

/**
 * 本应用里要把 [subjectId] 的收藏改成 [type], 而不是用户改收藏 (在这台电视上开始重温、本地档放回留下的收藏): 改库之前调一行,
 * 先记成看到的状态, 不当成新的改动, 也不进收藏通知 (见 [CollectionBindings.noteInAppCollection]). 订阅没起来时不记.
 */
suspend fun noteInAppCollectionChange(subjectId: Int, type: UnifiedCollectionType) {
    bindingsOrNull()?.noteInAppCollection(subjectId, type)
}

/** 收藏联动; 没起来 (Koin 还没启动, 如单测里; 或没注册) 为 null */
private fun bindingsOrNull(): CollectionBindings? = KoinPlatformTools.defaultContext().getOrNull()?.getOrNull<CollectionBindings>()
