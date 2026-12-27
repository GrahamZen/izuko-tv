/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** 帮对方 (或这台) 登录: 正在登、上次没成 (连不上对面、连不上 Bangumi、令牌没生成成) */
enum class TvLoginProgress { WORKING, FAILED }

/**
 * 一方没登录时的帮忙登录, 手机 (发起的) 这一头 (见 [TvSyncLogin]): 同步因为没登录停下时看看帮不帮得上 ([check]), 用户在「与其他设备同步」那一页勾选了就登 ([signIn]).
 *
 * @param post 发到哪台 (控制台地址) 的 [TvSyncLogin.PATH], 连不上时为 null
 */
class TvSyncLogins(
    private val account: () -> TvSyncLoginAccount,
    private val post: suspend (root: String, json: String, timeout: Duration) -> String?,
) {
    private val logger = logger<TvSyncLogins>()

    private val _offers = MutableStateFlow<Map<String, TvLoginOffer>>(emptyMap())

    /** 帮得上的几处 (控制台地址 → 怎么帮) */
    val offers: StateFlow<Map<String, TvLoginOffer>> = _offers.asStateFlow()

    private val _progress = MutableStateFlow<TvLoginProgress?>(null)

    /** 没在登、也没有要告诉用户的为 null */
    val progress: StateFlow<TvLoginProgress?> = _progress.asStateFlow()

    /** 与 [root] 那台因为一方没登录停下了: 帮不帮得上 */
    suspend fun check(root: String): Boolean {
        val here = account().side()
        val peer = if (here.status == TvLoginStatus.LOCAL) null else send(root, TvLoginRequest(TvLoginRequest.STATE))?.side
        val offer = peer?.let { tvLoginOffer(root, here, it) }
        _offers.update { if (offer == null) it - root else it + (root to offer) }
        return offer != null
    }

    /** 与 [root] 那台不是因为没登录停下的 */
    fun forget(root: String) = _offers.update { it - root }

    /** 配对过的只剩 [roots] 这几台 */
    fun keepOnly(roots: Set<String>) = _offers.update { it.filterKeys(roots::contains) }

    /** 上次没成的不再写着 */
    fun clearFailure() = _progress.update { if (it == TvLoginProgress.FAILED) null else it }

    /** 照 [offers] 登录, 一处一处来; 返回有没有登上的 */
    suspend fun signIn(offers: List<TvLoginOffer>): Boolean {
        var failed = false
        var signedIn = false
        _progress.value = TvLoginProgress.WORKING
        try {
            for (offer in offers) {
                val ok = try {
                    if (offer.toPeer) giveTo(offer.root) else takeFrom(offer.root)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.warn(e) { "Helping with the Bangumi login failed" }
                    false
                }
                logger.info { "Bangumi login ${if (offer.toPeer) "for" else "from"} a paired device: $ok" }
                if (ok) {
                    signedIn = true
                    // 这台登上以后, 别的几台也不用再拿来登这台
                    _offers.update { all -> if (offer.toPeer) all - offer.root else all.filterValues { it.toPeer } }
                } else {
                    failed = true
                }
            }
        } finally {
            _progress.value = if (failed) TvLoginProgress.FAILED else null
        }
        return signedIn
    }

    /** 用这台的账号登录 [root] 那台 */
    private suspend fun giveTo(root: String): Boolean {
        val peer = send(root, TvLoginRequest(TvLoginRequest.STATE))?.side ?: return false
        if (peer.status == TvLoginStatus.SIGNED_IN) return true
        if (peer.status == TvLoginStatus.LOCAL || peer.tokenName.isBlank()) return false
        val token = account().issue(peer.tokenName) ?: return false
        return send(root, TvLoginRequest(TvLoginRequest.GIVE, token = token), LOGIN_TIMEOUT)?.ok == true
    }

    /** 用 [root] 那台的账号登录这台 */
    private suspend fun takeFrom(root: String): Boolean {
        val here = account().side()
        if (here.status == TvLoginStatus.SIGNED_IN) return true
        val answer = send(root, TvLoginRequest(TvLoginRequest.TAKE, tokenName = here.tokenName), LOGIN_TIMEOUT)
        return answer?.ok == true && account().signIn(answer.token)
    }

    private suspend fun send(root: String, request: TvLoginRequest, timeout: Duration = ASK_TIMEOUT): TvLoginResponse? =
        post(root, TvSyncJson.encodeToString(TvLoginRequest.serializer(), request), timeout)
            ?.let { runCatching { TvSyncJson.decodeFromString(TvLoginResponse.serializer(), it) }.getOrNull() }

    private companion object {
        val ASK_TIMEOUT = 8.seconds

        /** 对面生成令牌、用收到的令牌登录都要先问 Bangumi */
        val LOGIN_TIMEOUT = 60.seconds
    }
}
