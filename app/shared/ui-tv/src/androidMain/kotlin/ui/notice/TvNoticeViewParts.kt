/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.leanback.widget.BaseGridView
import androidx.leanback.widget.VerticalGridView
import androidx.recyclerview.widget.RecyclerView
import com.github.panpf.sketch.Sketch
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_UNSPECIFIED
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeBubble
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeBubbleView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeButtonGroupView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeButtonView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeKeyedDiff
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeKeyedListAdapter
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeProgressView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeQrView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeSpringScroll
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTextView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTouchScroll
import me.him188.ani.app.ui.foundation.tv.nativeview.drawTvNativeIcon
import me.him188.ani.app.ui.foundation.tv.nativeview.drawTvNativePlate
import me.him188.ani.app.ui.foundation.tv.nativeview.measureWithin
import me.him188.ani.app.ui.foundation.tv.nativeview.setTextIfChanged
import me.him188.ani.app.ui.foundation.tv.nativeview.toTvNativeText
import me.him188.ani.app.ui.foundation.tv.nativeview.tvNativeExactly
import me.him188.ani.app.ui.foundation.tv.nativeview.tvNativeLayoutAt
import me.him188.ani.app.ui.foundation.tv.nativeview.tvNativeText
import me.him188.ani.app.ui.foundation.tv.nativeview.tvNativeWithAlpha
import kotlin.math.max
import kotlin.math.min

// 通知弹窗 (原生, 见 TvNoticeView) 的各个小视图: 刷新、列表行、右栏与正文块; 按钮与操作那一排、二维码、气泡与进度条用公共的原生部件
// (foundation/tv/nativeview). 尺寸与配色都从 TvNoticeStyle 取, 自己不记数值.

// ---- 顶栏 ----

/**
 * 顶栏右边的刷新: 只画图标的圆按钮 ([TvNoticeRefreshUi.label] 是它的无障碍说明). 聚焦时铺圆形实底、图标换色, 同右栏按钮聚焦的样子
 * ([TvNativePanelStyle.focusBg] / [TvNativePanelStyle.focusFg]; 触屏上不画), 冷却中图标变淡, 正在刷新时图标转圈.
 */
@SuppressLint("ViewConstructor")
internal class TvNoticeRefreshView(context: Context, private var style: TvNoticeStyle) : View(context) {
    private var icon: Bitmap? = null
    private var ui: TvNoticeRefreshUi? = null
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val platePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconRect = RectF()
    private var spin = 0f
    private var spinner: ValueAnimator? = null

    init {
        isFocusable = true
        isFocusableInTouchMode = false
        isClickable = true
    }

    fun bind(ui: TvNoticeRefreshUi, icon: Bitmap?, style: TvNoticeStyle) {
        if (this.style != style) {
            this.style = style
            requestLayout()
        }
        this.ui = ui
        this.icon = icon
        contentDescription = ui.label
        applyLook()
        updateSpinner()
    }

