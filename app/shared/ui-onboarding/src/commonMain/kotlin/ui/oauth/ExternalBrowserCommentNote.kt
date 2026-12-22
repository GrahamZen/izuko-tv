/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.oauth

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.episode_comment_web_external_browser_note
import org.jetbrains.compose.resources.stringResource

/**
 * 「用系统浏览器登录」底下的一句: 触屏上发单集评论要 Bangumi 网站的登录, 系统浏览器里登的应用读不到 (浏览器的 cookie 归浏览器),
 * 用它登录的话发评论时还要在应用里再登录一次网站. 在应用内网页里登录则一次两样都有.
 */
@Composable
internal fun ExternalBrowserCommentNote(modifier: Modifier = Modifier) {
    Text(
        stringResource(Lang.episode_comment_web_external_browser_note),
        modifier.widthIn(max = 480.dp).padding(horizontal = 16.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}
