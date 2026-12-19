/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler

/** 电脑上没有内嵌的网页视图: 电视的 Web 控制台交给系统浏览器打开, 这里留空. */
@Composable
internal actual fun TvWebConsoleView(url: String, controller: TvWebConsoleController, modifier: Modifier) {
    val uriHandler = LocalUriHandler.current
    LaunchedEffect(url) { runCatching { uriHandler.openUri(url) } }
    Box(modifier)
}
