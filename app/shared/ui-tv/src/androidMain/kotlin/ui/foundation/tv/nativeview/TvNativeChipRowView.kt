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
import kotlin.math.max

/**
 * 列表框里一行几颗胶囊 (数据见 [TvNativeListItem.Chips]; 版本列表在线那一类一个源一行): 左边定宽一栏 ([TvNativeChoiceRowStyle.labelColumnPx])
 * 写名字 (同一行一项的名字) 与底下一行淡字, 右边一排胶囊 ([TvNativeControlRowView], 胶囊不收窄, 放不下横着滚, 聚焦那颗滚进来).
 * 这一行自己不能聚焦, 焦点在胶囊上; 按了、长按由 [onClick] / [onLongClick] 报胶囊的 id. 字都是字视图 (控制台读屏读得到).
 */
@SuppressLint("ViewConstructor")
internal class TvNativeChipRowView(context: Context, private var style: TvNativeDialogStyle) : ViewGroup(context) {
    var item: TvNativeListItem.Chips? = null
        private set

    private val label = tvNativeText(context, style.row.label)
    private val detail = tvNativeText(context, style.row.detail)
    private val chips = TvNativeControlRowView(context, style)

    var onClick: ((id: String) -> Unit)? = null
    var onLongClick: ((id: String) -> Unit)? = null

    /** 窗口被叠在上面的小窗拿走了焦点 (长按开的详情): 胶囊不画聚焦的样子. */
    var covered: Boolean
        get() = chips.covered
        set(value) {
            chips.covered = value
        }

    /** 列表框认焦点所在的那一项按它 (绑定时记下的键) */
    val key: String? get() = item?.key

    init {
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        clipChildren = false
        label.setSingleLine(true)
        detail.setSingleLine(true)
        addView(label)
        addView(detail)
        addView(chips)
        chips.scrollable = true
        chips.onClick = { id -> onClick?.invoke(id) }
        chips.onLongClick = { id -> onLongClick?.invoke(id) }
    }

    fun bind(item: TvNativeListItem.Chips, style: TvNativeDialogStyle) {
        if (this.style != style) {
            this.style = style
            style.row.label.applyTo(label)
            style.row.detail.applyTo(detail)
        }
        this.item = item
        label.setTextIfChanged(item.label)
        detail.setTextIfChanged(item.detail)
        detail.setTextColor(tvNativeWithAlpha(style.row.fg, style.row.mutedAlpha))
        detail.visibility = if (item.detail.isEmpty()) GONE else VISIBLE
        chips.gapPx = style.controlGapPx
        chips.bind(item.chips, style)
        requestLayout()
    }

    /** 能聚焦的胶囊, 照显示顺序 */
    val focusables: List<View> get() = chips.focusables

    /** [view] 是第几颗胶囊; 不是为 -1 */
    fun indexOfChip(view: View?): Int = chips.indexOfFocusable(view)

    /** 焦点给第 [index] 颗; 没有这一颗 (或给不上) 返回 false */
    fun focusChip(index: Int): Boolean = chips.focusAt(index)

    /** id 为 [id] 的那颗胶囊; 没有为 null */
    fun chipOf(id: String): View? = chips.viewOf(id)?.takeIf { chips.indexOfFocusable(it) >= 0 }

    /** [view] (一颗胶囊) 的 id; 不是为 null */
    fun idOf(view: View?): String? = chips.idOf(view)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val row = style.row
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val column = row.labelColumnPx.coerceAtMost((width - row.paddingHPx * 2) / 2)
        // 字常在列表布局途中换 (差异更新时重新绑定): 每次都重新量
        label.forceLayout()
        label.measureWithin(column)
        if (detail.visibility != GONE) {
            detail.forceLayout()
            detail.measureWithin(column)
        }
        val chipsWidth = (width - row.paddingHPx * 2 - column - row.gapPx).coerceAtLeast(0)
        chips.measure(tvNativeExactly(chipsWidth), TV_NATIVE_UNSPECIFIED)
        val text = label.measuredHeight + if (detail.visibility != GONE) detail.measuredHeight else 0
        val height = max(row.minHeightPx, max(text, chips.measuredHeight) + row.paddingVPx * 2)
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val row = style.row
        val h = b - t
        val column = row.labelColumnPx.coerceAtMost((r - l - row.paddingHPx * 2) / 2)
        val text = label.measuredHeight + if (detail.visibility != GONE) detail.measuredHeight else 0
        val top = (h - text) / 2
        label.tvNativeLayoutAt(row.paddingHPx, top)
        if (detail.visibility != GONE) detail.tvNativeLayoutAt(row.paddingHPx, top + label.measuredHeight)
        chips.tvNativeLayoutAt(row.paddingHPx + column + row.gapPx, (h - chips.measuredHeight) / 2)
    }
}
