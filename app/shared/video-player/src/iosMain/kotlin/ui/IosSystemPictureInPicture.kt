/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.videoplayer.ui

import platform.AVFoundation.AVPlayerLayer
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationState

/** 系统小窗接走了哪些视频图层的画面. 由画中画控制器记: 小窗要开时加上, 收完时去掉. 只在主线程读写. */
object IosSystemPictureInPicture {
    private val takenLayers = mutableListOf<AVPlayerLayer>()

    internal val layers: List<AVPlayerLayer> get() = takenLayers

    fun onTake(layer: AVPlayerLayer) {
        if (layer !in takenLayers) takenLayers += layer
    }

    fun onGiveBack(layer: AVPlayerLayer) {
        takenLayers -= layer
    }

    /**
     * 应用里的视频图层此刻该不该有画面. 下面两种时候图层没有画面是正常的, 不能当成播放卡住 (见 [IosVideoLayerWake]):
     * - 应用不在最前: 退到后台, 或者正在切换 (回桌面、拉下通知中心、回到应用). 系统小窗就在回桌面的这一小段里开, 图层先没了画面, 应用随后才算退到后台;
     * - 画面在系统小窗里: 回到应用后小窗还要收一会儿, 收完图层才又有画面.
     */
    internal val appLayersShouldShow: Boolean
        get() = takenLayers.isEmpty() &&
                UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive
}
