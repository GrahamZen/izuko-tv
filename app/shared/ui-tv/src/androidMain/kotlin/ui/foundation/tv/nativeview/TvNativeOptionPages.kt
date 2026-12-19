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
import android.view.ViewGroup
import kotlin.math.max

/**
 * 几页内容一页一页看的选项框 (逐部查看: 一部一页): 看着的那页画在 [panel] 里, 高照 [pages] 里最高的那页定 (不超过量给的高):
 * 换页不跳, 也不照量给的最高空出一大块. 定下的高以定高量给选项框, 矮的那页多出来的高留在行区下面、底部贴底 (见 [TvNativeOptionPanelView]).
 *
 * 各页的天然高用一个不挂在窗口上的选项框量 ([probe]: 没有落点、不拿焦点); 同宽、同最高、同样子下量过的那页记着, 不重量 (只留此刻 [pages] 里的).
 * 看着的那页自己的天然高也算上 ([pages] 里没写进去的变化, 如焦点挪动时改写的小字).
 */
@SuppressLint("ViewConstructor")
internal class TvNativeOptionPagesView(context: Context, private var style: TvNativeDialogStyle) : ViewGroup(context) {
    val panel = TvNativeOptionPanelView(context, style)
    private val probe = TvNativeOptionPanelView(context, style)
    private var pages: List<TvNativeOptionPanelContent> = emptyList()
    private val heights = HashMap<TvNativeOptionPanelContent, Int>()
    private var heightsFor = 0 to 0

    init {
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        addView(panel)
    }

    fun applyStyle(style: TvNativeDialogStyle) {
        if (this.style == style) return
        this.style = style
        panel.applyStyle(style)
        probe.applyStyle(style)
        heights.clear()
        requestLayout()
    }

    /** 看着的那页 [current] 与定高照的几页 [pages] (各页不带落点; 一般含看着的那页) */
    fun submit(current: TvNativeOptionPanelContent, pages: List<TvNativeOptionPanelContent>) {
        panel.submit(current)
        if (this.pages == pages) return
        this.pages = pages
        heights.keys.retainAll(pages.toSet())
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val bounded = MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED
        val limit = if (bounded) MeasureSpec.getSize(heightMeasureSpec) else Int.MAX_VALUE / 2
        if (heightsFor != width to limit) {
            heights.clear()
            heightsFor = width to limit
        }
        val atMost = tvNativeAtMost(limit)
        panel.measure(tvNativeExactly(width), atMost)
        var tallest = panel.measuredHeight
        for (page in pages) {
            val height = heights.getOrPut(page) {
                probe.submit(page)
                probe.measure(tvNativeExactly(width), atMost)
                probe.measuredHeight
            }
            tallest = max(tallest, height)
        }
        val height = tallest.coerceAtMost(limit)
        panel.measure(tvNativeExactly(width), tvNativeExactly(height))
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        panel.layout(0, 0, panel.measuredWidth, panel.measuredHeight)
    }

    /** 量过的几页 (测试看重量了没有) */
    internal val measuredPagesForTest: Int get() = heights.size
}
