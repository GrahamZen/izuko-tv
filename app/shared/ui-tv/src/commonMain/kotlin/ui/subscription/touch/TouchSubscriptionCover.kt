/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.AsyncImage

/**
 * 订阅那几页里一部作品的小封面 (圆头像、列表一行左边那张): 裁成 [shape], 竖版封面取上部 (脸多在那里), 图没出来时垫一层灰, 要打码的 ([obscured]) 糊掉。
 * 大小由 [modifier] 定。
 */
@Composable
internal fun TouchSubscriptionCover(url: String, obscured: Boolean, shape: Shape, modifier: Modifier = Modifier) {
    AsyncImage(
        url,
        contentDescription = null,
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .then(if (obscured) Modifier.blur(8.dp) else Modifier),
        alignment = BiasAlignment(0f, -0.6f),
        contentScale = ContentScale.Crop,
    )
}
