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
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.text.Layout
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Space
import android.widget.TextView
import androidx.compose.runtime.Immutable
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTextStyle
import me.him188.ani.app.ui.foundation.tv.nativeview.tvNativeTypeface
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * 原生列表与按钮行的样子 (页面按主题与界面缩放给): 字号走 Compose 的排版换算 ([TvNativeTextStyle], 颜色另给), 长度按 [density] 折算.
 * 颜色都是 ARGB.
 */
@Immutable
internal data class TvSubscribePanelStyle(
    val density: Float,
    val title: TvNativeTextStyle,
    val body: TvNativeTextStyle,
    val small: TvNativeTextStyle,
    val button: TvNativeTextStyle,
    val header: TvNativeTextStyle,
    val content: Int,
    val muted: Int,
    val faint: Int,
    val warn: Int,
    val focusContainer: Int,
    val focusContent: Int,
    val buttonIdle: Int,
    /** 填了 [warn] 的底上的字 (聚焦的「取消订阅」) */
    val onWarn: Int = 0xFFFFFFFF.toInt(),
    /** 触屏设备: 不画焦点样式, 按住时才亮 (见 [tvSubscribeLit]); 行尾不显示按键提示 */
    val touch: Boolean = false,
)

/**
 * 订阅页 hero 态下面那张每集一行的列表 (原生). 按确定把行的动作交给 [onAction]. 方向键由 [moveFocus] 处理 (墙在焦点落在本视图里时转过来):
 * 上下走到上一个 / 下一个能聚焦的行, 第一个能聚焦的行再按上交给 [onExitUp]; 左右吞掉.
 */
@SuppressLint("ViewConstructor")
internal class TvSubscribePanelView(context: Context, style: TvSubscribePanelStyle) : FrameLayout(context) {
    var onAction: ((TvSubscribePanelAction) -> Unit)? = null
    var onExitUp: (() -> Unit)? = null

    /**
     * 每集一行打头的状态图标 (白色位图, 按行的颜色着色). 一样的图标换了一份位图 (订阅详情的内容组件重建了, 如从新作通知翻过来) 不算变:
     * 不为它整张列表重排.
     */
    var icons: Map<TvPanelIcon, Bitmap> = emptyMap()
        set(value) {
            if (tvPanelIconsSame(field, value)) return
            field = value
            adapter.notifyDataSetChanged()
        }

    /** 列表里按左右 (−1 / +1): 换到上一部 / 下一部 */
    var onFlip: ((Int) -> Unit)? = null

    /** 焦点进出这张列表 (行的焦点一变, 等这一轮焦点交接完再报) */
    var onFocusWithinChanged: ((Boolean) -> Unit)? = null

    var style: TvSubscribePanelStyle = style
        set(value) {
            if (field == value) return
            field = value
            applyListStyle()
            cellTexts = CellTexts()
            columns = columnsOf(rows)
            adapter.notifyDataSetChanged()
        }

    private var rows: List<TvSubscribePanelRow> = emptyList()
    private var cellTexts = CellTexts()

    /** 各行共用的列宽: 换了番重算, 同一部里更新时只往宽里长 (见 [setContent]) */
    private var columns = TvPanelColumns()

    private val adapter = Adapter()
    // 只有上缘渐隐: 下缘直接出界, 被屏幕底边裁掉 (同 tvOS, 露出的半行就是「下面还有」)
    private val list = object : RecyclerView(context) {
        override fun getBottomFadingEdgeStrength(): Float = 0f
    }.apply {
        layoutManager = object : LinearLayoutManager(context, RecyclerView.VERTICAL, false) {
            // 上下各多排一屏: 往上走到滚出去的那行时它还排着, 送焦时照常平滑滚过去 (回收了就只能先跳过去再送焦)
            override fun calculateExtraLayoutSpace(state: RecyclerView.State, extraLayoutSpace: IntArray) {
                extraLayoutSpace[0] = height
                extraLayoutSpace[1] = height
            }

            // 聚焦的行滚进来时上下各多留渐隐那一截, 不停在上缘的渐隐里 (往下走时底下露出下一行).
            // 末一行下面没有行了: 整行已经在屏内 (离底边留着 [TV_SUBSCRIBE_PANEL_LAST_ROW_SAFE_DP]) 就不滚 —— 不然行数正好放得下时,
            // 为了留那一截要往上滚, 又只能滚到内容的尽头, 第一行被推进上缘的渐隐一点
            override fun requestChildRectangleOnScreen(
                parent: RecyclerView,
                child: View,
                rect: Rect,
                immediate: Boolean,
                focusedChildVisible: Boolean,
            ): Boolean {
                val margin = focusMarginPx()
                if (getPosition(child) == itemCount - 1 && child.top >= margin && child.bottom <= parent.height - dp(TV_SUBSCRIBE_PANEL_LAST_ROW_SAFE_DP)) {
                    return false
                }
                val wanted = Rect(rect.left, rect.top - margin, rect.right, rect.bottom + margin)
                return super.requestChildRectangleOnScreen(parent, child, wanted, immediate, focusedChildVisible)
            }
        }
        itemAnimator = null
        clipToPadding = false
        adapter = this@TvSubscribePanelView.adapter
    }

