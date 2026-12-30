/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.him188.ani.app.domain.tvremote.TvRemoteSelf
import me.him188.ani.app.domain.tvremote.platformTvRemoteSelf
import me.him188.ani.app.ui.foundation.tv.TvInterfaceModeGate

/** 安卓手机与平板给别的设备连的那一头是 Web 控制台: 配对过的设备之后也能来同步 (见 app-data 的 TvPeers). */
private class ConsoleRemoteSelf(private val context: Context, override val id: String) : TvRemoteSelf {
    override val name: String get() = RemotePhonePlayback.deviceName(context)
    override val sharesDownloads: Boolean get() = true

    override suspend fun root(): String? = withContext(Dispatchers.IO) { TvRemoteControl.currentUrl() }
}

/** [id] 是这台的设备编号 (见 [TvRemoteDiscovery.tvId]); 电视界面不去连别的设备, 不把自己交出去. */
internal fun attachConsoleRemoteSelf(context: Context, id: String) {
    val app = context.applicationContext
    val self = ConsoleRemoteSelf(app, id)
    platformTvRemoteSelf = { self.takeIf { TvInterfaceModeGate.isTabletMode(app) } }
}
