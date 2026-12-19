/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * hero 态卡右边那一排按钮: 头一颗「播放第 N 集」带字, 后面几颗只有图标 (圆的), 底下常驻写它叫什么 (淡色, 聚焦的那颗正文色; 取消这类的用错误色):
 * 一颗占它与名字里宽的那个 (按钮在里面居中), 名字长的 (英文) 不压到旁边那颗.
 * 按确定交给 [onClick]; 按不了的 ([setEnabled] 为 false) 照样能聚焦, 按了没反应; 藏起来的 ([setShown] 为 false) 不占位置、左右跳过. 左右在按钮之间走, 头一颗再按左交给 [onExitLeft] (进侧边栏),
 * 最后一颗停住; 上下交给 [onExitUp] / [onExitDown].
 * 图标是白色位图, 按状态着色.
 */
@SuppressLint("ViewConstructor")
internal class TvSubscribeButtonRow(context: Context, style: TvSubscribePanelStyle) : ViewGroup(context) {
    var onClick: ((TvSubscribeButton) -> Unit)? = null

    /** 聚焦到了哪一颗: 页面存下来, 页面重建 (从详情页、播放器返回) 后交回 [lastFocused] */
    var onFocused: ((TvSubscribeButton) -> Unit)? = null
    var onExitUp: (() -> Unit)? = null
    var onExitDown: (() -> Unit)? = null
    var onExitLeft: (() -> Unit)? = null

    // 跟着 hero 进度淡入淡出时不要离屏层: 半透明的视图先画进自己大小的一层, 聚焦放大伸出去的那截、按钮底下的名字与小字 (都画在这一排外面)
    // 被裁掉, 淡满才弹出来. 不开层就是各自带着透明度画, 交叠的只有按钮底板与上面的图标, 淡入那一下看不出来
    override fun hasOverlappingRendering(): Boolean = false

    var style: TvSubscribePanelStyle = style
        set(value) {
            if (field == value) return
            field = value
            buttons.values.forEach {
                it.applyLayout()
                it.applyState()
            }
            labels.forEach { (button, label) -> applyLabelStyle(label, button, buttons.getValue(button).tvSubscribeLit(value.touch)) }
            applyNoteStyle()
            requestLayout()
        }

    private val buttons = LinkedHashMap<TvSubscribeButton, ButtonView>()
    private val labels = HashMap<TvSubscribeButton, TextView>()

    /** 头一颗 (播放) 底下常驻的一行小字 */
    private val note = TextView(context).apply { maxLines = 1 }

    /** 上次聚焦的那颗 (从列表上来、从页面外回来回到它); 页面重建时由页面交回存着的那颗 */
    var lastFocused = TvSubscribeButton.PLAY

    /** 这一次送焦不走放大动画 (见 [focusFirst]) */
    private var instantFocus = false

    init {
        clipChildren = false
        clipToPadding = false
        for (button in TvSubscribeButton.entries) {
            val view = ButtonView(context, button, iconOnly = button != TvSubscribeButton.PLAY)
            buttons[button] = view
            addView(view)
            if (view.iconOnly) {
                val label = TextView(context).apply {
                    maxLines = 1
                    applyLabelStyle(this, button, focused = false)
                    // 触屏上点名字同点按钮 (订阅详情里点按钮、列表行以外的地方是退出, 名字算按钮的一部分)
                    setOnClickListener { view.performClick() }
                    // 可点的视图默认能拿焦点 (安卓 8 起): 电视上方向键不能停在名字上
                    isFocusable = false
                }
                labels[button] = label
                addView(label)
            }
        }
        applyNoteStyle()
        // 「播放」底下那行小字同上
        note.setOnClickListener { buttons.getValue(TvSubscribeButton.PLAY).performClick() }
        note.isFocusable = false
        addView(note)
    }

    private fun applyNoteStyle() {
        style.small.applyTo(note)
        note.setTextColor(style.muted)
    }

