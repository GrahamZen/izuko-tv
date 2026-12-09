/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import kotlinx.coroutines.CoroutineScope
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.utils.io.resolve
import org.koin.core.module.Module

/**
 * 手机遥控电视 (docs/contributing/code/tv-remote.md): 连着哪台电视、绑定过哪些电视、这台手机的几项偏好存在数据目录里三个小文件里, 跟设备走 (不分用户);
 * 启动就读出来, 打开播放页时已经知道要不要接电视.
 */
internal fun Module.tvRemote(getContext: () -> Context, coroutineScope: CoroutineScope) {
    single<TvRemoteLink>(createdAtStart = true) {
        val dir = getContext().files.dataDir
        TvRemoteLink(
            file = dir.resolve("tv-remote.json"),
            knownFile = dir.resolve("tv-remote-known.json"),
            prefsFile = dir.resolve("tv-remote-prefs.json"),
            scope = coroutineScope,
        )
    }
}
