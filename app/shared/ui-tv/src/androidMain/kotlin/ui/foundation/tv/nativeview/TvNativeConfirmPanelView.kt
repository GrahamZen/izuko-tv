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
import android.view.KeyEvent
import android.view.View
import androidx.compose.runtime.Immutable

/**
 * 确认框的尺寸 (px) 与字, 在 [rememberTvNativeDialogStyle] 里随弹窗的样子一起算好. 几句说明是淡字 [line], 照全写; 内容左右内边距 [paddingHPx],
 * 底下 [paddingBottomPx]. 标题行与第一句隔 [titleGapPx], 各样之间 [gapPx]; 勾选那一块上面再多 [checksTopPx], 勾选之间隔 [checkGapPx].
 */
@Immutable
internal data class TvNativeConfirmStyle(
    val line: TvNativeTextStyle,
    val paddingHPx: Int,
    val paddingBottomPx: Int,
    val titleGapPx: Int,
    val gapPx: Int,
    val checksTopPx: Int,
    val checkGapPx: Int,
)

/**
 * 确认框 (原生, 挂在 Compose 弹窗里; 取消订阅、删除下载这类确认用它): 自上而下是标题行 ([TvNativeDialogHeaderView], 在内容顶上, 同别的原生弹窗)、
 * 几句淡字、几个勾选 ([TvNativeCheckView], 一个一行) 与它们下面一句、一排靠右的按钮 ([TvNativeButtonGroupView]). 标题靠左, 几句、勾选比标题缩进一截,
 * 按钮那一排的右缘与它们的右缘齐. 高随内容.
 * 按键见 [tvNativeConfirmMove]: 勾选上下走, 按钮左右走, 到头不动; 勾选在按钮上面, 最后一个勾选按下到最右那颗, 跟按钮之间要新按下. 落点、确定键 (抬起才算)、
 * 停放与盖住见 [TvNativeDialogBodyView]. 按勾选报 [TvNativeDialogListener.onClick], 宿主改了勾再交新内容. 持焦的那颗没了时落第一颗按钮.
 * 触屏上不拿焦点、点了就做; 字都在 TextView 里, 勾没勾写进 Checkable (控制台读屏认它们).
 */
@SuppressLint("ViewConstructor")
internal class TvNativeConfirmPanelView(context: Context, private var style: TvNativeDialogStyle) : TvNativeDialogBodyView(context) {
    private val header = TvNativeDialogHeaderView(context, style)
    private val lines = ArrayList<TvNativeTextView>()

    /** 几句说明下面错误色的几句 ([TvNativeConfirmPanelContent.warnings]: 会删掉什么) */
    private val warnings = ArrayList<TvNativeTextView>()
    private val checks = ArrayList<TvNativeCheckView>()
    private val note = tvNativeText(context, style.confirm.line, maxLines = Int.MAX_VALUE)
    private val buttons = TvNativeButtonGroupView(context, style.button)

    private var content: TvNativeConfirmPanelContent? = null

    override val touch: Boolean get() = style.panel.touch

    init {
        addView(header)
        addView(note)
        addView(buttons)
        note.visibility = GONE
        buttons.visibility = GONE
        buttons.onClickId = { id -> listener?.onClick(id) }
    }

    fun applyStyle(style: TvNativeDialogStyle) {
        if (this.style == style) return
        this.style = style
        style.confirm.line.applyTo(note)
        for (line in lines) style.confirm.line.applyTo(line)
        for (line in warnings) style.alert.applyTo(line)
        content?.let { c ->
            header.bind(c.header, style)
            c.checks.forEachIndexed { i, check -> checks.getOrNull(i)?.bind(check, style.check) }
            buttons.bindButtons(c.buttons, style.button)
        }
        requestLayout()
    }

