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
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import androidx.compose.runtime.Immutable
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * 按钮的样子: 一行字 ([label]), 圆角底. 平时 [bg] 底 [fg] 字, 聚焦时 [focusBg] 底 [focusFg] 字 ([touch] 时不画聚焦), 触屏按下罩一层
 * [pressedOverlay]. 高至少 [heightPx], 字上下至少留 [paddingVPx]; 左右留白: 字居中时 [paddingCenterPx], 靠左时 [paddingStartPx].
 * - 没聚焦时描一圈 [edge] ([edgePx] 宽; 0 = 不描);
 * - 取消订阅、删除这类 ([TvNativeButtonSpec.danger]): 字是 [danger], 聚焦时底是 [danger]、字是 [dangerFocusFg] ([danger] 给 0 = 照平常的画);
 * - 按了不做事的 ([TvNativeButtonSpec.actionEnabled] 为 false) 字压到 [disabledAlpha];
 * - 在做的 ([TvNativeButtonSpec.loading]) 字换成 [spinnerPx] 见方、[spinnerStrokePx] 粗的转圈;
 * - [focusFollowsTouch]: 同弹窗里的胶囊 —— 电视上窗口在触摸模式里也能聚焦, 触屏上不能聚焦 (点了就做); false 时能聚焦、触摸模式里不能.
 */
@Immutable
internal data class TvNativeButtonStyle(
    val label: TvNativeTextStyle,
    val heightPx: Int,
    val cornerPx: Float,
    val paddingCenterPx: Int,
    val paddingStartPx: Int,
    val paddingVPx: Int,
    val bg: Int,
    val fg: Int,
    val focusBg: Int,
    val focusFg: Int,
    val pressedOverlay: Int,
    val touch: Boolean,
    val edge: Int = 0,
    val edgePx: Float = 0f,
    val danger: Int = 0,
    val dangerFocusFg: Int = 0,
    val disabledAlpha: Float = TV_NATIVE_BUTTON_DISABLED_ALPHA,
    val spinnerPx: Int = 0,
    val spinnerStrokePx: Float = 0f,
    val focusFollowsTouch: Boolean = false,
)

/**
 * 一颗按钮: 圆角底 (聚焦实底, 触屏上不画聚焦), 一行字, [center] 时居中、否则靠左. 宽: 量给 EXACTLY 时占满, AT_MOST 时按字宽 (最宽占满),
 * UNSPECIFIED 时按字宽. 照 [TvNativeButtonSpec] 画 (按了不做事、转圈、危险、留宽见那里); 只给字的 (bind 一段字) 照平常的画、不留宽.
 */
@SuppressLint("ViewConstructor")
internal class TvNativeButtonView(context: Context, private var style: TvNativeButtonStyle) : ViewGroup(context) {
    private val label = tvNativeText(context, style.label)
    private val spinner = TvNativeSpinnerView(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    /** 在所在那一排里的位置 (见 [TvNativeButtonGroupView]). */
    var index: Int = 0

    /** 这一颗画的是什么 (只给字的也包成一份) */
    var spec: TvNativeButtonSpec? = null
        private set

    var center: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    init {
        setWillNotDraw(false)
        applyFocusability()
        isClickable = true
        addView(label)
        addView(spinner)
        spinner.visibility = GONE
    }

    val text: String get() = label.text.toString()

    /** 窗口被叠在上面的小窗拿走了焦点: 不画聚焦的样子 (不然小窗里的按钮与这一颗都画着焦点). */
    var covered: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            applyColors()
        }

    fun bind(text: String, style: TvNativeButtonStyle) =
        bind(TvNativeButtonSpec(id = index.toString(), label = text, reserveDigits = false), style)

    fun bind(spec: TvNativeButtonSpec, style: TvNativeButtonStyle) {
        if (this.style != style) {
            this.style = style
            style.label.applyTo(label)
            applyFocusability()
        }
        val old = this.spec
        this.spec = spec
        label.setTextIfChanged(spec.label)
        label.visibility = if (spec.loading) INVISIBLE else VISIBLE
        spinner.visibility = if (spec.loading) VISIBLE else GONE
        if (old == null || old.loading != spec.loading || old.widthLabels != spec.widthLabels || old.reserveDigits != spec.reserveDigits) {
            requestLayout()
        }
        applyColors()
    }

