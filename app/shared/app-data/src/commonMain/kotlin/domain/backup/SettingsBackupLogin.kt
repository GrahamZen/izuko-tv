/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.backup

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.repository.RepositoryAuthorizationException
import me.him188.ani.app.data.repository.user.TokenSave
import me.him188.ani.app.domain.session.SessionManager
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * 用备份里的 Bangumi 登录来登录。先问一次 Bangumi 认不认: 导出后退出登录、重新登录过, 那份令牌就撤掉了, 照写的话应用以为登录着, 请求却全被拒。
 *
 * @param verify 用令牌请求一次 Bangumi; 不认时抛 [RepositoryAuthorizationException]
 * @param restore 写进这台设备 ([SessionManager.restoreSession])
 */
class SettingsBackupLogin(
    private val verify: suspend (accessToken: String) -> Unit,
    private val refresher: SessionManager.SessionRefresher,
    private val restore: suspend (TokenSave) -> Unit,
    private val timeout: Duration = 10.seconds,
    private val clock: () -> Long = { currentTimeMillis() },
) {
    private val logger = logger<SettingsBackupLogin>()

    /** Bangumi 不认时返回 false, 这台设备上原来的登录留着。连不上 Bangumi 时问不了, 照写 */
    suspend fun signIn(login: TokenSave): Boolean {
        restore(usable(login) ?: return false)
        return true
    }

    /** 能写进来的登录, 到期的已经续好; Bangumi 不认为 null */
    private suspend fun usable(login: TokenSave): TokenSave? = try {
        withTimeoutOrNull(timeout) { verifyOrRenew(login) } ?: login
    } catch (e: CancellationException) {
        throw e
    } catch (_: RepositoryAuthorizationException) {
        logger.info { "Settings backup: Bangumi rejected the login in the file" }
        null
    } catch (e: Exception) {
        logger.info { "Settings backup: could not check the Bangumi login (${e::class.simpleName}), importing it as is" }
        login
    }

    private suspend fun verifyOrRenew(login: TokenSave): TokenSave {
        val refreshToken = login.refreshToken
        login.accessTokens?.takeIf { it.expiresAtMillis > clock() }?.bangumiAccessToken?.let { token ->
            try {
                verify(token)
                return login
            } catch (e: RepositoryAuthorizationException) {
                if (refreshToken == null) throw e
            }
        }
        val renewed = refresher.refresh(refreshToken ?: throw RepositoryAuthorizationException("the login has expired"))
        return login.copy(
            refreshToken = renewed.refreshToken,
            accessTokens = TokenSave.AccessTokens(renewed.tokens.bangumiAccessToken, renewed.tokens.aniAccessToken, renewed.tokens.expiresAtMillis),
        )
    }
}
