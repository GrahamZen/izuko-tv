/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/** 手机与平板投屏时的下载页 (页面导航里的 `NavRoutes.TvSubjectCaches`) 的内容: 实现在 ui-tv, 由装触屏界面的地方提供; 没装时为 null. */
fun interface TouchTvDownloadsPage {
    @Composable
    fun Content(subjectId: Int, windowInsets: WindowInsets, navigationIcon: @Composable () -> Unit, modifier: Modifier)
}

val LocalTouchTvDownloadsPage: ProvidableCompositionLocal<TouchTvDownloadsPage?> = staticCompositionLocalOf { null }
