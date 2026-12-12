/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshotFlow
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavEntryDecorator

/**
 * 给每个导航条目一份自己的 rememberSaveable 状态 (同库里的 `rememberSaveableStateHolderNavEntryDecorator`), 但只在条目不在 [retained] 里时才丢掉。
 *
 * [retained] 是导航栈连同手机上各标签收着的页 (见 TouchPhoneTabStacks.retained): 切到别的标签时当前标签的页离开了导航栈, 但没有出栈,
 * 切回来要照原样 (滚动位置、展开的段落…)。库里那个在条目离开导航栈时就丢 (onPop), 收起的标签切回来全是新的。
 *
 * 判据同 [rememberBackStackAwareViewModelStoreNavEntryDecorator]: 用路由现造一个空 [NavEntry] 问它的 contentKey (让库自己算)。
 * 收着的页后来被丢掉 (例如那个标签被要求从最上面开始) 时它不会再有一次 onPop, 所以 [retained] 每变一次也扫一遍, 不在里面的丢掉。
 */
@Composable
fun <T : Any> rememberRetainingSaveableStateHolderNavEntryDecorator(retained: List<T>): NavEntryDecorator<T> {
    val holder = rememberSaveableStateHolder()
    val currentRetained = rememberUpdatedState(retained)
    // 给过状态的条目: 扫的时候只看这些
    val known = remember { mutableSetOf<Any>() }
    LaunchedEffect(holder) {
        snapshotFlow { currentRetained.value.map { NavEntry(it) {}.contentKey }.toSet() }.collect { keys ->
            known.filter { it !in keys }.forEach {
                known -= it
                holder.removeState(it)
            }
        }
    }
    return remember(holder) {
        NavEntryDecorator(
            onPop = { key ->
                val stillRetained = currentRetained.value.any { NavEntry(it) {}.contentKey == key }
                if (!stillRetained) {
                    known -= key
                    holder.removeState(key)
                }
            },
        ) { entry ->
            known += entry.contentKey
            holder.SaveableStateProvider(entry.contentKey) { entry.Content() }
        }
    }
}
