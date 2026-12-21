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
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.MetricAffectingSpan
import android.view.ViewGroup
import kotlin.math.max

/**
 * 选项框的说明区, 写聚焦那一行的说明 ([TvNativeOptionInfo]), 两种放法:
 * - 对比卡 ([TvNativeOptionLayout.CARD], 在各行下面): 各档一档一行都列 (「名字：说明」) —— 聚焦的那档 (按胶囊上的字认) 铺底、左边一道竖条,
 *   选中的那档名字前打勾、名字是主色, 别的压淡 (焦点不在这一行的胶囊上时选中的那档不压淡); 没有逐档说明的行写一句.
 *   高照这一组里说明最高的那一行留 (至少 [TvNativeOptionInfoStyle.minLines] 行高; 交来的 [bind] 的 all 里每一行都量), 第一次排版就是这个高,
 *   焦点换行时不变高 (弹窗不跳).
 * - 右边一栏 ([TvNativeOptionLayout.SIDE]): 这一项的名字与那一句说明; 没有说明时空着.
 * 字都是字视图 (控制台读屏读得到).
 */
@SuppressLint("ViewConstructor")
internal class TvNativeOptionInfoView(context: Context, private var style: TvNativeOptionStyle) : ViewGroup(context) {
    private var mode = TvNativeOptionLayout.CARD
    private var info: TvNativeOptionInfo? = null
    private var title = ""
    private var focusedLabel: String? = null
    private var all: List<TvNativeOptionInfo> = emptyList()
    private var format = TV_NATIVE_OPTION_INFO_FORMAT

    /** 对比卡此刻的各行 (视图与它是不是选中、聚焦的那档) */
    private val lines = ArrayList<TvNativeTextView>()
    private var specs: List<Line> = emptyList()

    private val sideTitle = tvNativeText(context, style.info.sideTitle, maxLines = Int.MAX_VALUE)
    private val sideText = tvNativeText(context, style.info.sideText, maxLines = Int.MAX_VALUE)

    /** 量各行的说明有多高用 (不挂上去) */
    private val measurer = tvNativeText(context, style.info.text, maxLines = Int.MAX_VALUE)

    /** 照最高的那一行留的高 (内容区, 不含卡的内边距) 与量它时的条件 */
    private var reserved = 0
    private var reservedFor: Any? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val path = Path()

    /** 对比卡的一行: 字 [text] (整行的字色 [color]), 字前打勾 [marked], 铺底加竖条 [focused] */
    private class Line(val text: CharSequence, val color: Int, val marked: Boolean, val focused: Boolean)

    init {
        setWillNotDraw(false)
        isFocusable = false
        addView(sideTitle)
        addView(sideText)
        sideTitle.visibility = GONE
        sideText.visibility = GONE
    }

    /**
     * 换内容: 放法 [mode]; 写哪一行的说明 [info] (它的名字 [title], 右边一栏写); 聚焦的胶囊上的字 [focusedLabel] (焦点不在胶囊上为 null);
     * 这一组每一行的说明 [all] (对比卡照最高的留高); 一档一行的写法 [format] (%1$s 是名字, %2$s 是说明).
     */
    fun bind(
        mode: TvNativeOptionLayout,
        info: TvNativeOptionInfo?,
        title: String,
        focusedLabel: String?,
        all: List<TvNativeOptionInfo>,
        format: String,
        style: TvNativeOptionStyle,
    ) {
        val unchanged = this.style == style && this.mode == mode && this.info == info && this.focusedLabel == focusedLabel &&
            this.all == all && this.format == format && this.title == title
        if (unchanged) return
        if (this.style != style) {
            this.style = style
            style.info.sideTitle.applyTo(sideTitle)
            style.info.sideText.applyTo(sideText)
            style.info.text.applyTo(measurer)
            lines.forEach { style.info.text.applyTo(it) }
        }
        this.mode = mode
        this.title = title
        this.info = info
        this.focusedLabel = focusedLabel
        this.all = all
        this.format = format
        val side = mode == TvNativeOptionLayout.SIDE
        sideTitle.visibility = if (side && info != null) VISIBLE else GONE
        sideText.visibility = if (side && info != null) VISIBLE else GONE
        if (side) {
            sideTitle.setTextIfChanged(title)
            sideText.setTextIfChanged(info?.text.orEmpty())
        }
        specs = if (side || info == null) emptyList() else linesOf(info, focusedLabel)
        while (lines.size > specs.size) removeView(lines.removeAt(lines.lastIndex))
        while (lines.size < specs.size) {
            val view = tvNativeText(context, style.info.text, maxLines = Int.MAX_VALUE)
            lines += view
            addView(view)
        }
        specs.forEachIndexed { i, line ->
            lines[i].setTextIfChanged(line.text)
            lines[i].setTextColor(line.color)
        }
        requestLayout()
        invalidate()
    }

