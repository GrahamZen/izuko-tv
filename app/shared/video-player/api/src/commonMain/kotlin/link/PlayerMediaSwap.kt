/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.videoplayer.link

import kotlin.concurrent.Volatile

/**
 * 播放会话给播放器换上新的视频 (原地重开、换地址、换源) 时告诉平台: 先停下旧的, 解析好新的再装, 中间这一段播放器里没有视频.
 * 平台上有东西要靠「播放器里有视频」才能留着时据此顶住 (现在只有 iOS 的系统小窗, 见 IosPictureInPictureHold); 没人接时什么也不做.
 */
object PlayerMediaSwap {
    interface Listener {
        /** 马上要停下 [player] (MediampPlayer) 里旧的视频来装新的. 在主线程上、停之前调; 一次换里可能调两回 */
        fun onBegin(player: Any)

        /** 新的装上了, 或者这次没装成、被取消了. 在哪个线程上调不一定; 没有 [onBegin] 过也会调 */
        fun onEnd(player: Any)
    }

    @Volatile
    var listener: Listener? = null
}
