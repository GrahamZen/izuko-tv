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
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/*
 * 面板里的翻页圆点: 逐部查看弹窗与「暂时没有版本」的版本列表面板底部正中那一排 ([TvNativePagerDotsView])、简介弹窗底部正中那一排
 * (Compose 的 TvPagerDotsRow). 尺寸、排法、画法照通用的那一份 (TvPagerDots.kt: [TvPagerDotsDefaults]、[tvPagerDotsLayout]、[drawTvPagerDots]),
 * 这里加面板要的: 已保存的几部用主题色、部数多于 [TvPanelPagerDotsDefaults.COUNTER_ABOVE] 时右边接一个「12 / 34」([tvPagerDotsCounter])、
 * 触屏上点哪个点换到哪一部 ([tvPagerDotAt]).
 */

/**
 * 翻页圆点那一排的样子 ([TvNativePagerDotsView]): 尺寸 [geometry]; 当前的 [fg]、别的 [fg] 乘 [inactiveAlpha], 标了的 [marked] (主题色, 不压淡);
 * 右边接的「第几 / 共几」字号 [counterSizePx]、颜色 [counterColor]、与圆点隔 [counterGapPx]. [touch]: 触屏上点得着, 高至少 [touchHeightPx].
 */
@Immutable
internal data class TvNativePagerDotsStyle(
    val geometry: TvPagerDotsGeometry,
    val fg: Int,
    val marked: Int,
    val inactiveAlpha: Float,
    val counterSizePx: Float,
    val counterColor: Int,
    val counterGapPx: Int,
    val touchHeightPx: Int,
    val touch: Boolean,
)

/** 弹窗面板里翻页圆点的样子 (配色照面板 [panel]) */
internal fun tvNativePagerDotsStyle(density: Density, panel: TvNativePanelStyle): TvNativePagerDotsStyle = with(density) {
    TvNativePagerDotsStyle(
        geometry = TvPagerDotsGeometry.of(density),
        fg = panel.onSurface,
        marked = panel.primary,
        inactiveAlpha = TvPagerDotsDefaults.INACTIVE_ALPHA,
        counterSizePx = TvPanelPagerDotsDefaults.CounterSize.toPx(),
        counterColor = tvNativeWithAlpha(panel.onSurface, TvPanelPagerDotsDefaults.COUNTER_ALPHA),
        counterGapPx = TvPanelPagerDotsDefaults.CounterGap.roundToPx(),
        touchHeightPx = TvPanelPagerDotsDefaults.TouchHeight.roundToPx(),
        touch = panel.touch,
    )
}

/**
 * 面板底部正中那一排翻页圆点 (原生; 数据见 [TvPagerDots], 样子见 [TvNativePagerDotsStyle]): 只是指示, 遥控器上不能聚焦 (换部靠各行左右到头,
 * 见 [TvNativeEdgeStepView]). 多于 [TvPanelPagerDotsDefaults.COUNTER_ABOVE] 部时右边接「第几 / 共几」([tvPagerDotsCounter]). 宽照画得出的最多个数
 * (与最长的那句「第几 / 共几」) 定, 换部不变宽, 整排在自己的宽里居中; 宿主给的宽 (AT_MOST) 放不下时少画几个 (只画当前附近的, 见 [tvPagerDotsFit]). 读屏的描述是「第几 / 共几」. 触屏上点别的点报 [onPage] (第几个).
 * 少于 2 个时不占地方 (宿主不给).
 */
@SuppressLint("ViewConstructor")
internal class TvNativePagerDotsView(context: Context, private var style: TvNativePagerDotsStyle) : View(context) {
    var dots: TvPagerDots? = null
        private set

    var onPage: ((id: String, index: Int) -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var laid: List<TvPagerDot> = emptyList()
    private var counter: String? = null

    /** 宿主给的宽里至多画几个 (见 [fitShown]); 不限时为样式里的 [TvPagerDotsGeometry.maxShown] */
    private var fitted: Int = Int.MAX_VALUE

    /** 此刻用的尺寸: 样式的, 至多画的个数按宿主给的宽收紧 */
    private val geometry: TvPagerDotsGeometry
        get() = style.geometry.let { if (fitted < it.maxShown) it.copy(maxShown = fitted) else it }

    init {
        isFocusable = false
        applyStyle()
    }

    private fun applyStyle() {
        isClickable = style.touch
        textPaint.textSize = style.counterSizePx
        textPaint.color = style.counterColor
    }

    fun bind(dots: TvPagerDots, style: TvNativePagerDotsStyle) {
        val resize = this.style != style || this.dots?.count != dots.count
        if (this.style != style) {
            this.style = style
            applyStyle()
        }
        this.dots = dots
        laid = tvPagerDotsLayout(dots.count, dots.current, geometry)
        counter = tvPagerDotsCounter(dots.count, dots.current)
        contentDescription = "${dots.current + 1} / ${dots.count}"
        if (resize) requestLayout()
        invalidate()
    }

    /** 「第几 / 共几」留多宽: 照最长的那句 (共几 / 共几), 换部不变宽 */
    private fun counterWidth(): Float {
        val count = dots?.count ?: return 0f
        if (tvPagerDotsCounter(count, count - 1) == null) return 0f
        return style.counterGapPx + textPaint.measureText("$count / $count")
    }

    private fun contentWidth(): Float = geometry.width(dots?.count ?: 0) + counterWidth()

    /** [available] 宽里至多画得下几个圆点 (连同右边那句, 见 [tvPagerDotsFit]) */
    private fun fitShown(available: Int): Int = tvPagerDotsFit(available.toFloat(), counterWidth(), style.geometry)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = style
        val limit = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.AT_MOST) MeasureSpec.getSize(widthMeasureSpec) else null
        val shown = limit?.let { fitShown(it) } ?: Int.MAX_VALUE
        if (shown != fitted) {
            fitted = shown
            dots?.let { laid = tvPagerDotsLayout(it.count, it.current, geometry) }
        }
        val textHeight = ceil(textPaint.fontMetrics.let { it.descent - it.ascent }).toInt()
        val height = max(s.geometry.dot.toInt(), if (counter != null) textHeight else 0).let { if (s.touch) max(it, s.touchHeightPx) else it }
        setMeasuredDimension(resolveSize(ceil(contentWidth()).toInt(), widthMeasureSpec), height)
    }

    /** 整排 (圆点与右边那句) 的左边 (在自己的宽里居中) */
    private fun dotsLeft() = (width - contentWidth()) / 2f

    override fun onDraw(canvas: Canvas) {
        val d = dots ?: return
        if (laid.isEmpty()) return
        val s = style
        val left = dotsLeft()
        val centerY = height / 2f
        canvas.drawTvPagerDots(laid, left, centerY, paint, rect) { dot ->
            when {
                dot.index in d.marked -> s.marked
                dot.current -> s.fg
                else -> tvNativeWithAlpha(s.fg, s.inactiveAlpha)
            }
        }
        val text = counter ?: return
        val metrics = textPaint.fontMetrics
        val baseline = centerY - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(text, left + geometry.width(d.count) + s.counterGapPx, baseline, textPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val d = dots
        if (!style.touch || d == null) return false
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            // 点了别的那个: 跳过去 (点当前那个不做事)
            val index = tvPagerDotAt(laid, event.x - dotsLeft())
            if (index != null && index != d.current) onPage?.invoke(d.id, index)
        }
        return true
    }

    override fun hasOverlappingRendering(): Boolean = false
}
