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
import android.graphics.Rect
import android.graphics.RectF
import android.text.TextUtils
import android.view.ViewGroup
import kotlin.math.max
import kotlin.math.min

/**
 * 一颗胶囊 (同订阅弹窗 Compose 画法的 TvSubscribeChip; 数据见 [TvNativeChip]): 圆角底、一行字. 选中的铺 secondaryContainer、字半粗、字前打勾
 * (给了先后时是写着第几的小圆); 聚焦铺实底 (触屏上不画); 在做的 (loading) 字前转圈. 点开 / 当场做的 ([TvNativeChipRole.OPENS] /
 * [TvNativeChipRole.ACTION]) 没选中时不铺底、描一圈边; 点开的与 [TvNativeChipRole.PICK] 字后面画「›」(画在画布上, 读屏读到的是名字本身).
 * 给了最宽时字放不下截断, 聚焦时走马灯 (「›」不跟着滚); 装它的那一排剩下的宽不够时 (量给 AT_MOST) 也截断, 不走马灯.
 * 电视上能聚焦 (窗口在触摸模式里也一样), 触屏上不能聚焦、点了就做; 选中写进 isSelected (控制台读屏认它). 确定键与方向键由装它的视图判.
 */
@SuppressLint("ViewConstructor")
internal class TvNativeChipView(context: Context, private var style: TvNativeChipStyle) : ViewGroup(context) {
    var chip: TvNativeChip? = null
        private set