    /** 一行说明在对比卡里写成的几行 */
    private fun linesOf(info: TvNativeOptionInfo, focusedLabel: String?): List<Line> {
        val s = style.info
        val muted = tvNativeWithAlpha(s.content, s.mutedAlpha)
        val faint = tvNativeWithAlpha(s.content, s.faintAlpha)
        if (info.options.isEmpty()) return listOf(Line(info.text, muted, marked = false, focused = false))
        val focusedIndex = info.options.indexOfFirst { it.label == focusedLabel }
        // 说明不压淡的那一档: 聚焦的, 焦点不在这一行的胶囊上时是选中的
        val emphasized = if (focusedIndex >= 0) focusedIndex else info.selected
        return buildList {
            info.options.forEachIndexed { index, item ->
                val selected = index == info.selected
                val focused = index == focusedIndex
                val emphasis = index == emphasized
                // 名字那一截 (含「：」) 换色、选中与聚焦的加粗, 说明照常; 拆不开时整句照说明的样子
                val full = format.replace("%1\$s", item.label).replace("%2\$s", item.description)
                val split = full.lastIndexOf(item.description).takeIf { item.description.isNotEmpty() && it > 0 } ?: 0
                val text = SpannableString(full)
                if (split > 0) {
                    val nameColor = when {
                        selected -> s.checkColor
                        emphasis -> s.content
                        else -> faint
                    }
                    text.setSpan(ForegroundColorSpan(nameColor), 0, split, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    if (selected || focused) text.setSpan(TvNativeWeightSpan(s.nameWeight), 0, split, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                text.setSpan(ForegroundColorSpan(if (emphasis) muted else faint), split, full.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                add(Line(text, s.content, marked = selected, focused = focused))
            }
            if (info.text.isNotEmpty()) add(Line(info.text, muted, marked = false, focused = false))
        }
    }

    /** 对比卡里字那一栏多宽 */
    private fun textRoom(width: Int): Int {
        val s = style.info
        return (width - s.cardPaddingPx * 2 - s.lineStartPx - s.barWidthPx - s.barGapPx - s.checkPx - s.checkGapPx - s.lineEndPx).coerceAtLeast(0)
    }

    private fun lineHeight(textHeight: Int): Int = max(style.info.lineMinHeightPx, textHeight + style.info.lineTextPaddingVPx * 2)

    /** 这一组里说明最高的那一行在对比卡里多高 (没聚焦时的写法, 同 Compose 版里各行垫在底下的那一份) */
    private fun reservedHeight(width: Int): Int {
        val key = listOf(all, width, format, style)
        if (key == reservedFor) return reserved
        val room = textRoom(width)
        reserved = all.maxOfOrNull { info ->
            linesOf(info, focusedLabel = null).sumOf { line ->
                measurer.text = line.text
                measurer.measure(tvNativeExactly(room), TV_NATIVE_UNSPECIFIED)
                lineHeight(measurer.measuredHeight)
            }
        } ?: 0
        reservedFor = key
        return reserved
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val s = style.info
        if (mode == TvNativeOptionLayout.SIDE) {
            var height = 0
            if (sideTitle.visibility != GONE) {
                sideTitle.forceLayout()
                sideText.forceLayout()
                sideTitle.measure(tvNativeExactly(width), TV_NATIVE_UNSPECIFIED)
                sideText.measure(tvNativeExactly(width), TV_NATIVE_UNSPECIFIED)
                height = sideTitle.measuredHeight + s.sideGapPx + sideText.measuredHeight
            }
            setMeasuredDimension(width, height)
            return
        }
        val room = textRoom(width)
        var visible = 0
        for (line in lines) {
            line.forceLayout()
            line.measure(tvNativeExactly(room), TV_NATIVE_UNSPECIFIED)
            visible += lineHeight(line.measuredHeight)
        }
        val content = maxOf(s.lineMinHeightPx * s.minLines, reservedHeight(width), visible)
        setMeasuredDimension(width, content + s.cardPaddingPx * 2)
    }

    /** 对比卡里字那一栏的左缘 */
    private fun textLeft(): Int {
        val s = style.info
        return s.cardPaddingPx + s.lineStartPx + s.barWidthPx + s.barGapPx + s.checkPx + s.checkGapPx
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val s = style.info
        if (mode == TvNativeOptionLayout.SIDE) {
            if (sideTitle.visibility != GONE) {
                sideTitle.tvNativeLayoutAt(0, 0)
                sideText.tvNativeLayoutAt(0, sideTitle.measuredHeight + s.sideGapPx)
            }
            return
        }
        var y = s.cardPaddingPx
        for (line in lines) {
            val h = lineHeight(line.measuredHeight)
            line.tvNativeLayoutAt(textLeft(), y + (h - line.measuredHeight) / 2)
            y += h
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (mode == TvNativeOptionLayout.SIDE) return
        val s = style.info
        canvas.drawTvNativePlate(rect, width, height, s.cardCornerPx, s.cardBg, paint)
        var y = s.cardPaddingPx.toFloat()
        specs.forEachIndexed { i, line ->
            val view = lines.getOrNull(i) ?: return@forEachIndexed
            val h = lineHeight(view.measuredHeight).toFloat()
            val cy = y + h / 2f
            if (line.focused) {
                rect.set(s.cardPaddingPx.toFloat(), y, (width - s.cardPaddingPx).toFloat(), y + h)
                paint.color = s.focusLineBg
                canvas.drawRoundRect(rect, s.lineCornerPx, s.lineCornerPx, paint)
                val barLeft = (s.cardPaddingPx + s.lineStartPx).toFloat()
                rect.set(barLeft, cy - s.barHeightPx / 2f, barLeft + s.barWidthPx, cy + s.barHeightPx / 2f)
                paint.color = s.barColor
                canvas.drawRoundRect(rect, s.barWidthPx / 2f, s.barWidthPx / 2f, paint)
            }
            if (line.marked) {
                val checkLeft = (s.cardPaddingPx + s.lineStartPx + s.barWidthPx + s.barGapPx).toFloat()
                canvas.drawTvNativeCheckMark(checkLeft, cy - s.checkPx / 2f, s.checkPx.toFloat(), s.checkColor, markPaint, path)
            }
            y += h
        }
    }

    // ---- 测试用 ----

    /** 对比卡此刻写着的各行字 */
    internal val linesForTest: List<String> get() = lines.map { it.text.toString() }

    override fun hasOverlappingRendering(): Boolean = false
}

/** 一段字换成 [weight] 的字重 (对比卡里名字那一截半粗、勾选网格一项的名字中粗) */
internal class TvNativeWeightSpan(private val weight: Int) : MetricAffectingSpan() {
    override fun updateMeasureState(paint: TextPaint) {
        paint.typeface = tvNativeTypeface(weight)
    }

    override fun updateDrawState(paint: TextPaint) {
        paint.typeface = tvNativeTypeface(weight)
    }
}