    /** 窗口被叠在上面的小窗拿走了焦点: 不画聚焦的样子 (见 TvNoticeView.covered). */
    var covered: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            applyLook()
        }

    private fun focusLook() = isFocused && !style.panel.touch && !covered

    private fun applyLook() {
        val s = style
        val base = if (focusLook()) s.panel.focusFg else s.panel.onSurfaceVariant
        val color = if (ui?.cooling == true) tvNativeWithAlpha(base, s.refreshCoolingAlpha) else base
        iconPaint.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        invalidate()
    }

    private fun updateSpinner() {
        val busy = ui?.busy == true && isAttachedToWindow
        if (busy && spinner == null) {
            spinner = ValueAnimator.ofFloat(0f, 360f).apply {
                duration = style.refreshSpinMillis
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    spin = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else if (!busy && spinner != null) {
            spinner?.cancel()
            spinner = null
            spin = 0f
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateSpinner()
    }

    override fun onDetachedFromWindow() {
        spinner?.cancel()
        spinner = null
        super.onDetachedFromWindow()
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        applyLook()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(style.refreshSizePx, style.refreshSizePx)
    }

    override fun onDraw(canvas: Canvas) {
        val s = style
        val cx = width / 2f
        val cy = height / 2f
        if (focusLook()) {
            platePaint.color = s.panel.focusBg
            canvas.drawCircle(cx, cy, min(width, height) / 2f, platePaint)
        }
        val bitmap = icon ?: return
        val half = s.refreshIconPx / 2f
        val save = canvas.save()
        canvas.rotate(spin, cx, cy)
        iconRect.set(cx - half, cy - half, cx + half, cy + half)
        canvas.drawBitmap(bitmap, null, iconRect, iconPaint)
        canvas.restoreToCount(save)
    }

    override fun hasOverlappingRendering(): Boolean = false
}

// ---- 列表 ----

/** 列表里的一项: 段的小标题或一行. */
internal sealed class TvNoticeListEntry(val id: String)

internal class TvNoticeSectionEntry(val text: String, val first: Boolean) : TvNoticeListEntry("section:$text")

/**
 * 一行; [index] 是它在这个签的行里的位置 (交给操作, 见 TvNoticeViewListener.onAction). [coverColumn] = 这个列表里有带封面的行
 * (见 [tvNoticeCoverColumn]).
 */
internal class TvNoticeRowEntry(val row: TvNoticeViewRow, val index: Int, val coverColumn: Boolean = false) : TvNoticeListEntry(row.item.key)

/** [rows] 排成列表项: 与上一行不同的段在行前面写一行小标题. */
internal fun tvNoticeListEntries(rows: List<TvNoticeViewRow>): List<TvNoticeListEntry> {
    val entries = ArrayList<TvNoticeListEntry>(rows.size + 2)
    val coverColumn = tvNoticeCoverColumn(rows.map { it.item })
    rows.forEachIndexed { index, row ->
        val section = row.item.section
        if (section != null && (index == 0 || rows[index - 1].item.section != section)) {
            entries += TvNoticeSectionEntry(section, first = entries.isEmpty())
        }
        entries += TvNoticeRowEntry(row, index, coverColumn)
    }
    return entries
}

/**
 * 列表的一行: 左边一栏画类别图标, 说的是哪一部作品的画它的封面 ([TvNoticeRowCover]; 取到之前、取不到时还是图标), 没看过的在这一栏
 * 右上角画一个红点; 右边标题与时间、下面一行摘要. 自己画圆角底与图标, 不嵌套布局.
 * 底色: 聚焦是实底 (触屏上不画), 右栏说的是它 ([selectedLook]) 是 secondaryContainer, 其余是面板里的淡底.
 */
@SuppressLint("ViewConstructor")
internal class TvNoticeRowView(context: Context, private var style: TvNoticeStyle) : ViewGroup(context) {
    var entry: TvNoticeRowEntry? = null
        private set
    private val title = tvNativeText(context, style.rowTitle)
    private val time = tvNativeText(context, style.rowTime)
    private val summary = tvNativeText(context, style.rowSummary)
    private var icon: Bitmap? = null
    private var fresh = false
    private var coverColumn = false
    private var coverShown = false
    private val cover = TvNoticeRowCover(context, style.rowCoverCornerPx) { shown ->
        if (coverShown != shown) {
            coverShown = shown
            invalidate()
        }
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val iconRect = RectF()
    private var contentColor = 0
    private var bgColor = 0

    var selectedLook: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            applyColors()
        }

    /** 窗口被叠在上面的小窗拿走了焦点: 聚焦的这一行画成「右栏说的是它」的浅底, 不画聚焦的实底. */
    var covered: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            applyColors()
        }

    init {
        setWillNotDraw(false)
        clipChildren = false
        isFocusable = true
        isFocusableInTouchMode = false
        isClickable = true
        addView(cover)
        addView(title)
        addView(time)
        addView(summary)
    }

    fun bind(entry: TvNoticeRowEntry, icon: Bitmap?, style: TvNoticeStyle, sketch: Sketch? = null) {
        if (this.style != style) {
            this.style = style
            style.rowTitle.applyTo(title)
            style.rowTime.applyTo(time)
            style.rowSummary.applyTo(summary)
        }
        this.entry = entry
        val item = entry.row.item
        this.icon = icon
        fresh = item.fresh
        coverColumn = entry.coverColumn
        cover.cornerPx = style.rowCoverCornerPx
        val image = item.cover
        if (image != null && sketch != null) cover.show(image, sketch, style.rowCoverWidthPx, style.rowCoverHeightPx) else cover.clear()
        contentDescription = item.iconLabel
        title.setTextIfChanged(item.title)
        val timeText = entry.row.time.orEmpty()
        time.setTextIfChanged(timeText)
        time.visibility = if (timeText.isEmpty()) GONE else VISIBLE
        summary.setTextIfChanged(item.summary.orEmpty())
        summary.visibility = if (item.summary.isNullOrEmpty()) GONE else VISIBLE
        applyColors()
        requestLayout()
    }

    /** 回收进池子: 撤掉在取的封面 */
    fun recycle() = cover.clear()

    /** 左边那一栏的宽: 列表里有带封面的行时是封面的宽, 否则是图标的宽 */
    private fun leadingPx(): Int = if (coverColumn) style.rowCoverWidthPx else style.rowIconPx

    /** 左边那一栏离行的左边、离文字多远: 有封面那一栏时收一点 (见 TV_NOTICE_COVER_START) */
    private fun leadingStartPx(): Int = if (coverColumn) style.rowCoverStartPx else style.rowPaddingHPx

    private fun leadingGapPx(): Int = if (coverColumn) style.rowCoverGapPx else style.rowIconGapPx

    private fun applyColors() {
        val s = style
        when {
            isFocused && !s.panel.touch && !covered -> {
                bgColor = s.panel.focusBg
                contentColor = s.panel.focusFg
            }

            selectedLook || (isFocused && !s.panel.touch) -> {
                bgColor = s.panel.selectedBg
                contentColor = s.panel.selectedFg
            }

            else -> {
                bgColor = s.panel.itemBg
                contentColor = s.panel.onSurface
            }
        }
        val secondary = tvNativeWithAlpha(contentColor, s.rowSecondaryAlpha)
        title.setTextColor(contentColor)
        time.setTextColor(secondary)
        summary.setTextColor(secondary)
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

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = style
        val width = MeasureSpec.getSize(widthMeasureSpec)
        // 字常在列表布局途中换 (差异更新时重新绑定): 每次都重新量, 不按旧字的宽度排
        title.forceLayout()
        time.forceLayout()
        summary.forceLayout()
        val textWidth = (width - leadingStartPx() - leadingPx() - leadingGapPx() - s.rowPaddingHPx).coerceAtLeast(0)
        if (cover.visibility != GONE) cover.measure(tvNativeExactly(s.rowCoverWidthPx), tvNativeExactly(s.rowCoverHeightPx))
        var timeWidth = 0
        if (time.visibility != GONE) {
            time.measure(TV_NATIVE_UNSPECIFIED, TV_NATIVE_UNSPECIFIED)
            timeWidth = time.measuredWidth + s.rowTimeGapPx
        }
        title.measureWithin(textWidth - timeWidth)
        if (summary.visibility != GONE) summary.measureWithin(textWidth)
        val height = max(textBlockHeight(), if (coverColumn) s.rowCoverHeightPx else s.rowIconPx) + s.rowPaddingVPx * 2
        setMeasuredDimension(width, height)
    }

    private fun firstLineHeight() = max(title.measuredHeight, if (time.visibility != GONE) time.measuredHeight else 0)

    private fun textBlockHeight(): Int {
        val summaryHeight = if (summary.visibility != GONE) style.rowLineGapPx + summary.measuredHeight else 0
        return firstLineHeight() + summaryHeight
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val s = style
        val w = r - l
        val x = leadingStartPx() + leadingPx() + leadingGapPx()
        if (cover.visibility != GONE) {
            val coverTop = (b - t - s.rowCoverHeightPx) / 2
            cover.layout(leadingStartPx(), coverTop, leadingStartPx() + s.rowCoverWidthPx, coverTop + s.rowCoverHeightPx)
        }
        val top = (b - t - textBlockHeight()) / 2
        val line = firstLineHeight()
        title.tvNativeLayoutAt(x, top + (line - title.measuredHeight) / 2)
        if (time.visibility != GONE) time.tvNativeLayoutAt(w - s.rowPaddingHPx - time.measuredWidth, top + (line - time.measuredHeight) / 2)
        if (summary.visibility != GONE) summary.tvNativeLayoutAt(x, top + line + s.rowLineGapPx)
    }

    override fun onDraw(canvas: Canvas) {
        val s = style
        canvas.drawTvNativePlate(rect, width, height, s.rowCornerPx, bgColor, bgPaint)
        if (isPressed && s.panel.touch) canvas.drawTvNativePlate(rect, width, height, s.rowCornerPx, s.panel.pressedOverlay, bgPaint)
        // 封面取到了就不画图标 (取到之前、取不到时照旧画), 图标在左边那一栏里居中
        if (!coverShown) {
            val iconLeft = leadingStartPx() + (leadingPx() - s.rowIconPx) / 2f
            canvas.drawTvNativeIcon(icon, iconLeft, (height - s.rowIconPx) / 2f, s.rowIconPx, contentColor, iconPaint, iconRect)
        }
    }

    /** 红点画在子视图 (封面) 上面: 画着封面时在封面右上角, 画着图标时在图标右上角. */
    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!fresh) return
        val s = style
        val boxWidth = if (coverShown) s.rowCoverWidthPx else s.rowIconPx
        val boxHeight = if (coverShown) s.rowCoverHeightPx else s.rowIconPx
        val left = leadingStartPx() + (leadingPx() - boxWidth) / 2f
        val top = (height - boxHeight) / 2f
        val radius = s.dotPx / 2f
        bgPaint.color = s.panel.error
        canvas.drawCircle(left + boxWidth - s.dotPx + s.dotOffsetPx + radius, top - s.dotOffsetPx + radius, radius, bgPaint)
    }

    override fun hasOverlappingRendering(): Boolean = false
}