    init {
        addView(list, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        applyListStyle()
    }

    private fun applyListStyle() {
        list.setPadding(0, 0, 0, dp(48))
        // 滚上去的行在上缘渐隐, 不留一条硬的裁切线
        list.isVerticalFadingEdgeEnabled = true
        list.setFadingEdgeLength(dp(TV_SUBSCRIBE_PANEL_FADE_DP))
        // 遥控器操作时到底不拉伸回弹 (安卓 12 起): 回弹还没收完就往上走, 系统先拿滚动的距离去抵消拉伸, 聚焦的行少滚一截, 停在上缘的渐隐里
        list.overScrollMode = if (style.touch) OVER_SCROLL_IF_CONTENT_SCROLLS else OVER_SCROLL_NEVER
    }

    /** 列表第一次有了内容、排好画过了 (见 [setContent]); 之前 hero 的内容先不淡开 */
    var contentDrawn: Boolean = false
        private set
    private var contentPending = false

    /** [contentDrawn] 变成 true 时调 */
    var onContentDrawn: (() -> Unit)? = null

    /**
     * 换内容. [reset] = 换了番: 滚回顶, 焦点在列表里的话落到入口行. 其余的更新 (下载进度、到了哪一步) 原地换: 焦点留在原来那一行,
     * 那一行没了落到原位置上下最近的行.
     */
    fun setContent(rows: List<TvSubscribePanelRow>, reset: Boolean) {
        if (rows == this.rows && !reset) return
        // 第一次给内容 (空的也算, 如还没通知过新作的新作通知): 排好、画过一帧再报 (两帧之后), 墙等它再把 hero 的内容淡开 (见 [contentDrawn])
        if (!contentDrawn && !contentPending) {
            contentPending = true
            list.postOnAnimation { list.postOnAnimation { contentDrawn = true; onContentDrawn?.invoke() } }
        }
        val focusedKey = focusedRowKey()
        val focusedIndex = focusedKey?.let { key -> this.rows.indexOfFirst { it.key == key } } ?: -1
        // 持焦那一行不在新内容里 (换番时行键全换了): 换之前先把焦点停在列表自己身上 (它没有聚焦的样子). 不停的话那一行的视图在重排里被回收,
        // 焦点掉出列表, 电视上根视图会重新找默认焦点 (落到卡上、进 Compose 绕一圈), 再被送回来, 中间几帧哪儿都不亮
        val parked = focusedKey != null && (reset || rows.none { it.key == focusedKey }) && parkFocus()
        this.rows = rows
        columns = columnsOf(rows).let { if (reset) it else columns.widen(it) }
        adapter.notifyDataSetChanged()
        if (reset) list.scrollToPosition(0)
        if (focusedKey == null) return
        // 新内容排出来、画之前就送到: 不先画出一帧焦点停在旧位置
        afterListLayout {
            if (parked) list.descendantFocusability = FOCUS_AFTER_DESCENDANTS
            when {
                reset -> focusEntry()
                // 焦点还在那一行上 (行键没变, 原样留着那个视图): 不再送, 送一次就会按渐隐的边重新对一遍位置
                !parked && focusedRowKey() == focusedKey -> Unit
                rows.any { it.key == focusedKey } -> focusRow(focusedKey)
                else -> focusNear(focusedIndex)
            }
        }
    }

    /** 焦点停到列表自己身上 (换内容途中, 见 [setContent]); 停不上返回 false. */
    private fun parkFocus(): Boolean {
        list.descendantFocusability = FOCUS_BEFORE_DESCENDANTS
        if (list.requestFocus()) return true
        list.descendantFocusability = FOCUS_AFTER_DESCENDANTS
        return false
    }

    /**
     * 列表把数据改动排进去以后、画之前做 [block] (只做一次). 画之前那一下来的时候列表可能还没排 (宿主在 Compose 里时, 原生视图要到 Compose
     * 画的时候才重排, 在画之前这一下后面): 这时按位置找不到任何一行 (都当没排出来, 会去跳着滚), 而这一帧照样画出来 —— 换番时焦点停在列表自己身上,
     * 哪一行都不亮, 焦点框闪一下. 所以列表排过 (有大小) 就按它现在的大小当场排一遍再做; 还没排过的等到排完, 至多等 [TV_SUBSCRIBE_LIST_LAYOUT_WAIT_FRAMES] 帧.
     */
    private fun afterListLayout(block: () -> Unit) {
        viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            private var waited = 0

            override fun onPreDraw(): Boolean {
                if (list.hasPendingAdapterUpdates() || list.isLayoutRequested) {
                    if (list.width > 0 && list.height > 0) {
                        layoutListInPlace()
                    } else if (waited++ < TV_SUBSCRIBE_LIST_LAYOUT_WAIT_FRAMES) {
                        postInvalidateOnAnimation()
                        return true
                    }
                }
                if (viewTreeObserver.isAlive) viewTreeObserver.removeOnPreDrawListener(this)
                block()
                return true
            }
        })
        invalidate()
    }

    /** 列表大小不变, 按现在的位置与大小把改动排进去 (之后外面照常排版时量过的不再量、位置没变不再排) */
    private fun layoutListInPlace() {
        list.measure(MeasureSpec.makeMeasureSpec(list.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(list.height, MeasureSpec.EXACTLY))
        list.layout(list.left, list.top, list.right, list.bottom)
    }

    /** 从上面进来: 落在标了入口的那一行, 没有就是第一个能聚焦的行. 一行都没有时 false. */
    fun focusEntry(): Boolean {
        val index = rows.indexOfFirst { it.isEntry }.takeIf { it >= 0 } ?: rows.indexOfFirst { it.focusable }
        return index >= 0 && focusAt(index)
    }

    /** 焦点落到行键是 [key] 的那一行 (返回本页时回到上次离开的那一行); 没有这一行时 false */
    internal fun focusRow(key: String): Boolean {
        val index = rows.indexOfFirst { it.key == key }
        return index >= 0 && focusAt(index)
    }

    /** 原来第 [index] 行没了: 落到那个位置往下最近的能聚焦的行, 下面没有就往上找, 都没有交给 [onExitUp]. */
    private fun focusNear(index: Int): Boolean {
        val target = (index.coerceAtLeast(0) until rows.size).firstOrNull { rows[it].focusable }
            ?: (minOf(index, rows.size) - 1 downTo 0).firstOrNull { rows[it].focusable }
        if (target != null) return focusAt(target)
        onExitUp?.invoke()
        return false
    }

    /**
     * 焦点所在那一行的行键: 取那一行绑定时记下的 ([RowHolder.key]). 不按适配器位置查 —— 列表在等重排时 (刚整张通知过变化, 如行首图标换了一份)
     * 按位置一行都查不出, 换内容就会当焦点不在列表里, 不先停放, 持焦那一行在重排里被换掉, 焦点就空了.
     */
    private fun focusedRowKey(): String? {
        val focused = findFocus() ?: return null
        val item = list.findContainingItemView(focused) ?: return null
        return (list.getChildViewHolder(item) as? RowHolder)?.key
    }

    /** 测试用: 焦点所在的行键; 焦点不在本视图里时 null. */
    internal fun focusedPosition(): String? = focusedRowKey()

    /** 焦点 ([focused]) 在本视图里时的方向键; 都接下 (不让系统按位置找到卡片上去). 左右换到上一部 / 下一部 ([onFlip]). */
    fun moveFocus(focused: View, keyCode: Int): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> return true.also { onFlip?.invoke(-1) }
            KeyEvent.KEYCODE_DPAD_RIGHT -> return true.also { onFlip?.invoke(1) }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> Unit
            else -> return true
        }
        val item = list.findContainingItemView(focused) ?: return true
        val index = list.getChildAdapterPosition(item)
        if (index == RecyclerView.NO_POSITION) return true
        val step = if (keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
        var target = index + step
        while (target in rows.indices && !rows[target].focusable) target += step
        if (target !in rows.indices) {
            if (step < 0) onExitUp?.invoke()
            return true
        }
        focusAt(target)
        return true
    }

    /** 送焦到第 [index] 行; 那一行还没排出来就先滚过去, 排好再送. */
    private fun focusAt(index: Int): Boolean {
        val holder = list.findViewHolderForAdapterPosition(index)
        if (holder == null) {
            (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(index, focusMarginPx())
            list.post { list.findViewHolderForAdapterPosition(index)?.itemView?.requestFocus() }
            return true
        }
        return holder.itemView.requestFocus()
    }

    // ---- 行 ----

    /** 行按行键认 (稳定 id): 原地换内容时持焦的那一行还是同一个视图, 焦点不丢. */
    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        init {
            setHasStableIds(true)
        }

        override fun getItemCount(): Int = rows.size

        override fun getItemId(position: Int): Long = rows[position].key.hashCode().toLong()

        override fun getItemViewType(position: Int): Int = when (rows[position]) {
            is TvSubscribePanelRow.Line -> VIEW_LINE
            is TvSubscribePanelRow.Message -> VIEW_MESSAGE
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view = if (viewType == VIEW_LINE) LineRowView(parent.context) else MessageRowView(parent.context)
            view.layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)
            return RowHolder(view)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val row = rows[position]
            (holder as? RowHolder)?.key = row.key
            when (row) {
                is TvSubscribePanelRow.Line -> (holder.itemView as LineRowView).bind(row)
                is TvSubscribePanelRow.Message -> (holder.itemView as MessageRowView).bind(row)
            }
        }
    }

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        cornerRadius = dp(radiusDp).toFloat()
        setColor(color)
    }

    private fun columnsOf(rows: List<TvSubscribePanelRow>): TvPanelColumns =
        tvPanelColumnsOf(rows, dp(TV_SUBSCRIBE_PANEL_TAG_GAP_DP), hints = !style.touch, cellTexts::cell, cellTexts::tag)

    /** 量一格、靠右那句的字宽; 量过的记着: 下载进度每秒在变, 不把整张列表重量一遍 */
    private inner class CellTexts {
        private val body = ruler(style.body)
        private val strong = ruler(style.body).apply { typeface = tvNativeTypeface(TV_SUBSCRIBE_PANEL_STRONG_WEIGHT) }
        private val small = ruler(style.small)
        private val bodyWidths = HashMap<String, Int>()
        private val strongWidths = HashMap<String, Int>()
        private val smallWidths = HashMap<String, Int>()

        fun cell(cell: TvPanelCell): Int = if (cell.strong) strongWidths.of(cell.text, strong) else bodyWidths.of(cell.text, body)
        fun tag(text: String): Int = smallWidths.of(text, small)

        private fun ruler(textStyle: TvNativeTextStyle) = TextView(context).also(textStyle::applyTo)

        // 多留一点: 定宽的格子差不到一个像素也会省略
        private fun HashMap<String, Int>.of(text: String, ruler: TextView): Int =
            if (text.isEmpty()) 0 else getOrPut(text) { ceil(Layout.getDesiredWidth(text, ruler.paint)).toInt() + dp(1) }
    }

    private fun toneColor(tone: TvPanelTone, focused: Boolean): Int {
        if (focused) return style.focusContent
        return when (tone) {
            TvPanelTone.Normal -> style.content
            TvPanelTone.Muted -> style.muted
            TvPanelTone.Faint -> style.faint
            TvPanelTone.Warn -> style.warn
        }
    }

    private fun reportFocusWithin() {
        post { onFocusWithinChanged?.invoke(hasFocus()) }
    }

    /** 一行一个落点: 聚焦铺实底、字换成聚焦色 (同菜单的聚焦), 靠右那句换成按确定会做什么; 确定 = 行的动作. */
    private inner class LineRowView(context: Context) : LinearLayout(context) {
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            focusOnTvSubscribeTouchDown(event)
            return super.onTouchEvent(event)
        }

        override fun setPressed(pressed: Boolean) {
            val changed = pressed != isPressed
            super.setPressed(pressed)
            if (changed && style.touch) applyState()
        }

        private var row: TvSubscribePanelRow.Line? = null
        private val icon = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        private val cells = ArrayList<TextView>()
        private var iconBitmap: Bitmap? = null
        private val tag = TextView(context).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.END
        }

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setTvSubscribeFocusable(true)
            isClickable = true
            setOnClickListener { row?.let { onAction?.invoke(it.action) } }
            // 长按确定: 这一行的详情 (有的话)
            setOnLongClickListener { row?.longAction?.let { onAction?.invoke(it) } != null }
            setOnFocusChangeListener { _, _ ->
                applyState()
                reportFocusWithin()
            }
        }

        fun bind(row: TvSubscribePanelRow.Line) {
            val shapeChanged = this.row?.let { old ->
                (old.icon == null) != (row.icon == null) || old.cells.map { it.width } != row.cells.map { it.width }
            } ?: true
            this.row = row
            minimumHeight = dp(TV_SUBSCRIBE_PANEL_ROW_HEIGHT_DP)
            setPadding(dp(TV_SUBSCRIBE_PANEL_ROW_PAD_DP), 0, dp(TV_SUBSCRIBE_PANEL_ROW_PAD_DP), 0)
            // 行的样子没变就原地改字 (下载进度每秒在变, 不整行重建)
            if (shapeChanged) {
                removeAllViews()
                cells.clear()
                if (row.icon != null) {
                    addView(icon, LayoutParams(dp(TV_SUBSCRIBE_PANEL_ICON_DP), dp(TV_SUBSCRIBE_PANEL_ICON_DP)).apply { marginEnd = dp(TV_SUBSCRIBE_PANEL_ICON_GAP_DP) })
                }
                row.cells.forEach { cell ->
                    val text = TextView(context).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }
                    cells += text
                    // 集号、行尾那一截的宽在量这一行时照 [columns] 填 (见 sizeColumns)
                    val params = when (cell.width) {
                        TvPanelCellWidth.FILL -> LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
                        else -> LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
                    }
                    addView(text, params.apply { marginEnd = dp(gapAfter(cell)) })
                }
                // 有撑满的格就不用再垫一段空白把靠右那句顶过去
                if (row.cells.none { it.width == TvPanelCellWidth.FILL }) addView(Space(context), LayoutParams(0, 1, 1f))
                addView(tag, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(TV_SUBSCRIBE_PANEL_TAG_GAP_DP) })
            }
            row.cells.forEachIndexed { i, cell ->
                style.body.applyTo(cells[i])
                if (cell.strong) cells[i].typeface = tvNativeTypeface(TV_SUBSCRIBE_PANEL_STRONG_WEIGHT)
                cells[i].text = cell.text
            }
            val bitmap = row.icon?.let { icons[it] }
            if (bitmap !== iconBitmap) {
                iconBitmap = bitmap
                icon.setImageBitmap(bitmap)
            }
            style.small.applyTo(tag)
            applyState()
            // 字没变而列宽变了时也要重排
            requestLayout()
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            row?.let { sizeColumns(it, MeasureSpec.getSize(widthMeasureSpec)) }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }

        /** 剧集行: 集号、「到了哪一步」、靠右那句照各行共用的列宽 ([columns]) 填, 集标题占剩下的 */
        private fun sizeColumns(row: TvSubscribePanelRow.Line, width: Int) {
            val trailIndex = row.cells.indexOfFirst { it.width == TvPanelCellWidth.TRAIL }
            if (trailIndex < 0) return
            var shared = width - paddingLeft - paddingRight
            if (row.icon != null) shared -= dp(TV_SUBSCRIBE_PANEL_ICON_DP) + dp(TV_SUBSCRIBE_PANEL_ICON_GAP_DP)
            row.cells.forEachIndexed { i, cell ->
                shared -= dp(gapAfter(cell))
                if (cell.width == TvPanelCellWidth.LEAD) {
                    cells[i].layoutParams.width = columns.lead
                    shared -= columns.lead
                }
            }
            val gap = dp(TV_SUBSCRIBE_PANEL_TAG_GAP_DP)
            val trail = tvPanelTrailWidth(columns.trail, shared, dp(TV_SUBSCRIBE_PANEL_NAME_MIN_DP))
            val tagWidth = tvPanelTagWidth(cellTexts.cell(row.cells[trailIndex]), cellTexts.tag(tag.text.toString()), gap, trail)
            tag.layoutParams.width = tagWidth
            cells[trailIndex].layoutParams.width = (trail - gap - tagWidth).coerceAtLeast(0)
        }

        private fun gapAfter(cell: TvPanelCell): Int = when (cell.width) {
            TvPanelCellWidth.LEAD -> TV_SUBSCRIBE_PANEL_LEAD_GAP_DP
            TvPanelCellWidth.FILL -> TV_SUBSCRIBE_PANEL_NAME_GAP_DP
            TvPanelCellWidth.TRAIL -> 0
            TvPanelCellWidth.WRAP -> TV_SUBSCRIBE_PANEL_CELL_GAP_DP
        }

        /** 测试用: 各格与靠右那句 */
        val textsForTest: List<TextView> get() = cells + tag

        private fun applyState() {
            val row = row ?: return
            val focused = tvSubscribeLit(style.touch)
            background = rounded(if (focused) style.focusContainer else Color.TRANSPARENT, TV_SUBSCRIBE_PANEL_ROW_RADIUS_DP)
            row.cells.forEachIndexed { i, cell -> cells[i].setTextColor(toneColor(cell.tone, focused)) }
            icon.colorFilter = PorterDuffColorFilter(toneColor(row.iconTone, focused), PorterDuff.Mode.SRC_IN)
            val hint = row.focusHint.takeIf { focused && !style.touch }
            val tagText = hint ?: row.tag?.text.orEmpty()
            if (tag.text.toString() != tagText) {
                tag.text = tagText
                // 定宽的格子换了字自己不要求重排
                requestLayout()
            }
            tag.setTextColor(toneColor(row.tag?.tone ?: TvPanelTone.Muted, focused))
        }
    }

    /** 说明 (还在列、还没读出来时前面转圈); 能聚焦的 ([TvSubscribePanelRow.Message.focusable]) 聚焦时同别的行铺实底 */
    private inner class MessageRowView(context: Context) : LinearLayout(context) {
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            focusOnTvSubscribeTouchDown(event)
            return super.onTouchEvent(event)
        }

        override fun setPressed(pressed: Boolean) {
            val changed = pressed != isPressed
            super.setPressed(pressed)
            if (changed && style.touch) applyState()
        }

        // 同选源面板的转圈 (默认样式在这个主题里画不出来)
        private val progress = ProgressBar(context, null, android.R.attr.progressBarStyleSmall).apply { isIndeterminate = true }
        private val text = TextView(context)

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(progress)
            addView(text, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            setOnFocusChangeListener { _, _ ->
                applyState()
                reportFocusWithin()
            }
        }

        fun bind(row: TvSubscribePanelRow.Message) {
            minimumHeight = dp(TV_SUBSCRIBE_PANEL_ROW_HEIGHT_DP)
            setPadding(dp(TV_SUBSCRIBE_PANEL_ROW_PAD_DP), 0, dp(TV_SUBSCRIBE_PANEL_ROW_PAD_DP), 0)
            setTvSubscribeFocusable(row.focusable)
            progress.layoutParams = LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(10) }
            progress.visibility = if (row.loading) VISIBLE else GONE
            style.small.applyTo(text)
            text.text = row.text
            applyState()
        }

        private fun applyState() {
            val focused = tvSubscribeLit(style.touch)
            background = rounded(if (focused) style.focusContainer else Color.TRANSPARENT, TV_SUBSCRIBE_PANEL_ROW_RADIUS_DP)
            val color = if (focused) style.focusContent else style.muted
            text.setTextColor(color)
            progress.indeterminateTintList = ColorStateList.valueOf(color)
        }
    }

    private fun dp(value: Int): Int = (value * style.density).roundToInt()

    /** 聚焦的行离列表上下缘至少这么远 (渐隐那一截) */
    private fun focusMarginPx(): Int = dp(TV_SUBSCRIBE_PANEL_FADE_DP)

    /** 测试用: 第 [index] 行排着没有 (排在屏外也算) */
    internal fun isRowLaidOut(index: Int): Boolean = list.findViewHolderForAdapterPosition(index) != null

    /** 测试用: 焦点所在那一行的顶离列表顶多远 (px); 焦点不在列表里为 null */
    internal fun focusedRowTop(): Int? = findFocus()?.let { list.findContainingItemView(it) }?.top

    /** 测试用: 列表没在滚 */
    internal fun listScrollIdle(): Boolean = list.scrollState == RecyclerView.SCROLL_STATE_IDLE

    /** 测试用: 第 [index] 行的各格与靠右那句; 没排出来、不是这种行时 null */
    internal fun lineTextsForTest(index: Int): List<TextView>? = (list.findViewHolderForAdapterPosition(index)?.itemView as? LineRowView)?.textsForTest

    /** 测试用: 聚焦的行离上下缘至少多远 (px) */
    internal val focusMarginForTest: Int get() = focusMarginPx()

    /** 测试用: 列表滚了多远 (px), 0 = 在顶上 */
    internal fun listScrollOffset(): Int = list.computeVerticalScrollOffset()

    /** 测试用: 一行多高 (px); 一行都没排时 0 */
    internal fun rowHeightForTest(): Int = list.getChildAt(0)?.height ?: 0

    /** 测试用: 末一行离底边至少多远才算整行在屏内 (px) */
    internal val lastRowSafeForTest: Int get() = dp(TV_SUBSCRIBE_PANEL_LAST_ROW_SAFE_DP)
}

