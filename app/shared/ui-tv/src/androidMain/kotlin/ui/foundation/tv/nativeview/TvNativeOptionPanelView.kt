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
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.compose.runtime.Immutable
import kotlin.math.max
import kotlin.math.min

/**
 * 选项框 (原生, 挂在 Compose 弹窗里; 订阅弹窗、版本偏好、逐部查看用它): 自上而下是标题行 ([TvNativeDialogHeaderView])、一排平签 (给了签时;
 * [TvNativeGlassTabBar], 焦点到哪个签停一下就换到哪个, 确定键、触屏点了立刻换)、一项一行 ([TvNativeOptionRowView]
 * 与组的小字标题, 放不下时只有这一块竖着滚, 焦点走到哪行整行露出来)、说明区 ([TvNativeOptionInfoView]: 下面的对比卡或右边一栏, 写焦点所在那一行的说明;
 * 焦点不在行里时照最后聚焦的那一行, 还没聚焦过时对比卡写第一行的)、各行下面那一排 (不跟着滚; 也可以放进底部左边)、分隔线、底部 (左边一句、右边按钮;
 * 给了翻页圆点时它在这一排正中, [TvNativePagerDotsView]: 只指示, 不能聚焦, 换部由宿主照「左右到头」换).
 * 高随内容, 最高照量给的高; 量给定高 (EXACTLY) 时多出来的高留在行区下面 (底部贴底: 几页内容不一样多时弹窗照最高那页定高, 换页不跳).
 * 给了留高的行 ([TvNativeOptionPanelContent.reserveRows]) 时行区至少它们排出来那么高, 多出来的同样留在行区下面.
 * 按键见 [tvNativeOptionMove] (一排里左右到头不动; 上下按行走落那一行选中的那颗; 第一行按上到签, 没有签到「说明」; 跨块要新按下). 落点、确定键、停放与盖住见
 * [TvNativeDialogBodyView]. 控件按 id 复用 (换内容时持焦的那颗不丢焦点); 持焦的那颗没了时落回它那一行选中的那颗.
 */
@SuppressLint("ViewConstructor")
internal class TvNativeOptionPanelView(context: Context, private var style: TvNativeDialogStyle) : TvNativeDialogBodyView(context) {
    private val header = TvNativeDialogHeaderView(context, style)
    private val dotsView = TvNativePagerDotsView(context, style.dots)
    private val tabBar = TvNativeGlassTabBar(context, style.tabs)

    /** 行区里的各项 (行与组标题), 照显示顺序 */
    private val items = ArrayList<View>()

    /** 留高的各项 ([TvNativeOptionPanelContent.reserveRows]): 只量, 不画、不能聚焦、读屏看不见 */
    private val reserveItems = ArrayList<View>()

    private val column = RowsColumn(context, items)
    private val reserve = RowsColumn(context, reserveItems)
    private val scroll = RowsScroll(context)
    private val info = TvNativeOptionInfoView(context, style.option)
    private val below = TvNativeControlRowView(context, style)
    private val summarySpinner = TvNativeSpinnerView(context)
    private val summary = tvNativeText(context, style.option.summary, maxLines = 2)
    private val buttons = TvNativeButtonGroupView(context, style.button)
    private val paint = Paint()

    private var content: TvNativeOptionPanelContent? = null

    /** 说明区写的是哪一行 (最后聚焦的、有说明的那一行) */
    private var infoRowId: String? = null

    /** 聚焦的胶囊上的字 (对比卡认聚焦的那一档) */
    private var focusedLabel: String? = null

    /** 选中的签的 id (焦点停一下换的、点的; 宿主交来新内容时照它的 [TvNativeOptionPanelContent.selectedTab]) */
    private var selectedTab: String? = null

    private val selectOnFocus = TvNativeSelectOnFocus(this) { index -> selectTab(index) }

    /** 最后一次报给宿主的聚焦的 id ([TvNativeDialogListener.onFocused]) */
    private var reportedFocus: String? = null

    private var regionHeight = 0
    private var footerHeight = 0
    private var dividerTop = -1

    override val touch: Boolean get() = style.panel.touch