/** 段的小标题 (「新通知」「之前的」「处理中」): 不能聚焦; 不是第一项时上面多留一截. */
@SuppressLint("ViewConstructor")
internal class TvNoticeSectionView(context: Context, private var style: TvNoticeStyle) : TvNativeTextView(context) {
    init {
        layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)
        maxLines = 1
        isFocusable = false
        style.section.applyTo(this)
    }

    fun bind(entry: TvNoticeSectionEntry, style: TvNoticeStyle) {
        if (this.style != style) {
            this.style = style
            style.section.applyTo(this)
        }
        setTextIfChanged(entry.text)
        setPadding(style.sectionStartPx, if (entry.first) 0 else style.sectionTopPx, 0, 0)
    }
}

/** 一个签的列表适配器: 按行的键做差异更新 (见 [TvNativeKeyedListAdapter]); 记着右栏说的是哪一行、窗口被没被盖住, 挂着的行跟着画. */
internal class TvNoticeRowAdapter(var style: TvNoticeStyle) :
    TvNativeKeyedListAdapter<TvNoticeListEntry, RecyclerView.ViewHolder>(TvNativeKeyedDiff({ it.id }, ::sameTvNoticeEntry)) {
    var icons: Map<ImageVector, Bitmap> = emptyMap()

    /** 取行左边的封面用; null = 不画封面 */
    var sketch: Sketch? = null
    var onRowFocused: ((TvNoticeRowEntry) -> Unit)? = null
    var onRowClicked: ((TvNoticeRowEntry) -> Unit)? = null

    /** 画成「右栏说的是它」的那一行. */
    var selectedKey: String? = null
        set(value) {
            if (field == value) return
            field = value
            syncSelected()
        }

    /** 窗口被叠在上面的小窗拿走了焦点 (见 [TvNoticeRowView.covered]). */
    var covered: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            syncSelected()
        }

    private class Holder(view: View) : RecyclerView.ViewHolder(view)

    override fun keyOf(item: TvNoticeListEntry): String = item.id

    override fun getItemViewType(position: Int): Int = if (getItem(position) is TvNoticeSectionEntry) TYPE_SECTION else TYPE_ROW

    /** 列表里键为 [key] 的那一行的位置; 没有为 -1. */
    fun positionOf(key: String?): Int = if (key == null) -1 else currentList.indexOfFirst { it is TvNoticeRowEntry && it.id == key }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == TYPE_SECTION) return Holder(TvNoticeSectionView(parent.context, style))
        val view = TvNoticeRowView(parent.context, style)
        view.layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)
        val holder = Holder(view)
        // 回调里现取 (视图会被复用到别的位置)
        view.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) view.entry?.let { onRowFocused?.invoke(it) }
        }
        view.setOnClickListener { view.entry?.let { onRowClicked?.invoke(it) } }
        return holder
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val entry = getItem(position)) {
            is TvNoticeSectionEntry -> (holder.itemView as TvNoticeSectionView).bind(entry, style)
            is TvNoticeRowEntry -> {
                val view = holder.itemView as TvNoticeRowView
                view.bind(entry, icons[entry.row.item.icon], style, sketch)
                view.selectedLook = entry.id == selectedKey
                view.covered = covered
            }
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        (holder.itemView as? TvNoticeRowView)?.recycle()
    }

    /** 从缓存里拿回来的行不重新绑定: 挂回列表时按此刻的标记对一次. */
    override fun onViewAttachedToWindow(holder: RecyclerView.ViewHolder) {
        val view = holder.itemView as? TvNoticeRowView ?: return
        view.selectedLook = view.entry?.id == selectedKey
        view.covered = covered
    }

    private fun syncSelected() {
        val recycler = recycler ?: return
        for (i in 0 until recycler.childCount) {
            val view = recycler.getChildAt(i) as? TvNoticeRowView ?: continue
            view.selectedLook = view.entry?.id == selectedKey
            view.covered = covered
        }
    }

    private companion object {
        const val TYPE_SECTION = 0
        const val TYPE_ROW = 1
    }
}

