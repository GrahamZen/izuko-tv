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
import android.graphics.RectF
import android.text.Layout
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import kotlin.math.ceil
import kotlin.math.max

/**
 * 列表框的一项 (同订阅弹窗 Compose 画法的 TvSubscribeVersionRow 与节标题), 照建它时的 [kind] 画三种之一:
 * - [Kind.CHOICE] ([TvNativeListItem.Choice]): 左边名字 (半粗, 一行) 与底下一行淡的小字, 右边淡的标签; 聚焦铺实底 (触屏上不画),
 *   [TvNativeListItem.Choice.highlighted] 没聚焦也铺一层浅底, [TvNativeListItem.Choice.dim] 没聚焦时字压淡. 能聚焦 (窗口在触摸模式里也一样;
 *   触屏上不能聚焦、点了就做). [TvNativeListItem.Choice.aside] 的排成单行: 小字挪到标签左边、至多两行右对齐 (最宽占内容的
 *   [TV_NATIVE_CHOICE_ASIDE_MAX_FRACTION]), 名字占剩下的一行、放不下截断, 聚焦时跑马灯; 名字下面可以再有一行淡字 ([TvNativeListItem.Choice.under]),
 *   两行一起竖着居中.
 * - [Kind.SECTION] ([TvNativeListItem.Section]): 一节的标题, 淡字, 不能聚焦.
 * - [Kind.NOTE] ([TvNativeListItem.Empty]): 一句淡字 (至多两行), 不能聚焦.
 * 字都是字视图 (控制台读屏读得到).
 */
@SuppressLint("ViewConstructor")
internal class TvNativeChoiceRowView(context: Context, val kind: Kind, private var style: TvNativeChoiceRowStyle) : ViewGroup(context) {
    enum class Kind { CHOICE, SECTION, NOTE }

    var item: TvNativeListItem? = null
        private set

    private val label = tvNativeText(
        context,
        when (kind) {
            Kind.CHOICE -> style.label
            Kind.SECTION -> style.section
            Kind.NOTE -> style.note
        },
        maxLines = if (kind == Kind.NOTE) 2 else 1,
    )
    private val detail = tvNativeText(context, style.detail)

