/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.schedule.grid

import androidx.compose.runtime.Composable
import me.him188.ani.app.ui.foundation.focus.TvFocusScope
import me.him188.ani.app.ui.foundation.tv.TvRailWallSelection
import me.him188.ani.app.ui.foundation.tv.nativeview.useComposeWalls

@Composable
internal actual fun rememberTvScheduleDateRow(selection: TvRailWallSelection<Int>, focus: TvFocusScope): TvScheduleDateRow =
    // 手机与调试开关画 Compose 海报墙 (见 useComposeWalls): 签栏挂不到原生网格页上, 用 Compose 那份
    if (useComposeWalls) rememberTvScheduleComposeDateRow(selection, focus) else rememberTvScheduleNativeDateRow(selection)