/** 列表项的内容没变 (差异更新时不重新绑定): 段的小标题比是不是第一项, 行比列表上画的那几样 (含封面与有没有封面那一栏). */
private fun sameTvNoticeEntry(oldItem: TvNoticeListEntry, newItem: TvNoticeListEntry): Boolean = when {
    oldItem is TvNoticeSectionEntry && newItem is TvNoticeSectionEntry -> oldItem.first == newItem.first
    oldItem is TvNoticeRowEntry && newItem is TvNoticeRowEntry -> {
        val a = oldItem.row
        val b = newItem.row
        a.time == b.time && a.item.title == b.item.title && a.item.summary == b.item.summary &&
            a.item.fresh == b.item.fresh && a.item.icon === b.item.icon && a.item.iconLabel == b.item.iconLabel &&
            a.item.cover == b.item.cover && oldItem.coverColumn == newItem.coverColumn
    }

    else -> false
}

/**
 * 一个签的列表: 聚焦行停在离顶 1/3 处, 两头贴边 (短的不滚). 比两栏的高长时被截住的那一头渐隐 —— leanback 的竖列表没有渐隐,
 * 借 View 自带的渐隐边, 强度按头尾那一行露没露全自己算 (同选源面板).
 *
 * 行只画在列表自己的框里 (见 [draw]): 弹窗那一层不裁子视图, 滚出框的行在这里裁掉, 不压到上面的签与刷新按钮上.
 * leanback 的列表默认跳过自己那一遍绘制 (willNotDraw), 渐隐边与这里的裁剪都在那一遍里, 所以打开.
 */
internal class TvNoticeGrid(context: Context) : VerticalGridView(context) {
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

// ---- 右栏 ----

/**
 * 右栏正文那一栏: 放不下时自己滚, 截住的那一头渐隐. [startAtEnd] 时下一次排完停在末尾 (排版之后、绘制之前, 第一帧就在末尾).
 * 能拿焦点 (没有操作的行正文放不下时, 进右栏停在这里上下翻, 见 TvNoticeView); 不画聚焦的样子, 列表里那一行铺浅底表示在这里.
 */
internal class TvNoticeBodyScroll(context: Context) : ScrollView(context) {
    var startAtEnd = false
    val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    init {
        isFocusable = true
        isFocusableInTouchMode = false
        isVerticalFadingEdgeEnabled = true
        overScrollMode = OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun maxScroll(): Int = (content.height - (height - paddingTop - paddingBottom)).coerceAtLeast(0)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (startAtEnd) {
            startAtEnd = false
            scrollTo(0, maxScroll())
        }
    }

    /** 焦点 (只有触屏上的链接按钮) 不带着正文滚. */
    override fun requestChildFocus(child: View?, focused: View?) {
        if (parent != null) parent.requestChildFocus(this, focused)
    }
}

/** 正文里一块的视图 (见 [TvNoticeBlock]): 同一种块换数据时原地换, 不重建. */
internal interface TvNoticeBlockView {
    fun bind(block: TvNoticeBlock, env: TvNoticeBlockEnv)
}

/** 画正文块要的东西: 样式、图标、二维码还没有时那句话、触屏上打开外部链接. */
internal class TvNoticeBlockEnv(
    val style: TvNoticeStyle,
    val icons: Map<ImageVector, Bitmap>,
    val qrUnavailable: String,
    val openUrl: (String) -> Unit,
)

/** 一块的视图: 按块的种类建. */
internal fun createTvNoticeBlockView(context: Context, block: TvNoticeBlock, style: TvNoticeStyle): View = when (block) {
    is TvNoticeParagraph -> TvNoticeParagraphView(context, style)
    is TvNoticeMessage -> TvNoticeMessageView(context, style)
    is TvNoticeCard -> TvNoticeCardView(context, style)
    is TvNoticeQr -> TvNoticeQrBlockView(context, style)
}

/** 这个视图画得了这块 (同一种). */
internal fun View.canShow(block: TvNoticeBlock): Boolean = when (block) {
    is TvNoticeParagraph -> this is TvNoticeParagraphView
    is TvNoticeMessage -> this is TvNoticeMessageView
    is TvNoticeCard -> this is TvNoticeCardView
    is TvNoticeQr -> this is TvNoticeQrBlockView
}

/** 一段 ([TvNoticeParagraph]): 有小标题的小标题在上、说明在下 (要点前面画一个点), 没有小标题的就是一段话. */
@SuppressLint("ViewConstructor")
internal class TvNoticeParagraphView(context: Context, private var style: TvNoticeStyle) : ViewGroup(context), TvNoticeBlockView {
    private val title = tvNativeText(context, style.paragraphTitle, maxLines = 2)
    private val text = tvNativeText(context, style.paragraph, maxLines = Int.MAX_VALUE)
    private var bullet = false
    private var plain: Boolean? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        setWillNotDraw(false)
        addView(title)
        addView(text)
    }