internal fun withAlpha(color: Int, alpha: Float): Int =
    Color.argb((Color.alpha(color) * alpha).roundToInt(), Color.red(color), Color.green(color), Color.blue(color))

private const val VIEW_LINE = 0
private const val VIEW_MESSAGE = 1

/** 一行的视图, 记着绑定时那一行的行键 (见 [TvSubscribePanelView] 的 focusedRowKey) */
private class RowHolder(view: View) : RecyclerView.ViewHolder(view) {
    var key: String? = null
}

/** 两份行首图标一样: 种类相同, 每种是同一张位图或画的一样 */
internal fun tvPanelIconsSame(a: Map<TvPanelIcon, Bitmap>, b: Map<TvPanelIcon, Bitmap>): Boolean =
    a == b || a.keys == b.keys && a.all { (icon, bitmap) -> b[icon]?.let { it === bitmap || it.sameAs(bitmap) } == true }

/** 列表每一行的高 */
private const val TV_SUBSCRIBE_PANEL_ROW_HEIGHT_DP = 44

/** 行的左右内边距: 列表往左让出这一截, 行里的字与卡片左缘对齐 */
internal const val TV_SUBSCRIBE_PANEL_ROW_PAD_DP = 12

/** 聚焦底色的圆角 */
private const val TV_SUBSCRIBE_PANEL_ROW_RADIUS_DP = 10