    /** 新内容. 见类注释. 宿主每次重组都交一份, 没变的不重新绑定. */
    fun submit(c: TvNativeConfirmPanelContent) {
        val old = content
        if (old == c) {
            applyLanding(c.landing)
            return
        }
        val focusedId = idOf(findFocus())
        content = c
        // 持焦的那颗要拿掉: 先停在自己身上 (不然系统把焦点塞给随便哪个视图), 摆好落第一颗按钮
        val losing = focusedId != null && !hasIdIn(c, focusedId)
        if (losing) park()
        if (old?.header != c.header) header.bind(c.header, style)
        if (old == null || old.lines != c.lines) bindLines(c)
        if (old == null || old.warnings != c.warnings) bindWarnings(c)
        bindChecks(c)
        note.setTextIfChanged(c.note)
        note.visibility = if (c.note.isEmpty()) GONE else VISIBLE
        if (old?.buttons != c.buttons) buttons.bindButtons(c.buttons, style.button)
        buttons.visibility = if (c.buttons.isEmpty()) GONE else VISIBLE
        if (losing) {
            landLater(null, emptyList())
            resolveLanding()
        }
        applyLanding(c.landing)
        requestLayout()
    }

    /** 几句换成 [c] 的: 照下标复用字视图 */
    private fun bindLines(c: TvNativeConfirmPanelContent) {
        while (lines.size > c.lines.size) removeView(lines.removeAt(lines.lastIndex))
        while (lines.size < c.lines.size) {
            val view = tvNativeText(context, style.confirm.line, maxLines = Int.MAX_VALUE)
            lines += view
            addView(view)
        }
        c.lines.forEachIndexed { i, text -> lines[i].setTextIfChanged(text) }
    }

    /** 错误色那几句换成 [c] 的: 照下标复用字视图, 排在几句说明后面 */
    private fun bindWarnings(c: TvNativeConfirmPanelContent) {
        while (warnings.size > c.warnings.size) removeView(warnings.removeAt(warnings.lastIndex))
        while (warnings.size < c.warnings.size) {
            val view = tvNativeText(context, style.alert, maxLines = Int.MAX_VALUE)
            warnings += view
            addView(view)
        }
        c.warnings.forEachIndexed { i, text -> warnings[i].setTextIfChanged(text) }
    }

    /** 勾选换成 [c] 的: 照下标复用视图 (勾选换了勾时焦点留在原来那一个上) */
    private fun bindChecks(c: TvNativeConfirmPanelContent) {
        while (checks.size > c.checks.size) removeView(checks.removeAt(checks.lastIndex))
        while (checks.size < c.checks.size) {
            val view = TvNativeCheckView(context, style.check)
            view.setOnClickListener { view.check?.let { listener?.onClick(it.id) } }
            checks += view
            addView(view, indexOfChild(note))
        }
        c.checks.forEachIndexed { i, check -> checks[i].bind(check, style.check) }
    }

    // ---- 焦点 ----

    /** [c] 里有没有 id 为 [id] 的能聚焦的东西 */
    private fun hasIdIn(c: TvNativeConfirmPanelContent, id: String): Boolean = c.checks.any { it.id == id } || c.buttons.any { it.id == id }

    /** [view] (勾选、按钮) 的 id; 不是为 null */
    private fun idOf(view: View?): String? = when {
        view == null -> null
        view is TvNativeCheckView && view in checks -> view.check?.id
        buttons.indexOfButton(view) >= 0 -> (view as? TvNativeButtonView)?.spec?.id
        else -> null
    }

    /** id 为 [id] 的那个能聚焦的东西 (勾选、按钮); 没有为 null */
    private fun focusableOf(id: String): View? {
        checks.firstOrNull { it.check?.id == id }?.let { return it }
        return buttons.buttonOf(id)?.takeIf { buttons.visibility != GONE }
    }

    override fun hasId(id: String): Boolean = focusableOf(id) != null

    override fun focusId(id: String): TvNativeFocusAttempt {
        val view = focusableOf(id) ?: return TvNativeFocusAttempt.MISSING
        return if (view.requestFocus()) TvNativeFocusAttempt.FOCUSED else TvNativeFocusAttempt.MISSING
    }

    /** 默认落第一颗按钮, 没有按钮落第一个勾选 */
    override fun defaultTarget(): String? {
        val c = content ?: return null
        return c.buttons.firstOrNull()?.id ?: c.checks.firstOrNull()?.id
    }

