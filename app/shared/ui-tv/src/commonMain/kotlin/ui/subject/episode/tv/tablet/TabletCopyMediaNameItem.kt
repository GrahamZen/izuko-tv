/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboard
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.foundation.setClipEntryText
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.comment_copied
import me.him188.ani.app.ui.lang.touch_source_copy_name
import me.him188.ani.datasources.api.Media
import org.jetbrains.compose.resources.stringResource

/** 长按一条资源的菜单里的「复制资源名」: 列表里的一条长按是出菜单, 名字不能划选, 在这里整个复制. */
@Composable
internal fun TabletCopyMediaNameItem(media: Media, onDismiss: () -> Unit) {
    val clipboard = LocalClipboard.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val copied = stringResource(Lang.comment_copied)
    DropdownMenuItem(
        text = { Text(stringResource(Lang.touch_source_copy_name)) },
        leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
        onClick = {
            onDismiss()
            scope.launch {
                clipboard.setClipEntryText(media.originalTitle)
                toaster.toast(copied)
            }
        },
    )
}
