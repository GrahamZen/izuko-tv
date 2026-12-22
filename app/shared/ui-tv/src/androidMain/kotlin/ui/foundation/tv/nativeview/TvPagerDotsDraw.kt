/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

/** 在 ([left], 竖直中线 [centerY]) 起画 [dots] (见 [tvPagerDotsLayout]), 每个的颜色照 [colorOf] */
internal fun Canvas.drawTvPagerDots(dots: List<TvPagerDot>, left: Float, centerY: Float, paint: Paint, rect: RectF, colorOf: (TvPagerDot) -> Int) {
    for (dot in dots) {
        paint.color = colorOf(dot)
        rect.set(left + dot.x, centerY - dot.height / 2f, left + dot.x + dot.width, centerY + dot.height / 2f)
        drawRoundRect(rect, dot.height / 2f, dot.height / 2f, paint)
    }
}
