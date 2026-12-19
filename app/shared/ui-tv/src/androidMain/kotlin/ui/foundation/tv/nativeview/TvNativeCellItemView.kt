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
import android.graphics.Rect
import android.graphics.RectF
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.view.ViewGroup
import android.widget.TextView

/**
 * 跳转网格里的一项 (数据见 [TvNativeListItem.Cell]; 样子照勾选网格的一项 [TvNativeCheckItemStyle], 没有勾选框): 名字 (中粗, 一行) 靠左,
 * 靠右一段淡字 (标签). 名字放不下截尾, 聚焦时走马灯 (照视觉效果的档位); 标签不截, 先给它留宽.
 * 平时铺 bg, [TvNativeListItem.Cell.highlighted] 铺浅主色 (勾选格聚焦时那层), 聚焦再描一圈主色; 触屏上不能聚焦、点了就报, 按下罩一层.
 * 字都是字视图 (控制台读屏读得到); 确定键与方向键由装它的视图判.
 */
@SuppressLint("ViewConstructor")
internal class TvNativeCellItemView(context: Context, private var style: TvNativeCheckItemStyle) : ViewGroup(context) {
    var item: TvNativeListItem.Cell? = null
        private set

    private val label = tvNativeText(context, style.line)
    private val tag = tvNativeText(context, style.line)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    /** 窗口被叠在上面的小窗拿走了焦点 (长按开的简介): 聚焦的这一项不描边, 只铺浅主色认得出是哪一项. */
    var covered: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            updateMarquee()
            invalidate()
        }

    /** 列表框认焦点所在的那一项按它 (绑定时记下的键) */
    val key: String? get() = item?.key

    init {
        setWillNotDraw(false)
        isClickable = true
        applyFocusability()
        label.setSingleLine(true)
        tag.setSingleLine(true)
        addView(label)
        addView(tag)
        tag.visibility = GONE
    }

    private fun applyFocusability() {
        isFocusable = !style.touch
        isFocusableInTouchMode = !style.touch
    }

    fun bind(item: TvNativeListItem.Cell, style: TvNativeCheckItemStyle) {
        val restyle = this.style != style
        if (restyle) {
            this.style = style
            style.line.applyTo(label)
            style.line.applyTo(tag)
            applyFocusability()
        }
        val old = this.item
        this.item = item
        if (restyle || old?.label != item.label) label.text = weighted(item.label, style.labelWeight)
        tag.setTextIfChanged(item.tag)
        tag.setTextColor(tvNativeWithAlpha(style.line.color, style.detailAlpha))
        tag.visibility = if (item.tag.isEmpty()) GONE else VISIBLE
        isLongClickable = item.longClickable
        updateMarquee()
        requestLayout()
        invalidate()
    }

    private fun weighted(text: String, weight: Int): CharSequence =
        SpannableString(text).apply { setSpan(TvNativeWeightSpan(weight), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }

    private fun focusLook() = isFocused && !style.touch && !covered

    /** 聚焦时名字走马灯 (放不下才滚); 没聚焦、流畅档 (不滚) 截尾 */
    private fun updateMarquee() {
        val run = focusLook() && style.marqueeRepeat != 0
        label.marqueeRepeatLimit = style.marqueeRepeat
        label.ellipsize = if (run) TextUtils.TruncateAt.MARQUEE else TextUtils.TruncateAt.END
        label.isSelected = run
    }

    override fun dispatchSetSelected(selected: Boolean) {
        // 选中不传给字: 字的走马灯只跟聚焦走
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        updateMarquee()
        invalidate()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = style
        val width = MeasureSpec.getSize(widthMeasureSpec)
        var room = (width - s.paddingHPx * 2).coerceAtLeast(0)
        // 字常在列表布局途中换 (差异更新时重新绑定): 每次都重新量
        if (tag.visibility != GONE) {
            tag.forceLayout()
            tag.measureWithin(room)
            room = (room - tag.measuredWidth - s.textGapPx).coerceAtLeast(0)
        }
        label.forceLayout()
        label.measureWithin(room)
        setMeasuredDimension(width, s.heightPx)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val s = style
        val w = r - l
        val h = b - t
        label.tvNativeLayoutAt(s.paddingHPx, (h - label.measuredHeight) / 2)
        if (tag.visibility != GONE) tag.tvNativeLayoutAt(w - s.paddingHPx - tag.measuredWidth, (h - tag.measuredHeight) / 2)
    }

    override fun onDraw(canvas: Canvas) {
        val s = style
        val focus = focusLook()
        val highlighted = item?.highlighted == true || (isFocused && covered && !s.touch)
        canvas.drawTvNativePlate(rect, width, height, s.cornerPx, if (focus || highlighted) s.focusBg else s.bg, paint)
        if (focus && s.borderPx > 0f) {
            val inset = s.borderPx / 2f
            rect.set(inset, inset, width - inset, height - inset)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = s.borderPx
            paint.color = s.focusBorder
            canvas.drawRoundRect(rect, s.cornerPx, s.cornerPx, paint)
            paint.style = Paint.Style.FILL
        }
        if (isPressed && s.touch) canvas.drawTvNativePlate(rect, width, height, s.cornerPx, s.pressedOverlay, paint)
    }

    override fun hasOverlappingRendering(): Boolean = false

    // ---- 测试用 ----

    /** 名字的字视图 */
    internal val labelForTest: TextView get() = label
}
