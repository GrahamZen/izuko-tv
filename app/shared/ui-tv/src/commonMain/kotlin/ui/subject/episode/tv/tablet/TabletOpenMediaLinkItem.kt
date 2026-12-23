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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalUriHandler
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.cache_details_open_link
import me.him188.ani.datasources.api.Media
import org.jetbrains.compose.resources.stringResource

/** 这条资源在数据源上的网页链接 (只认 http(s)); 没有为 null */
internal val Media.webLink: String?
    get() = originalUrl.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }

/** 长按一条资源的菜单里的「打开链接」: 打开它在数据源上的网页; 没有链接 ([webLink] 为 null) 就不出这一项. */
@Composable
internal fun TabletOpenMediaLinkItem(media: Media, onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    val link = media.webLink ?: return
    DropdownMenuItem(
        text = { Text(stringResource(Lang.cache_details_open_link)) },
        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null) },
        onClick = {
            onDismiss()
            uriHandler.openUri(link)
        },
    )
}
