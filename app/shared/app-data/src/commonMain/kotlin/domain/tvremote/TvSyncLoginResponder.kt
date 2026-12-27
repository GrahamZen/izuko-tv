/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/** 被连的那一头答 [TvSyncLogin.PATH]: 别人的账号登录这台, 收下就登; 用这台的账号登录别的设备, 当场生成一份令牌回给它. 令牌不存、不写日志. */
class TvSyncLoginResponder(private val account: () -> TvSyncLoginAccount) {
    private val logger = logger<TvSyncLoginResponder>()

    /** 读不懂时 `ok` 为 false */
    suspend fun answer(data: String?): JsonObject {
        val request = data?.let { runCatching { TvSyncJson.decodeFromString(TvLoginRequest.serializer(), it) }.getOrNull() }
        val response = when (request?.op) {
            TvLoginRequest.STATE -> TvLoginResponse(ok = true, side = account().side())
            TvLoginRequest.GIVE -> TvLoginResponse(signIn(request.token))
            TvLoginRequest.TAKE -> issue(request.tokenName).let { TvLoginResponse(ok = it != null, token = it.orEmpty()) }
            else -> TvLoginResponse(ok = false)
        }
        return TvSyncJson.encodeToJsonElement(TvLoginResponse.serializer(), response).jsonObject
    }

    private suspend fun signIn(token: String): Boolean = when (account().side().status) {
        TvLoginStatus.LOCAL -> false
        // 这会儿自己登录了: 照它的来
        TvLoginStatus.SIGNED_IN -> true
        TvLoginStatus.SIGNED_OUT -> token.isNotBlank() && account().signIn(token).also { logger.info { "Signed in with a token from a paired device: $it" } }
    }

    private suspend fun issue(tokenName: String): String? {
        val side = account().side()
        if (side.status != TvLoginStatus.SIGNED_IN || !side.canGive || tokenName.isBlank()) return null
        return account().issue(tokenName).also { logger.info { "Issued a Bangumi token for a paired device: ${it != null}" } }
    }
}
