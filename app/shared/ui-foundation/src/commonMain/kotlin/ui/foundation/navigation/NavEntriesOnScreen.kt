/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf

/**
 * 导航条目里哪些还在组合里 (按 contentKey 计数), 以及已经出栈却还在画的有没有 ([leaving]): 出栈的条目在退场转场播完的那一帧移出组合,
 * 之前一直看得见. 盖在导航外面的层 (如订阅弹窗从详情页回来时) 等 [leaving] 变回 false 再出来, 不叠在正在淡出的页面上.
 * 由 `rememberPageForegroundNavEntryDecorator` 登记 (每个条目 [Track] 一行, 返回栈的 contentKey 由 [bindStack] 接上).
 */
object NavEntriesOnScreen {
    private val composed = mutableStateMapOf<Any, Int>()
    private val stackKeys = mutableStateOf<State<Set<Any>>?>(null)

    /** 有已经出栈、还在画的条目 (退场转场没播完); 没接上返回栈时 (预览、测试) 恒为 false */
    val leaving: Boolean
        get() {
            val stack = stackKeys.value?.value ?: return false
            return composed.keys.any { it !in stack }
        }

    /** 接上返回栈里各条目的 contentKey (要直接读返回栈的快照状态: 出栈那一刻 [leaving] 就看得到, 不等下一帧) */
    fun bindStack(keys: State<Set<Any>>) {
        stackKeys.value = keys
    }

    /** 这个条目在组合里: 进组合时记上, 移出组合时去掉 */
    @Composable
    fun Track(contentKey: Any) {
        DisposableEffect(contentKey) {
            composed[contentKey] = (composed[contentKey] ?: 0) + 1
            onDispose {
                val left = (composed[contentKey] ?: 1) - 1
                if (left <= 0) composed.remove(contentKey) else composed[contentKey] = left
            }
        }
    }
}
