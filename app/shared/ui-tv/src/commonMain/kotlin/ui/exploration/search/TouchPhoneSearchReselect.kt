/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneSearchTabRoot
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTab
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTabStacks

/**
 * 手机底栏「搜索」标签: 已经在这个标签的最上面一页时再点一下它, 调 [onReselect] 开始打字 (同 Apple Music: 框里的词全选, 键盘弹出,
 * 直接打就换掉, 见 [selectAll])。从标签里推进来的页上点它先退回最上面一页 (见 [TouchPhoneTabStacks.select]), 从别的标签点过来只是换标签,
 * 都不弹键盘。只在标签的最上面一页 ([LocalTouchPhoneSearchTabRoot]) 起作用, 点状态栏仍是把结果滚回顶上。
 */
@Composable
internal fun TouchPhoneSearchReselectEffect(onReselect: () -> Unit) {
    if (!LocalTouchPhoneSearchTabRoot.current) return
    val current by rememberUpdatedState(onReselect)
    LaunchedEffect(Unit) {
        TouchPhoneTabStacks.scrollToTop.collect { if (it == TouchPhoneTab.Search) current() }
    }
}

/** 同样的字, 全部选中。 */
internal fun TextFieldValue.selectAll(): TextFieldValue = TextFieldValue(text, TextRange(0, text.length))
