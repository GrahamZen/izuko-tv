/*
 * Copyright (C) 2024-2025 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.mediaselect.common

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import me.him188.ani.app.ui.foundation.AsyncImage


@Composable
fun SourceIcon(
    iconUrl: String,
    sourceName: String,
    modifier: Modifier = Modifier,
) {
    // 没有图标的源 (如配对的电视) 画通用图标, 不留一块空白
    if (iconUrl.isEmpty()) return Icon(Icons.Rounded.Layers, contentDescription = sourceName, modifier)
    AsyncImage(
        iconUrl,
        contentDescription = sourceName,
        Modifier.clip(CircleShape).then(modifier),
        contentScale = ContentScale.Crop,
    )
}