    override fun focusEntry(): Boolean {
        if (touch) return false
        val id = defaultTarget() ?: return false
        return focusId(id) == TvNativeFocusAttempt.FOCUSED
    }

    override fun navigate(code: Int, held: Boolean) {
        val focused = findFocus()
        val checkIndex = checks.indexOf(focused)
        val from = when {
            checkIndex >= 0 -> TvNativeConfirmSpot.Check(checkIndex)
            buttons.indexOfButton(focused) >= 0 -> TvNativeConfirmSpot.Button(buttons.indexOfButton(focused))
            else -> {
                focusEntry()
                return
            }
        }
        val direction = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> TvNativeDirection.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> TvNativeDirection.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> TvNativeDirection.LEFT
            else -> TvNativeDirection.RIGHT
        }
        val shape = TvNativeConfirmShape(
            checks = checks.size,
            buttons = if (buttons.visibility == GONE) 0 else buttons.buttons.size,
        )
        when (val to = tvNativeConfirmMove(shape, from, direction, held)) {
            is TvNativeConfirmSpot.Check -> checks.getOrNull(to.index)?.requestFocus()
            is TvNativeConfirmSpot.Button -> buttons.buttons.getOrNull(to.index)?.requestFocus()
            null -> {}
        }
    }

    override fun longPressOf(view: View): (() -> Unit)? = null

    override fun onCoveredChanged(covered: Boolean) {
        header.covered = covered
        for (check in checks) check.covered = covered
        buttons.covered = covered
    }

    // ---- 布局 ----

    /** 竖着依次排的几样 (标题行之外), 照显示顺序 */
    private fun blocks(): List<View> = buildList {
        addAll(lines)
        addAll(warnings)
        addAll(checks)
        add(note)
        add(buttons)
    }.filter { it.visibility != GONE }

    /** [view] 上面隔多宽 ([first] = 标题行下面的第一样) */
    private fun gapAbove(view: View, first: Boolean): Int {
        val s = style.confirm
        val index = checks.indexOf(view)
        if (index > 0) return s.checkGapPx
        return (if (first) s.titleGapPx else s.gapPx) + if (index == 0) s.checksTopPx else 0
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = style.confirm
        val width = MeasureSpec.getSize(widthMeasureSpec)
        header.measure(tvNativeExactly(width), TV_NATIVE_UNSPECIFIED)
        val inner = (width - s.paddingHPx * 2).coerceAtLeast(0)
        var height = header.measuredHeight
        blocks().forEachIndexed { i, view ->
            when (view) {
                is TvNativeTextView -> {
                    view.forceLayout()
                    view.measureWithin(inner)
                }

                else -> view.measure(tvNativeAtMost(inner), TV_NATIVE_UNSPECIFIED)
            }
            height += gapAbove(view, first = i == 0) + view.measuredHeight
        }
        height += s.paddingBottomPx
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val s = style.confirm
        val width = r - l
        header.tvNativeLayoutAt(0, 0)
        var y = header.measuredHeight
        blocks().forEachIndexed { i, view ->
            y += gapAbove(view, first = i == 0)
            val x = if (view === buttons) width - s.paddingHPx - view.measuredWidth else s.paddingHPx
            view.tvNativeLayoutAt(x, y)
            y += view.measuredHeight
        }
    }

    // ---- 测试用 ----

    /** 此刻聚焦的东西的字 (勾选、按钮上的字); 停在自己身上或没有焦点为 null */
    internal fun focusedText(): String? = when (val focused = findFocus()) {
        is TvNativeCheckView -> focused.check?.label
        is TvNativeButtonView -> focused.text
        else -> null
    }

    /** 勾选, 照显示顺序 */
    internal val checksForTest: List<TvNativeCheckView> get() = checks

    /** 几句说明与勾选下面那一句上的字, 照显示顺序 */
    internal val linesForTest: List<String> get() = blocks().filterIsInstance<TvNativeTextView>().map { it.text.toString() }

    /** 按钮那一排 */
    internal val buttonsForTest: TvNativeButtonGroupView get() = buttons
}
