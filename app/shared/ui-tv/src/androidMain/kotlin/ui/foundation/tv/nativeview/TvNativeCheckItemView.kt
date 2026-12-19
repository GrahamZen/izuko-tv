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
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.ReplacementSpan
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CheckBox
import android.widget.Checkable
import android.widget.TextView
import androidx.compose.runtime.Immutable

/**
 * 勾选网格一项的样子 (见 [TvNativeCheckItemView]; 一般、紧凑、两行三份, 在 [TvNativePickStyle] 里).
 * - 字: 第一行 [line] (名字那一截换成 [labelWeight], 后面那段与名字隔 [textGapPx]、不透明度乘 [detailAlpha]); 第二行 [second] (与第一行隔 [lineGapPx]).
 * - 一项 [heightPx] 高, 左右 [paddingHPx], 勾选框与字隔 [gapPx], 圆角 [cornerPx]; 平时铺 [bg], 聚焦铺 [focusBg] 并描一圈 [focusBorder]
 *   ([borderPx] 宽; [touch] 时不画聚焦); 触屏按下罩 [pressedOverlay].
 * - 勾选框 [boxPx] 见方、圆角 [boxCornerPx]、描边 [boxStrokePx]: 没勾描 [unchecked], 勾着铺 [checked]、中间 [markPx] 见方的勾 [checkmark].
 * - 改不了的项勾选框与字压到 [lockedAlpha]. 走马灯 [marqueeRepeat] 遍 (0 = 不滚, -1 = 一直滚).
 */
@Immutable
internal data class TvNativeCheckItemStyle(
    val line: TvNativeTextStyle,
    val labelWeight: Int,
    val detailAlpha: Float,
    val second: TvNativeTextStyle,
    val heightPx: Int,
    val paddingHPx: Int,
    val gapPx: Int,
    val textGapPx: Int,
    val lineGapPx: Int,
    val cornerPx: Float,
    val borderPx: Float,
    val bg: Int,
    val focusBg: Int,
    val focusBorder: Int,
    val boxPx: Int,
    val boxCornerPx: Float,
    val boxStrokePx: Float,
    val markPx: Int,
    val checked: Int,
    val checkmark: Int,
    val unchecked: Int,
    val lockedAlpha: Float,
    val pressedOverlay: Int,
    val marqueeRepeat: Int,
    val touch: Boolean,
)

/**
 * 勾选网格里的一项 (数据见 [TvNativeListItem.Check]; 同订阅弹窗 Compose 画法的勾选行): 左边勾选框 (勾着铺主色、白勾, 没勾描一圈),
 * 右边名字 (中粗) 与同一行接着的一段 (一般的淡一档), 两行的样子底下再一行 (可带提醒色). 一行放不下截尾 (名字先占, 后面那段先截);
 * 聚焦时描一圈主色、铺一层浅主色, 字整串走马灯 (放不下才滚, 按视觉效果的档位滚几遍或不滚). 改不了的项勾选框与字压淡, 照样能聚焦.
 * 勾没勾写进 [Checkable] (控制台读屏认它), 字都是字视图. 电视上能聚焦 (窗口在触摸模式里也一样), 触屏上不能聚焦、点了就报;
 * 确定键与方向键由装它的视图判.
 */
@SuppressLint("ViewConstructor")
internal class TvNativeCheckItemView(context: Context, private var style: TvNativeCheckItemStyle) : ViewGroup(context), Checkable {
    var item: TvNativeListItem.Check? = null
        private set

    private val line = tvNativeText(context, style.line)
    private val second = tvNativeText(context, style.second)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val path = Path()
    private var checkedState = false

