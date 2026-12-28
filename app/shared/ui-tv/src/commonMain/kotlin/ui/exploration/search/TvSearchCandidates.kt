/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import androidx.paging.compose.collectAsLazyPagingItemsWithLifecycle
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior

/** 输入态搜索框下面的候选: 框里没字时是搜索历史 ([isHistory]), 有字时是补全建议. */
internal class TvSearchCandidates(val isHistory: Boolean, val items: LazyPagingItems<String>) {
    /** 正列着搜索历史: 搜索框里给「清除历史」 */
    val hasHistory: Boolean get() = isHistory && items.itemCount > 0
}

/** 照框里的字 [text] 取候选; 字停下 [TV_SEARCH_SUGGESTION_DEBOUNCE_MILLIS] 才换. */
@Composable
internal fun rememberTvSearchCandidates(
    text: String,
    historyPager: Flow<PagingData<String>>,
    suggestionsPager: (String) -> Flow<PagingData<String>>,
): TvSearchCandidates {
    var debounced by remember { mutableStateOf(text) }
    LaunchedEffect(text) {
        delay(TV_SEARCH_SUGGESTION_DEBOUNCE_MILLIS)
        debounced = text
    }
    val items = remember(debounced) {
        if (debounced.isEmpty()) historyPager else suggestionsPager(debounced)
    }.collectAsLazyPagingItemsWithLifecycle()
    return TvSearchCandidates(isHistory = debounced.isEmpty(), items)
}

/** 候选列表: 点一行就搜它, 历史长按删掉 ([onRemoveHistory]); 删掉的那行正持焦时调 [onRemovedWhileFocused]. */
@Composable
internal fun TvSearchCandidateList(
    candidates: TvSearchCandidates,
    onSubmit: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onRemovedWhileFocused: () -> Unit,
    modifier: Modifier = Modifier,
    firstRowModifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val items = candidates.items
    LazyColumn(modifier, contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(2.dp), flingBehavior = tvTouchFlingBehavior()) {
        items(
            count = items.itemCount,
            key = items.itemKey { "tv-search-suggestion-$it" },
            contentType = items.itemContentType { 1 },
        ) { index ->
            val text = items[index] ?: return@items
            TvSearchSuggestionRow(
                text = text,
                isHistory = candidates.isHistory,
                onClick = { onSubmit(text) },
                // 只有历史能删 (补全建议不是本地数据)
                onRemove = if (candidates.isHistory) ({ onRemoveHistory(text) }) else null,
                onRemovedWhileFocused = onRemovedWhileFocused,
                modifier = if (index == 0) firstRowModifier else Modifier,
            )
        }
    }
}

private const val TV_SEARCH_SUGGESTION_DEBOUNCE_MILLIS = 300L
