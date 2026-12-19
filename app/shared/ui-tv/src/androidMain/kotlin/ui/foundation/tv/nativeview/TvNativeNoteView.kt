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
import kotlin.math.min

/**
 * 控件排里的一段字 (数据见 [TvNativeNote]; 不能聚焦): 照 [TvNativeNote.look] 取字的样子与行数 —— 淡字至多两行、最宽 [TvNativeDialogStyle.noteMaxWidthPx];
 * 正文色一行截尾; 同胶囊一样高的一行 (上下留 [TvNativeDialogStyle.chipNotePaddingVPx]). 在做的 ([TvNativeNote.loading]) 字前转圈.
 * 量给的宽 (AT_MOST / EXACTLY) 是一排里剩下的, 放不下的照它折行或截尾. 字是字视图 (控制台读屏读得到).
 */
@SuppressLint("ViewConstructor")
internal class TvNativeNoteView(context: Context, private var style: TvNativeDialogStyle) : ViewGroup(context) {
    private val text = tvNativeText(context, style.note, maxLines = 2)
    private val spinner = TvNativeSpinnerView(context)

    var note: TvNativeNote? = null
        private set

    init {
        isFocusable = false
        addView(text)
        addView(spinner)
        spinner.visibility = GONE
    }

    fun bind(note: TvNativeNote, style: TvNativeDialogStyle) {
        val restyle = this.style != style || this.note?.look != note.look
        this.style = style
        this.note = note
        if (restyle) {
            textStyle(note.look).applyTo(text)
            text.maxLines = if (note.look == TvNativeNoteLook.MUTED) 2 else 1
            spinner.color = style.chipNote.color
            spinner.strokePx = style.spinnerStrokePx
        }
        text.setTextIfChanged(note.text)
        spinner.visibility = if (note.loading) VISIBLE else GONE
        requestLayout()
    }

    private fun textStyle(look: TvNativeNoteLook): TvNativeTextStyle = when (look) {
        TvNativeNoteLook.MUTED -> style.note
        TvNativeNoteLook.PLAIN -> style.plainNote
        TvNativeNoteLook.CHIP -> style.chipNote
    }

    private fun paddingV(): Int = if (note?.look == TvNativeNoteLook.CHIP) style.chipNotePaddingVPx else 0

    private fun spinnerWidth(): Int = if (spinner.visibility != GONE) style.chipNoteSpinnerPx + style.chipNoteSpinnerGapPx else 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val n = note
        val given = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE / 2 else MeasureSpec.getSize(widthMeasureSpec)
        val cap = when {
            n == null -> Int.MAX_VALUE / 2
            n.maxWidthPx > 0 -> n.maxWidthPx
            n.look == TvNativeNoteLook.MUTED -> style.noteMaxWidthPx
            else -> Int.MAX_VALUE / 2
        }
        val spin = spinnerWidth()
        text.forceLayout()
        text.measureWithin((min(given, cap) - spin).coerceAtLeast(0))
        if (spinner.visibility != GONE) spinner.measure(tvNativeExactly(style.chipNoteSpinnerPx), tvNativeExactly(style.chipNoteSpinnerPx))
        val height = max(text.measuredHeight, if (spinner.visibility != GONE) style.chipNoteSpinnerPx else 0) + paddingV() * 2
        setMeasuredDimension(spin + text.measuredWidth, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val h = b - t
        if (spinner.visibility != GONE) spinner.tvNativeLayoutAt(0, (h - spinner.measuredHeight) / 2)
        text.tvNativeLayoutAt(spinnerWidth(), (h - text.measuredHeight) / 2)
    }
}
