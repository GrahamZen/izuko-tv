/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.annotation.SuppressLint
import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup

/**
 * 包着一块原生弹窗内容 ([child]: 选项框、列表框) 的一层, 几部作品一部一页时用 (逐部查看、「暂时没有版本」的版本列表):
 * 「左右到头换一部」: 左右键先交给内容 (一排胶囊、按钮、签里照常左右走), 这一下焦点没挪动 (这一排已经到头) 时报 [onStep]
 * (forward = 下一部; held = 按住的连发, 换到哪一部、到头怎样由调用方定). 按住时: 新按下的那一下就是换部的, 连发接着换;
 * 新按下的那一下在一排里走了的, 连发走到这一排的头就停, 不接着换部 (要换松开再按). 换部时左右键不出这一层. 量与排照内容 (同样的尺寸).
 */
@SuppressLint("ViewConstructor")
internal class TvNativeEdgeStepView(context: Context, val child: View) : ViewGroup(context) {
    var onStep: ((forward: Boolean, held: Boolean) -> Unit)? = null

    /** 这一回按住是从换部起手的 (新按下的那一下这一排已经到头): 连发接着换部 */
    private var steppingHold = false

    /** 此刻换不换部 (false = 左右键照内容的走, 这一层不管); 默认给了 [onStep] 就换 */
    var stepping: () -> Boolean = { onStep != null }

    init {
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        addView(child)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (event.action != KeyEvent.ACTION_DOWN || code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT || !stepping()) {
            return super.dispatchKeyEvent(event)
        }
        val before = child.findFocus()
        super.dispatchKeyEvent(event)
        val atEdge = before != null && child.findFocus() === before
        val held = event.repeatCount > 0
        if (!held) steppingHold = atEdge
        if (atEdge && steppingHold) onStep?.invoke(code == KeyEvent.KEYCODE_DPAD_RIGHT, held)
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        child.measure(widthMeasureSpec, heightMeasureSpec)
        setMeasuredDimension(child.measuredWidth, child.measuredHeight)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        child.layout(0, 0, child.measuredWidth, child.measuredHeight)
    }
}
