/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset

/**
 * 触屏面板 (AniCenteredPanelDialog) 里翻页: 往里翻时新的一页从右边推进来, 退回时从左边回来 (同 iOS 面板里的导航). 哪边算往里看 [depthOf] 的大小.
 * 两页都没有底色、长短不一: 离开的那一页让出一截的同时很快淡掉 (新页短时盖不住旧页的下半截, 不淡就停在那里到动画完),
 * 退回时回来的那一页稍晚淡入, 不与退出去的那页叠着.
 */
@Composable
internal fun <T> TouchPanelPages(
    current: T,
    depthOf: (T) -> Int,
    modifier: Modifier = Modifier,
    page: @Composable (T) -> Unit,
) {
    AnimatedContent(
        targetState = current,
        modifier = modifier,
        transitionSpec = {
            val forward = depthOf(targetState) >= depthOf(initialState)
            val slide = tween<IntOffset>(TOUCH_PANEL_PUSH_MILLIS, easing = FastOutSlowInEasing)
            val enter = slideInHorizontally(slide) { width -> if (forward) width else -width / 3 } +
                fadeIn(tween(TOUCH_PANEL_FADE_MILLIS, delayMillis = if (forward) 0 else TOUCH_PANEL_FADE_MILLIS / 2))
            val exit = slideOutHorizontally(slide) { width -> if (forward) -width / 3 else width } +
                fadeOut(tween(TOUCH_PANEL_FADE_MILLIS))
            (enter togetherWith exit) using SizeTransform(clip = true)
        },
        label = "touchPanelPages",
    ) { page(it) }
}

/** 推进的时长, 与离开那一页淡掉的时长 (毫秒) */
private const val TOUCH_PANEL_PUSH_MILLIS = 280
private const val TOUCH_PANEL_FADE_MILLIS = 150
