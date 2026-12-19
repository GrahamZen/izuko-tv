/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.AnimationUtils
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min

/**
 * 不定式的转圈 (同 Compose 的 CircularProgressIndicator 不带进度的那种): 一段弧边转边伸缩, 圆头描边 [strokePx] 宽、颜色 [color].
 * 大小照父视图量给它的尺寸 (画在居中的正方形里). 挂在窗口上、看得见时才转, 拿掉或藏起来就停.
 */
internal class TvNativeSpinnerView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val oval = RectF()
    private var animator: ValueAnimator? = null
    private var elapsedMillis = 0L
    private var startedAt = 0L

    var color: Int = 0
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var strokePx: Float = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateRunning()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        updateRunning()
    }

    private fun updateRunning() {
        val run = isAttachedToWindow && isShown
        if (run && animator == null) {
            startedAt = AnimationUtils.currentAnimationTimeMillis() - elapsedMillis
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = TV_NATIVE_SPINNER_CYCLE_MILLIS
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    elapsedMillis = AnimationUtils.currentAnimationTimeMillis() - startedAt
                    invalidate()
                }
                start()
            }
        } else if (!run) {
            stop()
        }
    }

    private fun stop() {
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        if (size <= 0f || strokePx <= 0f) return
        val inset = strokePx / 2f
        val left = (width - size) / 2f
        val top = (height - size) / 2f
        oval.set(left + inset, top + inset, left + size - inset, top + size - inset)
        paint.color = color
        paint.strokeWidth = strokePx
        // 整个转一圈 TV_NATIVE_SPINNER_ROTATION_MILLIS; 弧长在一个周期里从短到长再到短, 起点跟着往前追 (看着是一段弧一伸一缩地转)
        val t = elapsedMillis.toFloat()
        val phase = (t % TV_NATIVE_SPINNER_CYCLE_MILLIS) / TV_NATIVE_SPINNER_CYCLE_MILLIS
        val grow = (1f - cos(phase * 2f * PI.toFloat())) / 2f
        val sweep = TV_NATIVE_SPINNER_MIN_SWEEP + (TV_NATIVE_SPINNER_MAX_SWEEP - TV_NATIVE_SPINNER_MIN_SWEEP) * grow
        val start = (t / TV_NATIVE_SPINNER_ROTATION_MILLIS * 360f + phase * 360f) % 360f - 90f
        canvas.drawArc(oval, start, sweep, false, paint)
    }
}

/** 弧一伸一缩一个周期多长. */
private const val TV_NATIVE_SPINNER_CYCLE_MILLIS = 1333L

/** 整个转一圈多长. */
private const val TV_NATIVE_SPINNER_ROTATION_MILLIS = 2000f

/** 弧最短、最长多少度. */
private const val TV_NATIVE_SPINNER_MIN_SWEEP = 20f
private const val TV_NATIVE_SPINNER_MAX_SWEEP = 270f
