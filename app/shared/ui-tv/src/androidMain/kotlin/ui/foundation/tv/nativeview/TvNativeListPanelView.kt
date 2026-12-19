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
import androidx.compose.runtime.Immutable
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 列表框 (原生, 挂在 Compose 弹窗里). 两种按键规矩 ([TvNativeListNav]):
 * - 一行一项 ([TvNativeListNav.CHOOSE], 版本列表): 自上而下是标题行 ([TvNativeDialogHeaderView])、一句说明、一排平签 ([TvNativeGlassTabBar] 的平样式)、
 *   提醒色的几行、列表 ([TvNativePanelGridView], 撑满剩下的高; 行是 [TvNativeChoiceRowView]). 按键见 [tvNativeChooseMove]
 *   (列表上下只在能聚焦的项里走; 按住只在列表里走; 第一项按上到签、签上按上到标题行; 条目上左右到相邻的签).
 *   几部作品一部一页时列表下面一条正中是翻页圆点 ([TvNativePagerDotsView]: 只指示, 不能聚焦), 宿主外面包一层 [TvNativeEdgeStepView] (左右到头换部).
 * - 勾选网格 ([TvNativeListNav.PICK], 批量勾选、同系列、下载管理): 标题行、说明、平签与它下面的分隔线、网格上方几排控件 ([TvNativeControlRowView],
 *   可在一排下面画分隔线)、提醒、一句淡字、网格 ([TvNativePanelGridView] 排几列, 项是 [TvNativeCheckItemView], 改不了的占着格子、焦点不落; 高随项数, 至少留 minItems 项的高,
 *   最高到剩下的高、再多就滚)、分隔线、底部 (左边一句; 右边按钮, 按钮左边可有一排勾选框). 按键见 [tvNativePickMove] (网格里往右是往前、往左是往回; 「全选」按下回刚才那一项;
 *   按住只在本块里走).
 * 签「焦点到哪就换到哪」: 停 [TV_NATIVE_SELECT_ON_FOCUS_MILLIS] 才换 ([TvNativeSelectOnFocus]), 按确定、触屏点签立刻换, 换了报
 * [TvNativeDialogListener.onTabSelected] (视图先换过去, 宿主换列表). 焦点挪到哪报 [TvNativeDialogListener.onFocused].
 * 落点、确定键、停放与盖住见 [TvNativeDialogBodyView]; 勾选网格的新落点落在网格里时, 排版之前先把网格滚到那一项 (第一帧就在那).
 * 持焦的那一项在内容变化 (差异更新) 时不回收、焦点不丢 (列表补全时键不变); 那一项没了 (点开折叠、换批数据) 时先停在自己身上,
 * 排好落到原来位置上的那一项.
 */
@SuppressLint("ViewConstructor")
internal class TvNativeListPanelView(context: Context, private var style: TvNativeDialogStyle) : TvNativeDialogBodyView(context) {
    private val header = TvNativeDialogHeaderView(context, style)
    private val dotsView = TvNativePagerDotsView(context, style.dots)
    private val hint = tvNativeText(context, style.note, maxLines = 2)
    private val tabBar = TvNativeGlassTabBar(context, style.tabs)
    private val alerts = ArrayList<TvNativeTextView>()
    private val aboveRows = ArrayList<TvNativeControlRowView>()
    private val note = tvNativeText(context, style.note, maxLines = 2)
    private val pinnedViews = ArrayList<TvNativeChoiceRowView>()
    private val grid = TvNativePanelGridView(context)
    private val adapter = TvNativeListAdapter(style.row, style.pick.regular, style)
    private val summary = tvNativeText(context, style.pick.summary, maxLines = 2)

    /** 底部按钮左边那一排 (勾选框); 没有时不在视图树里 */
    private var footerRow: TvNativeControlRowView? = null
    private val buttons = TvNativeButtonGroupView(context, style.button)
    private val selectOnFocus = TvNativeSelectOnFocus(this) { index -> selectTab(index) }
    private val paint = Paint()
    private val rect = Rect()

    private var content: TvNativeListPanelContent? = null

    /** 最新交来的列表里能聚焦的项的键, 照先后 (差异更新提交之前就是新的) */
    private var focusableKeys: List<String> = emptyList()

    /** 最新交来的列表里全部项的键 (勾选网格里一项一格, 改不了的也占格子) 与其中焦点不落的那几格的下标 */
    private var gridKeys: List<String> = emptyList()
    private var gridBlocked: Set<Int> = emptySet()
    private var selectedTab: String? = null
    private var diffing = false

    /** 等排出来再给焦点的那一项 */
    private var waitingKey: String? = null

    /** 等排出来的那一项是一行几颗胶囊时: 落横着离这里 (列表框的坐标) 最近的那颗 / 落 id 为它的那颗 */
    private var waitingX: Int? = null
    private var waitingChip: String? = null

    /** 列表里一行几颗胶囊的各颗 id → 那一行的键 */
    private var chipRows: Map<String, String> = emptyMap()

    /** 网格里最后聚焦过的那一项 (勾选网格: 从上面、下面按回网格时落它) */
    private var lastGridKey: String? = null

    /** 已经先把网格滚过去的那一次落点的令牌 */
    private var scrolledLandingToken: Any? = null

    private var listTop = 0
    private var listHeight = 0
    private var footerHeight = 0
    private val dividerTops = ArrayList<Int>()

    override val touch: Boolean get() = style.panel.touch

