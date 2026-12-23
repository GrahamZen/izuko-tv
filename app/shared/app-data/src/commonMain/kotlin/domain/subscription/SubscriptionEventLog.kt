/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** [SubscriptionEventLog] 里的一条: 发生的时刻 [atMillis], 是什么 [kind] (`newWork`: 新作 [subjectId], 系列 [otherId], 名字 [detail]), 涉及的作品与细节 */
data class SubscriptionEventRecord(
    val atMillis: Long,
    val kind: String,
    val subjectId: Int,
    val otherId: Int? = null,
    val detail: String = "",
)

/**
 * 把订阅这边要告诉用户的事 ([SubscriptionEvents]) 记在内存里最近的 [capacity] 条, 再交给 [next]: 控制台调试区看发生过什么.
 * 进程没了就没了.
 */
class SubscriptionEventLog(
    private val clock: () -> Long,
    private val next: SubscriptionEvents = SubscriptionEvents.None,
    private val capacity: Int = 50,
) : SubscriptionEvents {
    private val mutableRecords = MutableStateFlow<List<SubscriptionEventRecord>>(emptyList())

    /** 最近的在前 */
    val records: StateFlow<List<SubscriptionEventRecord>> = mutableRecords.asStateFlow()

    private fun record(record: SubscriptionEventRecord) {
        mutableRecords.update { (listOf(record) + it).take(capacity) }
    }

    override suspend fun newWorksFound(seriesId: Int, seriesName: String, works: List<NewWork>) {
        for (work in works) record(SubscriptionEventRecord(clock(), "newWork", work.subjectId, seriesId, work.name))
        next.newWorksFound(seriesId, seriesName, works)
    }

    /** 清空 (控制台测试前) */
    fun clear() {
        mutableRecords.value = emptyList()
    }
}
