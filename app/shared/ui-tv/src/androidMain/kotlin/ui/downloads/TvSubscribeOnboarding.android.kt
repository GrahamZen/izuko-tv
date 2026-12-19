/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.delay
import me.him188.ani.app.ui.whatsnew.DIALOG_ENTER_MILLIS
import me.him188.ani.app.ui.whatsnew.awaitPreDraw

@Composable
internal actual fun TvSubscribeOnboardingShownEffect(onShown: () -> Unit) {
    val view = LocalView.current
    LaunchedEffect(view) {
        view.awaitPreDraw()
        delay(DIALOG_ENTER_MILLIS)
        onShown()
    }
}
