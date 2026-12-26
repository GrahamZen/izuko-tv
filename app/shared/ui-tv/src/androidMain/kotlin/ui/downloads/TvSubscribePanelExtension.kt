/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeWallExtension
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeWallHost
import me.him188.ani.app.ui.foundation.tv.nativeview.tvNativeIsInside
import kotlin.math.roundToInt

/**
 * 订阅页 hero 态挂在海报墙上的几块 (扩展, 见 [TvNativeWallExtension]): hero 那张卡右边的信息 (番名、版本、偏好、放送) 与一排按钮 ([buttons]),
 * 卡下面一行已下载几集、下载中几集, 再下面每集一行的列表 ([panel]). 网格页开着墙不动的 hero 态 (卡片墙淡没、第一列换成海报); 这几块原地跟着
 * hero 文字的进度淡入淡出 (同海报, 不滑), 只在 hero 态里能聚焦.
 *
 * 焦点: 进 hero 态直接到「播放」, hero 那张是网格页画的海报 (墙不动的 hero 态, 卡片墙淡没), 不落焦点;
 * 按钮上按上不动、按下进列表; 列表第一行按上回按钮, 列表里左右换番 (翻过这一格的头换到旁边那一格). 退出 hero 态时焦点还在这几块里就回到卡上.
 */
internal class TvSubscribePanelExtension(private val context: Context, style: TvSubscribePanelStyle) : TvNativeWallExtension, TvSubscribePanel {
    val panel: TvSubscribePanelView = TvSubscribePanelView(context, style).apply {
        onExitUp = { buttons.focusLast() }
        // 列表里左右换番, 焦点留在列表 (换过来的那部列表到了回第一行); 翻过这一格的头交给页面换到旁边那一格 ([onFlipPastEnd])
        onFlip = { direction -> if (wall?.flipHero(direction) != true) onFlipPastEnd?.invoke(direction) }
        // 列表第一次画出来了: 墙再看一眼能不能把 hero 的内容淡开 (见 heroContentReady)
        onContentDrawn = { wall?.heroContentChanged() }
    }

    /** 列表里左右 (−1 / +1) 翻过了这一格的头 (第一部按左、最后一部按右): 页面换到旁边那一格 */
    override var onFlipPastEnd: ((Int) -> Unit)? = null

    /** 从列表的某一行离开本页 (那一行按确定开播): 页面记下行键, 返回时回到那一行 (见 [focusLanding]) */
    var onLeaveFromRow: ((String) -> Unit)? = null

    /** 返回本页时要回到的那一行, 列表还没排出来 (见 [landPendingRow]) */
    private var pendingRow: String? = null

    val buttons: TvSubscribeButtonRow = TvSubscribeButtonRow(context, style).apply {
        // 上面是那张卡, hero 态里不落焦点: 按上不动
        onExitUp = {}
        onExitDown = { panel.focusEntry() }
    }