    /** 播放那颗底下的小字 (这一集是本机播还是在线播); 字没变不重设 */
    fun setNote(text: String) {
        if (note.text.toString() != text) note.text = text
    }

    /** 图标底下的名字: 聚焦的那颗正文色, 别的淡色; 取消这类的都是错误色 */
    private fun applyLabelStyle(label: TextView, button: TvSubscribeButton, focused: Boolean) {
        style.small.applyTo(label)
        label.setTextColor(
            when {
                button.danger -> style.warn
                focused -> style.content
                else -> style.muted
            },
        )
    }

    /** 图标 (白色位图); 同一张不重设 */
    fun setIcon(button: TvSubscribeButton, icon: Bitmap) {
        val view = buttons.getValue(button)
        if (view.iconBitmap === icon) return
        view.iconBitmap = icon
        view.icon.setImageBitmap(icon)
    }

    /** 按钮上的字 (头一颗) 或底下写的名字 (只有图标的那些); 字没变不重设 */
    fun setLabel(button: TvSubscribeButton, text: String) {
        val view = buttons.getValue(button)
        if (view.contentDescription == text) return
        view.contentDescription = text
        if (view.iconOnly) {
            labels.getValue(button).text = text
            requestLayout()
        } else {
            view.label.text = text
        }
    }

    fun setEnabled(button: TvSubscribeButton, enabled: Boolean) {
        buttons.getValue(button).available = enabled
    }

    /** 右上角一个提醒色小点 (这颗按钮后面有要处理的) */
    fun setDot(button: TvSubscribeButton, dot: Boolean) {
        buttons.getValue(button).dot = dot
    }

    /** 这一颗在不在 (没开自动下载时下载相关的几颗不在): 藏起来的不占位置、左右跳过; 焦点正在它上面时回到头一颗. */
    fun setShown(button: TvSubscribeButton, shown: Boolean) {
        val view = buttons.getValue(button)
        val visibility = if (shown) VISIBLE else GONE
        if (view.visibility == visibility) return
        val hadFocus = view.isFocused
        view.visibility = visibility
        labels[button]?.visibility = if (shown) VISIBLE else INVISIBLE
        if (hadFocus) focus(TvSubscribeButton.PLAY, instant = true)
        requestLayout()
    }

    /** 这一排里看得见的按钮, 按先后 */
    private fun shownButtons(): List<ButtonView> = buttons.values.filter { it.visibility != GONE }

    /** 焦点送到上次聚焦的那颗 (头一回是播放; 那颗藏起来了也是播放); [instant] 同 [focusFirst]. */
    fun focusLast(instant: Boolean = false): Boolean =
        focus(lastFocused.takeIf { buttons.getValue(it).visibility != GONE } ?: TvSubscribeButton.PLAY, instant)

    /** 焦点送到头一颗 (播放; 进 hero 态时). [instant] = 聚焦的样子当场到位, 不走放大动画 (这一排正淡入滑进来时). */
    fun focusFirst(instant: Boolean = false): Boolean = focus(TvSubscribeButton.PLAY, instant)

    private fun focus(button: TvSubscribeButton, instant: Boolean): Boolean {
        instantFocus = instant
        try {
            return buttons.getValue(button).requestFocus()
        } finally {
            instantFocus = false
        }
    }

    /** 测试用: 焦点在哪一颗; 不在这一排时 null. */
    internal fun focusedButton(): TvSubscribeButton? = buttons.entries.firstOrNull { it.value.isFocused }?.key

    /** 测试用: 这一颗此刻的放大倍数 */
    internal fun scaleOf(button: TvSubscribeButton): Float = buttons.getValue(button).scaleX

    /** 测试用: 只有图标的那颗底下写着名字没有 (这一颗在就写着) */
    internal fun labelShown(button: TvSubscribeButton): Boolean = labels[button]?.visibility == VISIBLE

