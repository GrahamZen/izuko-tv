/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.content.Context
import android.graphics.Canvas
import androidx.leanback.widget.BaseGridView
import androidx.leanback.widget.VerticalGridView
import kotlin.math.max
import kotlin.math.min

/**
 * 弹窗里的列表 (通知弹窗各签的列表、列表框的列表): 聚焦行停在离顶 1/3 处, 两头贴边 (短的不滚); 平滑滚动用弹簧 ([TvNativeSpringScroll]).
 * 比框长时被截住的那一头渐隐 —— leanback 的竖列表没有渐隐, 借 View 自带的渐隐边, 强度按头尾那一项露没露全自己算 (同选源面板).
 * 可以排几列 (setNumColumns). [minItems] > 0 时量的高至少能放下这么多项 (每项 [itemHeightPx] 高; 几个签筛同一个列表时给最多的那个签的项数,
 * 换签时列表不变矮, 弹窗也就不改尺寸); 量给定高时照给的高.
 *
 * 项只画在列表自己的框里 (见 [draw]): 弹窗那一层不裁子视图, 滚出框的项在这里裁掉, 不压到上面的签与按钮上.
 * leanback 的列表默认跳过自己那一遍绘制 (willNotDraw), 渐隐边与这里的裁剪都在那一遍里, 所以打开.
 */
internal class TvNativePanelGridView(context: Context) : VerticalGridView(context) {
    var minItems: Int = 0
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    var itemHeightPx: Int = 0
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    private var columns = 1

    init {
        setWillNotDraw(false)
        clipToPadding = false
        isFocusable = false
        itemAnimator = null
        windowAlignment = BaseGridView.WINDOW_ALIGN_BOTH_EDGE
        windowAlignmentOffsetPercent = 33f
        itemAlignmentOffsetPercent = 50f
        setSmoothScrollByBehavior(TvNativeSpringScroll())
        isVerticalFadingEdgeEnabled = true
        overScrollMode = OVER_SCROLL_NEVER
        TvNativeTouchScroll.install(this)
    }

    /** 按整行滚时一行占多高 (项高加行距) 与聚焦那一行停在哪 (离顶几行的整数倍); 没按整行滚为 0 / -1 */
    private var wholeRowPitch = 0
    private var wholeRowKeyline = -1

    /**
     * 按整行滚 (列表框高正好 [rows] 行、一行连行距 [pitchPx] 高时): 聚焦那一项的顶边停在离顶 rows / 3 行处 (两头照旧贴边), 滚到哪都是整行,
     * 不露半行; 放得下时不滚. 量的时候调: 没变不重设 (重设会再排一遍).
     */
    fun alignWholeRows(pitchPx: Int, rows: Int) {
        val keyline = rows / 3 * pitchPx
        if (pitchPx == wholeRowPitch && keyline == wholeRowKeyline) return
        wholeRowPitch = pitchPx
        wholeRowKeyline = keyline
        itemAlignmentOffsetPercent = 0f
        itemAlignmentOffset = 0
        windowAlignmentOffsetPercent = BaseGridView.WINDOW_ALIGN_OFFSET_PERCENT_DISABLED
        windowAlignmentOffset = keyline
    }

    override fun setNumColumns(numColumns: Int) {
        columns = max(1, numColumns)
        super.setNumColumns(numColumns)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        super.onMeasure(widthSpec, heightSpec)
        if (minItems <= 0 || itemHeightPx <= 0 || MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) return
        val rows = (minItems + columns - 1) / columns
        var wanted = itemHeightPx * rows + verticalSpacing * (rows - 1) + paddingTop + paddingBottom
        if (MeasureSpec.getMode(heightSpec) == MeasureSpec.AT_MOST) wanted = min(wanted, MeasureSpec.getSize(heightSpec))
        if (wanted > measuredHeight) setMeasuredDimension(measuredWidth, wanted)
    }

    override fun draw(canvas: Canvas) {
        val save = canvas.save()
        canvas.clipRect(0, 0, width, height)
        super.draw(canvas)
        canvas.restoreToCount(save)
    }

    override fun getTopFadingEdgeStrength(): Float {
        if (childCount == 0) return 0f
        val first = findViewHolderForAdapterPosition(0)?.itemView ?: return 1f
        return if (first.top + first.translationY < paddingTop - 1) 1f else 0f
    }

    override fun getBottomFadingEdgeStrength(): Float {
        val count = adapter?.itemCount ?: 0
        if (count == 0 || childCount == 0) return 0f
        val last = findViewHolderForAdapterPosition(count - 1)?.itemView ?: return 1f
        return if (last.bottom + last.translationY > height - paddingBottom + 1) 1f else 0f
    }
}