    override fun bind(block: TvNoticeBlock, env: TvNoticeBlockEnv) {
        val p = block as TvNoticeParagraph
        val s = env.style
        if (style != s) {
            style = s
            s.paragraphTitle.applyTo(title)
            plain = null
        }
        val isPlain = p.title == null && !p.bullet
        if (plain != isPlain) {
            plain = isPlain
            (if (isPlain) s.paragraph else s.paragraphSmall).applyTo(text)
        }
        bullet = p.bullet
        title.visibility = if (p.title == null) GONE else VISIBLE
        title.setTextIfChanged(p.title.orEmpty())
        title.setTextColor(s.panel.onSurface)
        // 触屏上操作画成按钮, 资源名这类长串写全会把按钮挤出右栏: 截到几行; 电视上只有一行按键提示, 照常写全
        val nameLines = if (s.panel.touch && p.longName) s.touchNameLines else Int.MAX_VALUE
        val lines = min(nameLines, p.maxLines)
        if (text.maxLines != lines) text.maxLines = lines
        text.setTextIfChanged(p.text.toTvNativeText())
        text.setTextColor(
            when (p.tone) {
                TvNoticeTone.Normal -> if (isPlain) s.panel.onSurface else s.panel.onSurfaceVariant
                else -> s.toneColor(p.tone)
            },
        )
        requestLayout()
        invalidate()
    }

    private fun textLeft() = if (bullet) style.bulletPx + style.bulletGapPx else 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val room = width - textLeft()
        title.forceLayout()
        text.forceLayout()
        var height = 0
        if (title.visibility != GONE) {
            title.measureWithin(room)
            height += title.measuredHeight + style.paragraphTitleGapPx
        }
        text.measureWithin(room)
        height += text.measuredHeight
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val x = textLeft()
        var y = 0
        if (title.visibility != GONE) {
            title.tvNativeLayoutAt(x, 0)
            y = title.measuredHeight + style.paragraphTitleGapPx
        }
        text.tvNativeLayoutAt(x, y)
    }

    override fun onDraw(canvas: Canvas) {
        if (!bullet) return
        val radius = style.bulletPx / 2f
        paint.color = style.panel.primary
        canvas.drawCircle(radius, style.bulletTopPx + radius, radius, paint)
    }
}

/** 来往记录里的一条 ([TvNoticeMessage]): 公共的气泡 ([TvNativeBubbleView]), 自己的靠右、别人的靠左 (列里的 gravity). */
@SuppressLint("ViewConstructor")
internal class TvNoticeMessageView(context: Context, style: TvNoticeStyle) : TvNativeBubbleView(context, style.bubble), TvNoticeBlockView {
    override fun bind(block: TvNoticeBlock, env: TvNoticeBlockEnv) {
        val m = block as TvNoticeMessage
        bind(TvNativeBubble(m.meta, m.text, m.mine, m.fresh), env.style.bubble)
        (layoutParams as? LinearLayout.LayoutParams)?.let {
            val gravity = if (m.mine) Gravity.END else Gravity.START
            if (it.gravity != gravity) {
                it.gravity = gravity
                layoutParams = it
            }
        }
    }
}

/** 一张卡片 ([TvNoticeCard]): 图标、标题 (长的截到两行)、状态一行, 有进度时标题行最右写百分比、下面一条进度. */
@SuppressLint("ViewConstructor")
internal class TvNoticeCardView(context: Context, private var style: TvNoticeStyle) : ViewGroup(context), TvNoticeBlockView {
    private val title = tvNativeText(context, style.cardTitle, maxLines = 2)
    private val status = tvNativeText(context, style.cardStatus, maxLines = 2)
    private val percent = tvNativeText(context, style.cardPercent)
    private val progress = TvNativeProgressView(context)
    private var icon: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val iconRect = RectF()

    init {
        setWillNotDraw(false)
        addView(title)
        addView(status)
        addView(percent)
        addView(progress)
    }

    override fun bind(block: TvNoticeBlock, env: TvNoticeBlockEnv) {
        val c = block as TvNoticeCard
        val s = env.style
        if (style != s) {
            style = s
            s.cardTitle.applyTo(title)
            s.cardStatus.applyTo(status)
            s.cardPercent.applyTo(percent)
        }
        icon = env.icons[c.icon]
        title.setTextIfChanged(c.title)
        title.setTextColor(s.panel.onSurface)
        status.visibility = if (c.status == null) GONE else VISIBLE
        status.setTextIfChanged(c.status.orEmpty())
        status.setTextColor(s.toneColor(c.statusTone))
        val p = c.progress?.coerceIn(0f, 1f)
        percent.visibility = if (p == null) GONE else VISIBLE
        if (p != null) percent.setTextIfChanged(noticePercentText(p))
        percent.setTextColor(s.panel.primary)
        progress.visibility = if (p != null || c.indeterminate) VISIBLE else GONE
        progress.set(p, c.indeterminate, s.panel.primary, s.panel.progressTrack)
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = style
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val inner = width - s.cardPaddingHPx * 2
        title.forceLayout()
        status.forceLayout()
        percent.forceLayout()
        var percentTakes = 0
        if (percent.visibility != GONE) {
            percent.measure(TV_NATIVE_UNSPECIFIED, TV_NATIVE_UNSPECIFIED)
            percentTakes = percent.measuredWidth + s.cardIconGapPx
        }
        val textRoom = inner - s.cardIconPx - s.cardIconGapPx - percentTakes
        title.measureWithin(textRoom)
        if (status.visibility != GONE) status.measureWithin(textRoom)
        var height = rowHeight()
        if (progress.visibility != GONE) {
            progress.measure(tvNativeExactly(inner), tvNativeExactly(s.progressHeightPx))
            height += s.cardGapPx + s.progressHeightPx
        }
        setMeasuredDimension(width, height + s.cardPaddingVPx * 2)
    }

