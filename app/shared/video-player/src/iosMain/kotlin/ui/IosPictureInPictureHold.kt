/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.videoplayer.ui

import kotlinx.cinterop.ExperimentalForeignApi
import me.him188.ani.app.videoplayer.link.PlayerMediaSwap
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.openani.mediamp.avkit.AVKitMediampPlayer
import platform.AVFoundation.AVAssetResourceLoader
import platform.AVFoundation.AVAssetResourceLoaderDelegateProtocol
import platform.AVFoundation.AVAssetResourceLoadingRequest
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerLayer
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.currentItem
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.resourceLoader
import platform.Foundation.NSThread
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * 系统小窗开着时给播放器换视频 (缓冲卡死后原地重开、地址过期、换源), 小窗留着不关.
 *
 * 播放器里一没有视频系统就当场关掉小窗, 哪怕同一轮主队列里就装上新的; 换视频时播放器总要先清空. 清空之前把小窗那块图层接到一个临时的播放器上,
 * 里面是一个永远在加载的视频 (小窗里显示系统的转圈), 新的装好了再接回来. 临时的视频不能是空的、也不能加载失败, 那样系统照样关.
 * 新的没装成时同样接回来: 播放器是空的, 小窗由系统关掉.
 *
 * 这期间没有东西在播, 系统随时可能挂起应用, 所以同时申请一段后台时间.
 */
@OptIn(ExperimentalForeignApi::class)
internal object IosPictureInPictureHold : PlayerMediaSwap.Listener {
    private class Held(val player: AVKitMediampPlayer, val layer: AVPlayerLayer, val standIn: AVPlayer)

    private var held: Held? = null
    private var backgroundTask = UIBackgroundTaskInvalid

    fun install() {
        PlayerMediaSwap.listener = this
    }

    override fun onBegin(player: Any) {
        if (held != null || player !is AVKitMediampPlayer || player.impl.currentItem == null) return
        val layer = IosSystemPictureInPicture.layers.firstOrNull { it.player == player.impl } ?: return
        val standIn = AVPlayer(playerItem = NeverLoadingVideo.newItem())
        layer.player = standIn
        held = Held(player, layer, standIn)
        backgroundTask = UIApplication.sharedApplication.beginBackgroundTaskWithName("SwapMediaInPictureInPicture") { endBackgroundTask() }
        logger.info { "[PiP] 系统小窗开着时要换视频, 图层 ${layer.hashCode()} 先接到临时的播放器上" }
    }

    override fun onEnd(player: Any) {
        if (NSThread.isMainThread) release(player) else dispatch_async(dispatch_get_main_queue()) { release(player) }
    }

    private fun release(player: Any) {
        val current = held?.takeIf { it.player === player } ?: return
        held = null
        current.layer.player = current.player.impl
        current.standIn.replaceCurrentItemWithPlayerItem(null)
        endBackgroundTask()
        logger.info { "[PiP] 图层 ${current.layer.hashCode()} 接回播放器, 新的视频${if (current.player.impl.currentItem != null) "装好了" else "没装成"}" }
    }

    private fun endBackgroundTask() {
        val task = backgroundTask
        if (task == UIBackgroundTaskInvalid) return
        backgroundTask = UIBackgroundTaskInvalid
        UIApplication.sharedApplication.endBackgroundTask(task)
    }

    private val logger = logger<IosPictureInPictureHold>()
}

/** 一直停在加载中的视频: 地址是自定义协议, 系统来要数据时接下来却不答, 不碰网络. */
@OptIn(ExperimentalForeignApi::class)
private object NeverLoadingVideo {
    private class Loader : NSObject(), AVAssetResourceLoaderDelegateProtocol {
        override fun resourceLoader(
            resourceLoader: AVAssetResourceLoader,
            shouldWaitForLoadingOfRequestedResource: AVAssetResourceLoadingRequest,
        ): Boolean = true
    }

    // 资源只弱引用它
    private val loader = Loader()

    fun newItem(): AVPlayerItem {
        val asset = AVURLAsset(uRL = NSURL(string = "izuko-hold://loading.mp4"), options = null)
        asset.resourceLoader.setDelegate(loader, queue = dispatch_get_main_queue())
        return AVPlayerItem(asset = asset)
    }
}