    private val label = tvNativeText(context, style.label)
    private val spinner = TvNativeSpinnerView(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val path = Path()
    private var fg = 0

    /** 窗口被叠在上面的小窗拿走了焦点: 不画聚焦的样子. */
    var covered: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            applyLook()
        }

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = !style.touch
        isFocusableInTouchMode = !style.touch
        // 单行横排 (放不下时走马灯要它)
        label.setSingleLine(true)
        addView(label)
        addView(spinner)
        spinner.visibility = GONE
    }

    fun bind(chip: TvNativeChip, style: TvNativeChipStyle) {
        if (this.style != style) {
            this.style = style
            style.label.applyTo(label)
            isFocusable = !style.touch
            isFocusableInTouchMode = !style.touch
        }
        val old = this.chip
        this.chip = chip
        label.setTextIfChanged(chip.label)
        spinner.visibility = if (chip.loading) VISIBLE else GONE
        isSelected = chip.selected
        if (old == null || old.selected != chip.selected || old.loading != chip.loading || old.order != chip.order ||
            old.role != chip.role || old.maxWidthPx != chip.maxWidthPx || old.label != chip.label
        ) {
            requestLayout()
        }
        applyLook()
    }

    private fun focusLook() = isFocused && !style.touch && !covered

    private fun outlined() = chip?.role.let { it == TvNativeChipRole.OPENS || it == TvNativeChipRole.ACTION }

    private fun arrow() = chip?.role.let { it == TvNativeChipRole.OPENS || it == TvNativeChipRole.PICK }

    /** 字前有勾、小圆或转圈 */
    private fun marked() = chip?.let { it.loading || it.selected } == true

    private fun applyLook() {
        val s = style
        val c = chip
        fg = when {
            focusLook() -> s.focusFg
            c?.selected == true -> s.selectedFg
            else -> s.fg
        }
        label.setTextColor(fg)
        label.typeface = tvNativeTypeface(if (c?.selected == true) s.selectedWeight else s.label.weight)
        spinner.color = fg
        spinner.strokePx = s.outlinePx * 2
        updateMarquee()
        invalidate()
    }

    /** 给了最宽的: 聚焦时走马灯 (放不下才滚), 没聚焦截断; 跑马灯关着时聚焦也不滚、直接裁掉. */
    private fun updateMarquee() {
        val limited = (chip?.maxWidthPx ?: 0) > 0
        val run = limited && focusLook() && style.marqueeRepeat != 0
        label.marqueeRepeatLimit = style.marqueeRepeat
        label.ellipsize = when {
            run -> TextUtils.TruncateAt.MARQUEE
            limited && focusLook() -> null
            else -> TextUtils.TruncateAt.END
        }
        label.isSelected = run
    }

    override fun setSelected(selected: Boolean) {
        super.setSelected(selected)
        // 选中会传给子视图: 字的走马灯只跟聚焦走
        updateMarqueeIfBound()
    }

    private fun updateMarqueeIfBound() {
        if (chip != null) updateMarquee()
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        applyLook()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    /** 字前那一格 (勾、小圆、转圈) 的边长; 没有为 0 */
    private fun markBox(): Int {
        val c = chip ?: return 0
        return when {
            c.loading -> style.markPx
            c.selected && c.order != null -> style.badgePx
            c.selected -> style.markPx
            else -> 0
        }
    }

    /** 「›」与字之间、「›」本身的宽 */
    private fun arrowGap(): Float = if ((chip?.maxWidthPx ?: 0) > 0) style.gapPx.toFloat() else label.paint.measureText(" ")

    private fun arrowWidth(): Float = if (arrow()) arrowGap() + label.paint.measureText(TV_NATIVE_CHIP_ARROW) else 0f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = style
        val start = if (marked()) s.markedStartPx else s.paddingHPx
        val box = markBox()
        val markWidth = if (box > 0) box + s.gapPx else 0
        val arrowPx = arrowWidth().toInt() + 1
        // 最宽: 数据给的与装它的那一排剩下的 (量给 AT_MOST / EXACTLY 时), 取小的
        val given = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) null else MeasureSpec.getSize(widthMeasureSpec)
        val maxWidth = listOfNotNull((chip?.maxWidthPx ?: 0).takeIf { it > 0 }, given).minOrNull()
        label.forceLayout()
        val room = (maxWidth ?: (Int.MAX_VALUE / 2)) - start - s.paddingHPx - markWidth - arrowPx
        label.measureWithin(room)
        val width = start + markWidth + label.measuredWidth + arrowPx + s.paddingHPx
        val height = max(label.measuredHeight, box) + s.paddingVPx * 2
        if (spinner.visibility != GONE) spinner.measure(tvNativeExactly(s.markPx), tvNativeExactly(s.markPx))
        setMeasuredDimension(if (maxWidth != null) min(width, maxWidth) else width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val s = style
        val h = b - t
        val start = if (marked()) s.markedStartPx else s.paddingHPx
        val box = markBox()
        if (spinner.visibility != GONE) spinner.tvNativeLayoutAt(start, (h - s.markPx) / 2)
        val x = start + if (box > 0) box + s.gapPx else 0
        label.tvNativeLayoutAt(x, (h - label.measuredHeight) / 2)
    }

    override fun onDraw(canvas: Canvas) {
        val s = style
        val c = chip ?: return
        val focus = focusLook()
        val bg = when {
            focus -> s.focusBg
            c.selected -> s.selectedBg
            outlined() -> 0
            else -> s.bg
        }
        canvas.drawTvNativePlate(rect, width, height, s.cornerPx, bg, paint)
        if (outlined() && !focus && !c.selected) {
            val inset = s.outlinePx / 2f
            rect.set(inset, inset, width - inset, height - inset)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = s.outlinePx
            paint.color = s.outline
            canvas.drawRoundRect(rect, s.cornerPx, s.cornerPx, paint)
            paint.style = Paint.Style.FILL
        }
        if (isPressed && s.touch) canvas.drawTvNativePlate(rect, width, height, s.cornerPx, s.pressedOverlay, paint)
        val start = if (marked()) s.markedStartPx else s.paddingHPx
        if (c.selected && !c.loading) {
            val order = c.order
            if (order != null) drawBadge(canvas, order, start.toFloat(), focus) else drawCheck(canvas, start.toFloat())
        }
        if (arrow()) {
            val x = label.right + arrowGap()
            canvas.drawText(TV_NATIVE_CHIP_ARROW, x, (label.top + label.baseline).toFloat(), label.paint.also { it.color = fg })
        }
    }

    /** 勾, [TvNativeChipStyle.markPx] 见方 */
    private fun drawCheck(canvas: Canvas, left: Float) {
        val size = style.markPx.toFloat()
        canvas.drawTvNativeCheckMark(left, (height - size) / 2f, size, fg, markPaint, path)
    }

    /** 写着第几的小圆: 平时主色底白字, 聚焦时反过来 (同 TvOptionOrderBadge) */
    private fun drawBadge(canvas: Canvas, order: Int, left: Float, focus: Boolean) {
        val s = style
        val radius = s.badgePx / 2f
        val cx = left + radius
        val cy = height / 2f
        paint.color = if (focus) s.focusFg else s.badgeBg
        canvas.drawCircle(cx, cy, radius, paint)
        val text = order.toString()
        val textPaint = badgePaint()
        textPaint.color = if (focus) s.focusBg else s.badgeFg
        val metrics = textPaint.fontMetrics
        canvas.drawText(text, cx - textPaint.measureText(text) / 2f, cy - (metrics.ascent + metrics.descent) / 2f, textPaint)
    }

    private var badgeTextPaint: Paint? = null
    private var badgeTextStyle: TvNativeTextStyle? = null

    private fun badgePaint(): Paint {
        val s = style.badge
        badgeTextPaint?.takeIf { badgeTextStyle == s }?.let { return it }
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = s.sizePx
            typeface = tvNativeTypeface(s.weight)
        }.also {
            badgeTextPaint = it
            badgeTextStyle = s
        }
    }

    override fun hasOverlappingRendering(): Boolean = false
}

/** 点开有下一层的胶囊字后面的记号. */
private const val TV_NATIVE_CHIP_ARROW = "›"
