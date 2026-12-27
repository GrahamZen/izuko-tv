/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.serialization.Serializable

/**
 * 一方没登录 Bangumi 时, 用另一方的账号替它登录 (docs/contributing/code/tv-sync.md「帮对方登录」).
 *
 * 不搬登录本身: 已登录的那台替对方另生成一份个人令牌 ([TvSyncLoginAccount.issue]), 各用各的, 续期、退出都不影响另一台.
 * 手机 (发起的一头, [TvSyncLogins]) POST [TvSyncLogin.PATH], 对面 [TvSyncLoginResponder] 答. 手机的账号给对面: 手机生成好交过去 ([TvLoginRequest.GIVE]);
 * 对面的账号给手机: 对面当场生成一份回过来 ([TvLoginRequest.TAKE]). 两种都只在发起的这台上点一次: 配对时已经在对面屏幕上看过配对码.
 */
object TvSyncLogin {
    const val PATH = "api/sync/login"
}

enum class TvLoginStatus { LOCAL, SIGNED_OUT, SIGNED_IN }

/**
 * 一台设备此刻的用户在 Bangumi 登录上是什么样.
 *
 * @property account 登着的账号的昵称
 * @property tokenName 替它生成的令牌叫什么: 每台设备一个, 同一台再来时先撤掉旧的
 * @property canGive 能替别的设备生成令牌
 * @property canTake 收得下别的设备给的令牌
 */
@Serializable
data class TvLoginSide(
    val status: TvLoginStatus,
    val account: String = "",
    val tokenName: String = "",
    val canGive: Boolean = false,
    val canTake: Boolean = false,
)

/** 能帮上的一处: [toPeer] = 用这台的账号登录 [root] 那台, 否则用它的账号登录这台; [account] 是那个账号的昵称 */
data class TvLoginOffer(val root: String, val toPeer: Boolean, val account: String)

/** 这台 ([here]) 与 [root] 那台 ([peer]) 一方登录了、另一方没登录, 而且做得到时有; 本地用户、两边都登录了或都没登录、生成不了或收不下令牌的没有 */
internal fun tvLoginOffer(root: String, here: TvLoginSide, peer: TvLoginSide): TvLoginOffer? = when {
    here.status == TvLoginStatus.SIGNED_IN && peer.status == TvLoginStatus.SIGNED_OUT ->
        if (here.canGive && peer.canTake) TvLoginOffer(root, toPeer = true, here.account) else null

    here.status == TvLoginStatus.SIGNED_OUT && peer.status == TvLoginStatus.SIGNED_IN ->
        if (peer.canGive && here.canTake) TvLoginOffer(root, toPeer = false, peer.account) else null

    else -> null
}

/** 勾选页那一行说的是哪几处: 这台没登录时只用一台的账号 (先是连着的 [target]), 登录了时是没登录的那几台 */
fun tvLoginOffersToShow(offers: Map<String, TvLoginOffer>, target: String?): List<TvLoginOffer> {
    val here = offers.values.filterNot { it.toPeer }
    return if (here.isEmpty()) offers.values.toList() else listOf(here.firstOrNull { it.root == target } ?: here.first())
}

/** 这台设备的 Bangumi 登录: 是什么样、替别的设备生成令牌、用别的设备给的登录 */
interface TvSyncLoginAccount {
    suspend fun side(): TvLoginSide

    /** 替令牌名是 [tokenName] 的那台生成一份; 没成为 null */
    suspend fun issue(tokenName: String): String?

    /** 用 [token] 登录这台; 返回成没成 */
    suspend fun signIn(token: String): Boolean
}

/**
 * @property op 下面几种之一
 * @property tokenName [TAKE]: 发起的那台的 [TvLoginSide.tokenName]
 * @property token [GIVE]: 替对面生成的令牌
 */
@Serializable
internal data class TvLoginRequest(
    val op: String,
    val tokenName: String = "",
    val token: String = "",
) {
    companion object {
        /** 对面登没登录, 回 [TvLoginResponse.side] */
        const val STATE = "state"
        const val GIVE = "give"
        const val TAKE = "take"
    }
}

/**
 * @property ok 办成了 (问状态的总是 true)
 * @property token [TvLoginRequest.TAKE] 要的令牌
 */
@Serializable
internal data class TvLoginResponse(
    val ok: Boolean,
    val side: TvLoginSide? = null,
    val token: String = "",
)