    private fun applyFocusability() {
        if (style.focusFollowsTouch) {
            isFocusable = !style.touch
            isFocusableInTouchMode = !style.touch
        } else {
            isFocusable = true
            isFocusableInTouchMode = false
        }
    }

    private fun focusLook() = isFocused && !style.touch && !covered

    private fun danger() = spec?.danger == true && Color.alpha(style.danger) != 0

    private fun applyColors() {
        val s = style
        val focus = focusLook()
        val fg = when {
            focus && danger() -> s.dangerFocusFg
            danger() -> s.danger
            focus -> s.focusFg
            else -> s.fg
        }
        val color = if (spec?.actionEnabled == false) tvNativeWithAlpha(fg, s.disabledAlpha) else fg
        label.setTextColor(color)
        spinner.color = color
        spinner.strokePx = s.spinnerStrokePx
        invalidate()
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        applyColors()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    private fun paddingH() = if (center) style.paddingCenterPx else style.paddingStartPx

    /**
     * 字至少留多宽: 这一颗的字与 [TvNativeButtonSpec.widthLabels] 里最宽的那个 (照数字留宽的, 字里的数字都换成两位的「8」量, 多于两位的照原位数),
     * 加上字视图量宽时多给的那一点 ([TV_NATIVE_TEXT_SLACK_PX]): 换成最长的那种字时按钮不再宽出这一点; 不留宽的 (只有一种字, 没有数字或不照数字留) 为 0.
     */
    private fun reservedTextWidth(): Int {
        val spec = spec ?: return 0
        val digits = spec.reserveDigits && spec.label.any { it.isDigit() }
        if (spec.widthLabels.isEmpty() && !digits) return 0
        val texts = listOf(spec.label) + spec.widthLabels
        val templates = if (spec.reserveDigits) texts.map { text -> text.replace(TV_NATIVE_BUTTON_DIGITS) { "8".repeat(max(2, it.value.length)) } } else texts
        return ceil(templates.maxOf { label.paint.measureText(it) }).toInt() + TV_NATIVE_TEXT_SLACK_PX
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = style
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        val size = MeasureSpec.getSize(widthMeasureSpec)
        val room = if (mode == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE / 2 else size - paddingH() * 2
        label.measureWithin(room)
        val wrap = max(label.measuredWidth, min(reservedTextWidth(), room)) + paddingH() * 2
        val width = when (mode) {
            MeasureSpec.EXACTLY -> size
            MeasureSpec.AT_MOST -> min(wrap, size)
            else -> wrap
        }
        val height = max(s.heightPx, label.measuredHeight + s.paddingVPx * 2)
        if (spinner.visibility != GONE) spinner.measure(tvNativeExactly(s.spinnerPx), tvNativeExactly(s.spinnerPx))
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        val x = if (center) (w - label.measuredWidth) / 2 else paddingH()
        label.tvNativeLayoutAt(x, (h - label.measuredHeight) / 2)
        if (spinner.visibility != GONE) spinner.tvNativeLayoutAt((w - spinner.measuredWidth) / 2, (h - spinner.measuredHeight) / 2)
    }

    override fun onDraw(canvas: Canvas) {
        val s = style
        val focus = focusLook()
        val bg = when {
            focus && danger() -> s.danger
            focus -> s.focusBg
            else -> s.bg
        }
        canvas.drawTvNativePlate(rect, width, height, s.cornerPx, bg, paint)
        if (!focus && s.edgePx > 0f && Color.alpha(s.edge) != 0) {
            // 描边画在底的里侧
            val inset = s.edgePx / 2f
            rect.set(inset, inset, width - inset, height - inset)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = s.edgePx
            paint.color = s.edge
            canvas.drawRoundRect(rect, s.cornerPx, s.cornerPx, paint)
            paint.style = Paint.Style.FILL
        }
        if (isPressed && s.touch) canvas.drawTvNativePlate(rect, width, height, s.cornerPx, s.pressedOverlay, paint)
    }

    override fun hasOverlappingRendering(): Boolean = false
}

/**
 * 一排按钮的排法: 按钮的样子 [button], 相邻两颗隔 [gapPx]; 一行放不下时被截住的那一头渐隐 [fadePx] 宽.
 */
@Immutable
internal data class TvNativeButtonGroupStyle(
    val button: TvNativeButtonStyle,
    val gapPx: Int,
    val fadePx: Int,
)

/**
 * 一排按钮 (如弹窗、面板里一件事的几个操作): 排一行, 各占自己的宽, 先后照给的, 字居中、不截字. 一行放不下时这一行左右滚: 焦点到哪颗
 * 滚到哪颗露全, 截住的那一头渐隐; 触屏上手指拖. 方向键由外面判, 这里只管排与滚. 这一排在外面摆在哪由装它的视图定.
 * 按钮在内容变化时复用 (个数不变就只换字), 持焦的那颗不丢焦点; 换了内容而焦点不在这一排时滚回开头.
 * 按了哪一颗、哪一颗得失焦点报给 [onClick] / [onFocus] (按位置), 按了的同时报 [onClickId] (按 [TvNativeButtonSpec.id]); 按了不做事的那颗都不报.
 */
@SuppressLint("ViewConstructor")
internal class TvNativeButtonGroupView(context: Context, private var style: TvNativeButtonGroupStyle) : HorizontalScrollView(context) {
    private val row = Row(context)
    val buttons = ArrayList<TvNativeButtonView>()
    var onClick: ((Int) -> Unit)? = null
    var onClickId: ((String) -> Unit)? = null
    var onFocus: ((Int, Boolean) -> Unit)? = null

    /** 窗口被叠在上面的小窗拿走了焦点 (见 [TvNativeButtonView.covered]). */
    var covered: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            buttons.forEach { it.covered = value }
        }

    init {
        // 焦点只落在按钮上
        isFocusable = false
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(style.fadePx)
        overScrollMode = OVER_SCROLL_NEVER
        addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    /** 只给字: 照平常的画, 不留宽 (id 是位置) */
    fun bind(labels: List<String>, style: TvNativeButtonGroupStyle) =
        bindButtons(labels.mapIndexed { i, label -> TvNativeButtonSpec(id = i.toString(), label = label, reserveDigits = false) }, style)

    fun bindButtons(specs: List<TvNativeButtonSpec>, style: TvNativeButtonGroupStyle) {
        this.style = style
        setFadingEdgeLength(style.fadePx)
        while (buttons.size > specs.size) {
            val removed = buttons.removeAt(buttons.lastIndex)
            row.removeView(removed)
        }
        while (buttons.size < specs.size) {
            val button = TvNativeButtonView(context, style.button)
            button.index = buttons.size
            button.covered = covered
            button.setOnClickListener {
                val spec = button.spec
                if (spec?.actionEnabled != false) {
                    onClick?.invoke(button.index)
                    if (spec != null) onClickId?.invoke(spec.id)
                }
            }
            button.setOnFocusChangeListener { _, hasFocus -> onFocus?.invoke(button.index, hasFocus) }
            buttons += button
            row.addView(button)
        }
        specs.forEachIndexed { i, spec -> buttons[i].bind(spec, style.button) }
        // 换了内容: 从头看起; 持焦的那颗还在时留在原处
        if (!hasFocus()) scrollTo(0, 0)
        row.requestLayout()
    }

    /** 持焦的那一颗的位置; 没有为 -1. */
    fun focusedIndex(): Int = buttons.indexOfFirst { it.isFocused }

    /** [view] 是第几颗; 不在这一排为 -1. */
    fun indexOfButton(view: Any?): Int = buttons.indexOfFirst { it === view }

    /** id 为 [id] 的那一颗; 没有为 null. */
    fun buttonOf(id: String): TvNativeButtonView? = buttons.firstOrNull { it.spec?.id == id }

    /** 按钮那一行: 各颗按自己的宽并排, 一样高 (按最高的那颗). */
    private inner class Row(context: Context) : ViewGroup(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            var width = 0
            var height = 0
            buttons.forEachIndexed { i, button ->
                button.measure(TV_NATIVE_UNSPECIFIED, TV_NATIVE_UNSPECIFIED)
                width += button.measuredWidth + if (i > 0) style.gapPx else 0
                height = max(height, button.measuredHeight)
            }
            setMeasuredDimension(width, height)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            var x = 0
            buttons.forEach {
                it.layout(x, 0, x + it.measuredWidth, b - t)
                x += it.measuredWidth + style.gapPx
            }
        }
    }
}

/** 按了不做事的按钮字压到这么淡 (同 Material 停用的控件). */
internal const val TV_NATIVE_BUTTON_DISABLED_ALPHA = 0.38f

/** 量留宽时换成两位「8」的那些数字 */
private val TV_NATIVE_BUTTON_DIGITS = Regex("[0-9]+")
