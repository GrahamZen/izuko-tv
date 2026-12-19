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
import android.widget.HorizontalScrollView
import kotlin.math.max

/**
 * 一排控件 (数据见 [TvNativeControl]: 胶囊 [TvNativeChipView]、勾选 [TvNativeCheckView]、一段字 [TvNativeNoteView]、撑开的空白 [TvNativeGap]), 并排、竖向居中,
 * 相邻两个隔 [gapPx]. 标题行右边那一排、选项框的一行、各行下面那一排、列表框上方那几排都用它. 两种排法:
 * - 照剩下的宽依次收窄 ([scrollable] 为 false): 一个个往右排, 每个最宽是这一排剩下的 (排在后面的长胶囊截尾、一段字折行); 照给的宽排时
 *   (量给 AT_MOST / EXACTLY) 剩下的宽给撑开的空白, 它后面的几颗靠右;
 * - 横滚 ([scrollable]): 每个照自己的宽, 一排放不下时整行横着滚, 焦点到哪颗滚到哪颗露全 (离边留出渐隐那一截, 到头的那颗贴边), 截住的那一头渐隐;
 *   触屏上手指拖.
 * 控件按 id 复用 (换内容时持焦的那颗不丢焦点); 点了报 [onClick], 能长按的长按报 [onLongClick] (确定键的长按由装它的视图判). 方向键由外面判,
 * 这里只管排、滚与按 id 认.
 */
@SuppressLint("ViewConstructor")
internal class TvNativeControlRowView(context: Context, private var style: TvNativeDialogStyle) : HorizontalScrollView(context) {
    private val row = Row(context)
    private val views = ArrayList<View>()

    /** 量这一排时每个控件最宽多少 (照剩下的宽收窄时) */
    private var room = Int.MAX_VALUE / 2

    var onClick: ((id: String) -> Unit)? = null
    var onLongClick: ((id: String) -> Unit)? = null

    var gapPx: Int = style.controlGapPx
        set(value) {
            if (field == value) return
            field = value
            row.requestLayout()
        }

