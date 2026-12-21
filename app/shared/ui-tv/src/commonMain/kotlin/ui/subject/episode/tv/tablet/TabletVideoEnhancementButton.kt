/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.menuHeightCap
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.player_video_enhancement_unavailable
import me.him188.ani.app.ui.lang.video_player_off
import me.him188.ani.app.ui.lang.video_player_performance
import me.him188.ani.app.ui.lang.video_player_quality
import me.him188.ani.app.ui.lang.video_player_video_enhancement
import me.him188.ani.app.ui.subject.episode.tv.TvPlayerOverlayState
import me.him188.ani.app.videoplayer.videoenhancement.VideoEnhancementController
import me.him188.ani.app.videoplayer.videoenhancement.VideoEnhancementMode
import org.jetbrains.compose.resources.stringResource

/**
 * 画面右上角的画质增强: 开着时图标是主题色, 点开选一档或关掉 (档位与先后同电脑版播放器), 选了当场换.
 * 只管这一次播放, 每次进播放页照设置里的「默认画质增强模式」开始. 这台设备用不了 ([enhancement] 为 null) 时不画.
 *
 * 点开这颗之后开不起来 (见 [VideoEnhancementController.unavailable]) 时说一声, 图标跟着变回关着的样子;
 * 进页时按默认档位自动开、没开起来的不说.
 */
@Composable
internal fun TabletVideoEnhancementButton(
    enhancement: VideoEnhancementController?,
    overlay: TvPlayerOverlayState,
    sizes: TabletControlSizes,
) {
    if (enhancement == null) return
    var expanded by remember { mutableStateOf(false) }
    var pickedHere by remember(enhancement) { mutableStateOf(false) }
    val mode by enhancement.mode.collectAsState()
    val toaster = LocalToaster.current
    val unavailable = stringResource(Lang.player_video_enhancement_unavailable)
    LaunchedEffect(enhancement, unavailable) {
        enhancement.unavailable.collect { if (pickedHere) toaster.toast(unavailable) }
    }
    ReportPopupWhile(overlay, expanded)
    Box {
        CompositionLocalProvider(
            LocalContentColor provides if (mode == VideoEnhancementMode.OFF) LocalContentColor.current else tabletAccent,
        ) {
            TabletBarButton(Icons.Rounded.AutoAwesome, stringResource(Lang.video_player_video_enhancement), sizes) { expanded = true }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 200.dp).menuHeightCap(),
            shape = RoundedCornerShape(16.dp),
            containerColor = TabletMenuContainerColor,
        ) {
            Text(
                stringResource(Lang.video_player_video_enhancement),
                Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleSmall,
            )
            for (option in listOf(VideoEnhancementMode.PERFORMANCE, VideoEnhancementMode.QUALITY, VideoEnhancementMode.OFF)) {
                TabletMenuRow(
                    Icons.Rounded.Check,
                    stringResource(
                        when (option) {
                            VideoEnhancementMode.PERFORMANCE -> Lang.video_player_performance
                            VideoEnhancementMode.QUALITY -> Lang.video_player_quality
                            VideoEnhancementMode.OFF -> Lang.video_player_off
                        },
                    ),
                    iconTint = if (option == mode) tabletAccent else Color.Transparent,
                ) {
                    pickedHere = true
                    expanded = false
                    enhancement.setMode(option)
                }
            }
        }
    }
}