    /** 单行排法里名字下面那一行淡字 ([TvNativeListItem.Choice.under]) */
    private val under = tvNativeText(context, style.detail)
    private val tag = tvNativeText(context, style.tag)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    /** 窗口被叠在上面的小窗拿走了焦点 (长按开的详情): 聚焦的这一行不画实底, 铺一层浅底认得出是哪一行. */
    var covered: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            applyLook()
        }

    init {
        setWillNotDraw(false)
        addView(label)
        if (kind == Kind.CHOICE) {
            addView(detail)
            addView(under)
            addView(tag)
            isClickable = true
            isFocusable = !style.touch
            isFocusableInTouchMode = !style.touch
        } else {
            isFocusable = false
            isClickable = false
        }
    }

    /** 列表框认焦点所在的那一项按它 (绑定时记下的键) */
    val key: String? get() = item?.key

    fun bind(item: TvNativeListItem, style: TvNativeChoiceRowStyle) {
        if (this.style != style) {
            this.style = style
            when (kind) {
                Kind.CHOICE -> {
                    style.label.applyTo(label)
                    style.detail.applyTo(detail)
                    style.detail.applyTo(under)
                    style.tag.applyTo(tag)
                    isFocusable = !style.touch
                    isFocusableInTouchMode = !style.touch
                }

                Kind.SECTION -> style.section.applyTo(label)
                Kind.NOTE -> style.note.applyTo(label)
            }
        }
        this.item = item
        when (item) {
            is TvNativeListItem.Choice -> {
                label.setTextIfChanged(item.label)
                applyAside(item.aside)
                detail.setTextIfChanged(item.detail)
                detail.visibility = if (item.detail.isEmpty()) GONE else VISIBLE
                under.setTextIfChanged(item.under)
                under.visibility = if (item.under.isEmpty() || !item.aside) GONE else VISIBLE
                tag.setTextIfChanged(item.tag)
                tag.visibility = if (item.tag.isEmpty()) GONE else VISIBLE
                isLongClickable = item.longClickable
            }

            is TvNativeListItem.Section -> label.setTextIfChanged(item.label)
            is TvNativeListItem.Empty -> label.setTextIfChanged(item.text)
            // 勾选格、跳转格、胶囊行各有自己的视图, 不交到这里
            is TvNativeListItem.Check -> label.setTextIfChanged(item.label)
            is TvNativeListItem.Cell -> label.setTextIfChanged(item.label)
            is TvNativeListItem.Chips -> label.setTextIfChanged(item.label)
        }
        applyLook()
        requestLayout()
    }

    private val aside: Boolean get() = (item as? TvNativeListItem.Choice)?.aside == true

    /** 小字此刻是哪种排法 (null = 还没绑过) */
    private var asideApplied: Boolean? = null

    /** 单行排法与原来的排法换着用 (列表回收视图): 小字的行数、对齐、折法跟着换 */
    private fun applyAside(aside: Boolean) {
        if (asideApplied == aside) return
        asideApplied = aside
        detail.maxLines = if (aside) 2 else 1
        detail.gravity = Gravity.TOP or if (aside) Gravity.END else Gravity.START
        // 没写换行的折成长短差不多的两行 (同一句说明在右边一栏里)
        detail.breakStrategy = if (aside) Layout.BREAK_STRATEGY_BALANCED else Layout.BREAK_STRATEGY_HIGH_QUALITY
    }

    /** 单行排法的名字放不下时聚焦跑马灯 (同卡片的番名; 走马灯关着的样式、触屏上不滚), 别的截断 */
    private fun updateMarquee() {
        val run = aside && isFocused && !style.touch && style.marqueeRepeat != 0
        if (run) label.marqueeRepeatLimit = style.marqueeRepeat
        label.ellipsize = if (run) TextUtils.TruncateAt.MARQUEE else TextUtils.TruncateAt.END
        label.isSelected = run
    }

    private fun focusLook() = isFocused && !style.touch && !covered

    private fun applyLook() {
        val choice = item as? TvNativeListItem.Choice ?: return
        val s = style
        val focus = focusLook()
        val content = if (focus) s.focusFg else s.fg
        val alpha = if (choice.dim && !focus) s.dimAlpha else 1f
        label.setTextColor(tvNativeWithAlpha(content, alpha))
        detail.setTextColor(tvNativeWithAlpha(content, s.mutedAlpha * alpha))
        under.setTextColor(tvNativeWithAlpha(content, s.mutedAlpha * alpha))
        tag.setTextColor(tvNativeWithAlpha(content, s.mutedAlpha * alpha))
        updateMarquee()
        invalidate()
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        applyLook()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = style
        val width = MeasureSpec.getSize(widthMeasureSpec)
        // 字常在列表布局途中换 (差异更新时重新绑定): 每次都重新量
        label.forceLayout()
        when (kind) {
            Kind.CHOICE -> {
                detail.forceLayout()
                under.forceLayout()
                tag.forceLayout()
                var room = width - s.paddingHPx * 2
                if (tag.visibility != GONE) {
                    tag.measureWithin(room)
                    room -= tag.measuredWidth + s.gapPx
                }
                val shown = detail.visibility != GONE
                val text = if (aside) {
                    // 小字先占右边 (至多那么宽, 折成几行时收到最宽那一行), 名字占剩下的
                    if (shown) {
                        detail.measureAside((room * TV_NATIVE_CHOICE_ASIDE_MAX_FRACTION).toInt())
                        room -= detail.measuredWidth + s.gapPx
                    }
                    label.measureWithin(room.coerceAtLeast(0))
                    if (under.visibility != GONE) under.measureWithin(room.coerceAtLeast(0))
                    max(leftHeight(), if (shown) detail.measuredHeight else 0)
                } else {
                    label.measureWithin(room)
                    if (shown) detail.measureWithin(room)
                    label.measuredHeight + if (shown) detail.measuredHeight else 0
                }
                val height = max(s.minHeightPx, max(text, if (tag.visibility != GONE) tag.measuredHeight else 0) + s.paddingVPx * 2)
                setMeasuredDimension(width, height)
            }

            Kind.SECTION -> {
                label.measureWithin(width - s.sectionStartPx)
                setMeasuredDimension(width, s.sectionTopPx + label.measuredHeight + s.sectionBottomPx)
            }

            Kind.NOTE -> {
                label.measureWithin(width - s.notePaddingHPx * 2)
                setMeasuredDimension(width, label.measuredHeight + s.notePaddingVPx * 2)
            }
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val s = style
        val w = r - l
        val h = b - t
        when (kind) {
            Kind.CHOICE -> {
                if (tag.visibility != GONE) tag.tvNativeLayoutAt(w - s.paddingHPx - tag.measuredWidth, (h - tag.measuredHeight) / 2)
                if (aside) {
                    val top = (h - leftHeight()) / 2
                    label.tvNativeLayoutAt(s.paddingHPx, top)
                    if (under.visibility != GONE) under.tvNativeLayoutAt(s.paddingHPx, top + label.measuredHeight)
                    if (detail.visibility != GONE) {
                        val right = w - s.paddingHPx - if (tag.visibility != GONE) tag.measuredWidth + s.gapPx else 0
                        detail.tvNativeLayoutAt(right - detail.measuredWidth, (h - detail.measuredHeight) / 2)
                    }
                } else {
                    val text = label.measuredHeight + if (detail.visibility != GONE) detail.measuredHeight else 0
                    val top = (h - text) / 2
                    label.tvNativeLayoutAt(s.paddingHPx, top)
                    if (detail.visibility != GONE) detail.tvNativeLayoutAt(s.paddingHPx, top + label.measuredHeight)
                }
            }

            Kind.SECTION -> label.tvNativeLayoutAt(s.sectionStartPx, s.sectionTopPx)
            Kind.NOTE -> label.tvNativeLayoutAt(s.notePaddingHPx, s.notePaddingVPx)
        }
    }

    /** 单行排法左边那块的高: 名字, 有 [under] 时加它 */
    private fun leftHeight(): Int = label.measuredHeight + if (under.visibility != GONE) under.measuredHeight else 0

    override fun onDraw(canvas: Canvas) {
        val choice = item as? TvNativeListItem.Choice ?: return
        val s = style
        val bg = when {
            focusLook() -> s.focusBg
            choice.highlighted || (isFocused && covered) -> s.highlightBg
            else -> 0
        }
        canvas.drawTvNativePlate(rect, width, height, s.cornerPx, bg, paint)
        if (isPressed && s.touch) canvas.drawTvNativePlate(rect, width, height, s.cornerPx, s.pressedOverlay, paint)
    }

    override fun hasOverlappingRendering(): Boolean = false
}

/** 单行排法里右边那块小字最宽占一行内容 (除去标签) 的多少 */
internal const val TV_NATIVE_CHOICE_ASIDE_MAX_FRACTION = 0.45f

/**
 * 单行排法的小字: 最宽 [room]; 折成几行时宽度收到最宽那一行 (几行右对齐贴着右边, 左边空出来的让给名字). 按 AT_MOST 量折了行的字
 * 宽度总是 [room], 所以照排出来的各行再量一次.
 */
private fun TvNativeTextView.measureAside(room: Int) {
    measureWithin(room)
    val lines = layout ?: return
    if (lines.lineCount < 2) return
    val widest = (0 until lines.lineCount).maxOf { ceil(lines.getLineWidth(it)).toInt() } + totalPaddingLeft + totalPaddingRight + TV_NATIVE_ASIDE_SLACK_PX
    if (widest < measuredWidth) measure(tvNativeExactly(widest), TV_NATIVE_UNSPECIFIED)
}

/** 收窄时多给的宽 (px, 同 measureWithin): 量出来的行宽有时比排版要的少零点几像素 */
private const val TV_NATIVE_ASIDE_SLACK_PX = 2
