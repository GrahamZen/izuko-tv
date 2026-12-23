/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import me.him188.ani.app.platform.Context
import me.him188.ani.app.ui.settings.tabs.log.LogLanShareState
import java.awt.Desktop
import java.awt.EventQueue
import java.net.URI

// 电脑版用这份清单的触屏版; 还没接的系统功能给「不支持」(用到它的项不显示).

internal actual fun appLanguageTag(context: Context): String? = null

internal actual fun setAppLanguage(context: Context, tag: String) {}

internal actual fun hasTouchscreen(context: Context): Boolean = false

internal actual fun displayModes(context: Context): List<TvDisplayMode> = emptyList()

internal actual val dynamicColorSupported: Boolean get() = false

internal actual fun openUrlInBrowser(context: Context, url: String): Boolean =
    runCatching { Desktop.getDesktop().browse(URI(url)) }.isSuccess

internal actual fun crashOnMainThread(error: Throwable) {
    EventQueue.invokeLater { throw error }
}

internal actual val logShareSupported: Boolean get() = false

internal actual suspend fun runLogShare(context: Context, onState: (LogLanShareState) -> Unit) {}

internal actual val logExportSupported: Boolean get() = false

internal actual fun currentLogFileExists(context: Context): Boolean = false

@Composable
internal actual fun LogExport(onDone: () -> Unit) {
    LaunchedEffect(Unit) { onDone() }
}

// 电脑版: 有 BT 引擎; 关窗口退出, 没有返回键; 播放器没有声音直通与隧道播放; 鼠标与快捷键是固定的 (没有长按、双击可选);
// 离开窗口不进小窗; 播放按标签各自留着; 点卡片做什么是固定的
internal actual val platformSettingsCapabilities: TvSettingsCapabilities = TvSettingsCapabilities(
    torrent = true,
    appExit = false,
    audioOutput = false,
    holdFastForward = false,
    doubleTap = false,
    backgroundBehavior = false,
    retainPlaybackSession = false,
    posterConfirm = false,
    videoEnhancement = TvVideoEnhancementSupport.Risky,
)
