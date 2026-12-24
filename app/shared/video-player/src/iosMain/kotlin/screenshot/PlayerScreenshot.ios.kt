/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.screenshot

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.DpRect
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import me.him188.ani.app.videoplayer.ui.findIosVideoLayer
import me.him188.ani.utils.coroutines.runCatchingCancellable
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.avkit.AVKitMediampPlayer
import platform.AVFoundation.isExternalPlaybackActive
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSData
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.Foundation.writeToFile
import platform.Photos.PHAccessLevelAddOnly
import platform.Photos.PHAssetCreationRequest
import platform.Photos.PHAssetResourceCreationOptions
import platform.Photos.PHAssetResourceTypePhoto
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHAuthorizationStatusLimited
import platform.Photos.PHPhotoLibrary
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIImage
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import kotlin.coroutines.resume

/**
 * 本机播放的画面由 [IosVideoFrameGrabber] 取, 先取画面再申请权限: 截到的是点下那一刻的 (第一次申请时视频还在往下放).
 * 隔空播放时画面在别的设备上解码, 这台设备拿不到, 报不支持.
 *
 * 画面 (本机的, 或遥控着的电视截好的) 存进系统相册 (只要「添加」权限), 另在临时目录留一份给预览、分享与复制.
 */
private object IosPlayerScreenshotCapturer : PlayerScreenshotCapturer {
    override fun isSupported(player: MediampPlayer): Boolean = player is AVKitMediampPlayer && IosVideoFrameGrabber.isSupported

    override suspend fun capture(player: MediampPlayer, fileName: String): PlayerScreenshotResult {
        val avPlayer = (player as? AVKitMediampPlayer)?.impl ?: return PlayerScreenshotResult.Failure(PlayerScreenshotFailure.Unsupported)
        if (avPlayer.isExternalPlaybackActive()) return PlayerScreenshotResult.Failure(PlayerScreenshotFailure.Unsupported)
        val frame = player.findIosVideoLayer()?.let { IosVideoFrameGrabber.grab(it) } ?: return PlayerScreenshotResult.Failure(PlayerScreenshotFailure.NoFrame)
        return save(frame.asComposeImageBitmap(), fileName)
    }

    override suspend fun save(image: ImageBitmap, fileName: String): PlayerScreenshotResult {
        if (!requestAddPermission()) return PlayerScreenshotResult.Failure(PlayerScreenshotFailure.PermissionDenied)
        return runCatchingCancellable {
            val path = NSTemporaryDirectory() + fileName
            withContext(Dispatchers.Default) {
                val data = image.encodePng()
                if (!data.writeToFile(path, atomically = true)) throw IOException("Cannot write screenshot to the temporary directory")
                addToPhotos(data, fileName)
            }
            PlayerScreenshotResult.Success(SavedPlayerScreenshot(image.limitedToPreviewSize(), fileName, path))
        }.getOrElse { PlayerScreenshotResult.Failure(PlayerScreenshotFailure.SaveFailed(it)) }
    }

    private suspend fun requestAddPermission(): Boolean = suspendCancellableCoroutine { continuation ->
        PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelAddOnly) { status ->
            continuation.resume(status == PHAuthorizationStatusAuthorized || status == PHAuthorizationStatusLimited)
        }
    }

    private suspend fun addToPhotos(data: NSData, fileName: String) {
        val error = suspendCancellableCoroutine { continuation ->
            PHPhotoLibrary.sharedPhotoLibrary().performChanges(
                {
                    val options = PHAssetResourceCreationOptions().apply { originalFilename = fileName }
                    PHAssetCreationRequest.creationRequestForAsset().addResourceWithType(PHAssetResourceTypePhoto, data = data, options = options)
                },
            ) { success, error -> continuation.resume(if (success) null else error?.localizedDescription ?: "Photos rejected the screenshot") }
        }
        if (error != null) throw IOException(error)
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun ImageBitmap.encodePng(): NSData {
        val bytes = Image.makeFromBitmap(asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes ?: throw IOException("Cannot encode screenshot")
        return bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
    }
}

/** 「分享」是系统分享面板 (iPad 上从分享按钮旁边弹出), 「复制」把图片放进剪贴板. */
private class IosPlayerScreenshotSharer(private val host: UIViewController) : PlayerScreenshotSharer {
    @OptIn(ExperimentalForeignApi::class)
    override suspend fun share(screenshot: SavedPlayerScreenshot, anchor: DpRect?): Boolean = withContext(Dispatchers.Main) {
        val sheet = UIActivityViewController(listOf(NSURL.fileURLWithPath(screenshot.location)), applicationActivities = null)
        sheet.popoverPresentationController?.let { popover ->
            popover.sourceView = host.view
            if (anchor != null) {
                popover.sourceRect = CGRectMake(
                    anchor.left.value.toDouble(), anchor.top.value.toDouble(),
                    (anchor.right - anchor.left).value.toDouble(), (anchor.bottom - anchor.top).value.toDouble(),
                )
            }
        }
        var top = host
        while (true) top = top.presentedViewController ?: break
        top.presentViewController(sheet, animated = true, completion = null)
        true
    }

    override suspend fun copy(screenshot: SavedPlayerScreenshot): Boolean {
        val image = UIImage.imageWithContentsOfFile(screenshot.location) ?: return false
        UIPasteboard.generalPasteboard.image = image
        return true
    }
}

@Composable
actual fun rememberPlayerScreenshotCapturer(): PlayerScreenshotCapturer = IosPlayerScreenshotCapturer

@Composable
actual fun rememberPlayerScreenshotSharer(): PlayerScreenshotSharer {
    val host = LocalUIViewController.current
    return remember(host) { IosPlayerScreenshotSharer(host) }
}