    private val pick: Boolean get() = content?.nav == TvNativeListNav.PICK

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        addView(header)
        addView(dotsView)
        addView(hint)
        addView(tabBar)
        addView(note)
        addView(grid)
        addView(summary)
        addView(buttons)
        hint.visibility = GONE
        dotsView.visibility = GONE
        dotsView.onPage = { id, index -> listener?.onPage(id, index) }
        tabBar.visibility = GONE
        note.visibility = GONE
        summary.visibility = GONE
        buttons.visibility = GONE
        grid.adapter = adapter
        grid.verticalSpacing = style.listGapPx
        grid.setFadingEdgeLength(style.fadePx)
        grid.addOnLayoutCompletedListener { onGridLaidOut() }
        adapter.onClick = { key -> listener?.onClick(key) }
        adapter.onLongClick = { key -> listener?.onLongClick(key) }
        header.onClick = { id -> listener?.onClick(id) }
        header.onLongClick = { id -> listener?.onLongClick(id) }
        buttons.onClickId = { id -> listener?.onClick(id) }
        // 触屏点签、签上按确定 (点击): 立刻换
        tabBar.onTabClick = { index ->
            selectOnFocus.cancel()
            selectTab(index)
        }
        tabBar.onTabFocusChanged = { index, focused ->
            if (focused) selectOnFocus.onFocused(index, selected = index == tabBar.selectedIndex) else selectOnFocus.onLeft(index)
        }
    }

    fun applyStyle(style: TvNativeDialogStyle) {
        if (this.style == style) return
        this.style = style
        style.note.applyTo(hint)
        style.note.applyTo(note)
        style.pick.summary.applyTo(summary)
        alerts.forEach { style.alert.applyTo(it) }
        adapter.style = style.row
        adapter.dialogStyle = style
        adapter.checkStyle = style.pick.item(content?.look ?: TvNativeCheckItemLook.REGULAR)
        adapter.notifyItemRangeChanged(0, adapter.itemCount)
        grid.setFadingEdgeLength(style.fadePx)
        content?.let { c ->
            header.bind(c.header, style)
            bindDots(c)
            bindPinned(c.pinned)
            tabBar.setTabs(c.tabs, c.tabs.indexOfFirst { it.id == selectedTab }, style.tabs)
            bindAbove(c.above)
            bindFooterRow(c.footerRow)
            buttons.bindButtons(c.buttons, style.button)
            applyGridSpacing(c)
        }
        requestLayout()
    }

    /** 新内容. 见类注释. */
    fun submit(c: TvNativeListPanelContent) {
        val old = content
        content = c
        if (old?.header != c.header) header.bind(c.header, style)
        if (old?.dots != c.dots || old?.nav != c.nav) bindDots(c)
        hint.setTextIfChanged(c.hint.orEmpty())
        hint.visibility = if (c.hint.isNullOrEmpty()) GONE else VISIBLE
        if (old?.pinned != c.pinned) bindPinned(c.pinned)
        bindTabs(c)
        bindAlerts(c.alerts)
        if (old?.above != c.above) bindAbove(c.above)
        note.setTextIfChanged(c.note.orEmpty())
        note.visibility = if (c.note.isNullOrEmpty()) GONE else VISIBLE
        summary.setTextIfChanged(c.summary.orEmpty())
        summary.visibility = if (c.summary.isNullOrEmpty()) GONE else VISIBLE
        if (old?.footerRow != c.footerRow) bindFooterRow(c.footerRow)
        if (old?.buttons != c.buttons) {
            buttons.bindButtons(c.buttons, style.button)
            buttons.visibility = if (c.buttons.isEmpty()) GONE else VISIBLE
        }
        if (old?.columns != c.columns) grid.setNumColumns(c.columns.coerceAtLeast(1))
        if (old?.look != c.look || old.nav != c.nav) {
            adapter.checkStyle = style.pick.item(c.look)
            adapter.notifyItemRangeChanged(0, adapter.itemCount)
            applyGridSpacing(c)
        }
        if (old?.items !== c.items) submitItems(c.items)
        scrollToLanding(c)
        applyLanding(c.landing)
        requestLayout()
    }

    /** 翻页圆点 (只在一行一项时; 没有或不到两个时不占地方) */
    private fun bindDots(c: TvNativeListPanelContent) {
        val dots = c.dots?.takeIf { c.nav == TvNativeListNav.CHOOSE && it.count > 1 }
        if (dots != null) dotsView.bind(dots, style.dots)
        dotsView.visibility = if (dots != null) VISIBLE else GONE
    }

    private fun applyGridSpacing(c: TvNativeListPanelContent) {
        if (c.nav == TvNativeListNav.PICK) {
            grid.verticalSpacing = style.pick.rowGap(c.look)
            grid.horizontalSpacing = style.pick.columnGap(c.look)
        } else {
            grid.verticalSpacing = style.listGapPx
        }
    }

    /** 勾选网格的新落点落在网格里: 排版之前先把网格滚到那一项 (一打开第一帧就在那, 不先排在顶上再跳) */
    private fun scrollToLanding(c: TvNativeListPanelContent) {
        val landing = c.landing ?: return
        if (c.nav != TvNativeListNav.PICK || landing.token == scrolledLandingToken || diffing) return
        scrolledLandingToken = landing.token
        val target = landing.target ?: return
        val position = c.items.indexOfFirst { it.key == target }
        if (position > 0) grid.setSelectedPosition(position)
    }

    private fun bindTabs(c: TvNativeListPanelContent) {
        val hadFocus = tabBar.hasFocus()
        selectedTab = c.selectedTab
        val selected = c.tabs.indexOfFirst { it.id == c.selectedTab }
        tabBar.setTabs(c.tabs, selected, style.tabs)
        tabBar.visibility = if (c.tabs.isEmpty()) GONE else VISIBLE
        // 持焦的签没了: 落到选着的那个
        if (hadFocus && !tabBar.hasFocus() && !hasFocus()) {
            if (!tabBar.focusTab(selected.coerceAtLeast(0))) focusEntry()
        }
    }

    private fun bindAlerts(list: List<String>) {
        while (alerts.size > list.size) removeView(alerts.removeAt(alerts.lastIndex))
        while (alerts.size < list.size) {
            val view = tvNativeText(context, style.alert, maxLines = 3)
            alerts += view
            addView(view)
        }
        list.forEachIndexed { i, text -> alerts[i].setTextIfChanged(text) }
    }

    /** 签上面的几行: 按行的键复用 (持焦的那一行不丢焦点), 多的拿掉、少的新建; 按了、长按报行的键 */
    private fun bindPinned(rows: List<TvNativeListItem.Choice>) {
        val old = pinnedViews.toList()
        val reused = HashSet<TvNativeChoiceRowView>()
        val next = rows.map { row ->
            val view = old.firstOrNull { it !in reused && it.key == row.key } ?: TvNativeChoiceRowView(context, TvNativeChoiceRowView.Kind.CHOICE, style.row).also { view ->
                // 回调里现取 (同一个视图会换绑别的行)
                view.setOnClickListener { view.key?.let { listener?.onClick(it) } }
                view.setOnLongClickListener {
                    val choice = view.item as? TvNativeListItem.Choice
                    if (choice?.longClickable == true) {
                        listener?.onLongClick(choice.key)
                        true
                    } else {
                        false
                    }
                }
                view.covered = covered
            }
            reused += view
            view.bind(row, style.row)
            view
        }
        for (view in old) if (view !in reused) removeView(view)
        pinnedViews.clear()
        pinnedViews += next
        for (view in next) if (view.parent == null) addView(view)
    }

    /** 网格上方的几排: 按排的 id 复用 (持焦的那颗不丢焦点), 多的拿掉、少的新建 */
    private fun bindAbove(rows: List<TvNativeListRow>) {
        val old = aboveRows.toList()
        val reused = HashSet<TvNativeControlRowView>()
        val next = rows.map { row ->
            val view = old.firstOrNull { it !in reused && it.tag == row.id } ?: TvNativeControlRowView(context, style).also { view ->
                view.tag = row.id
                view.onClick = { id -> listener?.onClick(id) }
                view.onLongClick = { id -> listener?.onLongClick(id) }
                view.covered = covered
            }
            reused += view
            view.gapPx = if (row.wide) style.pick.wideGapPx else style.pick.controlGapPx
            view.bind(row.controls, style)
            view
        }
        for (view in old) if (view !in reused) removeView(view)
        aboveRows.clear()
        aboveRows += next
        for (view in next) if (view.parent == null) addView(view)
    }

    /** 底部按钮左边那一排: 一直用同一个视图 (持焦的那颗不丢焦点), 没有了拿掉 */
    private fun bindFooterRow(row: TvNativeListRow?) {
        if (row == null || row.controls.isEmpty()) {
            footerRow?.let(::removeView)
            footerRow = null
            return
        }
        val view = footerRow ?: TvNativeControlRowView(context, style).also { view ->
            view.onClick = { id -> listener?.onClick(id) }
            view.onLongClick = { id -> listener?.onLongClick(id) }
            view.covered = covered
            footerRow = view
            addView(view)
        }
        view.tag = row.id
        view.gapPx = if (row.wide) style.pick.wideGapPx else style.pick.controlGapPx
        view.bind(row.controls, style)
    }

    /** 底部那一排能聚焦的: 先按钮左边那一排, 再按钮 (走的时候同一排) */
    private fun footerFocusables(): List<View> =
        footerRow?.focusables.orEmpty() + if (buttons.visibility == GONE) emptyList() else buttons.buttons

    private fun submitItems(next: List<TvNativeListItem>) {
        val focusedKey = focusedItemKey()
        val oldKeys = focusableKeys
        focusableKeys = next.filter { it.focusable }.map { it.key }
        gridKeys = next.map { it.key }
        gridBlocked = next.indices.filterTo(HashSet()) { !next[it].focusable }
        chipRows = next.filterIsInstance<TvNativeListItem.Chips>().flatMap { row -> row.chips.map { it.id to row.key } }.toMap()
        if (focusedKey != null && focusedKey !in focusableKeys) {
            // 持焦的那一项没了: 先停在自己身上, 排好落到原来位置上的那一项 (宿主同时给了新落点的, 照新落点)
            val index = oldKeys.indexOf(focusedKey).coerceAtMost(focusableKeys.lastIndex)
            park()
            landLater(focusableKeys.getOrNull(index), fallbackIds())
        }
        diffing = true
        adapter.submitList(next) {
            diffing = false
            resolveLanding()
        }
    }

    /** 后备落点: 勾选网格先「全选」; 再是选着的签、标题行的控件 */
    private fun fallbackIds(): List<String> =
        listOfNotNull(content?.head.takeIf { pick }, selectedTab) + header.controls.mapNotNull { it.chip?.id }

    private fun onGridLaidOut() {
        waitingKey?.let { key -> if (focusItem(key, waitingX, waitingChip) == TvNativeFocusAttempt.FOCUSED) unpark() }
        resolveLanding()
    }

    // ---- 焦点 ----

    /** [view] 所在的那一项 (列表里的直接子视图) */
    private fun itemOf(view: View?): View? {
        var v: View? = view
        while (v != null && v.parent !== grid) v = v.parent as? View
        return v
    }

    private fun keyOf(itemView: View?): String? = when (itemView) {
        is TvNativeChoiceRowView -> itemView.key
        is TvNativeCheckItemView -> itemView.key
        is TvNativeCellItemView -> itemView.key
        is TvNativeChipRowView -> itemView.key
        else -> null
    }

    private fun focusedItemKey(): String? = keyOf(itemOf(findFocus()))

    private fun zoneOf(view: View?): TvNativeListZone? = when {
        view == null -> null
        header.indexOfControl(view) >= 0 -> TvNativeListZone.HEADER
        pinnedViews.any { it === view } -> TvNativeListZone.PINNED
        tabBar.indexOf(view) >= 0 -> TvNativeListZone.TABS
        keyOf(itemOf(view)) != null -> TvNativeListZone.LIST
        else -> null
    }

    /** 标题行、上方几排、底部按钮里 id 为 [id] 的能聚焦的那个; 没有为 null */
    private fun controlOf(id: String): View? {
        header.control(id)?.let { return it }
        for (row in aboveRows) {
            row.viewOf(id)?.takeIf { it is TvNativeChipView || it is TvNativeCheckView }?.let { return it }
        }
        footerRow?.viewOf(id)?.takeIf { it is TvNativeChipView || it is TvNativeCheckView }?.let { return it }
        return buttons.buttonOf(id)?.takeIf { buttons.visibility != GONE }
    }

    /** [view] (列表项、一行里的胶囊、签上面的行、签、控件、按钮) 的 id; 不是为 null */
    private fun idOf(view: View?): String? {
        if (view == null) return null
        val item = itemOf(view)
        if (item is TvNativeChipRowView) return item.idOf(view) ?: item.key
        keyOf(item)?.let { return it }
        pinnedViews.firstOrNull { it === view }?.let { return it.key }
        tabBar.indexOf(view).takeIf { it >= 0 }?.let { return content?.tabs?.getOrNull(it)?.id }
        if (header.indexOfControl(view) >= 0) return (view as? TvNativeChipView)?.chip?.id
        for (row in aboveRows) if (row.indexOfFocusable(view) >= 0) return row.idOf(view)
        footerRow?.takeIf { it.indexOfFocusable(view) >= 0 }?.let { return it.idOf(view) }
        return (view as? TvNativeButtonView)?.takeIf { buttons.indexOfButton(it) >= 0 }?.spec?.id
    }

    override fun defaultTarget(): String? = pinnedViews.firstOrNull()?.key ?: focusableKeys.firstOrNull()

    override fun hasId(id: String): Boolean =
        id in focusableKeys || id in chipRows || pinnedViews.any { it.key == id } || content?.tabs?.any { it.id == id } == true || controlOf(id) != null

    override fun focusId(id: String): TvNativeFocusAttempt {
        if (id in focusableKeys) return focusItem(id)
        chipRows[id]?.let { row -> return focusItem(row, chipId = id) }
        pinnedViews.firstOrNull { it.key == id }?.let { view ->
            return if (view.isFocusable && view.requestFocus()) TvNativeFocusAttempt.FOCUSED else TvNativeFocusAttempt.MISSING
        }
        val tab = content?.tabs?.indexOfFirst { it.id == id } ?: -1
        if (tab >= 0) return if (tabBar.focusTab(tab)) TvNativeFocusAttempt.FOCUSED else TvNativeFocusAttempt.MISSING
        val control = controlOf(id) ?: return TvNativeFocusAttempt.MISSING
        return if (control.requestFocus()) TvNativeFocusAttempt.FOCUSED else TvNativeFocusAttempt.MISSING
    }

    /**
     * 焦点给列表里键为 [key] 的那一项: 排出来了当场给; 没排出来 (差异更新还没提交、在框外) 就滚过去, 排好时再给.
     * 那一项是一行几颗胶囊时落 id 为 [chipId] 的那颗; 没给时落横着离 [nearX] (列表框的坐标) 最近的那颗; 都没给落选中着的那颗 (没有落第一颗).
     */
    private fun focusItem(key: String, nearX: Int? = null, chipId: String? = null): TvNativeFocusAttempt {
        val position = adapter.positionOf(key)
        if (position < 0) return if (diffing) TvNativeFocusAttempt.WAITING else TvNativeFocusAttempt.MISSING
        val view = grid.findViewHolderForAdapterPosition(position)?.itemView
        val focused = when (view) {
            null -> false
            is TvNativeChipRowView -> chipOf(view, nearX, chipId)?.requestFocus() == true
            else -> view.isFocusable && view.requestFocus()
        }
        if (focused) {
            waitingKey = null
            waitingX = null
            waitingChip = null
            return TvNativeFocusAttempt.FOCUSED
        }
        waitingX = nearX
        waitingChip = chipId
        if (waitingKey != key) {
            waitingKey = key
            scrollToWaiting(key, position)
        }
        return TvNativeFocusAttempt.WAITING
    }

    /**
     * 列表滚到等着给焦点的那一项 [key] (第 [position] 项). 正在排版时 (落点多半是在列表排完的回调里落的) 列表这时要的重排会被吞掉,
     * 滚不过去, 之后也不会再滚 —— 叠在别的弹窗上开、要落的那一项在框外时就是这样; 等这一轮排完再滚 (那时还在等它才滚)
     */
    private fun scrollToWaiting(key: String, position: Int) {
        if (!grid.isInLayout) {
            grid.setSelectedPosition(position)
            return
        }
        grid.post {
            if (waitingKey != key) return@post
            val now = adapter.positionOf(key)
            if (now >= 0) grid.setSelectedPosition(now)
        }
    }

    /** 一行几颗胶囊 [row] 里该落的那颗 (见 [focusItem]) */
    private fun chipOf(row: TvNativeChipRowView, nearX: Int?, chipId: String?): View? {
        chipId?.let { id -> row.chipOf(id)?.let { return it } }
        val chips = row.focusables
        if (nearX != null) return chips.minByOrNull { abs(centerX(it) - nearX) }
        val selected = row.item?.chips?.indexOfFirst { it.selected } ?: -1
        return chips.getOrNull(selected) ?: chips.firstOrNull()
    }

    override fun focusEntry(): Boolean {
        if (touch) return false
        pinnedViews.firstOrNull()?.let { if (it.requestFocus()) return true }
        val first = focusableKeys.firstOrNull()
        if (first != null && focusItem(first) == TvNativeFocusAttempt.FOCUSED) return true
        return fallbackIds().any { focusId(it) == TvNativeFocusAttempt.FOCUSED }
    }

    override fun navigate(code: Int, held: Boolean) {
        val direction = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> TvNativeDirection.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> TvNativeDirection.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> TvNativeDirection.LEFT
            else -> TvNativeDirection.RIGHT
        }
        if (pick) navigatePick(direction, held) else navigateChoose(direction, held)
    }

    private fun navigateChoose(direction: TvNativeDirection, held: Boolean) {
        val focused = findFocus()
        val zone = zoneOf(focused)
        if (zone == null) {
            focusEntry()
            return
        }
        val index = when (zone) {
            TvNativeListZone.HEADER -> header.indexOfControl(focused)
            TvNativeListZone.PINNED -> pinnedViews.indexOfFirst { it === focused }
            TvNativeListZone.TABS -> tabBar.indexOf(focused)
            TvNativeListZone.LIST -> focusableKeys.indexOf(keyOf(itemOf(focused)))
        }
        val chipRow = itemOf(focused) as? TvNativeChipRowView
        val tabs = content?.tabs.orEmpty()
        val move = tvNativeChooseMove(
            zone, index, direction, held,
            items = focusableKeys.size,
            tabs = tabs.size,
            selectedTab = tabs.indexOfFirst { it.id == selectedTab },
            controls = header.controls.size,
            pinned = pinnedViews.size,
            cell = chipRow?.indexOfChip(focused)?.coerceAtLeast(0) ?: 0,
            cells = chipRow?.focusables?.size ?: 1,
        )
        when (move) {
            // 列表里上下: 到一行几颗胶囊落横着最近的那颗; 从签、签上面那几行、标题行进来落选中着的那颗
            is TvNativeListMove.Item -> focusableKeys.getOrNull(move.index)?.let { key ->
                focusItem(key, nearX = focused?.takeIf { zone == TvNativeListZone.LIST }?.let(::centerX))
            }
            is TvNativeListMove.Cell -> chipRow?.focusChip(move.cell)
            is TvNativeListMove.Pinned -> pinnedViews.getOrNull(move.index)?.requestFocus()
            is TvNativeListMove.Tab -> tabBar.focusTab(move.index)
            is TvNativeListMove.Control -> header.focusControl(move.index)
            TvNativeListMove.Stay -> {}
        }
    }

    /** 勾选网格: 此刻的几块各有几个 (见 [TvNativePickShape]) */
    private fun pickShape(): TvNativePickShape {
        val c = content
        val tabs = c?.tabs.orEmpty()
        val headRow = c?.head?.let { id -> aboveRows.indexOfFirst { row -> row.viewOf(id)?.let { row.indexOfFocusable(it) >= 0 } == true } } ?: -1
        val headIndex = if (headRow >= 0) aboveRows[headRow].indexOfFocusable(aboveRows[headRow].viewOf(c?.head ?: "")) else -1
        return TvNativePickShape(
            header = header.controls.size,
            tabs = if (tabBar.visibility == GONE) 0 else tabs.size,
            selectedTab = tabs.indexOfFirst { it.id == selectedTab },
            above = aboveRows.map { it.focusables.size },
            headRow = headRow,
            headIndex = headIndex,
            items = gridKeys.size,
            columns = c?.columns ?: 1,
            footer = footerFocusables().size,
            blocked = gridBlocked,
        )
    }

    private fun navigatePick(direction: TvNativeDirection, held: Boolean) {
        val focused = findFocus()
        var row = -1
        val zone: TvNativePickZone
        val index: Int
        when {
            header.indexOfControl(focused) >= 0 -> {
                zone = TvNativePickZone.HEADER
                index = header.indexOfControl(focused)
            }

            tabBar.indexOf(focused) >= 0 -> {
                zone = TvNativePickZone.TABS
                index = tabBar.indexOf(focused)
            }

            aboveRows.any { it.indexOfFocusable(focused) >= 0 } -> {
                zone = TvNativePickZone.ABOVE
                row = aboveRows.indexOfFirst { it.indexOfFocusable(focused) >= 0 }
                index = aboveRows[row].indexOfFocusable(focused)
            }

            keyOf(itemOf(focused)) != null -> {
                zone = TvNativePickZone.GRID
                index = gridKeys.indexOf(keyOf(itemOf(focused)))
            }

            footerFocusables().any { it === focused } -> {
                zone = TvNativePickZone.FOOTER
                index = footerFocusables().indexOfFirst { it === focused }
            }

            else -> {
                focusEntry()
                return
            }
        }
        when (val move = tvNativePickMove(pickShape(), zone, row, index, direction, held)) {
            is TvNativePickMove.Header -> header.focusControl(move.index)
            is TvNativePickMove.Tab -> tabBar.focusTab(move.index)
            is TvNativePickMove.Above -> aboveRows.getOrNull(move.row)?.focusAt(move.index)
            is TvNativePickMove.AboveNear -> focusNearest(aboveRows.getOrNull(move.row)?.focusables.orEmpty(), focused)
            is TvNativePickMove.Item -> gridKeys.getOrNull(move.index)?.let { focusItem(it) }
            is TvNativePickMove.Back -> (lastGridKey?.takeIf { it in focusableKeys } ?: gridKeys.getOrNull(move.fallback))?.let { focusItem(it) }
            is TvNativePickMove.Footer -> footerFocusables().getOrNull(move.index)?.requestFocus()
            TvNativePickMove.Stay -> {}
        }
    }

    /** 焦点给 [candidates] 里横着离 [from] 最近的那个 (照位置走) */
    private fun focusNearest(candidates: List<View>, from: View?) {
        val x = from?.let(::centerX) ?: 0
        candidates.minByOrNull { abs(centerX(it) - x) }?.requestFocus()
    }

    private fun centerX(view: View): Int {
        view.getDrawingRect(rect)
        runCatching { offsetDescendantRectToMyCoords(view, rect) }
        return rect.centerX()
    }

    /** 换到第 [index] 个签: 签那一排当场换, 报给宿主 (宿主换列表) */
    private fun selectTab(index: Int) {
        val tab = content?.tabs?.getOrNull(index) ?: return
        if (tab.id == selectedTab) return
        selectedTab = tab.id
        tabBar.setSelected(index)
        listener?.onTabSelected(tab.id)
    }

    override fun longPressOf(view: View): (() -> Unit)? {
        val choice = (view as? TvNativeChoiceRowView)?.item as? TvNativeListItem.Choice
        if (choice != null) return if (choice.longClickable) ({ listener?.onLongClick(choice.key) }) else null
        val check = (view as? TvNativeCheckItemView)?.item
        if (check != null) return if (check.longClickable) ({ listener?.onLongClick(check.key) }) else null
        val cell = (view as? TvNativeCellItemView)?.item
        if (cell != null) return if (cell.longClickable) ({ listener?.onLongClick(cell.key) }) else null
        val chip = (view as? TvNativeChipView)?.chip ?: return null
        return if (chip.longClickable) ({ listener?.onLongClick(chip.id) }) else null
    }

    override fun onCoveredChanged(covered: Boolean) {
        header.covered = covered
        pinnedViews.forEach { it.covered = covered }
        tabBar.covered = covered
        adapter.covered = covered
        aboveRows.forEach { it.covered = covered }
        footerRow?.covered = covered
        buttons.covered = covered
    }

    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        val key = keyOf(itemOf(focused))
        if (key != null) lastGridKey = key
        listener?.onFocused(idOf(focused))
    }

    override fun clearChildFocus(child: View?) {
        super.clearChildFocus(child)
        listener?.onFocused(null)
    }

    override fun onDetachedFromWindow() {
        selectOnFocus.cancel()
        super.onDetachedFromWindow()
    }

    // ---- 布局 ----

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (pick) measurePick(widthMeasureSpec, heightMeasureSpec) else measureChoose(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (pick) layoutPick(r - l) else layoutChoose()
    }

    private fun measureChoose(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = style
        val width = MeasureSpec.getSize(widthMeasureSpec)
        header.measure(tvNativeExactly(width), TV_NATIVE_UNSPECIFIED)
        val inner = (width - s.listPaddingHPx * 2).coerceAtLeast(0)
        val text = (inner - s.textInsetPx * 2).coerceAtLeast(0)
        if (dotsView.visibility != GONE) dotsView.measure(tvNativeAtMost(inner), TV_NATIVE_UNSPECIFIED)
        // 标题行下面隔 titleGap 直接排说明与签上面的几行 (各行的焦点底在行里面画, 不另留列表的上边距)
        var y = chooseTop()
        if (hint.visibility != GONE) {
            hint.forceLayout()
            hint.measureWithin(text)
            y += hint.measuredHeight + s.blockGapPx
        }
        if (pinnedViews.isNotEmpty()) {
            for (view in pinnedViews) {
                view.measure(tvNativeExactly(inner), TV_NATIVE_UNSPECIFIED)
                y += view.measuredHeight + s.listGapPx
            }
            y += s.blockGapPx - s.listGapPx
        }
        if (tabBar.visibility != GONE) {
            tabBar.measure(TV_NATIVE_UNSPECIFIED, TV_NATIVE_UNSPECIFIED)
            y += tabBar.measuredHeight + s.blockGapPx
        }
        for (alert in alerts) {
            alert.forceLayout()
            alert.measureWithin(text)
            y += alert.measuredHeight + s.blockGapPx
        }
        listTop = y
        // 列表下面那一条 (翻页圆点)
        val dotsStrip = if (dotsView.visibility != GONE) s.blockGapPx + dotsView.measuredHeight else 0
        // 列表撑满剩下的高 (弹窗一打开就占满最大高度, 版本一批批进来时不变高); 量法不限高时按内容
        val height: Int
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            grid.measure(tvNativeExactly(inner), TV_NATIVE_UNSPECIFIED)
            listHeight = grid.measuredHeight
            height = listTop + listHeight + dotsStrip + s.listPaddingVPx
        } else {
            height = MeasureSpec.getSize(heightMeasureSpec)
            listHeight = (height - listTop - dotsStrip - s.listPaddingVPx).coerceAtLeast(0)
            grid.measure(tvNativeExactly(inner), tvNativeExactly(listHeight))
        }
        setMeasuredDimension(width, height)
    }

    /** 一行一项: 标题行下面的内容从哪起 */
    private fun chooseTop(): Int = header.measuredHeight + style.titleGapPx

    private fun layoutChoose() {
        val s = style
        dividerTops.clear()
        header.tvNativeLayoutAt(0, 0)
        val x = s.listPaddingHPx
        val textX = x + s.textInsetPx
        var y = chooseTop()
        if (hint.visibility != GONE) {
            hint.tvNativeLayoutAt(textX, y)
            y += hint.measuredHeight + s.blockGapPx
        }
        if (pinnedViews.isNotEmpty()) {
            for (view in pinnedViews) {
                view.tvNativeLayoutAt(x, y)
                y += view.measuredHeight + s.listGapPx
            }
            y += s.blockGapPx - s.listGapPx
        }
        if (tabBar.visibility != GONE) {
            tabBar.tvNativeLayoutAt(textX, y)
            y += tabBar.measuredHeight + s.blockGapPx
        }
        for (alert in alerts) {
            alert.tvNativeLayoutAt(textX, y)
            y += alert.measuredHeight + s.blockGapPx
        }
        grid.tvNativeLayoutAt(x, listTop)
        // 翻页圆点: 列表下面一条, 照整个面板居中
        if (dotsView.visibility != GONE) dotsView.tvNativeLayoutAt((width - dotsView.measuredWidth) / 2, listTop + listHeight + s.blockGapPx)
    }

    /** 勾选网格: 网格 [count] 项排出来多高 */
    private fun gridRowsHeight(count: Int, c: TvNativeListPanelContent): Int {
        if (count <= 0) return 0
        val columns = c.columns.coerceAtLeast(1)
        val rows = (count + columns - 1) / columns
        return rows * style.pick.item(c.look).heightPx + (rows - 1) * style.pick.rowGap(c.look)
    }

    /** 勾选网格: [height] 高里放得下的整行排出来多高 (至少一行); 按整行滚时每一行的落点 (见 [TvNativePanelGridView.alignWholeRows]) 也照它 */
    private fun wholeRowsHeight(height: Int, c: TvNativeListPanelContent): Int {
        val item = style.pick.item(c.look).heightPx
        val gap = style.pick.rowGap(c.look)
        val rows = ((height + gap) / (item + gap)).coerceAtLeast(1)
        grid.alignWholeRows(item + gap, rows)
        return rows * item + (rows - 1) * gap
    }

    private fun hasFooter() = summary.visibility != GONE || buttons.visibility != GONE || footerRow != null

    /** 勾选网格: 量底部那一排 (左边一句; 右边按钮, 按钮左边那一排按自己的宽), 返回它的高 */
    private fun measureFooter(inner: Int): Int {
        val p = style.pick
        var rightWidth = 0
        var height = 0
        if (buttons.visibility != GONE) {
            buttons.measure(tvNativeAtMost(inner), TV_NATIVE_UNSPECIFIED)
            rightWidth = buttons.measuredWidth + p.footerGapPx
            height = buttons.measuredHeight
        }
        footerRow?.let { row ->
            row.measure(TV_NATIVE_UNSPECIFIED, TV_NATIVE_UNSPECIFIED)
            rightWidth += row.measuredWidth + p.footerGapPx
            height = max(height, row.measuredHeight)
        }
        if (summary.visibility != GONE) {
            summary.forceLayout()
            summary.measureWithin((inner - rightWidth).coerceAtLeast(0))
            height = max(height, summary.measuredHeight)
        }
        return height
    }

    /**
     * 勾选网格: 自上而下排各块, 块与块隔 blockGap; 签下面、标了的排下面各一道分隔线. 网格高随项数 (至少留 minItems 项的高), 最高到剩下的高;
     * [TvNativeListPanelContent.fullHeight] 时就是剩下的高 (取整到整行). 高随内容; 量给 EXACTLY 或 fullHeight 时取给的整个高, 底下那一排贴底,
     * 多出来的高 (取整剩下的、项少时的) 留在网格与它之间.
     */
    private fun measurePick(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = style
        val p = s.pick
        val c = content
        val width = MeasureSpec.getSize(widthMeasureSpec)
        header.measure(tvNativeExactly(width), TV_NATIVE_UNSPECIFIED)
        val inner = (width - p.paddingHPx * 2).coerceAtLeast(0)
        var y = header.measuredHeight + s.titleGapPx + p.paddingVPx
        if (hint.visibility != GONE) {
            hint.forceLayout()
            hint.measureWithin(inner)
            y += hint.measuredHeight + s.blockGapPx
        }
        if (tabBar.visibility != GONE) {
            tabBar.measure(TV_NATIVE_UNSPECIFIED, TV_NATIVE_UNSPECIFIED)
            y += tabBar.measuredHeight + p.tabsDividerGapPx + p.dividerPx + s.blockGapPx
        }
        c?.above?.forEachIndexed { i, row ->
            val view = aboveRows.getOrNull(i) ?: return@forEachIndexed
            view.measure(tvNativeExactly(inner), TV_NATIVE_UNSPECIFIED)
            y += view.measuredHeight + s.blockGapPx
            if (row.divider) y += p.dividerPx + s.blockGapPx
        }
        for (alert in alerts) {
            alert.forceLayout()
            alert.measureWithin(inner)
            y += alert.measuredHeight + s.blockGapPx
        }
        if (note.visibility != GONE) {
            note.forceLayout()
            note.measureWithin(inner)
            y += note.measuredHeight + s.blockGapPx
        }
        footerHeight = if (hasFooter()) measureFooter(inner) else 0
        val bottom = (if (hasFooter()) s.blockGapPx + p.dividerPx + s.blockGapPx + footerHeight else 0) + p.paddingVPx
        val bounded = MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED
        val full = c != null && c.fullHeight && bounded
        val wanted = if (c == null) 0 else max(gridRowsHeight(gridKeys.size, c), gridRowsHeight(c.minItems, c))
        // 网格空着 (不占高) 时它前面那一截块距不留
        listTop = if (wanted > 0 || full) y else y - s.blockGapPx
        val available = if (bounded) (MeasureSpec.getSize(heightMeasureSpec) - listTop - bottom).coerceAtLeast(0) else Int.MAX_VALUE / 2
        listHeight = if (full) wholeRowsHeight(available, c) else min(wanted, available)
        grid.measure(tvNativeExactly(inner), tvNativeExactly(listHeight))
        // 定高、照面板的高 (fullHeight) 时取给的整个高: 网格取整到整行剩下的那一点不落到框外面
        val fills = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY || full
        val height = if (fills) MeasureSpec.getSize(heightMeasureSpec) else listTop + listHeight + bottom
        setMeasuredDimension(width, height)
    }

    private fun layoutPick(width: Int) {
        val s = style
        val p = s.pick
        val c = content
        dividerTops.clear()
        header.tvNativeLayoutAt(0, 0)
        val x = p.paddingHPx
        val inner = (width - p.paddingHPx * 2).coerceAtLeast(0)
        var y = header.measuredHeight + s.titleGapPx + p.paddingVPx
        if (hint.visibility != GONE) {
            hint.tvNativeLayoutAt(x, y)
            y += hint.measuredHeight + s.blockGapPx
        }
        if (tabBar.visibility != GONE) {
            tabBar.tvNativeLayoutAt(x, y)
            y += tabBar.measuredHeight + p.tabsDividerGapPx
            dividerTops += y
            y += p.dividerPx + s.blockGapPx
        }
        c?.above?.forEachIndexed { i, row ->
            val view = aboveRows.getOrNull(i) ?: return@forEachIndexed
            view.tvNativeLayoutAt(x, y)
            y += view.measuredHeight + s.blockGapPx
            if (row.divider) {
                dividerTops += y
                y += p.dividerPx + s.blockGapPx
            }
        }
        for (alert in alerts) {
            alert.tvNativeLayoutAt(x, y)
            y += alert.measuredHeight + s.blockGapPx
        }
        if (note.visibility != GONE) {
            note.tvNativeLayoutAt(x, y)
            y += note.measuredHeight + s.blockGapPx
        }
        grid.tvNativeLayoutAt(x, listTop)
        if (!hasFooter()) return
        // 底下那一排 (分隔线与它下面一行) 贴底, 边距同量的时候留的 (pick.paddingV); 定高比内容高时多出来的留在网格与它之间
        y = height - p.paddingVPx - footerHeight - s.blockGapPx - p.dividerPx
        dividerTops += y
        y += p.dividerPx + s.blockGapPx
        var right = x + inner
        if (buttons.visibility != GONE) {
            right -= buttons.measuredWidth
            buttons.tvNativeLayoutAt(right, y + (footerHeight - buttons.measuredHeight) / 2)
            right -= p.footerGapPx
        }
        footerRow?.let { row -> row.tvNativeLayoutAt(right - row.measuredWidth, y + (footerHeight - row.measuredHeight) / 2) }
        if (summary.visibility != GONE) summary.tvNativeLayoutAt(x, y + (footerHeight - summary.measuredHeight) / 2)
    }

    override fun onDraw(canvas: Canvas) {
        if (dividerTops.isEmpty()) return
        val p = style.pick
        paint.color = p.dividerColor
        for (top in dividerTops) {
            canvas.drawRect(p.paddingHPx.toFloat(), top.toFloat(), (width - p.paddingHPx).toFloat(), (top + p.dividerPx).toFloat(), paint)
        }
    }

    // ---- 测试用 ----

    /** 列表下面那一排翻页圆点 */
    internal val dotsForTest: TvNativePagerDotsView get() = dotsView

    /** 勾选网格的下边距 (底下那一排离面板底边多远) */
    internal val pickBottomPaddingForTest: Int get() = style.pick.paddingVPx

    /** 此刻聚焦的东西的字 (列表项的名字、签与胶囊上的字、勾选与按钮上的字); 停在自己身上或没有焦点为 null */
    internal fun focusedText(): String? = when (val focused = findFocus()) {
        is TvNativeChoiceRowView -> (focused.item as? TvNativeListItem.Choice)?.label
        is TvNativeCheckItemView -> focused.item?.label
        is TvNativeCellItemView -> focused.item?.label
        is TvNativeGlassTabView -> focused.tab?.label
        is TvNativeChipView -> focused.chip?.label
        is TvNativeCheckView -> focused.check?.label
        is TvNativeButtonView -> focused.text
        else -> null
    }

    /** 焦点停在视图自己身上 */
    internal val parkedForTest: Boolean get() = parked

    /** 选着的签 */
    internal val selectedTabForTest: String? get() = selectedTab

    /** 窗口被叠在上面的小窗拿走了焦点、聚焦的样子不画 */
    internal val coveredForTest: Boolean get() = covered
}