    private fun textHeight() = title.measuredHeight + if (status.visibility != GONE) status.measuredHeight else 0

    private fun rowHeight() = maxOf(style.cardIconPx, textHeight(), if (percent.visibility != GONE) percent.measuredHeight else 0)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val s = style
        val w = r - l
        val row = rowHeight()
        val top = s.cardPaddingVPx
        val x = s.cardPaddingHPx + s.cardIconPx + s.cardIconGapPx
        var y = top + (row - textHeight()) / 2
        title.tvNativeLayoutAt(x, y)
        y += title.measuredHeight
        if (status.visibility != GONE) status.tvNativeLayoutAt(x, y)
        if (percent.visibility != GONE) {
            percent.tvNativeLayoutAt(w - s.cardPaddingHPx - percent.measuredWidth, top + (row - percent.measuredHeight) / 2)
        }
        if (progress.visibility != GONE) progress.tvNativeLayoutAt(s.cardPaddingHPx, top + row + s.cardGapPx)
    }

    override fun onDraw(canvas: Canvas) {
        val s = style
        canvas.drawTvNativePlate(rect, width, height, s.cardCornerPx, s.cardBg, paint)
        val row = rowHeight()
        canvas.drawTvNativeIcon(icon, s.cardPaddingHPx.toFloat(), s.cardPaddingVPx + (row - s.cardIconPx) / 2f, s.cardIconPx, s.panel.primary, iconPaint, iconRect)
    }
}

private fun isTvNoticeWebLink(url: String): Boolean =
    url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

/**
 * 正文里的二维码 ([TvNoticeQr]): 有标题的码在左、右边竖排标题、说明与状态 (点 + 字), 整块与码垂直居中; 没标题的码下面写一行字与状态.
 * 还没有码 (url 为 null) 时有标题的画一个空框 (框里写为什么没有), 没标题的只写字. 外部链接在触屏上是一颗在浏览器里打开的按钮;
 * 别的码 (如控制台「我的反馈」) 在触屏上照样画, 点码也在这台设备上打开.
 */
@SuppressLint("ViewConstructor")
internal class TvNoticeQrBlockView(context: Context, private var style: TvNoticeStyle) : ViewGroup(context), TvNoticeBlockView {
    private val qr = TvNativeQrView(context)
    private val unavailable = tvNativeText(context, style.qrUnavailable, maxLines = 3).apply { gravity = Gravity.CENTER }
    private val title = tvNativeText(context, style.qrTitle, maxLines = 2)
    private val caption = tvNativeText(context, style.qrCaption, maxLines = 3)
    private val status = tvNativeText(context, style.status, maxLines = 2)
    private val link = TvNativeButtonView(context, style.buttons.button)
    private var titled = false
    private var linkMode = false
    private var hasQr = false
    private var statusDot = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** 此刻码里的内容 (测试用). */
    val shownContent: String? get() = qr.shownContent?.takeIf { hasQr }

    init {
        setWillNotDraw(false)
        addView(qr)
        addView(unavailable)
        addView(title)
        addView(caption)
        addView(status)
        addView(link)
        link.center = false
    }

    override fun bind(block: TvNoticeBlock, env: TvNoticeBlockEnv) {
        val q = block as TvNoticeQr
        val s = env.style
        if (style != s) {
            style = s
            s.qrUnavailable.applyTo(unavailable)
            s.qrTitle.applyTo(title)
            s.status.applyTo(status)
        }
        val url = q.url
        linkMode = s.panel.touch && q.openOnTouch && url != null
        titled = q.title != null
        hasQr = url != null || titled
        if (linkMode && url != null) {
            link.bind(q.caption ?: url, s.buttons.button)
            link.setOnClickListener { env.openUrl(url) }
        }
        if (s.panel.touch && !linkMode && url != null && isTvNoticeWebLink(url)) {
            qr.setOnClickListener { env.openUrl(url) }
        } else {
            qr.setOnClickListener(null)
            qr.isClickable = false
        }
        (if (titled) s.qrCaption else s.qrCaptionSmall).applyTo(caption)
        caption.maxLines = if (titled) 3 else 2
        qr.setLook(
            s.panel.qr.bg, s.panel.qr.fg, s.qrCornerPx,
            quietPx = if (titled) s.qrQuietPx else s.linkQrQuietPx,
            placeholderBorder = s.panel.outlineVariant,
        )
        qr.setContent(url)
        unavailable.setTextIfChanged(env.qrUnavailable)
        title.setTextIfChanged(q.title.orEmpty())
        title.setTextColor(s.panel.onSurface)
        caption.setTextIfChanged(q.caption.orEmpty())
        caption.setTextColor(if (titled) s.panel.onSurface else s.panel.onSurfaceVariant)
        status.setTextIfChanged(q.status.orEmpty())
        status.setTextColor(s.toneColor(q.statusTone))
        statusDot = when (q.statusTone) {
            TvNoticeTone.Normal, TvNoticeTone.Secondary -> s.panel.outline
            else -> s.toneColor(q.statusTone)
        }
        link.visibility = if (linkMode) VISIBLE else GONE
        qr.visibility = if (!linkMode && hasQr) VISIBLE else GONE
        unavailable.visibility = if (!linkMode && titled && url == null) VISIBLE else GONE
        title.visibility = if (!linkMode && titled) VISIBLE else GONE
        caption.visibility = if (!linkMode && !q.caption.isNullOrEmpty()) VISIBLE else GONE
        status.visibility = if (!linkMode && !q.status.isNullOrEmpty()) VISIBLE else GONE
        requestLayout()
        invalidate()
    }

