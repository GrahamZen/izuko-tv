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
import me.him188.ani.app.domain.tvremote.TV_SYNC_FIELD
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemoteNearby
import me.him188.ani.app.domain.tvremote.TvRemoteNotices
import me.him188.ani.app.domain.tvremote.TvRemoteSync
import me.him188.ani.app.domain.tvremote.TvSyncLogin
import me.him188.ani.app.domain.tvremote.TvSyncLogins
import me.him188.ani.app.domain.tvremote.pairingAccountOf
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
    // 附近的电视与第一次连接 (见 tv-remote.md「附近的电视」)
    single<TvRemoteNearby> {
        val koin = getKoin()
        TvRemoteNearby(browser = { platformLanServiceBrowser }, account = { pairingAccountOf(koin.get()) })
    }
    // 连上电视时同步观看数据 (见 tv-remote.md「连上电视时同步」): 启动就看着连着的那台, 有了就同步, 之后两边有新的播放记录也同步
    single<TvRemoteSync>(createdAtStart = true) {
        val koin = getKoin()
        TvRemoteSync(
            link = get(),
            store = { koin.get() },
            items = { koin.get() },
            logins = TvSyncLogins(
                account = { koin.get() },
                post = { root, json, timeout -> koin.get<TvRemoteLink>().console(root).postForStatus(TvSyncLogin.PATH, TV_SYNC_FIELD to json, timeout = timeout)?.second },
            ),
            scope = coroutineScope,
        )
    }
    // 连着的电视上的通知 (见 notices.md「配对的手机与平板」): 顶上「电视」按钮的数字、面板里的列表、横幅
    single<TvRemoteNotices> { TvRemoteNotices(link = get(), sync = get(), scope = coroutineScope) }
}
