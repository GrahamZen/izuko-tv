/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import kotlin.math.roundToInt

/**
 * 手机上放不下时能左右拖的标签行 ([touchPhoneTabRowScroll]) 跟着选中的那一个走: 选中换了 (点了别的标签、海报墙左右滑换了分类、
 * 进页时恢复上次的) 就把它滚到行的正中, 两端夹住 (同新番时间表的日期行)。进页那一下直接到位, 之后的换选中滑过去。
 * 用户自己把行拖开的不管, 下次换选中时才带回来。
 */
@Stable
class TouchPhoneTabRowFollow {
    internal val scroll = ScrollState(0)

    /** 标签行的可见区 (滚动容器本身), [touchPhoneTabRowScroll] 写 */
    internal var viewport by mutableStateOf<LayoutCoordinates?>(null)
}

@Composable
fun rememberTouchPhoneTabRowFollow(): TouchPhoneTabRowFollow = remember { TouchPhoneTabRowFollow() }

/** 标签行里的一个标签: [isSelected] 变成 true 时把自己滚到行的正中 (见 [TouchPhoneTabRowFollow])。只在手机上。 */
@Composable
fun Modifier.touchPhoneTabFollow(follow: TouchPhoneTabRowFollow, isSelected: () -> Boolean): Modifier {
    if (!isTouchPhone()) return this
    return followSelectedTab(follow, isSelected)
}

@Composable
internal fun Modifier.followSelectedTab(follow: TouchPhoneTabRowFollow, isSelected: () -> Boolean): Modifier {
    val currentSelected by rememberUpdatedState(isSelected)
    var placed by remember { mutableStateOf<LayoutCoordinates?>(null) }
    LaunchedEffect(follow) {
        var initial = true
        // 分类按位置复用，排序之后同一位置对应的选择条件会改变。首次定位等标签和容器均已摆放。
        snapshotFlow {
            if (placed == null || follow.viewport == null) null else currentSelected()
        }.filterNotNull().collectLatest { selected ->
            val first = initial
            initial = false
            if (!selected) return@collectLatest
            // 换选中的这一帧标签行可能还没排好 (进页、计数变宽), 等一帧再量
            withFrameNanos { }
            val tab = placed ?: return@collectLatest
            val viewport = follow.viewport ?: return@collectLatest
            if (!tab.isAttached || !viewport.isAttached) return@collectLatest
            val center = viewport.localPositionOf(tab, Offset(tab.size.width / 2f, 0f)).x
            val target = (follow.scroll.value + center - viewport.size.width / 2f).roundToInt()
            if (first) follow.scroll.scrollTo(target) else follow.scroll.animateScrollTo(target)
        }
    }
    return onPlaced { placed = it }
}