    private fun qrSide() = if (titled) style.qrSizePx + style.qrQuietPx * 2 else style.linkQrSizePx + style.linkQrQuietPx * 2

    private fun statusIndent() = style.statusDotPx + style.statusDotGapPx

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = style
        val width = MeasureSpec.getSize(widthMeasureSpec)
        for (v in arrayOf(unavailable, title, caption, status)) v.forceLayout()
        if (linkMode) {
            link.measure(tvNativeExactly(width), TV_NATIVE_UNSPECIFIED)
            setMeasuredDimension(width, link.measuredHeight)
            return
        }
        val side = qrSide()
        if (qr.visibility != GONE) qr.measure(tvNativeExactly(side), tvNativeExactly(side))
        if (unavailable.visibility != GONE) {
            val pad = s.qrUnavailablePaddingPx
            unavailable.measureWithin(side - pad * 2)
        }
        if (titled) {
            val room = width - side - s.qrGapPx
            title.measureWithin(room)
            if (caption.visibility != GONE) caption.measureWithin(room)
            if (status.visibility != GONE) status.measureWithin(room - statusIndent())
            setMeasuredDimension(width, max(side, columnHeight()))
        } else {
            var height = s.qrTopPx
            if (qr.visibility != GONE) height += side
            if (caption.visibility != GONE) {
                caption.measureWithin(width)
                height += s.qrCaptionGapPx + caption.measuredHeight
            }
            if (status.visibility != GONE) {
                status.measureWithin(width - statusIndent())
                height += s.qrCaptionGapPx + status.measuredHeight
            }
            setMeasuredDimension(width, height)
        }
    }

    /** 有标题时码右边那一栏的高: 标题、说明、状态. */
    private fun columnHeight(): Int {
        val s = style
        var height = title.measuredHeight
        if (caption.visibility != GONE) height += s.qrTitleGapPx + caption.measuredHeight
        if (status.visibility != GONE) height += s.qrStatusGapPx + status.measuredHeight
        return height
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val s = style
        if (linkMode) {
            link.tvNativeLayoutAt(0, 0)
            return
        }
        val side = qrSide()
        if (titled) {
            val h = b - t
            val qrTop = (h - side) / 2
            qr.tvNativeLayoutAt(0, qrTop)
            if (unavailable.visibility != GONE) {
                unavailable.tvNativeLayoutAt((side - unavailable.measuredWidth) / 2, qrTop + (side - unavailable.measuredHeight) / 2)
            }
            val x = side + s.qrGapPx
            var y = (h - columnHeight()) / 2
            title.tvNativeLayoutAt(x, y)
            y += title.measuredHeight
            if (caption.visibility != GONE) {
                caption.tvNativeLayoutAt(x, y + s.qrTitleGapPx)
                y = caption.bottom
            }
            if (status.visibility != GONE) status.tvNativeLayoutAt(x + statusIndent(), y + s.qrStatusGapPx)
        } else {
            var y = s.qrTopPx
            if (qr.visibility != GONE) {
                qr.tvNativeLayoutAt(0, y)
                y += side
            }
            if (caption.visibility != GONE) {
                caption.tvNativeLayoutAt(0, y + s.qrCaptionGapPx)
                y = caption.bottom
            }
            if (status.visibility != GONE) status.tvNativeLayoutAt(statusIndent(), y + s.qrCaptionGapPx)
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (linkMode || status.visibility == GONE) return
        val radius = style.statusDotPx / 2f
        paint.color = statusDot
        // 点与状态的第一行居中
        val firstLine = status.layout?.let { it.getLineBottom(0) - it.getLineTop(0) } ?: status.measuredHeight
        canvas.drawCircle(status.left - style.statusDotGapPx - radius, status.top + firstLine / 2f, radius, paint)
    }
}

/** 右栏: 签与时间 (或 meta)、大标题、哪一个、正文 (放不下时自己滚)、操作. 两栏一样高, 高由外面定. */
@SuppressLint("ViewConstructor")
internal class TvNoticePaneView(context: Context, private var style: TvNoticeStyle) : ViewGroup(context) {
    private val chips = ArrayList<TvNativeTextView>()
    private val meta = tvNativeText(context, style.meta)
    private val title = tvNativeText(context, style.paneTitle, maxLines = 2)
    private val subject = tvNativeText(context, style.subject, maxLines = 2)
    val body = TvNoticeBodyScroll(context)
    val actions = TvNativeButtonGroupView(context, style.buttons)

    /** 此刻画的是哪一行的键 (没有为 null). */
    var key: String? = null
        private set
    private var blocks: List<TvNoticeBlock>? = null

    init {
        addView(meta)
        addView(title)
        addView(subject)
        addView(body)
        addView(actions)
        body.setFadingEdgeLength(style.fadePx)
    }

