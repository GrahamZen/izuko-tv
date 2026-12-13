/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/**
 * 开关: 手机上照 iOS 的开关画 (51×31 的胶囊, 开着是系统绿、关着是浅灰, 白色圆钮带一点影子, 切换时圆钮弹过去; 点整个开关切换, 没有水波纹);
 * 不是手机时是 Material 的 [Switch]。[onCheckedChange] 为 null 时只显示 (点按交给外面那一行)。
 */
@Composable
fun TouchSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (!isTouchPhone()) return Switch(checked, onCheckedChange, modifier, enabled = enabled)
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val track by animateColorAsState(
        when {
            checked -> if (dark) ON_DARK else ON_LIGHT
            else -> if (dark) OFF_DARK else OFF_LIGHT
        },
    )
    val thumbX by animateDpAsState(
        if (checked) TRACK_WIDTH - THUMB - INSET else INSET,
        spring(dampingRatio = 0.72f, stiffness = 700f),
    )
    Box(
        modifier
            .size(TRACK_WIDTH, TRACK_HEIGHT)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(track)
            .then(
                if (onCheckedChange == null) {
                    Modifier
                } else {
                    Modifier.toggleable(
                        value = checked,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = enabled,
                        role = Role.Switch,
                        onValueChange = onCheckedChange,
                    )
                },
            ),
    ) {
        Box(
            Modifier
                .offset(x = thumbX, y = INSET)
                .size(THUMB)
                .shadow(2.dp, CircleShape)
                .background(Color.White, CircleShape),
        )
    }
}

private val TRACK_WIDTH = 51.dp
private val TRACK_HEIGHT = 31.dp
private val THUMB = 27.dp
private val INSET = 2.dp

/** iOS 的 systemGreen (浅色 / 深色) */
private val ON_LIGHT = Color(0xFF34C759)
private val ON_DARK = Color(0xFF30D158)

/** 关着时的底 (iOS 浅色 / 深色下的开关底色) */
private val OFF_LIGHT = Color(0xFFE9E9EA)
private val OFF_DARK = Color(0xFF39393D)
