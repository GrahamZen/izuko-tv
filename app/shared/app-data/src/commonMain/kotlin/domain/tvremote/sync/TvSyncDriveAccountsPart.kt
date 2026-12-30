/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.serialization.Serializable
import me.him188.ani.app.data.models.preference.CloudDriveAccount
import me.him188.ani.app.data.models.preference.PikPakConfig
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.mediasource.clouddrive.LocalFolderDrive
import me.him188.ani.app.domain.tvremote.TvSyncJson

/**
 * 网盘登录: 在一台上登录了, 另一台跟着登录。只把登录带过去 —— 一边退出不影响另一边 ([TvSyncRemoval.KEEP]);
 * 两边都登录着的照后登录的那次, 不知道先后的各用各的。Cookie 会自己轮换, 放在附带数据里, 不算「改了」。
 */
internal class TvSyncDriveAccountsPart(private val settings: SettingsRepository) : TvSyncPart {
    override val item get() = TvSyncItem.DRIVE_ACCOUNTS

    override val changes: Flow<Unit> get() = merge(settings.cloudDriveAccounts.flow.map { }, settings.pikpakConfig.flow.map { })

    override fun removalOf(key: String): TvSyncRemoval = TvSyncRemoval.KEEP
    override fun unsettledOf(key: String): TvSyncUnsettled = TvSyncUnsettled.LEAVE

    override suspend fun read(): Map<String, TvSyncLocal> = buildMap {
        for ((driveId, account) in settings.cloudDriveAccounts.flow.first().accounts) {
            // 本地文件夹不用登录, 存着的账号里只有一个占位的名字 (见 LocalFolderDrive.ACCOUNT_NAME)
            if (!account.isLoggedIn || LocalFolderDrive.isLocalFolder(driveId)) continue
            put(
                DRIVE + driveId,
                TvSyncLocal(
                    TvSyncJson.encodeToJsonElement(Login.serializer(), Login(account.username, account.loggedInAt)),
                    at = account.loggedInAt,
                    extra = TvSyncJson.encodeToJsonElement(
                        CloudDriveAccount.serializer(),
                        // 只带登录: 别的 (指定过的文件夹、读过的视频信息、播放方式) 是那台设备自己的
                        CloudDriveAccount(
                            cookie = account.cookie,
                            username = account.username,
                            password = account.password,
                            nickname = account.nickname,
                            tier = account.tier,
                            loggedInAt = account.loggedInAt,
                        ),
                    ),
                ),
            )
        }
        val pikpak = settings.pikpakConfig.flow.first()
        if (pikpak.username.isNotBlank()) {
            put(PIKPAK, TvSyncLocal(TvSyncJson.encodeToJsonElement(PikPakLogin.serializer(), PikPakLogin(pikpak.enabled, pikpak.username, pikpak.password))))
        }
    }

    override suspend fun write(entries: Map<String, TvSyncEntry>) {
        val drives = entries.under(DRIVE).mapNotNull { (driveId, entry) ->
            entry.extra?.let { driveId to TvSyncJson.decodeFromJsonElement(CloudDriveAccount.serializer(), it) }
        }
        // 只在换账号时才有 (平时一边退出不影响另一边): 上一个账号的登录拿掉
        val signedOut = entries.under(DRIVE).filterValues { it.gone }.keys
        if (drives.isNotEmpty() || signedOut.isNotEmpty()) settings.cloudDriveAccounts.update {
            val without = signedOut.fold(this) { accounts, driveId -> accounts.with(driveId, CloudDriveAccount(playbackMode = accounts.of(driveId).playbackMode)) }
            drives.fold(without) { accounts, (driveId, login) -> accounts.with(driveId, accounts.of(driveId).loggedInAs(login)) }
        }
        entries[PIKPAK]?.let { entry ->
            val login = if (entry.gone) PikPakLogin(enabled = false, username = "", password = "") else TvSyncJson.decodeFromJsonElement(PikPakLogin.serializer(), entry.value)
            settings.pikpakConfig.update { withLogin(login) }
        }
    }

    /** 换成 [login] 的登录; 指定过的文件夹等只在同一个账号里有效 */
    private fun CloudDriveAccount.loggedInAs(login: CloudDriveAccount): CloudDriveAccount {
        val sameAccount = isLoggedIn && username == login.username && nickname == login.nickname
        val base = if (sameAccount) this else CloudDriveAccount(playbackMode = playbackMode)
        return base.copy(
            cookie = login.cookie,
            username = login.username,
            password = login.password,
            nickname = login.nickname,
            tier = login.tier,
            loggedInAt = login.loggedInAt,
        )
    }

    /** 刷新用的凭据是那台设备登录时拿的, 换了登录要重新拿 */
    private fun PikPakConfig.withLogin(login: PikPakLogin) =
        copy(enabled = login.enabled, username = login.username, password = login.password, refreshToken = "")

    @Serializable
    private data class Login(val username: String = "", val loggedInAt: Long = 0)

    @Serializable
    private data class PikPakLogin(val enabled: Boolean, val username: String, val password: String)

    private companion object {
        const val DRIVE = "drive:"
        const val PIKPAK = "pikpak"
    }
}