    /**
     * 画 [row] 这一行. 同一行 ([sameRow]) 换内容时原地换: 正文的滚动位置不动, 块的种类与个数没变就逐块换字; 换了一行时正文回到开头
     * ([startAtEnd] 时停在末尾).
     */
    fun bind(row: TvNoticeViewRow, buttons: Boolean, startAtEnd: Boolean, sameRow: Boolean, env: TvNoticeBlockEnv) {
        val s = env.style
        if (style != s) applyStyle(s)
        val item = row.item
        key = item.key
        bindChips(item.chips)
        val metaText = item.meta ?: row.time
        meta.visibility = if (metaText.isNullOrEmpty()) GONE else VISIBLE
        meta.setTextIfChanged(metaText.orEmpty())
        title.setTextIfChanged(item.title)
        subject.visibility = if (item.subject == null) GONE else VISIBLE
        subject.setTextIfChanged(item.subject.orEmpty())
        bindBlocks(item.blocks, env)
        if (!sameRow) {
            body.scrollTo(0, 0)
            body.startAtEnd = startAtEnd
        }
        val labels = if (buttons) item.actions.map { it.label } else emptyList()
        actions.bind(labels, s.buttons)
        actions.visibility = if (labels.isEmpty()) GONE else VISIBLE
        requestLayout()
    }

    fun clear() {
        key = null
        blocks = null
        bindChips(emptyList())
        meta.visibility = GONE
        title.text = ""
        subject.visibility = GONE
        body.content.removeAllViews()
        actions.bind(emptyList(), style.buttons)
        actions.visibility = GONE
        requestLayout()
    }

    private fun applyStyle(s: TvNoticeStyle) {
        style = s
        s.meta.applyTo(meta)
        s.paneTitle.applyTo(title)
        s.subject.applyTo(subject)
        chips.forEach { s.chip.applyTo(it) }
        body.setFadingEdgeLength(s.fadePx)
        blocks = null
    }

    private fun bindChips(list: List<TvNoticeChip>) {
        while (chips.size > list.size) removeView(chips.removeAt(chips.lastIndex))
        while (chips.size < list.size) {
            val chip = tvNativeText(context, style.chip)
            chip.setPadding(style.chipPaddingHPx, style.chipPaddingVPx, style.chipPaddingHPx, style.chipPaddingVPx)
            chips += chip
            addView(chip)
        }
        list.forEachIndexed { i, c ->
            val view = chips[i]
            view.setTextIfChanged(c.text)
            view.setTextColor(style.panel.onSurface)
            view.background = GradientDrawable().apply {
                cornerRadius = style.chipCornerPx
                setColor(if (c.accent) style.accentChipBg else style.chipBg)
            }
        }
    }

    private fun bindBlocks(list: List<TvNoticeBlock>, env: TvNoticeBlockEnv) {
        if (list == blocks) return
        blocks = list
        val container = body.content
        val reusable = container.childCount == list.size && list.indices.all { container.getChildAt(it).canShow(list[it]) }
        if (!reusable) {
            container.removeAllViews()
            list.forEachIndexed { i, block ->
                val view = createTvNoticeBlockView(context, block, style)
                val bubble = block is TvNoticeMessage
                val params = LinearLayout.LayoutParams(
                    if (bubble) LinearLayout.LayoutParams.WRAP_CONTENT else LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                if (i > 0) params.topMargin = style.blockGapPx
                container.addView(view, params)
            }
        }
        list.forEachIndexed { i, block -> (container.getChildAt(i) as TvNoticeBlockView).bind(block, env) }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = style
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        for (v in arrayOf(meta, title, subject)) v.forceLayout()
        var used = 0
        var x = 0
        var chipRow = 0
        chips.forEach {
            it.measure(TV_NATIVE_UNSPECIFIED, TV_NATIVE_UNSPECIFIED)
            chipRow = max(chipRow, it.measuredHeight)
            x += it.measuredWidth + s.chipGapPx
        }
        if (meta.visibility != GONE) {
            meta.measureWithin(width - x - s.metaStartPx)
            chipRow = max(chipRow, meta.measuredHeight)
        }
        used += chipRow
        title.measureWithin(width)
        used += s.paneTitleTopPx + title.measuredHeight + title.fontOverflowTopPx * 2
        if (subject.visibility != GONE) {
            subject.measureWithin(width)
            used += s.subjectTopPx + subject.measuredHeight
        }
        if (actions.visibility != GONE) {
            actions.measure(tvNativeExactly(width), TV_NATIVE_UNSPECIFIED)
            used += s.actionsTopPx + actions.measuredHeight
        }
        val bodyHeight = (height - used - s.bodyTopPx).coerceAtLeast(0)
        body.measure(tvNativeExactly(width), tvNativeExactly(bodyHeight))
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val s = style
        val h = b - t
        var chipRow = 0
        chips.forEach { chipRow = max(chipRow, it.measuredHeight) }
        if (meta.visibility != GONE) chipRow = max(chipRow, meta.measuredHeight)
        var x = 0
        chips.forEach {
            it.tvNativeLayoutAt(x, (chipRow - it.measuredHeight) / 2)
            x += it.measuredWidth + s.chipGapPx
        }
        if (meta.visibility != GONE) {
            meta.tvNativeLayoutAt(x + s.metaStartPx, (chipRow - meta.measuredHeight) / 2)
        }
        var y = chipRow + s.paneTitleTopPx
        title.tvNativeLayoutAt(0, y + title.fontOverflowTopPx)
        y += title.measuredHeight + title.fontOverflowTopPx * 2
        if (subject.visibility != GONE) {
            subject.tvNativeLayoutAt(0, y + s.subjectTopPx)
            y = subject.bottom
        }
        y += s.bodyTopPx
        body.tvNativeLayoutAt(0, y)
        if (actions.visibility != GONE) actions.tvNativeLayoutAt(0, h - actions.measuredHeight)
    }
}
