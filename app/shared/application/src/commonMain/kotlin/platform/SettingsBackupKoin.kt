/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.repository.user.AccessTokenSession
import me.him188.ani.app.data.repository.user.TokenRepository
import me.him188.ani.app.data.repository.user.UserRepository
import me.him188.ani.app.domain.backup.SettingsBackup
import me.him188.ani.app.domain.backup.SettingsBackupLogin
import me.him188.ani.app.domain.backup.SettingsBackupUser
import me.him188.ani.app.domain.backup.TvSyncStoreWatching
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.session.BangumiSessionRefresher
import me.him188.ani.app.domain.session.SessionManager
import me.him188.ani.app.domain.session.auth.BangumiOAuthClient
import me.him188.ani.app.domain.session.auth.BangumiOAuthRelayClient
import me.him188.ani.app.domain.tvremote.TvSyncStore
import org.koin.core.module.Module
import kotlin.time.Duration.Companion.seconds

/** 设置的导出与导入 (docs/contributing/code/settings-backup.md) */
internal fun Module.settingsBackup(getContext: () -> Context) {
    single<SettingsBackup> {
        val koin = getKoin()
        SettingsBackup(
            settings = get(),
            danmakuRules = get(),
            tokens = get(),
            items = get(),
            watching = TvSyncStoreWatching(get(), get()),
            subscriptions = get(),
            currentUser = { currentBackupUser(koin.get(), koin.get(), koin.get()) },
            deviceName = { getContext().deviceDisplayName() },
            localFolders = localFolderRoots(),
            signIn = SettingsBackupLogin(
                verify = { koin.get<BangumiOAuthClient>().verifyToken(it) },
                refresher = BangumiSessionRefresher({ koin.get() }, { koin.get<BangumiOAuthRelayClient>() }),
                restore = { koin.get<SessionManager>().restoreSession(it) },
            )::signIn,
        )
    }
}

private suspend fun currentBackupUser(tokens: TokenRepository, users: UserRepository, store: TvSyncStore): SettingsBackupUser? {
    val profile = UserProfiles.current
    if (profile.isLocal) return SettingsBackupUser(local = true, name = profile.name)
    if (tokens.session.first() !is AccessTokenSession) return store.ownerId()?.let { SettingsBackupUser(local = false, bangumiId = it) }
    val self = withTimeoutOrNull(USER_TIMEOUT) { users.selfInfoFlow.filterNotNull().first() } ?: return null
    return SettingsBackupUser(local = false, bangumiId = self.id, name = self.nickname)
}

/** 登录状态刚启动时还没定下来, 等一会儿; 到点就不写是谁的 */
private val USER_TIMEOUT = 3.seconds
