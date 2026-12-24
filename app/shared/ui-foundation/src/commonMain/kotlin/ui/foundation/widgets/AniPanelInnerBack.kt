/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import me.him188.ani.app.ui.foundation.navigation.BackHandlerWithGesture
import me.him188.ani.app.ui.foundation.navigation.LocalPlatformBackGesture
import me.him188.ani.app.ui.foundation.navigation.rememberContentSwipeBack

/**
 * 面板弹窗 ([AniCenteredPanelDialog]) 里往里翻了一页 (画着「←」的那种) 时的返回: 返回键与平台的返回手势都先执行 [onBack], 不关整个面板。
 * iOS 上除了左边缘, 面板里任意一处往右拖也算 (同页面导航, 见 [rememberContentSwipeBack]); 面板停在第一页时不接, 往右拖什么都不做。
 * 写在面板的内容里; 面板外面用时同 [BackHandlerWithGesture]。
 */
@Composable
fun AniPanelInnerBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    BackHandlerWithGesture(enabled, onBack)
    val pages = LocalAniPanelInnerPages.current ?: return
    if (enabled) DisposableEffect(pages) {
        pages.depth.intValue++
        onDispose { pages.depth.intValue-- }
    }
}

/** 一个面板弹窗里此刻往里翻了几层 ([AniPanelInnerBackHandler] 登记) */
@Stable
internal class AniPanelInnerPages {
    val depth = mutableIntStateOf(0)

    /** 挂在面板内容外面: 往里翻了时整个面板右滑返回 (只在平台的返回手势走 Compose 的平台, 同页面导航) */
    @Composable
    fun swipeBack(): Modifier =
        if (LocalPlatformBackGesture.current == null) Modifier else rememberContentSwipeBack { depth.intValue > 0 }
}

@Composable
internal fun rememberAniPanelInnerPages(): AniPanelInnerPages = remember { AniPanelInnerPages() }

internal val LocalAniPanelInnerPages = staticCompositionLocalOf<AniPanelInnerPages?> { null }
