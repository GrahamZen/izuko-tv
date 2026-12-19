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
 * 选项框的一行 (数据见 [TvNativeOptionItem.Row]): 左边写这一项 (定宽 [TvNativeOptionStyle.rowLabelWidthPx],
 * 至多两行; 名字为空时不留这一栏, [TvNativeOptionItem.Row.alignControls] 时照样留出), 右边一排控件 ([controls], 照剩下的宽依次收窄, 或 [TvNativeOptionItem.Row.scrollable] 时占满剩下的宽横着滚),
 * 两边竖向居中; 有 [TvNativeOptionItem.Row.caption] 时控件那一排下面一行淡字 (同控件那一列对齐, 一行截尾; [TvNativeOptionItem.Row.captionLoading]
 * 时字前转圈, 同标题行小字前的那个).
 * [TvNativeOptionItem.Row.disabled] 时整行压到 [TV_NATIVE_OPTION_DISABLED_ALPHA]、控件用不了 ([TvNativeControlRowView.disabled]). 方向键由选项框判.
 */
@SuppressLint("ViewConstructor")
internal class TvNativeOptionRowView(context: Context, private var style: TvNativeDialogStyle) : ViewGroup(context) {
    private val label = tvNativeText(context, style.option.rowLabel, maxLines = 2)
    val controls = TvNativeControlRowView(context, style)

    /** 控件那一排下面的一行淡字 */
    private val caption = tvNativeText(context, style.option.caption)

    /** 那行淡字前的转圈 (在算) */
    private val spinner = TvNativeSpinnerView(context)

    var item: TvNativeOptionItem.Row? = null
        private set

    init {
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        addView(label)
        addView(controls)
        addView(caption)
        addView(spinner)
        caption.visibility = GONE
        spinner.visibility = GONE
        controls.gapPx = style.option.controlGapPx
        applySpinner()
    }

    private fun applySpinner() {
        spinner.color = style.spinnerColor
        spinner.strokePx = style.spinnerStrokePx
    }

    fun bind(item: TvNativeOptionItem.Row, style: TvNativeDialogStyle) {
        if (this.style != style) {
            this.style = style
            style.option.rowLabel.applyTo(label)
            style.option.caption.applyTo(caption)
            controls.gapPx = style.option.controlGapPx
            applySpinner()
        }
        this.item = item
        label.setTextIfChanged(item.label)
        label.visibility = if (item.label.isEmpty()) GONE else VISIBLE
        controls.scrollable = item.scrollable
        controls.bind(item.controls, style)
        controls.disabled = item.disabled
        alpha = if (item.disabled) TV_NATIVE_OPTION_DISABLED_ALPHA else 1f
        caption.setTextIfChanged(item.caption)
        caption.visibility = if (item.caption.isEmpty()) GONE else VISIBLE
        spinner.visibility = if (item.captionLoading && item.caption.isNotEmpty()) VISIBLE else GONE
        requestLayout()
    }

    /** 上下走进这一行落能聚焦的第几颗 ([TvNativeOptionItem.Row.anchor] 那颗; 没给或没有它时第一颗) */
    val anchorIndex: Int
        get() {
            val anchor = item?.anchor ?: return 0
            return controls.focusables.indexOfFirst { controls.idOf(it) == anchor }.coerceAtLeast(0)
        }

    /** 控件左边留多宽: 写着名字的、名字空着而要同别的行的控件对齐的 ([TvNativeOptionItem.Row.alignControls]) 留出名字那一栏 */
    private fun labelWidth(): Int =
        if (label.visibility != GONE || item?.alignControls == true) style.option.rowLabelWidthPx + style.option.rowLabelGapPx else 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        var height = 0
        if (label.visibility != GONE) {
            label.forceLayout()
            label.measure(tvNativeExactly(style.option.rowLabelWidthPx), TV_NATIVE_UNSPECIFIED)
            height = label.measuredHeight
        }
        val room = (width - labelWidth()).coerceAtLeast(0)
        controls.measure(if (item?.scrollable == true) tvNativeExactly(room) else tvNativeAtMost(room), TV_NATIVE_UNSPECIFIED)
        height = max(height, controls.measuredHeight)
        if (caption.visibility != GONE) {
            if (spinner.visibility != GONE) spinner.measure(tvNativeExactly(style.subtitleSpinnerPx), tvNativeExactly(style.subtitleSpinnerPx))
            caption.forceLayout()
            caption.measure(tvNativeExactly((room - spinnerWidth()).coerceAtLeast(0)), TV_NATIVE_UNSPECIFIED)
            height += style.option.captionGapPx + captionHeight()
        }
        setMeasuredDimension(width, height)
    }

    /** 淡字前转圈占的宽 (连同隔开的那一截); 不转圈为 0 */
    private fun spinnerWidth(): Int = if (spinner.visibility != GONE) style.subtitleSpinnerPx + style.spinnerGapPx else 0

    /** 那行淡字 (连同前面的转圈) 占的高 */
    private fun captionHeight(): Int = max(caption.measuredHeight, if (spinner.visibility != GONE) style.subtitleSpinnerPx else 0)

    /** 名字与控件那一排占的高 (下面那行淡字不算): 两边在这一截里竖向居中 */
    private fun mainHeight(total: Int): Int =
        if (caption.visibility != GONE) total - style.option.captionGapPx - captionHeight() else total

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val h = mainHeight(b - t)
        if (label.visibility != GONE) label.tvNativeLayoutAt(0, (h - label.measuredHeight) / 2)
        controls.tvNativeLayoutAt(labelWidth(), (h - controls.measuredHeight) / 2)
        if (caption.visibility != GONE) {
            val top = h + style.option.captionGapPx
            val row = captionHeight()
            if (spinner.visibility != GONE) spinner.tvNativeLayoutAt(labelWidth(), top + (row - style.subtitleSpinnerPx) / 2)
            caption.tvNativeLayoutAt(labelWidth() + spinnerWidth(), top + (row - caption.measuredHeight) / 2)
        }
    }

    /** 控件那一排下面那行淡字此刻写的 (测试用); 不显示时为空 */
    internal val captionForTest: String get() = if (caption.visibility != GONE) caption.text.toString() else ""

    /** 那行淡字前在转圈 (测试用) */
    internal val captionLoadingForTest: Boolean get() = spinner.visibility != GONE

    /** 那行淡字的左边与控件那一排的左边 (测试用: 两者对齐) */
    internal val captionLeftForTest: Int get() = caption.left
    internal val controlsLeftForTest: Int get() = controls.left
}

/** 用不了的一行压到多淡 (同按了不做事的按钮) */
internal const val TV_NATIVE_OPTION_DISABLED_ALPHA = TV_NATIVE_BUTTON_DISABLED_ALPHA
