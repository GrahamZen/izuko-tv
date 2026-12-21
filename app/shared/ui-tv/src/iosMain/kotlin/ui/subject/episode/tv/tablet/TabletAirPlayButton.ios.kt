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
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import platform.AVKit.AVRoutePickerView
import platform.UIKit.UIColor

/**
 * 系统的隔空播放按钮 (AVRoutePickerView): 叠在 Compose 画面上面 (placedAsOverlay), 透明的地方透出视频; 默认那样垫在画面底下、挖洞露出来的话,
 * 洞里是 Compose 底下那层的底色, 按钮成了一块灰方块。点按直接交给它 (不先让 Compose 判断是不是拖动)。
 * 叠在上面的原生视图不跟着 Compose 的淡入淡出变透明, 照控制条的不透明度 ([LocalTabletControlsAlpha]) 自己设。
 * 系统按钮里的图约是按钮自己边长的一半 (iPad 上 48 点的按钮画 24×22 点的图), 按钮铺满整格的话图比旁边的 Material 图标大一圈:
 * 按钮边长照旁边图标的大小定 ([AIRPLAY_VIEW_TO_ICON]), 居中放在那一格里 (能点的范围也是这么大)。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal actual fun TabletAirPlayButton(sizes: TabletControlSizes) {
    val accent = tabletAccent
    val controlsAlpha = LocalTabletControlsAlpha.current
    Box(Modifier.size(sizes.button), contentAlignment = Alignment.Center) {
        UIKitView(
            factory = {
                AVRoutePickerView().apply {
                    backgroundColor = UIColor.clearColor
                    // 列表里视频设备 (Apple TV、带 AirPlay 的电视) 排前面
                    prioritizesVideoDevices = true
                }
            },
            modifier = Modifier.size(sizes.icon * AIRPLAY_VIEW_TO_ICON),
            properties = UIKitInteropProperties(interactionMode = UIKitInteropInteractionMode.NonCooperative, placedAsOverlay = true),
            update = { view ->
                view.alpha = controlsAlpha.value.toDouble()
                view.tintColor = UIColor.whiteColor
                view.activeTintColor = UIColor(
                    red = accent.red.toDouble(),
                    green = accent.green.toDouble(),
                    blue = accent.blue.toDouble(),
                    alpha = accent.alpha.toDouble(),
                )
            },
        )
    }
}

/**
 * 系统按钮边长 : 旁边 Material 图标那一格的边长。图约是按钮边长的一半, Material 的图形约占图标格的 5/6:
 * 按钮边长取图标格的 5/3, 两边的图一样大 (iPad 实测: 按钮 48 点时图 24×22 点, 旁边投屏图标的图 22×18 点)。
 */
private const val AIRPLAY_VIEW_TO_ICON = 5f / 3f