    init {
        setWillNotDraw(false)
        addView(header)
        addView(dotsView)
        dotsView.visibility = GONE
        dotsView.onPage = { id, index -> listener?.onPage(id, index) }
        addView(tabBar)
        tabBar.visibility = GONE
        // 触屏点签、签上按确定 (点击): 立刻换
        tabBar.onTabClick = { index ->
            selectOnFocus.cancel()
            selectTab(index)
        }
        tabBar.onTabFocusChanged = { index, focused ->
            if (focused) selectOnFocus.onFocused(index, selected = index == tabBar.selectedIndex) else selectOnFocus.onLeft(index)
        }
        scroll.addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll)
        reserve.visibility = INVISIBLE
        reserve.descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        reserve.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(reserve)
        addView(info)
        addView(below)
        addView(summarySpinner)
        addView(summary)
        addView(buttons)
        below.visibility = GONE
        summary.visibility = GONE
        summarySpinner.visibility = GONE
        buttons.visibility = GONE
        header.onClick = { id -> listener?.onClick(id) }
        header.onLongClick = { id -> listener?.onLongClick(id) }
        below.onClick = { id -> listener?.onClick(id) }
        below.onLongClick = { id -> listener?.onLongClick(id) }
        buttons.onClickId = { id -> listener?.onClick(id) }
        applyOwnStyle()
    }

    private fun applyOwnStyle() {
        below.gapPx = style.option.belowGapPx
        summarySpinner.color = style.option.summary.color
        summarySpinner.strokePx = style.spinnerStrokePx
        style.option.summary.applyTo(summary)
    }

    fun applyStyle(style: TvNativeDialogStyle) {
        if (this.style == style) return
        this.style = style
        applyOwnStyle()
        content?.let { c ->
            header.bind(c.header, style)
            bindDots(c.dots)
            tabBar.setTabs(c.tabs, c.tabs.indexOfFirst { it.id == selectedTab }, style.tabs)
            bindItems(c.rows)
            bindReserve(c.reserveRows)
            below.bind(c.below, style)
            buttons.bindButtons(c.buttons, style.button)
            refreshInfo()
        }
        requestLayout()
    }

    /** 新内容. 见类注释. 宿主每次重组都交一份, 没变的那几块不重新绑定 (免得每次都重排一遍). */
    fun submit(c: TvNativeOptionPanelContent) {
        val old = content
        if (old == c) {
            applyLanding(c.landing)
            return
        }
        val focused = findFocus()
        val focusedId = idOf(focused)
        val focusedRow = rowOf(focused)?.item?.id
        content = c
        // 持焦的那颗要拿掉: 先停在自己身上 (不然系统把焦点塞给随便哪个视图), 摆好落回它那一行选中的那颗
        val losing = focusedId != null && !hasControl(c, focusedId)
        if (losing) park()
        if (old?.header != c.header) header.bind(c.header, style)
        if (old?.dots != c.dots) bindDots(c.dots)
        if (old?.tabs != c.tabs || old?.selectedTab != c.selectedTab) {
            selectedTab = c.selectedTab
            tabBar.setTabs(c.tabs, c.tabs.indexOfFirst { it.id == c.selectedTab }, style.tabs)
            tabBar.visibility = if (c.tabs.isEmpty()) GONE else VISIBLE
        }
        if (old?.rows != c.rows) bindItems(c.rows)
        if (old?.reserveRows != c.reserveRows) bindReserve(c.reserveRows)
        if (old?.below != c.below) {
            below.bind(c.below, style)
            below.visibility = if (c.below.isEmpty()) GONE else VISIBLE
        }
        summary.setTextIfChanged(c.summary.orEmpty())
        summary.visibility = if (c.summary.isNullOrEmpty()) GONE else VISIBLE
        summarySpinner.visibility = if (c.summaryLoading && !c.summary.isNullOrEmpty()) VISIBLE else GONE
        if (old?.buttons != c.buttons) {
            buttons.bindButtons(c.buttons, style.button)
            buttons.visibility = if (c.buttons.isEmpty()) GONE else VISIBLE
        }
        refreshInfo()
        if (losing) {
            val row = c.rows.firstOrNull { it.id == focusedRow } as? TvNativeOptionItem.Row
            landLater(row?.let(::tvNativeOptionRowEntry), emptyList())
            resolveLanding()
        }
        applyLanding(c.landing)
        requestLayout()
    }

    /** 翻页圆点换成 [dots] (没有或不到两个时不占地方) */
    private fun bindDots(dots: TvPagerDots?) {
        if (dots != null) dotsView.bind(dots, style.dots)
        dotsView.visibility = if (dots != null && dots.count > 1) VISIBLE else GONE
    }

    /** [c] 里有没有 id 为 [id] 的能聚焦的东西 */
    private fun hasControl(c: TvNativeOptionPanelContent, id: String): Boolean =
        c.header.trailing.any { it.id == id } || c.tabs.any { it.id == id } || c.below.any { it.id == id } || c.buttons.any { it.id == id } ||
            c.rows.any { item -> item is TvNativeOptionItem.Row && item.controls.any { it.id == id && (it is TvNativeChip || it is TvNativeCheck) } }

    /** 行区换成 [rows]: 同 id 同种的视图原地换 (持焦的那颗不丢焦点), 别的新建 */
    private fun bindItems(rows: List<TvNativeOptionItem>) {
        val old = items.toList()
        val reused = HashSet<View>()
        val next = rows.map { item ->
            val match = old.firstOrNull { view ->
                view !in reused && view.tag == item.id &&
                    (if (item is TvNativeOptionItem.Row) view is TvNativeOptionRowView else view is TvNativeTextView)
            }
            val view = match ?: createItem(item)
            reused += view
            bindItem(item, view)
            view
        }
        for (view in old) if (view !in reused) column.removeView(view)
        items.clear()
        items += next
        for (view in next) if (view.parent == null) column.addView(view)
        column.requestLayout()
    }

    /** 留高的各项换成 [rows] (只在换签之类时变, 整份新建) */
    private fun bindReserve(rows: List<TvNativeOptionItem>) {
        reserve.removeAllViews()
        reserveItems.clear()
        for (item in rows) {
            val view = createItem(item)
            bindItem(item, view)
            reserveItems += view
            reserve.addView(view)
        }
        reserve.requestLayout()
    }

    private fun bindItem(item: TvNativeOptionItem, view: View) {
        when {
            item is TvNativeOptionItem.Row && view is TvNativeOptionRowView -> view.bind(item, style)
            item is TvNativeOptionItem.GroupTitle && view is TvNativeTextView -> {
                style.option.groupTitle.applyTo(view)
                view.setTextIfChanged(item.text)
            }
        }
    }

    private fun createItem(item: TvNativeOptionItem): View = when (item) {
        is TvNativeOptionItem.Row -> TvNativeOptionRowView(context, style).also { row ->
            row.controls.onClick = { id -> listener?.onClick(id) }
            row.controls.onLongClick = { id -> listener?.onLongClick(id) }
            row.controls.covered = covered
        }

        is TvNativeOptionItem.GroupTitle -> tvNativeText(context, style.option.groupTitle, maxLines = 2)
    }.also { it.tag = item.id }

    private fun refreshInfo() {
        val c = content ?: return
        val rows = c.rows.filterIsInstance<TvNativeOptionItem.Row>().filter { it.info != null }
        val shown = rows.firstOrNull { it.id == infoRowId } ?: rows.firstOrNull()?.takeIf { c.layout == TvNativeOptionLayout.CARD }
        info.bind(c.layout, shown?.info, shown?.label.orEmpty(), focusedLabel, rows.mapNotNull { it.info }, c.infoFormat, style.option)
        info.visibility = if (c.layout == TvNativeOptionLayout.SIDE || c.details) VISIBLE else GONE
    }

    // ---- 焦点 ----

    /** 能聚焦的行 (有能聚焦的控件), 从上到下 */
    private fun focusableRows(): List<TvNativeOptionRowView> =
        items.filterIsInstance<TvNativeOptionRowView>().filter { it.controls.focusables.isNotEmpty() }

    /** [view] 所在的那一行 (行区里的直接子视图); 不在行区为 null */
    private fun itemOf(view: View?): View? {
        var v: View? = view
        while (v != null && v.parent !== column) v = v.parent as? View
        return v
    }

    private fun rowOf(view: View?): TvNativeOptionRowView? = itemOf(view) as? TvNativeOptionRowView

    /** [view] (能聚焦的控件、按钮) 的 id; 不是为 null */
    private fun idOf(view: View?): String? {
        if (view == null) return null
        if (header.indexOfControl(view) >= 0) return (view as? TvNativeChipView)?.chip?.id
        if (view.parent === tabBar) return content?.tabs?.getOrNull(tabBar.indexOfChild(view))?.id
        rowOf(view)?.let { return it.controls.idOf(view) }
        if (below.indexOfFocusable(view) >= 0) return below.idOf(view)
        if (buttons.indexOfButton(view) >= 0) return (view as? TvNativeButtonView)?.spec?.id
        return null
    }

    /** id 为 [id] 的那个能聚焦的东西 (标题行的胶囊、行里与下面那一排的胶囊与勾选、按钮); 没有为 null */
    private fun focusableOf(id: String): View? {
        header.control(id)?.let { return it }
        content?.tabs?.indexOfFirst { it.id == id }?.takeIf { it >= 0 }?.let { return tabBar.getChildAt(it) }
        for (view in items) {
            val found = (view as? TvNativeOptionRowView)?.controls?.viewOf(id)
            if (found is TvNativeChipView || found is TvNativeCheckView) return found
        }
        below.viewOf(id)?.takeIf { it is TvNativeChipView || it is TvNativeCheckView }?.let { return it }
        return buttons.buttonOf(id)
    }

    override fun hasId(id: String): Boolean = focusableOf(id) != null

    override fun focusId(id: String): TvNativeFocusAttempt {
        val view = focusableOf(id) ?: return TvNativeFocusAttempt.MISSING
        return if (view.requestFocus()) TvNativeFocusAttempt.FOCUSED else TvNativeFocusAttempt.MISSING
    }

    /** 默认落哪: 第一行选中的那颗, 再是下面那一排、主按钮、标题行 */
    override fun defaultTarget(): String? {
        val c = content ?: return null
        tvNativeOptionFirstEntry(c.rows)?.let { return it }
        c.below.firstOrNull { it is TvNativeChip || it is TvNativeCheck }?.let { return it.id }
        c.buttons.lastOrNull()?.let { return it.id }
        return c.header.trailing.firstOrNull { it is TvNativeChip }?.id
    }

    override fun focusEntry(): Boolean {
        if (touch) return false
        val id = defaultTarget() ?: return false
        return focusId(id) == TvNativeFocusAttempt.FOCUSED
    }

    override fun navigate(code: Int, held: Boolean) {
        val focused = findFocus()
        val rows = focusableRows()
        val direction = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> TvNativeDirection.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> TvNativeDirection.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> TvNativeDirection.LEFT
            else -> TvNativeDirection.RIGHT
        }
        var row = -1
        val zone: TvNativeOptionZone
        val index: Int
        when {
            header.indexOfControl(focused) >= 0 -> {
                zone = TvNativeOptionZone.HEADER
                index = header.indexOfControl(focused)
            }

            tabBar.focusedIndex() >= 0 -> {
                zone = TvNativeOptionZone.TABS
                index = tabBar.focusedIndex()
            }

            rowOf(focused) != null -> {
                zone = TvNativeOptionZone.ROWS
                val rowView = rowOf(focused)
                row = rows.indexOfFirst { it === rowView }
                index = rowView?.controls?.indexOfFocusable(focused) ?: -1
            }

            below.indexOfFocusable(focused) >= 0 -> {
                zone = TvNativeOptionZone.BELOW
                index = below.indexOfFocusable(focused)
            }

            buttons.indexOfButton(focused) >= 0 -> {
                zone = TvNativeOptionZone.FOOTER
                index = buttons.indexOfButton(focused)
            }

            else -> {
                focusEntry()
                return
            }
        }
        val shape = TvNativeOptionShape(
            header = header.controls.size,
            rows = rows.map { it.controls.focusables.size },
            anchors = rows.map { it.anchorIndex },
            below = if (below.visibility == GONE) 0 else below.focusables.size,
            footer = if (buttons.visibility == GONE) 0 else buttons.buttons.size,
            tabs = if (tabBar.visibility == GONE) 0 else tabBar.tabs.size,
            selectedTab = tabBar.selectedIndex,
            belowInFooter = content?.belowInFooter == true,
        )
        when (val move = tvNativeOptionMove(shape, zone, row, index, direction, held)) {
            is TvNativeOptionMove.Header -> header.focusControl(move.index)
            is TvNativeOptionMove.Tab -> tabBar.focusTab(move.index)
            is TvNativeOptionMove.Row -> rows.getOrNull(move.row)?.controls?.focusAt(move.control)
            is TvNativeOptionMove.Below -> below.focusAt(move.index)
            is TvNativeOptionMove.Footer -> buttons.buttons.getOrNull(move.index)?.requestFocus()
            TvNativeOptionMove.Stay -> {}
        }
    }

    override fun onDetachedFromWindow() {
        selectOnFocus.cancel()
        super.onDetachedFromWindow()
    }

    /** 换到第 [index] 个签 (已经是它不报): 记下、画成选中, 报给宿主 */
    private fun selectTab(index: Int) {
        val tab = content?.tabs?.getOrNull(index) ?: return
        if (tab.id == selectedTab) return
        selectedTab = tab.id
        tabBar.setSelected(index)
        listener?.onTabSelected(tab.id)
    }

    override fun longPressOf(view: View): (() -> Unit)? {
        val chip = (view as? TvNativeChipView)?.chip ?: return null
        return if (chip.longClickable) ({ listener?.onLongClick(chip.id) }) else null
    }

    override fun onCoveredChanged(covered: Boolean) {
        header.covered = covered
        tabBar.covered = covered
        for (view in items) (view as? TvNativeOptionRowView)?.controls?.covered = covered
        below.covered = covered
        buttons.covered = covered
    }

    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        onFocusMoved(focused)
    }

    override fun clearChildFocus(child: View?) {
        super.clearChildFocus(child)
        onFocusMoved(null)
    }

    /**
     * 焦点挪到了 [focused]: 聚焦的 id 报给宿主 ([TvNativeDialogListener.onFocused]; 换内容时焦点暂停在自己身上那一下不报, 宿主不在两次之间
     * 来回换字); 说明区跟着它所在的那一行与那一颗.
     */
    private fun onFocusMoved(focused: View?) {
        if (focused !== this && !(focused == null && parked)) {
            val id = idOf(focused)
            if (id != reportedFocus) {
                reportedFocus = id
                listener?.onFocused(id)
            }
        }
        val label = (focused as? TvNativeChipView)?.chip?.label
        val row = rowOf(focused)?.item
        val rowId = if (row?.info != null) row.id else infoRowId
        if (label == focusedLabel && rowId == infoRowId) return
        focusedLabel = label
        infoRowId = rowId
        refreshInfo()
    }

    // ---- 布局 ----

    private fun side() = content?.layout == TvNativeOptionLayout.SIDE

    private fun blockGap() = if (side()) style.option.sideGapPx else style.option.cardGapPx

    /** 下面那一排放在底部左边 (替掉那一句) */
    private fun belowInFooter() = content?.belowInFooter == true && below.visibility != GONE

    private fun hasFooter() = summary.visibility != GONE || buttons.visibility != GONE || belowInFooter() || dotsView.visibility != GONE

    /** 标题行下面到行区那一截从哪起 */
    private fun contentTop(): Int = header.measuredHeight + style.titleGapPx + style.option.paddingVPx

    private fun summarySpinWidth() = if (summarySpinner.visibility != GONE) style.option.summarySpinnerPx + style.option.summarySpinnerGapPx else 0

    /** 量底部那一排 (左边一句或下面那一排、正中的翻页圆点、右边按钮), 返回它的高 */
    private fun measureFooter(inner: Int): Int {
        val o = style.option
        var buttonsWidth = 0
        var height = 0
        if (buttons.visibility != GONE) {
            buttons.measure(tvNativeAtMost(inner), TV_NATIVE_UNSPECIFIED)
            buttonsWidth = buttons.measuredWidth + o.footerGapPx
            height = buttons.measuredHeight
        }
        // 圆点照整个面板居中, 右边是按钮: 两边各让开按钮那么宽, 放不下时少画几个
        if (dotsView.visibility != GONE) {
            dotsView.measure(tvNativeAtMost((inner - buttonsWidth * 2).coerceAtLeast(0)), TV_NATIVE_UNSPECIFIED)
            height = max(height, dotsView.measuredHeight)
        }
        if (belowInFooter()) {
            below.measure(tvNativeAtMost((inner - buttonsWidth).coerceAtLeast(0)), TV_NATIVE_UNSPECIFIED)
            height = max(height, below.measuredHeight)
        } else if (summary.visibility != GONE) {
            val spin = summarySpinWidth()
            summary.forceLayout()
            summary.measureWithin((inner - buttonsWidth - spin).coerceAtLeast(0))
            if (summarySpinner.visibility != GONE) summarySpinner.measure(tvNativeExactly(o.summarySpinnerPx), tvNativeExactly(o.summarySpinnerPx))
            height = max(height, max(summary.measuredHeight, if (summarySpinner.visibility != GONE) o.summarySpinnerPx else 0))
        }
        return height
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val o = style.option
        val width = MeasureSpec.getSize(widthMeasureSpec)
        header.measure(tvNativeExactly(width), TV_NATIVE_UNSPECIFIED)
        val inner = (width - o.paddingHPx * 2).coerceAtLeast(0)
        val gap = blockGap()
        var fixed = contentTop() + o.paddingVPx
        if (tabBar.visibility != GONE) {
            tabBar.measure(TV_NATIVE_UNSPECIFIED, TV_NATIVE_UNSPECIFIED)
            fixed += tabBar.measuredHeight + gap
        }
        if (!side() && info.visibility != GONE) {
            info.measure(tvNativeExactly(inner), TV_NATIVE_UNSPECIFIED)
            fixed += gap + info.measuredHeight
        }
        if (below.visibility != GONE && !belowInFooter()) {
            below.measure(tvNativeAtMost(inner), TV_NATIVE_UNSPECIFIED)
            fixed += gap + below.measuredHeight
        }
        footerHeight = if (hasFooter()) measureFooter(inner) else 0
        if (hasFooter()) fixed += gap + o.dividerPx + gap + footerHeight
        val rowsWidth = if (side()) (inner - o.sideColumnGapPx - o.sideWidthPx).coerceAtLeast(0) else inner
        val bounded = MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED
        val avail = if (bounded) (MeasureSpec.getSize(heightMeasureSpec) - fixed).coerceAtLeast(0) else Int.MAX_VALUE / 2
        // 放不下时只有行区滚: 别的几块先量, 行区拿剩下的
        scroll.measure(tvNativeExactly(rowsWidth), if (bounded) tvNativeAtMost(avail) else TV_NATIVE_UNSPECIFIED)
        reserve.measure(tvNativeExactly(rowsWidth), TV_NATIVE_UNSPECIFIED)
        regionHeight = min(max(scroll.measuredHeight, reserve.measuredHeight), avail)
        if (side()) {
            info.measure(tvNativeExactly(o.sideWidthPx), TV_NATIVE_UNSPECIFIED)
            regionHeight = min(max(regionHeight, info.measuredHeight), avail)
        }
        val exact = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY
        // 定高: 多出来的留在行区下面, 底部贴底
        if (exact) regionHeight = max(regionHeight, avail)
        val height = if (exact) MeasureSpec.getSize(heightMeasureSpec) else fixed + regionHeight
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val o = style.option
        val width = r - l
        val inner = (width - o.paddingHPx * 2).coerceAtLeast(0)
        val gap = blockGap()
        header.tvNativeLayoutAt(0, 0)
        val x = o.paddingHPx
        var y = contentTop()
        if (tabBar.visibility != GONE) {
            tabBar.tvNativeLayoutAt(x, y)
            y += tabBar.measuredHeight + gap
        }
        scroll.tvNativeLayoutAt(x, y)
        reserve.tvNativeLayoutAt(x, y)
        if (side()) info.tvNativeLayoutAt(x + scroll.measuredWidth + o.sideColumnGapPx, y)
        y += regionHeight
        if (!side() && info.visibility != GONE) {
            y += gap
            info.tvNativeLayoutAt(x, y)
            y += info.measuredHeight
        }
        if (below.visibility != GONE && !belowInFooter()) {
            y += gap
            below.tvNativeLayoutAt(x, y)
            y += below.measuredHeight
        }
        if (!hasFooter()) {
            dividerTop = -1
            return
        }
        y += gap
        dividerTop = y
        y += o.dividerPx + gap
        if (buttons.visibility != GONE) buttons.tvNativeLayoutAt(x + inner - buttons.measuredWidth, y + (footerHeight - buttons.measuredHeight) / 2)
        // 翻页圆点在这一排正中 (照整个面板居中)
        if (dotsView.visibility != GONE) dotsView.tvNativeLayoutAt((width - dotsView.measuredWidth) / 2, y + (footerHeight - dotsView.measuredHeight) / 2)
        if (belowInFooter()) {
            below.tvNativeLayoutAt(x, y + (footerHeight - below.measuredHeight) / 2)
        } else if (summary.visibility != GONE) {
            val spin = summarySpinWidth()
            if (summarySpinner.visibility != GONE) summarySpinner.tvNativeLayoutAt(x, y + (footerHeight - summarySpinner.measuredHeight) / 2)
            summary.tvNativeLayoutAt(x + spin, y + (footerHeight - summary.measuredHeight) / 2)
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (dividerTop < 0) return
        val o = style.option
        paint.color = o.dividerColor
        canvas.drawRect(o.paddingHPx.toFloat(), dividerTop.toFloat(), (width - o.paddingHPx).toFloat(), (dividerTop + o.dividerPx).toFloat(), paint)
    }

    /** 行区: 竖着滚, 焦点走到哪行整行露出来 (离边留出渐隐那一截, 到头的那一行贴边); 行区变矮时持焦的那一行挪进来. */
    private inner class RowsScroll(context: Context) : ScrollView(context) {
        /** 刚拿到焦点的那一个 (滚的时候按它所在的那一行算; 这时候父视图记的焦点还是上一个) */
        private var revealing: View? = null

        init {
            isFocusable = false
            descendantFocusability = FOCUS_AFTER_DESCENDANTS
            isVerticalScrollBarEnabled = false
            isVerticalFadingEdgeEnabled = true
            overScrollMode = OVER_SCROLL_NEVER
            setFadingEdgeLength(style.option.fadePx)
        }

        override fun requestChildFocus(child: View?, focused: View?) {
            revealing = focused
            super.requestChildFocus(child, focused)
        }

        override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int {
            val item = itemOf(revealing?.takeIf { it.isFocused } ?: findFocus())
            if (item != null) {
                rect.top = item.top
                rect.bottom = item.bottom
            }
            return super.computeScrollDeltaToGetChildRectOnScreen(rect)
        }
    }

    /**
     * 行区里的各项 ([views]) 竖着排, 行距 [TvNativeOptionStyle.rowGapPx]; 不是第一项的组标题再往下错开 [TvNativeOptionStyle.groupTitleTopPx].
     * 留高的各项也照这样排着量.
     */
    private inner class RowsColumn(context: Context, private val views: List<View>) : ViewGroup(context) {
        init {
            isFocusable = false
            descendantFocusability = FOCUS_AFTER_DESCENDANTS
        }

        private fun topOf(index: Int, view: View): Int =
            if (index > 0) style.option.rowGapPx + if (view is TvNativeTextView) style.option.groupTitleTopPx else 0 else 0

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            var y = 0
            views.forEachIndexed { i, view ->
                y += topOf(i, view)
                if (view is TvNativeTextView) {
                    view.forceLayout()
                    view.measureWithin(width)
                } else {
                    view.measure(tvNativeExactly(width), TV_NATIVE_UNSPECIFIED)
                }
                y += view.measuredHeight
            }
            setMeasuredDimension(width, y)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            var y = 0
            views.forEachIndexed { i, view ->
                y += topOf(i, view)
                view.tvNativeLayoutAt(0, y)
                y += view.measuredHeight
            }
        }
    }

    // ---- 测试用 ----

    /** 此刻聚焦的东西的字 (胶囊、勾选、按钮上的字); 停在自己身上或没有焦点为 null */
    internal fun focusedText(): String? = when (val focused = findFocus()) {
        is TvNativeGlassTabView -> focused.tab?.label
        is TvNativeChipView -> focused.chip?.label
        is TvNativeCheckView -> focused.check?.label
        is TvNativeButtonView -> focused.text
        else -> null
    }

    /** 底部正中那一排翻页圆点 */
    internal val dotsForTest: TvNativePagerDotsView get() = dotsView

    /** 焦点停在视图自己身上 */
    internal val parkedForTest: Boolean get() = parked

    /** 说明区 */
    internal val infoForTest: TvNativeOptionInfoView get() = info

    /** 行区 (竖着滚的那一块) */
    internal val rowsScrollForTest: ScrollView get() = scroll
}
