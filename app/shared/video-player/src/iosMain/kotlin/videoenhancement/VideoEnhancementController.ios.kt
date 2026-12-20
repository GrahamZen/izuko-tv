/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.videoenhancement

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import me.him188.ani.app.platform.iosMajorVersion
import me.him188.ani.app.videoplayer.ui.IosVideoLayerRegistry
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.avkit.AVKitMediampPlayer
import kotlin.coroutines.CoroutineContext

/** 读视频轨与字幕组的接口从 iOS 15 起才有 (见 EnhancedPlayerView.swift), 更旧的系统不给. */
actual fun createVideoEnhancementController(
    player: MediampPlayer,
    parentCoroutineContext: CoroutineContext,
): VideoEnhancementController? = if (player is AVKitMediampPlayer && iosMajorVersion() >= 15) {
    IosVideoEnhancementController(player, parentCoroutineContext)
} else null

private class IosVideoEnhancementController(
    player: MediampPlayer,
    parentCoroutineContext: CoroutineContext,
) : BaseVideoEnhancementController(player, parentCoroutineContext) {
    private val surfaceMode = IosVideoLayerRegistry.enhancementMode(player)
    override val unavailable: Flow<Unit> = IosVideoLayerRegistry.enhancementFailures(player)

    init {
        startObserving()
        scope.launch {
            unavailable.collect {
                setMode(VideoEnhancementMode.OFF)
            }
        }
    }

    override suspend fun apply(mode: VideoEnhancementMode, videoSize: VideoDimensions?, viewportSize: VideoDimensions?) {
        surfaceMode.value = mode
    }

    override fun restore() {
        surfaceMode.value = VideoEnhancementMode.OFF
    }
}
