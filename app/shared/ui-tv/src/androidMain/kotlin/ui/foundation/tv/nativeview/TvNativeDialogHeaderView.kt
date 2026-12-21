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
import android.view.View
import android.view.ViewGroup
import kotlin.math.max

/**
 * 弹窗的标题行 (数据见 [TvNativeDialogHeader]; 同订阅弹窗 Compose 画法的 TvSubscribeDialogTitle): 左边大字一行, 底下一行淡的小字
 * (至多两行, 在列时前面转圈); 右边一排淡字与胶囊 ([TvNativeNote] / [TvNativeChip], 排在 [TvNativeControlRowView] 里), 竖向居中, 右缘往里收
 * [TvNativeDialogStyle.trailingInsetPx] (与下面内容的右缘齐).
 * 胶囊按 id 复用 (换内容时持焦的那颗不丢焦点); 点了报 [onClick], 触屏长按能长按的报 [onLongClick]. 方向键与确定键由装它的视图判
 * ([controls] 是能聚焦的那几颗, 照显示顺序).
 */
@SuppressLint("ViewConstructor")
internal class TvNativeDialogHeaderView(context: Context, private var style: TvNativeDialogStyle) : ViewGroup(context) {
    private val title = tvNativeText(context, style.title, maxLines = 2)
    private val subtitle = tvNativeText(context, style.subtitle, maxLines = 2)
    private val spinner = TvNativeSpinnerView(context)
    private var header: TvNativeDialogHeader? = null

    /** 右边那一排 (淡字与胶囊) */
    private val trailing = TvNativeControlRowView(context, style)

    /** 右边那一排里能聚焦的胶囊, 照显示顺序 */
    val controls: List<TvNativeChipView> get() = trailing.focusables.filterIsInstance<TvNativeChipView>()

    var onClick: ((id: String) -> Unit)? = null
    var onLongClick: ((id: String) -> Unit)? = null

    var covered: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            trailing.covered = value
        }

    init {
        clipChildren = false
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        addView(title)
        addView(subtitle)
        addView(spinner)
        addView(trailing)
        trailing.gapPx = style.controlGapPx
        trailing.onClick = { id -> onClick?.invoke(id) }
        trailing.onLongClick = { id -> onLongClick?.invoke(id) }
        applySpinner()
    }

    private fun applySpinner() {
        spinner.color = style.spinnerColor
        spinner.strokePx = style.spinnerStrokePx
    }

    fun bind(header: TvNativeDialogHeader, style: TvNativeDialogStyle) {
        if (this.style != style) {
            this.style = style
            style.title.applyTo(title)
            style.subtitle.applyTo(subtitle)
            applySpinner()
            trailing.gapPx = style.controlGapPx
        }
        this.header = header
        title.setTextIfChanged(header.title)
        subtitle.setTextIfChanged(header.subtitle)
        subtitle.visibility = if (header.subtitle.isEmpty()) GONE else VISIBLE
        spinner.visibility = if (header.loading && header.subtitle.isNotEmpty()) VISIBLE else GONE
        trailing.bind(header.trailing, style)
        requestLayout()
    }

    /** [view] 是右边那一排的第几颗胶囊 (不是为 -1) */
    fun indexOfControl(view: View?): Int = controls.indexOfFirst { it === view }

    /** 焦点给右边那一排的第 [index] 颗; 没有这一颗 (或给不上) 返回 false */
    fun focusControl(index: Int): Boolean = controls.getOrNull(index)?.requestFocus() == true

    /** id 为 [id] 的胶囊; 没有为 null */
    fun control(id: String): TvNativeChipView? = controls.firstOrNull { it.chip?.id == id }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = style
        val width = MeasureSpec.getSize(widthMeasureSpec)
        title.forceLayout()
        subtitle.forceLayout()
        // 右边那一排先量 (照内容宽), 左边拿剩下的
        trailing.measure(TV_NATIVE_UNSPECIFIED, TV_NATIVE_UNSPECIFIED)
        val hasTrailing = header?.trailing?.isNotEmpty() == true
        val trailingWidth = if (hasTrailing) trailing.measuredWidth else 0
        val trailingHeight = if (hasTrailing) trailing.measuredHeight else 0
        val left = (width - trailingWidth - s.trailingInsetPx - s.headerGapPx).coerceAtLeast(0)
        title.measureWithin(left)
        var leftHeight = titleBoxHeight()
        if (subtitle.visibility != GONE) {
            val spin = if (spinner.visibility != GONE) s.subtitleSpinnerPx + s.spinnerGapPx else 0
            subtitle.measureWithin(left - spin)
            if (spinner.visibility != GONE) spinner.measure(tvNativeExactly(s.subtitleSpinnerPx), tvNativeExactly(s.subtitleSpinnerPx))
            leftHeight += s.subtitleGapPx + subtitleRowHeight()
        }
        setMeasuredDimension(width, max(leftHeight, trailingHeight))
    }

    /** 大字一行的高: 字体比行高高出、被行框裁掉的那截上下各补回 (同通知弹窗的标题) */
    private fun titleBoxHeight(): Int = title.measuredHeight + title.fontOverflowTopPx * 2

    private fun subtitleRowHeight(): Int =
        max(subtitle.measuredHeight, if (spinner.visibility != GONE) style.subtitleSpinnerPx else 0)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val s = style
        val w = r - l
        val h = b - t
        var leftHeight = titleBoxHeight()
        if (subtitle.visibility != GONE) leftHeight += s.subtitleGapPx + subtitleRowHeight()
        var y = (h - leftHeight) / 2
        title.tvNativeLayoutAt(0, y + title.fontOverflowTopPx)
        y += titleBoxHeight()
        if (subtitle.visibility != GONE) {
            y += s.subtitleGapPx
            val row = subtitleRowHeight()
            val spin = if (spinner.visibility != GONE) s.subtitleSpinnerPx + s.spinnerGapPx else 0
            if (spinner.visibility != GONE) spinner.tvNativeLayoutAt(0, y + (row - s.subtitleSpinnerPx) / 2)
            subtitle.tvNativeLayoutAt(spin, y + (row - subtitle.measuredHeight) / 2)
        }
        // 右边那一排靠右, 右缘内缩
        trailing.tvNativeLayoutAt(w - s.trailingInsetPx - trailing.measuredWidth, (h - trailing.measuredHeight) / 2)
    }
}
