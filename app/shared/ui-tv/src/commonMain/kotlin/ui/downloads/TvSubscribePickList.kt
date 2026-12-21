/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_DIVIDER_ALPHA

/** Compose 画法的弹窗里的分隔线 (两栏的框、引导修改页; 深浅同原生弹窗的分隔线) */
@Composable
internal fun TvPickDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier, color = LocalContentColor.current.copy(alpha = TV_NATIVE_DIVIDER_ALPHA))
}
