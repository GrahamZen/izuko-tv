/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.screenshot

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import platform.AVFoundation.AVPlayerLayer
import platform.AVFoundation.AVPlayerTimeControlStatusPlaying
import platform.AVFoundation.playImmediatelyAtRate
import platform.AVFoundation.rate
import platform.AVFoundation.timeControlStatus
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.CoreImage.CIContext
import platform.CoreImage.CIImage
import platform.CoreImage.kCIFormatBGRA8
import platform.CoreImage.kCIImageToneMapHDRtoSDR
import platform.CoreVideo.CVPixelBufferGetHeight
import platform.CoreVideo.CVPixelBufferGetPixelFormatType
import platform.CoreVideo.CVPixelBufferGetWidth
import platform.CoreVideo.CVPixelBufferRef
import platform.CoreVideo.CVPixelBufferRelease
import platform.Foundation.NSSelectorFromString
import kotlin.time.TimeSource

/**
 * 取视频图层 ([AVPlayerLayer]) 此刻显示着的那一帧.
 *
 * 画面是片源本身的分辨率, 不含弹幕与字幕, 也不含画质增强 (增强画在另一层上). 颜色转到 sRGB, HDR 片源由系统压到普通亮度, 存成普通图片也能看.
 *
 * 系统只在播放器速率为 0 时给这一帧. 在播时把速率置 0、取完马上接着播, 都在主线程的同一轮里, 播放只停几毫秒.
 * 不用 `AVPlayerItemVideoOutput`: 播放中途接上它系统会重建解码, 1080p 停 0.1~0.4 秒, 4K 停 1 秒以上.
 */
@OptIn(ExperimentalForeignApi::class)
internal object IosVideoFrameGrabber {
    /** 取画面的接口从 iOS 16 起才有 */
    val isSupported: Boolean by lazy { AVPlayerLayer.instancesRespondToSelector(NSSelectorFromString("copyDisplayedPixelBuffer")) }

    /** 图层还没出过画面时返回 null */
    suspend fun grab(layer: AVPlayerLayer): Bitmap? = withContext(Dispatchers.Main) {
        val pixels = layer.copyDisplayedFrame() ?: return@withContext null
        try {
            withContext(Dispatchers.Default) { pixels.toBitmap() }
        } finally {
            CVPixelBufferRelease(pixels)
        }
    }

    /** 交回来的画面由调用方 [CVPixelBufferRelease] */
    private fun AVPlayerLayer.copyDisplayedFrame(): CVPixelBufferRef? {
        val player = player ?: return null
        val rate = player.rate
        if (rate == 0f) return copyDisplayedPixelBuffer()

        val wasPlaying = player.timeControlStatus == AVPlayerTimeControlStatusPlaying
        val started = TimeSource.Monotonic.markNow()
        player.rate = 0f
        try {
            return copyDisplayedPixelBuffer()
        } finally {
            // 直接设速率的话系统会重新估一遍缓冲够不够才开播; 本来就在等数据的照旧让它等
            if (wasPlaying) player.playImmediatelyAtRate(rate) else player.rate = rate
            logger.info { "Paused for ${started.elapsedNow().inWholeMilliseconds}ms to take the frame on screen" }
        }
    }

    private fun CVPixelBufferRef.toBitmap(): Bitmap? {
        val width = CVPixelBufferGetWidth(this).toInt()
        val height = CVPixelBufferGetHeight(this).toInt()
        logger.info { "Frame on screen: ${width}x$height, pixel format ${CVPixelBufferGetPixelFormatType(this).toFourCC()}" }
        if (width <= 0 || height <= 0) return null
        val rowBytes = width * 4
        val bytes = ByteArray(rowBytes * height)
        val image = CIImage.imageWithCVPixelBuffer(this, options = mapOf<Any?, Any?>(kCIImageToneMapHDRtoSDR to true))
        val sRgb = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
        try {
            bytes.usePinned {
                CIContext.context().render(
                    image,
                    toBitmap = it.addressOf(0),
                    rowBytes = rowBytes.toLong(),
                    bounds = CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()),
                    format = kCIFormatBGRA8,
                    colorSpace = sRgb,
                )
            }
        } finally {
            CGColorSpaceRelease(sRgb)
        }
        val bitmap = Bitmap()
        val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE, ColorSpace.sRGB)
        if (!bitmap.installPixels(info, bytes, rowBytes)) return null
        return bitmap.setImmutable()
    }

    /** 像素格式的四个字母, 如 `420v`; 有的格式是不可见字符开头的编号, 原样写数字 */
    private fun UInt.toFourCC(): String {
        val letters = listOf(24, 16, 8, 0).map { (this shr it and 0xFFu).toInt().toChar() }
        return if (letters.all { it in ' '..'~' }) letters.joinToString("") else toString()
    }

    private val logger = logger<IosVideoFrameGrabber>()
}