    var scrollable: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            isHorizontalFadingEdgeEnabled = value
            if (!value) scrollTo(0, 0)
            requestLayout()
        }

    /** 窗口被叠在上面的小窗拿走了焦点: 各颗不画聚焦的样子. */
    var covered: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            for (view in views) applyCovered(view)
        }

    init {
        // 焦点只落在控件上
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = false
        setFadingEdgeLength(style.fadePx)
        overScrollMode = OVER_SCROLL_NEVER
        addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    /**
     * 这一排用不了 (见 [TvNativeOptionItem.Row.disabled]): 各颗拿不到焦点 (挡住子视图的焦点)、点了不报 (各颗 isEnabled = false),
     * [focusables] 为空 (上下走跳过这一排)
     */
    var disabled: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            descendantFocusability = if (value) FOCUS_BLOCK_DESCENDANTS else FOCUS_AFTER_DESCENDANTS
            for (view in views) view.isEnabled = !value
        }

    /** 能聚焦的那几个 (胶囊、勾选; 改不了的勾选不算), 照显示顺序; 用不了 ([disabled]) 时没有 */
    val focusables: List<View> get() =
        if (disabled) emptyList() else views.filter { it is TvNativeChipView || it is TvNativeCheckView && it.check?.locked != true }

    /** 换成 [controls]: 同 id 同种的视图原地换 (持焦的那颗不丢焦点), 别的新建 */
    fun bind(controls: List<TvNativeControl>, style: TvNativeDialogStyle) {
        if (this.style != style) {
            this.style = style
            setFadingEdgeLength(style.fadePx)
        }
        val old = views.toList()
        val reused = HashSet<View>()
        val next = controls.map { control ->
            val view = old.firstOrNull { it !in reused && it.tag == control.id && it.matches(control) } ?: create(control)
            reused += view
            when {
                control is TvNativeChip && view is TvNativeChipView -> view.bind(control, style.chip)
                control is TvNativeCheck && view is TvNativeCheckView -> view.bind(control, style.check)
                control is TvNativeNote && view is TvNativeNoteView -> view.bind(control, style)
            }
            view
        }
        for (view in old) if (view !in reused) row.removeView(view)
        views.clear()
        views += next
        // 摆放照 views 的先后 (子视图的先后不用跟着挪)
        for (view in next) if (view.parent == null) row.addView(view)
        row.requestLayout()
    }

    private fun View.matches(control: TvNativeControl): Boolean = when (control) {
        is TvNativeChip -> this is TvNativeChipView
        is TvNativeCheck -> this is TvNativeCheckView
        is TvNativeNote -> this is TvNativeNoteView
        is TvNativeGap -> this is GapView
    }

    private fun create(control: TvNativeControl): View = when (control) {
        is TvNativeChip -> TvNativeChipView(context, style.chip).also { chip ->
            chip.setOnClickListener { chip.chip?.let { onClick?.invoke(it.id) } }
            chip.setOnLongClickListener {
                val data = chip.chip?.takeIf { it.longClickable } ?: return@setOnLongClickListener false
                onLongClick?.invoke(data.id)
                true
            }
        }

        is TvNativeCheck -> TvNativeCheckView(context, style.check).also { check ->
            check.setOnClickListener { check.check?.takeIf { !it.locked }?.let { onClick?.invoke(it.id) } }
        }

        is TvNativeNote -> TvNativeNoteView(context, style)
        is TvNativeGap -> GapView(context)
    }.also {
        it.tag = control.id
        it.isEnabled = !disabled
        applyCovered(it)
    }

    private fun applyCovered(view: View) {
        when (view) {
            is TvNativeChipView -> view.covered = covered
            is TvNativeCheckView -> view.covered = covered
        }
    }

    /** [view] 是能聚焦的第几个; 不在这一排为 -1 */
    fun indexOfFocusable(view: View?): Int = if (view == null) -1 else focusables.indexOfFirst { it === view }

    /** 焦点给能聚焦的第 [index] 个; 没有这一个 (或给不上) 返回 false */
    fun focusAt(index: Int): Boolean = focusables.getOrNull(index)?.requestFocus() == true

    /** id 为 [id] 的那个控件; 没有为 null */
    fun viewOf(id: String): View? = views.firstOrNull { it.tag == id }

    /** [view] (这一排的控件) 的 id */
    fun idOf(view: View?): String? = views.firstOrNull { it === view }?.tag as? String

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val next = if (scrollable || MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            Int.MAX_VALUE / 2
        } else {
            MeasureSpec.getSize(widthMeasureSpec)
        }
        if (next != room) {
            room = next
            row.forceLayout()
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /**
     * 控件那一行: 一个个往右排 (照剩下的宽收窄时每个最宽是剩下的), 一样高 (按最高的那个), 竖向居中.
     * 照给的宽排、里面有撑开的空白 ([TvNativeGap]) 时, 排完剩下的宽都给第一段空白, 这一行占满给的宽.
     */
    private inner class Row(context: Context) : ViewGroup(context) {
        /** 第一段空白多出来的宽 */
        private var spread = 0

        init {
            clipChildren = false
            descendantFocusability = FOCUS_AFTER_DESCENDANTS
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            var x = 0
            var height = 0
            val bounded = room < Int.MAX_VALUE / 2
            views.forEachIndexed { i, view ->
                if (i > 0) x += gapPx
                val left = (room - x).coerceAtLeast(0)
                view.measure(if (bounded) tvNativeAtMost(left) else TV_NATIVE_UNSPECIFIED, TV_NATIVE_UNSPECIFIED)
                x += view.measuredWidth
                height = max(height, view.measuredHeight)
            }
            spread = if (bounded && views.any { it is GapView }) (room - x).coerceAtLeast(0) else 0
            setMeasuredDimension(x + spread, height)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val h = b - t
            var x = 0
            val firstGap = views.indexOfFirst { it is GapView }
            views.forEachIndexed { i, view ->
                view.tvNativeLayoutAt(x, (h - view.measuredHeight) / 2)
                x += view.measuredWidth + gapPx + if (i == firstGap) spread else 0
            }
        }
    }

    /** 撑开的空白 ([TvNativeGap]): 自己量出来宽高都是 0, 多出来的宽在 [Row] 里给 */
    private class GapView(context: Context) : View(context) {
        init {
            isFocusable = false
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(0, 0)
    }
}
