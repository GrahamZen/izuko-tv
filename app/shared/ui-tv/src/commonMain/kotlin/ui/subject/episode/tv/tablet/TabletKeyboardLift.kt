/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import me.him188.ani.app.ui.foundation.LocalPlatform
import me.him188.ani.utils.platform.isAndroid

/**
 * 在画面底下那一排里打字 (发弹幕) 时, 把那一排连同底下的暗角抬到键盘上方: 安卓的窗口不随键盘调整 (清单里的 `adjustNothing`),
 * 不抬的话输入框整个在键盘后面。iOS 上系统会把界面往上推, 电脑没有软键盘, 都不抬。
 *
 * [container] 挂在放控制层的那个框上 (量它的下沿), [lifted] 挂在要抬的东西上。
 */
@Stable
internal class TabletKeyboardLift(private val lift: (contentBottom: Int) -> Int) {
    private var bottom by mutableIntStateOf(0)

    val container: Modifier = Modifier.onGloballyPositioned { bottom = (it.positionInWindow().y + it.size.height).toInt() }

    /** 在布局时读, 跟着键盘的动画走, 不重组 */
    val lifted: Modifier = Modifier.offset { IntOffset(0, -lift(bottom)) }
}

/** [typing] 为真才抬: 别处 (右边的评论、弹窗) 弹键盘时画面上的控制不动。 */
@Composable
internal fun rememberTabletKeyboardLift(typing: Boolean): TabletKeyboardLift {
    val active by rememberUpdatedState(typing && LocalPlatform.current.isAndroid())
    val ime by rememberUpdatedState(WindowInsets.ime)
    val density by rememberUpdatedState(LocalDensity.current)
    val window by rememberUpdatedState(LocalWindowInfo.current)
    return remember {
        TabletKeyboardLift { contentBottom ->
            if (active) tabletKeyboardLiftOf(ime.getBottom(density), window.containerSize.height, contentBottom) else 0
        }
    }
}

/**
 * 高 [windowHeight] 的窗口里弹着高 [keyboardHeight] 的键盘 (没弹为 0) 时, 下沿在 [contentBottom] 的那一块要抬多少才整个露出来
 * (下沿本来就在键盘上方的不抬)。单位都是像素。
 */
internal fun tabletKeyboardLiftOf(keyboardHeight: Int, windowHeight: Int, contentBottom: Int): Int =
    if (keyboardHeight <= 0) 0 else (contentBottom - (windowHeight - keyboardHeight)).coerceAtLeast(0)
