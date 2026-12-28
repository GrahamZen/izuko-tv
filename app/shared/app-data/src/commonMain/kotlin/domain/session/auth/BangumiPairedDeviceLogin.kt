/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.session.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.repository.user.AccessTokenSession
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.data.repository.user.TokenRepository
import me.him188.ani.app.data.repository.user.UserRepository
import me.him188.ani.app.domain.foundation.BangumiEndpointProvider
import me.him188.ani.app.domain.foundation.BangumiLoginPath
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.session.isExpired
import me.him188.ani.app.domain.tvremote.TvLoginSide
import me.him188.ani.app.domain.tvremote.TvLoginStatus
import me.him188.ani.app.domain.tvremote.TvSyncLoginAccount
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.time.Duration.Companion.seconds

/**
 * 配对过的设备之间帮忙登录 (docs/contributing/code/tv-sync.md「帮对方登录」) 用的这台的 Bangumi 登录: 令牌由 [BangumiWebLogin.issueToken] 生成,
 * 收到的经 [BangumiOAuthManager.loginWithPersonalToken] 登录, 与账号密码登录是同一种会话.
 */
class BangumiPairedDeviceLogin(
    private val tokens: TokenRepository,
    private val users: UserRepository,
    private val settings: SettingsRepository,
    private val endpoints: BangumiEndpointProvider,
    private val webLogin: BangumiWebLogin,
    private val oauth: BangumiOAuthManager,
) : TvSyncLoginAccount {
    private val logger = logger<BangumiPairedDeviceLogin>()

    override suspend fun side(): TvLoginSide {
        if (UserProfiles.current.isLocal) return TvLoginSide(TvLoginStatus.LOCAL)
        val session = tokens.session.first() as? AccessTokenSession
            ?: return TvLoginSide(
                TvLoginStatus.SIGNED_OUT,
                tokenName = webLogin.tokenName,
                // 只剩社区镜像连得上、又不许凭证经过它: 拿到令牌也用不了
                canTake = !endpoints.viaThirdPartyMirror.value || settings.bangumiEndpointSettings.flow.first().allowCredentialsViaMirror,
            )
        val self = withTimeoutOrNull(SELF_TIMEOUT) { users.selfInfoFlow.filterNotNull().first() }
        return TvLoginSide(
            TvLoginStatus.SIGNED_IN,
            account = self?.nickname?.ifBlank { null } ?: self?.bangumiUsername.orEmpty(),
            tokenName = webLogin.tokenName,
            // 生成令牌要直达 Bangumi 主站
            canGive = self != null && !session.tokens.isExpired() && endpoints.loginPath.value != BangumiLoginPath.PERSONAL_TOKEN &&
                    BangumiWebLogin.available(endpoints.routing.first()),
        )
    }

    override suspend fun issue(tokenName: String): String? = try {
        when (val result = webLogin.issueToken(tokenName)) {
            is BangumiWebLogin.Result.Token -> result.token
            else -> null.also { logger.info { "bgm-direct: 替配对过的设备生成令牌没成: $result" } }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.info { "bgm-direct: 替配对过的设备生成令牌失败 (${e::class.simpleName})" }
        null
    }

    override suspend fun signIn(token: String): Boolean {
        // 这台上开着的授权页作废
        oauth.cancel()
        return oauth.loginWithPersonalToken(token, BangumiWebLogin.TOKEN_DAYS) == null
    }

    private companion object {
        val SELF_TIMEOUT = 3.seconds
    }
}
