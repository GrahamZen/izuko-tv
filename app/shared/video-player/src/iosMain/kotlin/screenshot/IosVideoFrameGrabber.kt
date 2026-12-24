/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.screenshot

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVPlayerItemVideoOutput
import platform.AVFoundation.AVPlayerTimeControlStatusPaused
import platform.AVFoundation.AVVideoColorPrimariesKey
import platform.AVFoundation.AVVideoColorPrimaries_ITU_R_709_2
import platform.AVFoundation.AVVideoColorPropertiesKey
import platform.AVFoundation.AVVideoTransferFunctionKey
import platform.AVFoundation.AVVideoTransferFunction_ITU_R_709_2
import platform.AVFoundation.AVVideoYCbCrMatrixKey
import platform.AVFoundation.AVVideoYCbCrMatrix_ITU_R_709_2
import platform.AVFoundation.addOutput
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.presentationSize
import platform.AVFoundation.removeOutput
import platform.AVFoundation.seekToTime
import platform.AVFoundation.timeControlStatus
import platform.CoreFoundation.CFRetain
import platform.CoreMedia.kCMTimeZero
import platform.CoreVideo.CVPixelBufferGetBaseAddress
import platform.CoreVideo.CVPixelBufferGetBytesPerRow
import platform.CoreVideo.CVPixelBufferGetHeight
import platform.CoreVideo.CVPixelBufferGetWidth
import platform.CoreVideo.CVPixelBufferLockBaseAddress
import platform.CoreVideo.CVPixelBufferRef
import platform.CoreVideo.CVPixelBufferRelease
import platform.CoreVideo.CVPixelBufferUnlockBaseAddress
import platform.CoreVideo.kCVPixelBufferLock_ReadOnly
import platform.CoreVideo.kCVPixelBufferPixelFormatTypeKey
import platform.CoreVideo.kCVPixelFormatType_32BGRA
import platform.CoreVideo.kCVReturnSuccess
import platform.Foundation.CFBridgingRelease

/**
 * 取 [AVPlayer] 此刻的那一帧: 截图时给视频临时接一个 [AVPlayerItemVideoOutput], 拿到一帧就撤掉, 平常不占解码后的画面.
 *
 * 画面是片源本身的分辨率, 不含弹幕与字幕, 也不含画质增强 (增强画在另一层上). 颜色让系统转到 BT.709 (普通屏幕的那一种), HDR 片源存成普通图片也能看.
 *
 * 暂停着的时候接上输出, 播放器不会重新送这一帧, 原地精确 seek 一次让它再解一遍; 位置与暂停都不变.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal object IosVideoFrameGrabber {
    /** 视频还没画面, 或 [FRAME_WAIT_MILLIS] 内没拿到时返回 null */
    suspend fun grab(player: AVPlayer): Bitmap? = withContext(Dispatchers.Main) {
        val item = player.currentItem?.takeIf { it.hasPicture() } ?: return@withContext null
        val output = AVPlayerItemVideoOutput(outputSettings = outputSettings())
        item.addOutput(output)
        val pixels = try {
            awaitFrame(player, item, output)
        } finally {
            item.removeOutput(output)
        }
        if (pixels == null) return@withContext null
        try {
            withContext(Dispatchers.Default) { pixels.toBitmap() }
        } finally {
            CVPixelBufferRelease(pixels)
        }
    }

    /** 交回来的画面由调用方 [CVPixelBufferRelease] */
    private suspend fun awaitFrame(player: AVPlayer, item: AVPlayerItem, output: AVPlayerItemVideoOutput): CVPixelBufferRef? {
        var waited = 0L
        var redecoded = false
        while (waited <= FRAME_WAIT_MILLIS) {
            output.copyPixelBufferForItemTime(item.currentTime(), itemTimeForDisplay = null)?.let {
                if (waited > 0) logger.info { "Got the frame for the screenshot after ${waited}ms, decoded again: $redecoded" }
                return it
            }
            if (!redecoded && waited >= REDECODE_AFTER_MILLIS && player.timeControlStatus == AVPlayerTimeControlStatusPaused) {
                redecoded = true
                val zero = kCMTimeZero.readValue()
                player.seekToTime(item.currentTime(), toleranceBefore = zero, toleranceAfter = zero)
            }
            delay(POLL_MILLIS)
            waited += POLL_MILLIS
        }
        logger.info { "No frame for the screenshot within ${FRAME_WAIT_MILLIS}ms, decoded again: $redecoded" }
        return null
    }

    private fun AVPlayerItem.hasPicture() = status == AVPlayerItemStatusReadyToPlay && presentationSize.useContents { width > 0.0 }

    private fun outputSettings(): Map<Any?, *> = mapOf(
        CFBridgingRelease(CFRetain(kCVPixelBufferPixelFormatTypeKey)) to kCVPixelFormatType_32BGRA,
        AVVideoColorPropertiesKey to mapOf<Any?, Any?>(
            AVVideoColorPrimariesKey to AVVideoColorPrimaries_ITU_R_709_2,
            AVVideoTransferFunctionKey to AVVideoTransferFunction_ITU_R_709_2,
            AVVideoYCbCrMatrixKey to AVVideoYCbCrMatrix_ITU_R_709_2,
        ),
    )

    private fun CVPixelBufferRef.toBitmap(): Bitmap? {
        if (CVPixelBufferLockBaseAddress(this, kCVPixelBufferLock_ReadOnly) != kCVReturnSuccess) return null
        try {
            val base = CVPixelBufferGetBaseAddress(this) ?: return null
            val width = CVPixelBufferGetWidth(this).toInt()
            val height = CVPixelBufferGetHeight(this).toInt()
            val rowBytes = CVPixelBufferGetBytesPerRow(this).toInt()
            val bitmap = Bitmap()
            val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE, ColorSpace.sRGB)
            if (!bitmap.installPixels(info, base.readBytes(rowBytes * height), rowBytes)) return null
            return bitmap.setImmutable()
        } finally {
            CVPixelBufferUnlockBaseAddress(this, kCVPixelBufferLock_ReadOnly)
        }
    }

    private val logger = logger<IosVideoFrameGrabber>()

    private const val POLL_MILLIS = 16L

    /** 在播时下一帧很快就到; 暂停着的等过这么久才原地 seek */
    private const val REDECODE_AFTER_MILLIS = 100L

    /** 暂停着重新解一帧, 网络片源可能要重新下这一段 */
    private const val FRAME_WAIT_MILLIS = 3000L
}
