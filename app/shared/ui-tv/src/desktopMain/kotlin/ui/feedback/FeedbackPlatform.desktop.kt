/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.feedback

import me.him188.ani.app.platform.Context
import me.him188.ani.app.platform.DesktopContext
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.toKtPath
import org.koin.mp.KoinPlatform

/**
 * 电脑版: 日志与数据目录取启动时建的 [DesktopContext] (日志由 log4j 写进 `logs/`), 没有性能诊断, 装不了 APK.
 * Koin 还没起来时 (启动早期) 都为 null.
 */
internal actual object FeedbackPlatform {
    private fun context(): DesktopContext? = runCatching { KoinPlatform.getKoin().get<Context>() as? DesktopContext }.getOrNull()

    actual fun logsDir(): SystemPath? = context()?.logsDir?.toKtPath()?.inSystem

    actual fun filesDir(): SystemPath? = context()?.dataDir?.toKtPath()?.inSystem

    actual fun perfReports(limit: Int): List<FeedbackPerfReport> = emptyList()

    actual fun hasPerfReport(id: String): Boolean = false

    actual fun perfReport(id: String): FeedbackPerfReport? = null

    actual val apkInstaller: FeedbackApkInstaller? get() = null
}