/**
 * 列表框的适配器: 按项的键做差异更新 (见 [TvNativeKeyedListAdapter]); 各种项各一种视图 (勾选格、跳转格照 [checkStyle] 画, 胶囊行照 [dialogStyle]);
 * 记着窗口被没被盖住, 挂着的项跟着画.
 */
internal class TvNativeListAdapter(
    var style: TvNativeChoiceRowStyle,
    var checkStyle: TvNativeCheckItemStyle,
    var dialogStyle: TvNativeDialogStyle,
) : TvNativeKeyedListAdapter<TvNativeListItem, RecyclerView.ViewHolder>(TvNativeKeyedDiff({ it.key }, { a, b -> a == b })) {
    var onClick: ((String) -> Unit)? = null
    var onLongClick: ((String) -> Unit)? = null

    var covered: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            val recycler = recycler ?: return
            for (i in 0 until recycler.childCount) applyCovered(recycler.getChildAt(i))
        }

    private class Holder(view: View) : RecyclerView.ViewHolder(view)

    private fun applyCovered(view: View) {
        when (view) {
            is TvNativeChoiceRowView -> view.covered = covered
            is TvNativeCheckItemView -> view.covered = covered
            is TvNativeCellItemView -> view.covered = covered
            is TvNativeChipRowView -> view.covered = covered
        }
    }

    override fun keyOf(item: TvNativeListItem): String = item.key

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is TvNativeListItem.Choice -> TvNativeChoiceRowView.Kind.CHOICE.ordinal
        is TvNativeListItem.Section -> TvNativeChoiceRowView.Kind.SECTION.ordinal
        is TvNativeListItem.Empty -> TvNativeChoiceRowView.Kind.NOTE.ordinal
        is TvNativeListItem.Check -> CHECK_VIEW_TYPE
        is TvNativeListItem.Cell -> CELL_VIEW_TYPE
        is TvNativeListItem.Chips -> CHIPS_VIEW_TYPE
    }

    /** 列表里键为 [key] 的那一项的位置; 没有为 -1 */
    fun positionOf(key: String): Int = currentList.indexOfFirst { it.key == key }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == CELL_VIEW_TYPE) {
            val view = TvNativeCellItemView(parent.context, checkStyle)
            view.layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)
            // 回调里现取 (视图会被复用到别的位置)
            view.setOnClickListener { view.key?.let { onClick?.invoke(it) } }
            view.setOnLongClickListener {
                val item = view.item
                if (item?.longClickable == true) {
                    onLongClick?.invoke(item.key)
                    true
                } else {
                    false
                }
            }
            return Holder(view)
        }
        if (viewType == CHIPS_VIEW_TYPE) {
            val view = TvNativeChipRowView(parent.context, dialogStyle)
            view.layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)
            view.onClick = { id -> onClick?.invoke(id) }
            view.onLongClick = { id -> onLongClick?.invoke(id) }
            return Holder(view)
        }
        if (viewType == CHECK_VIEW_TYPE) {
            val view = TvNativeCheckItemView(parent.context, checkStyle)
            view.layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)
            // 回调里现取 (视图会被复用到别的位置)
            view.setOnClickListener { view.key?.let { onClick?.invoke(it) } }
            view.setOnLongClickListener {
                val item = view.item
                if (item?.longClickable == true) {
                    onLongClick?.invoke(item.key)
                    true
                } else {
                    false
                }
            }
            return Holder(view)
        }
        val view = TvNativeChoiceRowView(parent.context, TvNativeChoiceRowView.Kind.entries[viewType], style)
        view.layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)
        if (view.kind == TvNativeChoiceRowView.Kind.CHOICE) {
            // 回调里现取 (视图会被复用到别的位置)
            view.setOnClickListener { view.key?.let { onClick?.invoke(it) } }
            view.setOnLongClickListener {
                val choice = view.item as? TvNativeListItem.Choice
                if (choice?.longClickable == true) {
                    onLongClick?.invoke(choice.key)
                    true
                } else {
                    false
                }
            }
        }
        return Holder(view)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val view = holder.itemView) {
            is TvNativeCheckItemView -> view.bind(getItem(position) as TvNativeListItem.Check, checkStyle)
            is TvNativeCellItemView -> view.bind(getItem(position) as TvNativeListItem.Cell, checkStyle)
            is TvNativeChipRowView -> view.bind(getItem(position) as TvNativeListItem.Chips, dialogStyle)
            is TvNativeChoiceRowView -> view.bind(getItem(position), style)
        }
        applyCovered(holder.itemView)
    }

    /** 从缓存里拿回来的项不重新绑定: 挂回列表时按此刻的标记对一次 */
    override fun onViewAttachedToWindow(holder: RecyclerView.ViewHolder) {
        applyCovered(holder.itemView)
    }

    private companion object {
        /** 勾选格、跳转格、胶囊行的视图种类 (排在 [TvNativeChoiceRowView.Kind] 那几种后面) */
        val CHECK_VIEW_TYPE = TvNativeChoiceRowView.Kind.entries.size
        val CELL_VIEW_TYPE = CHECK_VIEW_TYPE + 1
        val CHIPS_VIEW_TYPE = CHECK_VIEW_TYPE + 2
    }
}
