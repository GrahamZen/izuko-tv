/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.lan

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 这台设备能不能用相机扫二维码 (iOS, 与带相机的安卓手机、平板; 电视与桌面没有). 为 `false` 时不给扫码的入口, [QrCodeScanner] 什么也不显示.
 */
expect val isQrCodeScannerSupported: Boolean

/**
 * 铺满 [modifier] 的相机预览 (后置相机), 一直识别画面里的二维码.
 *
 * 头一次显示时要相机权限; 没有权限时显示 [permissionDeniedContent], 参数是再要一次权限 (系统只问一次, 之后打开系统设置).
 *
 * @param onScanned 认出一个二维码时调用, 参数是码里的文字. 同一个码停在画面里会反复调, 由调用方去重.
 */
@Composable
expect fun QrCodeScanner(
    onScanned: (String) -> Unit,
    permissionDeniedContent: @Composable (requestPermission: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
)
