/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.animation

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt

/**
 * iOS 的页面转场, 照系统导航的推入 / 返回: 进页时新页从右边整页滑进来盖住旧页, 旧页同时往左挪 [CUPERTINO_NAV_PARALLAX] 页宽 (视差);
 * 返回反过来, 上面那页往右整页滑出, 下面那页从左边那一截挪回原位。上下两页都不变透明。
 *
 * 返回是匀速的: 右滑返回 (左边缘的系统手势与整页右滑) 时页面导航按手指拖过的比例推这段动画, 匀速时上面那页的左缘正好在手指下面;
 * 松手后照同样的速度走完剩下的。进页先快后慢 (同 iOS 的推入)。
 *
 * iOS 还给下面那页压一层暗、给上面那页左缘一道阴影, 这里没有: 进出动画只能位移与改透明度, 下面那页一变透明透出的是窗口底色
 * (浅色主题下是发白, 不是变暗)。
 */
fun NavigationMotionScheme.Companion.calculateCupertino(): NavigationMotionScheme {
    val push = tween<IntOffset>(CUPERTINO_NAV_PUSH_MILLIS, easing = CupertinoPushEasing)
    val pop = tween<IntOffset>(CUPERTINO_NAV_POP_MILLIS, easing = LinearEasing)
    return NavigationMotionScheme(
        enterTransition = slideInHorizontally(push) { it },
        exitTransition = slideOutHorizontally(push) { -(it * CUPERTINO_NAV_PARALLAX).roundToInt() },
        popEnterTransition = slideInHorizontally(pop) { -(it * CUPERTINO_NAV_PARALLAX).roundToInt() },
        popExitTransition = slideOutHorizontally(pop) { it },
    )
}

/** 下面那页跟着挪页宽的这么多 (iOS 系统导航约三成)。 */
internal const val CUPERTINO_NAV_PARALLAX = 0.3f

/** 进页的时长与缓动: 先快后慢, 收尾很柔 (接近 iOS 推入用的临界阻尼弹簧)。 */
private const val CUPERTINO_NAV_PUSH_MILLIS = 380
private val CupertinoPushEasing = CubicBezierEasing(0.2f, 0.9f, 0.25f, 1f)

/** 点返回键时整段返回的时长 (右滑松手后按剩下的比例走)。 */
private const val CUPERTINO_NAV_POP_MILLIS = 300