/** 加粗那几格的字重 */
private const val TV_SUBSCRIBE_PANEL_STRONG_WEIGHT = 600

/** 状态图标的大小, 到第一格隔多少 */
private const val TV_SUBSCRIBE_PANEL_ICON_DP = 22
private const val TV_SUBSCRIBE_PANEL_ICON_GAP_DP = 14

/** 两格之间隔多少: 集号后面、占剩下宽的那格 (集标题) 后面、别的格后面、靠右那句前面 */
private const val TV_SUBSCRIBE_PANEL_LEAD_GAP_DP = 20
private const val TV_SUBSCRIBE_PANEL_NAME_GAP_DP = 24
private const val TV_SUBSCRIBE_PANEL_CELL_GAP_DP = 12
private const val TV_SUBSCRIBE_PANEL_TAG_GAP_DP = 20

/** 行尾那一截再宽也给集标题留这么宽 (见 [tvPanelTrailWidth]) */
private const val TV_SUBSCRIBE_PANEL_NAME_MIN_DP = 240

/** 列表上下缘渐隐的长度 */
private const val TV_SUBSCRIBE_PANEL_FADE_DP = 32

/** 末一行离屏幕底边至少这么远才算整行露出 (见列表的 requestChildRectangleOnScreen) */
private const val TV_SUBSCRIBE_PANEL_LAST_ROW_SAFE_DP = 24

/** 换了内容等列表排完再送焦, 至多等这么多帧 (列表不再排了照样送) */
private const val TV_SUBSCRIBE_LIST_LAYOUT_WAIT_FRAMES = 10
