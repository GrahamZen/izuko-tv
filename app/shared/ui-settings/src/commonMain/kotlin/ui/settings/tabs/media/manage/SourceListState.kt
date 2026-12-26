/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/** 「列表」这一页怎么看 (搜索、筛选、分组、收起的组) 与正在做什么 (多选、调整顺序). 进了编辑页再回来照旧. */
@Stable
internal class SourceListState(
    query: String = "",
    filter: ManagedSourceFilter = ManagedSourceFilter.ALL,
    grouping: ManagedSourceGrouping = ManagedSourceGrouping.NONE,
    subscriptionId: String? = null,
    folded: Set<String> = emptySet(),
    selected: Set<String>? = null,
) {
    var query: String by mutableStateOf(query)
    var filter: ManagedSourceFilter by mutableStateOf(filter)
    var grouping: ManagedSourceGrouping by mutableStateOf(grouping)

    /** 只看这个订阅的 (从订阅详情过来) */
    var subscriptionId: String? by mutableStateOf(subscriptionId)

    /** 收起的组 ([ManagedSourceGroupKey.id]); 搜索时都展开 */
    var folded: Set<String> by mutableStateOf(folded)
        private set

    /** 多选时选中的; 不在多选时为 null */
    var selected: Set<String>? by mutableStateOf(selected)
        private set

    /** 调整顺序时此刻的先后; 不在调整时为 null */
    var order: List<String>? by mutableStateOf(null)

    fun isFolded(group: ManagedSourceGroupKey): Boolean = query.isBlank() && group.id in folded

    fun toggleFolded(group: ManagedSourceGroupKey) {
        folded = if (group.id in folded) folded - group.id else folded + group.id
    }

    fun startSelecting(ids: Collection<String> = emptyList()) {
        selected = ids.toSet()
    }

    fun stopSelecting() {
        selected = null
    }

    fun toggleSelected(id: String) {
        val current = selected ?: return
        selected = if (id in current) current - id else current + id
    }

    fun setSelected(ids: Collection<String>, select: Boolean) {
        val current = selected ?: return
        selected = if (select) current + ids else current - ids.toSet()
    }

    /** 只看 [subscriptionId] 的数据源, 别的筛选与搜索清掉 */
    fun showSubscription(subscriptionId: String) {
        showAll()
        this.subscriptionId = subscriptionId
    }

    /** 不搜索、不筛选、不分组 */
    fun showAll() {
        query = ""
        filter = ManagedSourceFilter.ALL
        grouping = ManagedSourceGrouping.NONE
        subscriptionId = null
    }

    companion object {
        val Saver: Saver<SourceListState, Any> = listSaver(
            save = { s ->
                listOf(s.query, s.filter.name, s.grouping.name, s.subscriptionId, s.folded.toList(), s.selected?.toList())
            },
            restore = { saved ->
                SourceListState(
                    query = saved[0] as String,
                    filter = ManagedSourceFilter.valueOf(saved[1] as String),
                    grouping = ManagedSourceGrouping.valueOf(saved[2] as String),
                    subscriptionId = saved[3] as String?,
                    folded = (saved[4] as List<*>).mapTo(LinkedHashSet()) { it as String },
                    selected = (saved[5] as List<*>?)?.mapTo(LinkedHashSet()) { it as String },
                )
            },
        )
    }
}

@Composable
internal fun rememberSourceListState(): SourceListState = rememberSaveable(saver = SourceListState.Saver) { SourceListState() }
