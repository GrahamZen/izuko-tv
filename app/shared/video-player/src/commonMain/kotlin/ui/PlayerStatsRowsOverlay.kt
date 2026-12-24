/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.video_player_stats_title
import org.jetbrains.compose.resources.stringResource

/** 同 [PlayerStatsOverlay] 的样子, 各行 (名字 to 值) 由调用方给好: 画别的设备上的播放信息. */
@Composable
fun PlayerStatsRowsOverlay(rows: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    PlayerStatsSurface(modifier) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                stringResource(Lang.video_player_stats_title),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                ),
                color = Color.White,
            )
            for ((label, value) in rows) PlayerStatsRow(label, value)
        }
    }
}

/**
 * 播放信息的半透明黑底. 不用 Material 的 `Surface`: 它会接住点按, 而竖屏时这块几乎盖满画面,
 * 点上去要当作点后面的画面, 控制栏 (和收起它的那个开关) 才叫得出来.
 */
@Composable
internal fun PlayerStatsSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .shadow(4.dp, shape, clip = false)
            .background(Color.Black.copy(alpha = 0.72f), shape)
            .clip(shape),
        propagateMinConstraints = true,
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White, content)
    }
}
