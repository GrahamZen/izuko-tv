/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 平板 (含 iPad) 上点了侧边栏里当前这一页那一项: 页面滚回顶上 (同手机再点一下底栏里已选中的标签, 见 [TouchPhoneTabStacks.scrollToTop]).
 * 页面里开着一层时那一下是退回本页, 不发这个. 页面照点状态栏那样接, 见 [TouchPhoneStatusBarScrollToTop].
 */
object TouchSidebarReselect {
    private val taps = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** 每点一下发一次. */
    val reselected: SharedFlow<Unit> = taps.asSharedFlow()

    fun reselect() {
        taps.tryEmit(Unit)
    }
}