    /** 焦点 ([focused]) 在这一排时的方向键; 都接下 (不让系统按位置找). */
    fun moveFocus(focused: View, keyCode: Int): Boolean {
        val order = shownButtons()
        val index = order.indexOfFirst { it === focused }
        if (index < 0) return true
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> order.getOrNull(index - 1)?.requestFocus() ?: onExitLeft?.invoke()
            KeyEvent.KEYCODE_DPAD_RIGHT -> order.getOrNull(index + 1)?.requestFocus()
            KeyEvent.KEYCODE_DPAD_UP -> onExitUp?.invoke()
            KeyEvent.KEYCODE_DPAD_DOWN -> onExitDown?.invoke()
        }
        return true
    }

    private fun dp(value: Int): Int = (value * style.density).roundToInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = dp(TV_SUBSCRIBE_BUTTON_HEIGHT_DP)
        val exactHeight = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
        var width = 0
        val shown = shownButtons()
        val unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        labels.values.forEach { it.measure(unspecified, unspecified) }
        note.measure(unspecified, unspecified)
        for (view in shown) {
            val widthSpec = if (view.iconOnly) MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY) else MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            view.measure(widthSpec, exactHeight)
            width += slotWidth(view)
        }
        width += dp(TV_SUBSCRIBE_BUTTON_GAP_DP) * (shown.size - 1).coerceAtLeast(0)
        setMeasuredDimension(resolveSize(width, widthMeasureSpec), height)
    }

    /** 一颗占多宽: 只有图标的占它与底下名字里宽的那个; 带字的 (播放) 占到它与底下小字右缘里靠右的那个, 后面的按钮往右让, 小字不压着下一颗的名字 */
    private fun slotWidth(view: ButtonView): Int =
        if (view.iconOnly) maxOf(view.measuredWidth, labels[view.button]?.measuredWidth ?: 0)
        else maxOf(view.measuredWidth, view.paddingStart + note.measuredWidth)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var slotX = 0
        for ((button, view) in buttons) {
            if (view.visibility == GONE) continue
            val slot = slotWidth(view)
            // 只有图标的在它那一格里居中 (名字比按钮宽时两边留出来); 带字的靠左 (小字从它的图标底下往右写)
            val x = if (view.iconOnly) slotX + (slot - view.measuredWidth) / 2 else slotX
            view.layout(x, 0, x + view.measuredWidth, view.measuredHeight)
            if (!view.iconOnly) {
                // 播放那颗的小字左缘对齐按钮里的图标, 画在这一排外面 (不占布局)
                val ny = view.measuredHeight + dp(TV_SUBSCRIBE_BUTTON_LABEL_GAP_DP)
                val nx = x + view.paddingStart
                note.layout(nx, ny, nx + note.measuredWidth, ny + note.measuredHeight)
            }
            labels[button]?.let { label ->
                // 名字在按钮底下居中, 画在这一排外面 (不占高)
                val lx = slotX + (slot - label.measuredWidth) / 2
                val ly = view.measuredHeight + dp(TV_SUBSCRIBE_BUTTON_LABEL_GAP_DP)
                label.layout(lx, ly, lx + label.measuredWidth, ly + label.measuredHeight)
            }
            slotX += slot + dp(TV_SUBSCRIBE_BUTTON_GAP_DP)
        }
    }

    /** 一颗按钮: 聚焦铺实底 (同菜单的聚焦) 并稍放大, 字与图标换成聚焦色; 按不了的字与图标压淡. */
    private inner class ButtonView(context: Context, val button: TvSubscribeButton, val iconOnly: Boolean) : LinearLayout(context) {
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            focusOnTvSubscribeTouchDown(event)
            return super.onTouchEvent(event)
        }

        override fun setPressed(pressed: Boolean) {
            val changed = pressed != isPressed
            super.setPressed(pressed)
            if (changed && style.touch) {
                labels[button]?.let { applyLabelStyle(it, button, pressed) }
                applyState()
            }
        }

        val icon = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        var iconBitmap: Bitmap? = null
        val label = TextView(context).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        private val plate = GradientDrawable()
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        var available = true
            set(value) {
                if (field == value) return
                field = value
                applyState()
            }

        var dot = false
            set(value) {
                if (field == value) return
                field = value
                invalidate()
            }

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            setTvSubscribeFocusable(true)
            isClickable = true
            clipChildren = false
            setWillNotDraw(false)
            if (Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
            background = plate
            addView(icon)
            if (!iconOnly) addView(label)
            setOnClickListener { if (available) onClick?.invoke(button) }
            setOnFocusChangeListener { _, focused ->
                if (focused) {
                    lastFocused = button
                    onFocused?.invoke(button)
                }
                labels[button]?.let { applyLabelStyle(it, button, tvSubscribeLit(style.touch)) }
                applyState()
                // 触屏上焦点不放大 (按住只变色)
                val scale = if (focused && !style.touch) TV_SUBSCRIBE_BUTTON_FOCUS_SCALE else 1f
                animate().cancel()
                if (instantFocus) {
                    scaleX = scale
                    scaleY = scale
                } else {
                    animate().scaleX(scale).scaleY(scale).setDuration(TV_SUBSCRIBE_BUTTON_FOCUS_MILLIS).start()
                }
            }
            applyLayout()
            applyState()
        }

        /** 尺寸与字号 (跟着样式改); 和颜色分开, 换焦点时不让整面墙重排 */
        fun applyLayout() {
            val iconSize = dp(if (iconOnly) TV_SUBSCRIBE_ICON_DP else TV_SUBSCRIBE_PLAY_ICON_DP)
            icon.layoutParams = LayoutParams(iconSize, iconSize)
            plate.cornerRadius = dp(TV_SUBSCRIBE_BUTTON_HEIGHT_DP).toFloat() / 2
            if (!iconOnly) {
                style.button.applyTo(label)
                (label.layoutParams as LayoutParams).marginStart = dp(8)
                setPadding(dp(18), 0, dp(20), 0)
            }
        }

        fun applyState() {
            val s = style
            val focused = tvSubscribeLit(s.touch)
            // 取消订阅: 图标是错误色, 聚焦时底填错误色、图标反白 (同菜单与弹窗里的取消、删除; 红图标压在聚焦底色上看不清)
            plate.setColor(if (!focused) s.buttonIdle else if (button.danger) s.warn else s.focusContainer)
            val content = when {
                button.danger -> if (focused) s.onWarn else s.warn
                focused -> s.focusContent
                else -> s.content
            }
            val color = if (available) content else withAlpha(content, TV_SUBSCRIBE_BUTTON_DISABLED_ALPHA)
            icon.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
            if (!iconOnly) label.setTextColor(color)
            invalidate()
        }

        override fun dispatchDraw(canvas: Canvas) {
            super.dispatchDraw(canvas)
            if (!dot) return
            val r = dp(TV_SUBSCRIBE_BUTTON_DOT_DP) / 2f
            dotPaint.color = style.warn
            canvas.drawCircle(width - r, r, r, dotPaint)
        }
    }
}

/** 按钮高 (只有图标的是这么大的圆) */
internal const val TV_SUBSCRIBE_BUTTON_HEIGHT_DP = 44

/** 只有图标的按钮聚焦时底下的名字离按钮多远 */
internal const val TV_SUBSCRIBE_BUTTON_LABEL_GAP_DP = 6

private const val TV_SUBSCRIBE_BUTTON_GAP_DP = 12
private const val TV_SUBSCRIBE_ICON_DP = 22
private const val TV_SUBSCRIBE_PLAY_ICON_DP = 20
private const val TV_SUBSCRIBE_BUTTON_DOT_DP = 10
internal const val TV_SUBSCRIBE_BUTTON_FOCUS_SCALE = 1.08f
private const val TV_SUBSCRIBE_BUTTON_FOCUS_MILLIS = 150L
private const val TV_SUBSCRIBE_BUTTON_DISABLED_ALPHA = 0.45f
