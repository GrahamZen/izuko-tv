/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.rating

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag

/**
 * 手机 / 平板改评分弹窗的星星行 (一排 [count] 颗等宽的星, 见 TenRatingStars) 按住横着滑改分: 横着动过触摸滑动阈值起分数跟着手指走
 * (手指下是第几颗就是几分, 滑出两头停在 1 分 / [count] 分), 松手停在那里. 点一下由各颗星自己的点击处理, 滑起来之后那次点击跟着取消
 * (这里吃掉了移动); 竖着滑不算, 交给外面上下滚.
 */
@Composable
internal fun Modifier.ratingStarsDrag(count: Int, enabled: Boolean, onScoreChange: (Int) -> Unit): Modifier {
    val currentOnScoreChange by rememberUpdatedState(onScoreChange)
    return testTag(RATING_STARS_TEST_TAG).pointerInput(count, enabled) {
        if (!enabled) return@pointerInput
        fun scoreAt(x: Float): Int =
            if (size.width <= 0) 1 else (x / size.width * count).toInt().plus(1).coerceIn(1, count)
        detectHorizontalDragGestures(
            onDragStart = { currentOnScoreChange(scoreAt(it.x)) },
        ) { change, _ ->
            change.consume()
            currentOnScoreChange(scoreAt(change.position.x))
        }
    }
}

/** 星星行的测试标签. */
internal const val RATING_STARS_TEST_TAG = "ratingStars"
