/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android

import android.content.Context
import me.him188.ani.app.domain.torrent.service.TorrentServiceLogging
import me.him188.ani.app.platform.AndroidLoggingConfigurator
import me.him188.ani.app.platform.AppStartupTasks
import me.him188.ani.app.ui.settings.tabs.log.getLogsDir

/**
 * 配日志 (写进 [getLogsDir] 下这个进程自己的那份, 见 [AndroidLoggingConfigurator], 也进 logcat) 并记一行启动. BT 服务进程 ([inTorrentService]) 在后台线程配,
 * 不挡服务挂前台通知 (见 [TorrentServiceLogging]); 别的进程照旧当场配好
 */
internal fun Context.configureAppLogging(inTorrentService: Boolean) {
    val configure = {
        val name = if (inTorrentService) AndroidLoggingConfigurator.TORRENT_SERVICE_LOG else AndroidLoggingConfigurator.MAIN_LOG
        AndroidLoggingConfigurator.configure(getLogsDir().absolutePath, name)
        AppStartupTasks.printVersions()
    }
    if (inTorrentService) TorrentServiceLogging.configureInBackground(configure) else configure()
}