    /** 窗口被叠在上面的小窗拿走了焦点 (长按开的详情): 聚焦的这一项不描边, 只铺浅主色认得出是哪一项. */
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
        // 单行横排 (放不下时走马灯要它)
        line.setSingleLine(true)
        second.setSingleLine(true)
        addView(line)
        addView(second)
        second.visibility = GONE
    }

    /** 触屏时不聚焦; 改不了的项 ([TvNativeListItem.Check.locked]) 不聚焦、点了没反应 */
    private fun applyFocusability() {
        val locked = item?.locked == true
        isFocusable = !style.touch && !locked
        isFocusableInTouchMode = !style.touch && !locked
        isClickable = !locked
    }

    fun bind(item: TvNativeListItem.Check, style: TvNativeCheckItemStyle) {
        val restyle = this.style != style
        if (restyle) {
            this.style = style
            style.line.applyTo(line)
            style.second.applyTo(second)
        }
        val old = this.item
        this.item = item
        applyFocusability()
        if (restyle || old?.label != item.label || old.detail != item.detail) line.text = lineText(item, style)
        val shownSecond = item.second?.takeIf { it.isNotEmpty() }
        if (restyle || old?.second != item.second) second.text = shownSecond?.toTvNativeText() ?: ""
        second.visibility = if (shownSecond != null) VISIBLE else GONE
        isLongClickable = item.longClickable && !item.locked
        val alpha = if (item.locked) style.lockedAlpha else 1f
        line.alpha = alpha
        second.alpha = alpha
        setChecked(item.checked)
        updateMarquee()
        requestLayout()
        invalidate()
    }

    /** 第一行: 名字 (中粗), 隔一截接后面那段 (照样式淡一档) */
    private fun lineText(item: TvNativeListItem.Check, s: TvNativeCheckItemStyle): CharSequence {
        val text = SpannableStringBuilder(item.label)
        text.setSpan(TvNativeWeightSpan(s.labelWeight), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (item.detail.isNotEmpty()) {
            val gapAt = text.length
            text.append(' ')
            text.setSpan(TvNativeGapSpan(s.textGapPx), gapAt, gapAt + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val detailAt = text.length
            text.append(item.detail)
            if (s.detailAlpha < 1f) {
                text.setSpan(ForegroundColorSpan(tvNativeWithAlpha(s.line.color, s.detailAlpha)), detailAt, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return text
    }

    private fun focusLook() = isFocused && !style.touch && !covered

    /** 聚焦时走马灯 (放不下才滚); 没聚焦、流畅档 (不滚) 截尾 */
    private fun updateMarquee() {
        val run = focusLook() && style.marqueeRepeat != 0
        for (text in listOf(line, second)) {
            text.marqueeRepeatLimit = style.marqueeRepeat
            text.ellipsize = if (run) TextUtils.TruncateAt.MARQUEE else TextUtils.TruncateAt.END
            text.isSelected = run
        }
    }

    override fun dispatchSetSelected(selected: Boolean) {
        // 选中不传给字: 字的走马灯只跟聚焦走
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

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        updateMarquee()
        invalidate()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    private fun textLeft(): Int = style.paddingHPx + style.boxPx + style.gapPx

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val room = (width - textLeft() - style.paddingHPx).coerceAtLeast(0)
        // 字常在列表布局途中换 (差异更新时重新绑定): 每次都重新量
        line.forceLayout()
        line.measureWithin(room)
        if (second.visibility != GONE) {
            second.forceLayout()
            second.measureWithin(room)
        }
        setMeasuredDimension(width, style.heightPx)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val h = b - t
        val x = textLeft()
        val text = line.measuredHeight + if (second.visibility != GONE) style.lineGapPx + second.measuredHeight else 0
        val top = (h - text) / 2
        line.tvNativeLayoutAt(x, top)
        if (second.visibility != GONE) second.tvNativeLayoutAt(x, top + line.measuredHeight + style.lineGapPx)
    }

    override fun onDraw(canvas: Canvas) {
        val s = style
        val focus = focusLook()
        canvas.drawTvNativePlate(rect, width, height, s.cornerPx, if (focus || (isFocused && covered && !s.touch)) s.focusBg else s.bg, paint)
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
        drawBox(canvas)
    }

    /** 勾选框: 描边画在框的里侧; 勾着时整格铺满、中间画勾 */
    private fun drawBox(canvas: Canvas) {
        val s = style
        val alpha = if (item?.locked == true) s.lockedAlpha else 1f
        val box = s.boxPx.toFloat()
        val left = s.paddingHPx.toFloat()
        val top = (height - box) / 2f
        if (checkedState) {
            rect.set(left, top, left + box, top + box)
            paint.color = tvNativeWithAlpha(s.checked, alpha)
            canvas.drawRoundRect(rect, s.boxCornerPx, s.boxCornerPx, paint)
            val mark = s.markPx.toFloat()
            canvas.drawTvNativeCheckMark(left + (box - mark) / 2f, top + (box - mark) / 2f, mark, tvNativeWithAlpha(s.checkmark, alpha), markPaint, path)
        } else {
            val inset = s.boxStrokePx / 2f
            rect.set(left + inset, top + inset, left + box - inset, top + box - inset)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = s.boxStrokePx
            paint.color = tvNativeWithAlpha(s.unchecked, alpha)
            canvas.drawRoundRect(rect, s.boxCornerPx, s.boxCornerPx, paint)
            paint.style = Paint.Style.FILL
        }
    }

    override fun hasOverlappingRendering(): Boolean = false

    // ---- 测试用 ----

    /** 第一行 (名字与后面那段) 的字视图 */
    internal val lineForTest: TextView get() = line
}

/** 一段定宽的空白 (勾选网格一项里名字与后面那段之间): 占 [widthPx], 什么都不画; 行高照字体 (不把这一行压矮). */
private class TvNativeGapSpan(private val widthPx: Int) : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        if (fm != null) paint.getFontMetricsInt(fm)
        return widthPx
    }

    override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) = Unit
}
