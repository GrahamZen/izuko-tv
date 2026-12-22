/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.debugconsole

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSystemFreeSize
import platform.Foundation.NSProcessInfo
import platform.Foundation.thermalState
import kotlin.time.TimeSource
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.logging.IosLoggingConfigurator
import platform.Foundation.NSData
import platform.UIKit.UIApplication
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIImagePNGRepresentation
import platform.UIKit.UIPasteboard
import platform.posix.memcpy
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.Platform

/**
 * debug 包起调试接口 (见 [DebugConsole]); 正式包什么都不做. 「debug 包」按 Kotlin/Native 产物的编译方式认
 * (iOS 的 AniBuildConfig.isDebug 恒为 false). 要在界面组合之前调, 设置页才列得出地址.
 */
@OptIn(ExperimentalNativeApi::class)
fun startIosDebugConsole(dataDir: SystemPath, logsDir: SystemPath) {
    // 测试包: 正式包也起调试接口, 并每 10 秒记一行负载 (见 startLoadProbe)
    startLoadProbe()
    DebugConsoleCacheBench.keepAwake = { UIApplication.sharedApplication.idleTimerDisabled = it }
    DebugConsoleCacheBench.platformStats = {
        mapOf(
            "thermal" to NSProcessInfo.processInfo.thermalState.toString().removePrefix("NSProcessInfoThermalState"),
            "freeGB" to freeDiskGb(dataDir.path.toString()),
        )
    }
    DebugConsole.start(
        DebugConsoleConfig(
            stateFile = dataDir.resolve("debug-console.txt"),
            logsDir = logsDir,
            flushLogs = { IosLoggingConfigurator.flush() },
            screenshotPng = { keyWindowPng() },
            copyText = { UIPasteboard.generalPasteboard.string = it },
            viewTree = ::iosViewTree,
        ),
    )
    startIosViewTreeOnResize()
}

/** 主窗口此刻的样子 (系统合成后的画面, 含 Compose 与原生视图). 主线程上调. */
@OptIn(ExperimentalForeignApi::class)
private fun keyWindowPng(): ByteArray? {
    val window = UIApplication.sharedApplication.keyWindow ?: return null
    val bounds = window.bounds
    val image = UIGraphicsImageRenderer(bounds = bounds).imageWithActions { _ ->
        window.drawViewHierarchyInRect(bounds, afterScreenUpdates = false)
    }
    return UIImagePNGRepresentation(image)?.toByteArray()
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray = ByteArray(length.toInt()).apply {
    if (isNotEmpty()) usePinned { memcpy(it.addressOf(0), bytes, length) }
}

/** 测试包: 每 10 秒记一行主线程与共用 IO 线程池各要排队多久、机身温度状态, 量缓存开多少路时卡不卡. */
@OptIn(ExperimentalNativeApi::class)
private fun startLoadProbe() {
    val probeLogger = logger("LoadProbe")
    CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineName("LoadProbe")).launch {
        while (true) {
            delay(10_000)
            val main = lagOf(Dispatchers.Main)
            val io = lagOf(Dispatchers.IO_)
            val thermal = NSProcessInfo.processInfo.thermalState
            probeLogger.info { "load: main ${main}ms, io ${io}ms, thermal $thermal, debugBinary ${Platform.isDebugBinary}" }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun freeDiskGb(path: String): String =
    NSFileManager.defaultManager.attributesOfFileSystemForPath(path, null)?.get(NSFileSystemFreeSize)
        ?.toString()?.toLongOrNull()?.let { "${it / 1_000_000_000}GB" } ?: "?"

private suspend fun lagOf(dispatcher: CoroutineDispatcher): Long {
    val mark = TimeSource.Monotonic.markNow()
    withContext(dispatcher) {}
    return mark.elapsedNow().inWholeMilliseconds
}
