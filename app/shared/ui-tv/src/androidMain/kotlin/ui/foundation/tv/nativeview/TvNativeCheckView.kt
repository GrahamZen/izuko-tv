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
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CheckBox
import android.widget.Checkable
import kotlin.math.max

/**
 * 一行勾选 (数据见 [TvNativeCheck]; 同订阅弹窗 Compose 画法的 TvSubscribeCheckRow): 左边勾选框 (同 Material 的 Checkbox: 没勾描边, 勾着铺主色、
 * 白勾), 右边一段字 (至多两行). 整行按确定都能勾; 聚焦时框外紧贴一圈聚焦底色、框与勾反色, 字照常 (触屏上不画聚焦).
 * 勾没勾写进 [Checkable] (控制台读屏认它). 电视上能聚焦 (窗口在触摸模式里也一样), 触屏上不能聚焦、点了就做; 确定键与方向键由装它的视图判.
 * 改不了的 ([TvNativeCheck.locked]) 压淡 (同选集里改不了的那几项)、哪里都不能聚焦、点了没反应.
 */
@SuppressLint("ViewConstructor")
internal class TvNativeCheckView(context: Context, private var style: TvNativeCheckStyle) : ViewGroup(context), Checkable {
    var check: TvNativeCheck? = null
        private set

    private val label = tvNativeText(context, style.label, maxLines = 2)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
    }
    private val rect = RectF()
    private val path = Path()
    private var checkedState = false

    /** 窗口被叠在上面的小窗拿走了焦点: 不画聚焦的样子. */
    var covered: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    init {
        setWillNotDraw(false)
        isClickable = true
        applyFocusability()
        addView(label)
    }

    private fun applyFocusability() {
        val locked = check?.locked == true
        isFocusable = !style.touch && !locked
        isFocusableInTouchMode = !style.touch && !locked
        isClickable = !locked
        alpha = if (locked) TV_NATIVE_CHECK_ITEM_LOCKED_ALPHA else 1f
    }

    fun bind(check: TvNativeCheck, style: TvNativeCheckStyle) {
        if (this.style != style) {
            this.style = style
            style.label.applyTo(label)
            applyFocusability()
            requestLayout()
        }
        val old = this.check
        this.check = check
        if (old?.locked != check.locked) applyFocusability()
        label.setTextIfChanged(check.label)
        if (old?.label != check.label) requestLayout()
        setChecked(check.checked)
    }

    override fun isChecked(): Boolean = checkedState

    override fun setChecked(checked: Boolean) {
        if (checkedState == checked) return
        checkedState = checked
        refreshDrawableState()
        invalidate()
    }

    override fun toggle() {
        setChecked(!checkedState)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = CheckBox::class.java.name
        info.isCheckable = true
        // 新系统上换成三态的 setChecked(int); 两态的照旧认得
        @Suppress("DEPRECATION")
        info.isChecked = checkedState
    }

    private fun focusLook() = isFocused && !style.touch && !covered

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        invalidate()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    /** 勾选框连同聚焦那一圈的边长 */
    private fun squarePx(): Int = style.boxPx + (style.boxInsetPx + style.focusPadPx) * 2

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = style
        val square = squarePx()
        val given = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE / 2 else MeasureSpec.getSize(widthMeasureSpec)
        label.forceLayout()
        label.measureWithin((given - square - s.gapPx).coerceAtLeast(0))
        setMeasuredDimension(square + s.gapPx + label.measuredWidth, max(square, label.measuredHeight))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        label.tvNativeLayoutAt(squarePx() + style.gapPx, (b - t - label.measuredHeight) / 2)
    }

    override fun onDraw(canvas: Canvas) {
        val s = style
        val focus = focusLook()
        val square = squarePx().toFloat()
        val top = (height - square) / 2f
        if (focus) {
            rect.set(0f, top, square, top + square)
            paint.color = s.focusBg
            canvas.drawRoundRect(rect, s.focusCornerPx, s.focusCornerPx, paint)
        }
        if (isPressed && s.touch) {
            rect.set(0f, top, square, top + square)
            paint.color = s.pressedOverlay
            canvas.drawRoundRect(rect, s.focusCornerPx, s.focusCornerPx, paint)
        }
        // 框: 描边画在框的里侧; 勾着时整格铺满
        val boxLeft = (s.focusPadPx + s.boxInsetPx).toFloat()
        val boxTop = top + boxLeft
        val box = s.boxPx.toFloat()
        val boxColor = when {
            focus -> s.focusFg
            checkedState -> s.checked
            else -> s.unchecked
        }
        val inset = s.strokePx / 2f
        rect.set(boxLeft + inset, boxTop + inset, boxLeft + box - inset, boxTop + box - inset)
        paint.color = boxColor
        if (checkedState) {
            rect.set(boxLeft, boxTop, boxLeft + box, boxTop + box)
            canvas.drawRoundRect(rect, s.boxCornerPx, s.boxCornerPx, paint)
            // 勾 (同 Material Checkbox 的折线: 左 (0.2, 0.5)、拐点 (0.4, 0.7)、右 (0.8, 0.3))
            path.reset()
            path.moveTo(boxLeft + box * 0.2f, boxTop + box * 0.5f)
            path.lineTo(boxLeft + box * 0.4f, boxTop + box * 0.7f)
            path.lineTo(boxLeft + box * 0.8f, boxTop + box * 0.3f)
            markPaint.color = if (focus) s.focusBg else s.checkmark
            markPaint.strokeWidth = s.strokePx
            canvas.drawPath(path, markPaint)
        } else {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = s.strokePx
            canvas.drawRoundRect(rect, s.boxCornerPx, s.boxCornerPx, paint)
            paint.style = Paint.Style.FILL
        }
    }

    override fun hasOverlappingRendering(): Boolean = false
}
