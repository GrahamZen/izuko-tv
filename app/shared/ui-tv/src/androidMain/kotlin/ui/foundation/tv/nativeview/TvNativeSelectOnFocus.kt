/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.view.View

/**
 * 一排签的「焦点到哪就换到哪」(弹窗里的平签): 焦点在没选着的第 i 个签上停 [TV_NATIVE_SELECT_ON_FOCUS_MILLIS] 还没走, 就换到它 ([select]);
 * 连着按过去时路过的不换 (换一次要把下面的列表重建一遍). 按确定、触屏点签照样立刻换 (调用方直接调 [select], 顺手 [cancel]).
 * 计时挂在 [host] 上 (它拿掉时一起撤).
 */
internal class TvNativeSelectOnFocus(private val host: View, private val select: (index: Int) -> Unit) {
    private var target = -1
    private val fire = Runnable {
        val index = target
        target = -1
        if (index >= 0) select(index)
    }

    /** 焦点到了第 [index] 个签; [selected] = 它就是选着的那个 (不用换) */
    fun onFocused(index: Int, selected: Boolean) {
        cancel()
        if (selected) return
        target = index
        host.postDelayed(fire, TV_NATIVE_SELECT_ON_FOCUS_MILLIS)
    }

    /** 焦点离开了第 [index] 个签: 还没到时候的就不换了 */
    fun onLeft(index: Int) {
        if (target == index) cancel()
    }

    fun cancel() {
        host.removeCallbacks(fire)
        target = -1
    }
}

/** 焦点在一个签上停多久才换过去 (连着按过去时路过的不换). */
internal const val TV_NATIVE_SELECT_ON_FOCUS_MILLIS = 200L
