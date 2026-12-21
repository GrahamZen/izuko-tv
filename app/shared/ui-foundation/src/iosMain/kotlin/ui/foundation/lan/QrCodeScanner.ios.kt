/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

@file:OptIn(ExperimentalForeignApi::class)

package me.him188.ani.app.ui.foundation.lan

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import androidx.lifecycle.Lifecycle
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import me.him188.ani.app.ui.foundation.effects.OnLifecycleEvent
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureConnection
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureMetadataOutput
import platform.AVFoundation.AVCaptureMetadataOutputObjectsDelegateProtocol
import platform.AVFoundation.AVCaptureOutput
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureVideoOrientationLandscapeLeft
import platform.AVFoundation.AVCaptureVideoOrientationLandscapeRight
import platform.AVFoundation.AVCaptureVideoOrientationPortrait
import platform.AVFoundation.AVCaptureVideoOrientationPortraitUpsideDown
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVMetadataMachineReadableCodeObject
import platform.AVFoundation.AVMetadataObjectTypeQRCode
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.CoreGraphics.CGRectZero
import platform.Foundation.NSURL
import platform.QuartzCore.CATransaction
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIColor
import platform.UIKit.UIInterfaceOrientationLandscapeLeft
import platform.UIKit.UIInterfaceOrientationLandscapeRight
import platform.UIKit.UIInterfaceOrientationPortraitUpsideDown
import platform.UIKit.UIView
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create

actual val isQrCodeScannerSupported: Boolean get() = true

@Composable
actual fun QrCodeScanner(
    onScanned: (String) -> Unit,
    permissionDeniedContent: @Composable (requestPermission: () -> Unit) -> Unit,
    modifier: Modifier,
) {
    var hasPermission by remember {
        mutableStateOf(AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusAuthorized)
    }
    val requestPermission: () -> Unit = {
        if (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusNotDetermined) {
            AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                dispatch_async(dispatch_get_main_queue()) { hasPermission = granted }
            }
        } else {
            // 系统只问一次, 之后只能到系统设置里打开
            val settings = NSURL.URLWithString(UIApplicationOpenSettingsURLString)
            if (settings != null) UIApplication.sharedApplication.openURL(settings, emptyMap<Any?, Any>(), null)
        }
    }
    LaunchedEffect(Unit) {
        if (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusNotDetermined) {
            requestPermission()
        }
    }
    // 去系统设置里打开 (或关掉) 了相机权限再回来: 回到前台时重读一次, 不用关了扫码页重开
    OnLifecycleEvent { event ->
        if (event == Lifecycle.Event.ON_RESUME) {
            hasPermission = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusAuthorized
        }
    }

    Box(modifier) {
        if (hasPermission) {
            CameraPreview(onScanned, Modifier.matchParentSize())
        } else {
            permissionDeniedContent(requestPermission)
        }
    }
}

@Composable
private fun CameraPreview(onScanned: (String) -> Unit, modifier: Modifier) {
    val onScannedUpdated by rememberUpdatedState(onScanned)
    val controller = remember { QrCaptureController { onScannedUpdated(it) } }

    DisposableEffect(controller) {
        controller.start()
        onDispose { controller.stop() }
    }

    UIKitView(
        factory = { controller.view },
        modifier = modifier,
    )
}

/**
 * 相机会话 + 系统自带的二维码识别 ([AVCaptureMetadataOutput]). 回调都在主线程.
 */
private class QrCaptureController(onScanned: (String) -> Unit) {
    private val session = AVCaptureSession()
    private val device: AVCaptureDevice? = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo)
    private val previewLayer = AVCaptureVideoPreviewLayer(session = session).apply {
        videoGravity = AVLayerVideoGravityResizeAspectFill
    }

    val view: UIView = object : UIView(frame = CGRectZero.readValue()) {
        override fun layoutSubviews() {
            super.layoutSubviews()
            // 跟着 Compose 给的大小, 不要隐式动画; 画面方向跟界面 (iPad 横着拿时预览不能是侧着的), 转屏时大小一变这里就重来
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            previewLayer.setFrame(bounds)
            previewLayer.connection?.videoOrientation = when (window?.windowScene?.interfaceOrientation) {
                UIInterfaceOrientationLandscapeLeft -> AVCaptureVideoOrientationLandscapeLeft
                UIInterfaceOrientationLandscapeRight -> AVCaptureVideoOrientationLandscapeRight
                UIInterfaceOrientationPortraitUpsideDown -> AVCaptureVideoOrientationPortraitUpsideDown
                else -> AVCaptureVideoOrientationPortrait
            }
            CATransaction.commit()
        }
    }.apply {
        backgroundColor = UIColor.blackColor
        layer.addSublayer(previewLayer)
    }

    // AVCaptureMetadataOutput 只弱引用 delegate
    private val delegate = object : NSObject(), AVCaptureMetadataOutputObjectsDelegateProtocol {
        override fun captureOutput(
            output: AVCaptureOutput,
            didOutputMetadataObjects: List<*>,
            fromConnection: AVCaptureConnection,
        ) {
            for (obj in didOutputMetadataObjects) {
                val text = (obj as? AVMetadataMachineReadableCodeObject)?.stringValue ?: continue
                onScanned(text)
            }
        }
    }

    init {
        val input = device?.let { AVCaptureDeviceInput.deviceInputWithDevice(it, error = null) }
        if (input != null && session.canAddInput(input)) {
            session.addInput(input)
            val output = AVCaptureMetadataOutput()
            if (session.canAddOutput(output)) {
                session.addOutput(output)
                output.setMetadataObjectsDelegate(delegate, queue = dispatch_get_main_queue())
                // 要在 addOutput 之后设, 不然可用的类型是空的
                output.metadataObjectTypes = listOf(AVMetadataObjectTypeQRCode)
            }
        }
    }

    // startRunning / stopRunning 会阻塞, 不能在主线程调. 串行队列保证 start / stop 的先后
    private val sessionQueue = dispatch_queue_create("me.him188.ani.qr-scanner", null)

    fun start() = dispatch_async(sessionQueue) { if (!session.running) session.startRunning() }

    fun stop() = dispatch_async(sessionQueue) { if (session.running) session.stopRunning() }
}