    private val titleView = text(maxLines = 2)
    private val airingView = text(maxLines = 1)
    private val versionView = text(maxLines = 1)
    private val detailView = text(maxLines = 1)
    private val info = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        alpha = 0f
        for (view in listOf(titleView, airingView, versionView, detailView)) {
            addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }
    private val headerView = text(maxLines = 1).apply { alpha = TV_SUBSCRIBE_HEADER_IDLE_ALPHA }
    private val statsView = text(maxLines = 1)
    private val header = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        alpha = 0f
        addView(headerView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(Space(context), LinearLayout.LayoutParams(0, 1, 1f))
        addView(statsView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun text(maxLines: Int) = TextView(context).apply {
        this.maxLines = maxLines
        ellipsize = TextUtils.TruncateAt.END
    }

    override val views: List<View> = listOf(info, buttons, header, panel)

    var style: TvSubscribePanelStyle = style
        set(value) {
            if (field == value) return
            field = value
            panel.style = value
            buttons.style = value
            applyStyle()
        }

    /** hero 那张卡的卡顶 (px, 从页面顶算) */
    var heroTopPx: Int = 0
        set(value) {
            if (field == value) return
            field = value
            panel.requestLayout()
        }

    /** hero 那张卡的宽与封面的高 (px): 信息摆在卡右边, 按钮与封面底边对齐 */
    var cardWidthPx: Int = 0
        set(value) {
            if (field == value) return
            field = value
            panel.requestLayout()
        }
    var cardHeightPx: Int = 0
        set(value) {
            if (field == value) return
            field = value
            panel.requestLayout()
        }

    /** 列表比卡片左缘往左让出的那截 (行的内边距, 字与卡片左缘对齐) */
    var insetPx: Int = 0
        set(value) {
            if (field == value) return
            field = value
            panel.requestLayout()
        }

    private var wall: TvNativeWallHost? = null
    private var returnPosted = false
    private var versionLine = TvSubscribeLine("")
    private var detailLine = TvSubscribeLine("")

    init {
        // 「剧集」焦点在列表里时全亮, 否则淡一档 (同探索页的组标题); 触屏上不画焦点效果, 一直淡一档
        panel.onFocusWithinChanged = { inside -> headerView.alpha = if (inside && !style.touch) 1f else TV_SUBSCRIBE_HEADER_IDLE_ALPHA }
        applyStyle()
    }

    /** 卡右边的几行: 番名、放送 [airing]、版本 [version]、更新状态或偏好 [detail] (这两行的名字次要色打头). 空着的不占地方; 三行都有时番名只写一行 (两行放不下) */
    fun setInfo(title: String, airing: String, version: TvSubscribeLine, detail: TvSubscribeLine) {
        setText(titleView, title)
        val airingChanged = airingView.text.toString() != airing
        setText(airingView, airing)
        if (airingChanged || versionLine != version || detailLine != detail) {
            versionLine = version
            detailLine = detail
            applyLineTexts()
        }
    }

    /** 列表上面的小节: 左边「剧集」, 右边已下载几集 · 多大 · 下载中几集 */
    fun setHeader(title: String, stats: String) {
        setText(headerView, title)
        setText(statsView, stats)
    }

    /** 字没变不重设 (下载进度一变页面就重组, 每次都设会让整面墙重排) */
    private fun setText(view: TextView, text: String) {
        if (view.text.toString() != text) view.text = text
    }

    private fun applyLineTexts() {
        versionView.text = spanned(versionLine)
        detailView.text = spanned(detailLine)
        val shown = listOf(airingView to airingView.text.isNotEmpty(), versionView to !versionLine.isEmpty, detailView to !detailLine.isEmpty)
        for ((view, visible) in shown) view.visibility = if (visible) View.VISIBLE else View.GONE
        // 番名底下那一行离得远一点
        val lines = shown.filter { it.second }.map { it.first }
        for ((index, view) in lines.withIndex()) {
            val gap = dp(if (index == 0) TV_SUBSCRIBE_INFO_FIRST_GAP_DP else TV_SUBSCRIBE_INFO_LINE_GAP_DP)
            val params = view.layoutParams as LinearLayout.LayoutParams
            if (params.topMargin != gap) view.layoutParams = params.apply { topMargin = gap }
        }
        titleView.maxLines = if (lines.size == shown.size) 1 else 2
    }

    /** 打头的标签次要色, 接提醒的那段提醒色, 后面照常 */
    private fun spanned(line: TvSubscribeLine): CharSequence {
        val text = SpannableStringBuilder()
        fun append(part: String, color: Int) {
            val start = text.length
            text.append(part)
            text.setSpan(ForegroundColorSpan(color), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (line.label.isNotEmpty()) append(line.label + TV_SUBSCRIBE_LABEL_GAP, style.muted)
        if (line.warn.isNotEmpty()) append(line.warn, style.warn)
        if (line.warn.isNotEmpty() && line.normal.isNotEmpty()) append(" · ", style.content)
        append(line.normal, style.content)
        return text
    }

    private fun applyStyle() {
        val s = style
        s.title.applyTo(titleView)
        titleView.setTextColor(s.content)
        s.body.applyTo(versionView)
        versionView.setTextColor(s.content)
        s.small.applyTo(detailView)
        detailView.setTextColor(s.content)
        for (view in listOf(airingView, statsView)) {
            s.small.applyTo(view)
            view.setTextColor(s.muted)
        }
        s.header.applyTo(headerView)
        headerView.setTextColor(s.content)
        applyLineTexts()
    }

    private fun dp(value: Int): Int = (value * style.density).roundToInt()

    /**
     * 焦点送到按钮 ([first] = 头一颗「播放」, 否则上次停的那颗). [instant] = 按钮聚焦的样子当场到位
     * (进 hero 态、返回本页时这一排正淡入滑进来, 再放大一遍看着像变形). 不在 hero 态时 false.
     */
    fun focusButtons(first: Boolean = false, instant: Boolean = false): Boolean {
        val wall = wall ?: return false
        if (!wall.heroActive) return false
        setFocusable(true)
        return if (first) buttons.focusFirst(instant) else buttons.focusLast(instant)
    }

    /**
     * 返回本页时的落点: 上次从列表里行键是 [row] 的那一行离开的回到那一行; 列表还没排出来 (这部番的下载还在读) 时先落按钮,
     * 排出来时还停在按钮上就挪过去 ([landPendingRow]). 没有 [row] 时同 [focusButtons]. 页面返回时会叫好几次 (落卡后、焦点进页时),
     * [row] 只在头一次给: 焦点已经在列表里、或在按钮上等着列表排出来时不动.
     */
    override fun focusLanding(row: String?): Boolean {
        val wall = wall ?: return false
        if (!wall.heroActive) return false
        if (panel.hasFocus()) return true
        setFocusable(true)
        if (row == null) return if (pendingRow != null && buttons.hasFocus()) true else focusButtons(instant = true)
        pendingRow = null
        if (panel.focusRow(row)) return true
        val landed = focusButtons(instant = true)
        if (landed) pendingRow = row
        return landed
    }

    /**
     * 在列表那一行开的一串弹窗整个关掉了 (见 tvSubscribeDialogReturnEpisode): 焦点回到 [row] 那一行. 弹窗开着时那一行换了内容 (如换了文件、大小变了),
     * 焦点可能已经不在列表里, 弹窗一关页面会照从外面进来落到按钮上 ([focusLanding]); 当场送到那一行, 那一行还没有时记下, 排出来时挪过去 ([landPendingRow])
     */
    fun returnToRow(row: String) {
        val wall = wall ?: return
        if (!wall.heroActive) return
        setFocusable(true)
        pendingRow = if (panel.focusRow(row)) null else row
    }

    /** 列表刚换了内容: 有等着回去的那一行、焦点还在按钮上 (用户没动) 就挪过去 */
    fun landPendingRow() {
        val row = pendingRow ?: return
        if (!buttons.hasFocus()) {
            pendingRow = null
            return
        }
        if (panel.focusRow(row)) pendingRow = null
    }

    /** 列表的一行按确定要离开本页 (开播) 前调: 记下行键 */
    fun leaveFromRow(row: String) {
        pendingRow = null
        onLeaveFromRow?.invoke(row)
    }

    override fun onAttach(wall: TvNativeWallHost) {
        this.wall = wall
    }

    /** hero 的内容等列表第一次画出来再淡开: 现建的一页 (单独一页的订阅详情) 不先露出没有列表的半截 */
    override fun heroContentReady(wall: TvNativeWallHost): Boolean = panel.contentDrawn

    private fun infoLeft(wall: TvNativeWallHost): Int = wall.cardsStartPx + cardWidthPx + dp(TV_SUBSCRIBE_INFO_GAP_DP)

    /** 卡下「剧集」那行的顶: 留出按钮底下写名字的那截 */
    private fun headerTop(): Int = heroTopPx + cardHeightPx + dp(TV_SUBSCRIBE_HEADER_TOP_GAP_DP)

    override fun onMeasure(wall: TvNativeWallHost) {
        val il = infoLeft(wall)
        val width = wall.cardsEndPx - il
        val buttonsHeight = dp(TV_SUBSCRIBE_BUTTON_HEIGHT_DP)
        info.measure(exactly(width), exactly(cardHeightPx - buttonsHeight - dp(TV_SUBSCRIBE_INFO_BUTTONS_GAP_DP)))
        buttons.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), exactly(buttonsHeight))
        val listLeft = wall.cardsStartPx - insetPx
        val listWidth = wall.cardsEndPx - listLeft
        header.measure(exactly(wall.cardsEndPx - wall.cardsStartPx), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val panelTop = headerTop() + header.measuredHeight + dp(TV_SUBSCRIBE_LIST_GAP_DP)
        panel.measure(exactly(listWidth), exactly(wall.pageHeightPx - panelTop))
    }

    override fun onLayout(wall: TvNativeWallHost) {
        val il = infoLeft(wall)
        info.layout(il, heroTopPx, il + info.measuredWidth, heroTopPx + info.measuredHeight)
        val by = heroTopPx + cardHeightPx - buttons.measuredHeight
        // 按钮底下的名字画在这一排外面 (不占高); 触屏上这一排往下排到「剧集」那行的顶, 名字落在它里面才点得着 (点名字同点按钮)
        val labelsBelow = if (style.touch) dp(TV_SUBSCRIBE_HEADER_TOP_GAP_DP) else 0
        buttons.layout(il, by, il + buttons.measuredWidth, by + buttons.measuredHeight + labelsBelow)
        val hy = headerTop()
        header.layout(wall.cardsStartPx, hy, wall.cardsStartPx + header.measuredWidth, hy + header.measuredHeight)
        val listLeft = wall.cardsStartPx - insetPx
        val panelTop = hy + header.measuredHeight + dp(TV_SUBSCRIBE_LIST_GAP_DP)
        panel.layout(listLeft, panelTop, listLeft + panel.measuredWidth, panelTop + panel.measuredHeight)
    }

    override fun onFrame(wall: TvNativeWallHost) {
        val p = wall.heroShown
        for (view in listOf(info, buttons, header, panel)) view.alpha = p
        val focusable = wall.heroActive
        setFocusable(focusable)
        if (!focusable && p <= 0f) {
            panel.visibility = View.INVISIBLE
            buttons.visibility = View.INVISIBLE
        }
        // 退出 hero 态时焦点还在按钮或列表里: 回到那张卡 (逐帧都会走到这里, 只送一次)
        if (!focusable && hasFocus && !returnPosted) {
            returnPosted = true
            panel.post {
                returnPosted = false
                if (hasFocus) wall.focusCurrentCard()
            }
        }
    }

    /** 焦点在按钮或列表里 */
    internal val hasFocus: Boolean get() = panel.hasFocus() || buttons.hasFocus()

    /** 能不能聚焦: hero 态一开就能 (字还没淡入时也进得去), 看不见的视图拿不到焦点, 这时只靠透明度藏着. */
    private fun setFocusable(focusable: Boolean) {
        for (view in listOf<ViewGroup>(panel, buttons)) {
            if (focusable) view.visibility = View.VISIBLE
            val blocked = view.descendantFocusability == ViewGroup.FOCUS_BLOCK_DESCENDANTS
            if (focusable == blocked) {
                view.descendantFocusability = if (focusable) ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
        }
    }

    // 进 hero 态: 焦点直接到「播放」(hero 那张是网格页的海报, 不落焦点; 换番在列表里按左右). 退出时焦点在按钮或列表里: 回到换到的那张卡
    override fun onHeroActiveChanged(wall: TvNativeWallHost, active: Boolean) {
        when {
            active -> panel.post { focusButtons(first = true, instant = true) }
            hasFocus -> wall.focusCurrentCard()
        }
    }

    override fun onKey(wall: TvNativeWallHost, focused: View, keyCode: Int): Boolean =
        if (tvNativeIsInside(focused, buttons)) buttons.moveFocus(focused, keyCode) else panel.moveFocus(focused, keyCode)

    // hero 态里焦点万一落回了卡上 (别处送回来的): 上下与确定都送到按钮
    override fun onHeroVerticalKey(wall: TvNativeWallHost, down: Boolean): Boolean {
        focusButtons()
        return true
    }

    override fun onHeroConfirm(wall: TvNativeWallHost): Boolean {
        focusButtons()
        return true
    }

    private fun exactly(px: Int) = MeasureSpec.makeMeasureSpec(px.coerceAtLeast(0), MeasureSpec.EXACTLY)
}

/** hero 那张卡到右边信息的距离 (dp) */
private const val TV_SUBSCRIBE_INFO_GAP_DP = 32

/** 番名到它底下那一行、其余各行之间 (dp) */
private const val TV_SUBSCRIBE_INFO_FIRST_GAP_DP = 10
private const val TV_SUBSCRIBE_INFO_LINE_GAP_DP = 4

/** 信息与按钮之间至少留这么多 (dp) */
private const val TV_SUBSCRIBE_INFO_BUTTONS_GAP_DP = 8

/** 封面底边到「剧集」那行 (dp): 中间是按钮底下的字 (播放那颗的小字、只有图标的那颗聚焦时的名字) */
private const val TV_SUBSCRIBE_HEADER_TOP_GAP_DP = 40

/** 「剧集」那行到列表 (dp) */
private const val TV_SUBSCRIBE_LIST_GAP_DP = 8

/** 焦点不在列表里时「剧集」的不透明度 */
private const val TV_SUBSCRIBE_HEADER_IDLE_ALPHA = 0.5f

/** 「订的」「偏好」与后面的字之间 */
private const val TV_SUBSCRIBE_LABEL_GAP = "  "
