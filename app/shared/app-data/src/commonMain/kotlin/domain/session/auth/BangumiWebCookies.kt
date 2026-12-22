/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.session.auth

import kotlinx.serialization.Serializable
import me.him188.ani.app.data.models.preference.BangumiMirrorHosts
import me.him188.ani.app.domain.foundation.BangumiRouting
import me.him188.ani.app.domain.mediasource.web.captcha.CaptchaBrowserFactory

/**
 * Bangumi 网站 (bgm.tv) 的网页登录: 网站下发的 cookie ([cookies], 登录态是其中的 `chii_auth`) 与当时用的 User-Agent ([userAgent]).
 *
 * `chii_auth` 由网站按 User-Agent 解开, 换一个 UA 就当没登录, 所以带着它发请求必须用同一个 [userAgent].
 * 有两处来源: 账号密码登录时 [BangumiWebLogin] 拿到的 (存在 `TokenSave.bangumiWeb`, 退出登录一起清),
 * 与应用内浏览器里登着的 ([bangumiWebCookies]). 发单集吐槽走网站自己的评论框, 认的就是它 (见 `BangumiWebCommentPoster`).
 */
@Serializable
data class BangumiWebCookies(
    val cookies: Map<String, String>,
    val userAgent: String,
) {
    /** 带着网站的登录态. */
    val loggedIn: Boolean get() = !cookies[BangumiWebLogin.LOGIN_COOKIE].isNullOrEmpty()

    /** `Cookie` 请求头. */
    fun header(): String = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }

    /** 只列 cookie 名: 值等于账号的登录态, 不进日志. */
    override fun toString(): String = "BangumiWebCookies(names=${cookies.keys}, userAgent=$userAgent)"
}

/**
 * 应用内网页能登录 Bangumi 网站的地址, 按尝试顺序: 浏览器打得开、直达主站、不经第三方的线路的网页根 (官方是 bgm.tv).
 * 加密直连浏览器做不了, 只开着它与社区镜像时为空.
 */
fun BangumiRouting.webLoginSites(): List<String> =
    routes.filter { it.browsable && it.servesMainSite && !it.thirdParty }
        .map { "https://" + (it.webRoot ?: BangumiMirrorHosts.ORIGIN_ROOT) }
        .distinct()

/**
 * 应用内浏览器里登着的 Bangumi 网页登录 (在应用内网页里授权登录过、或在那里登录过网站); 没有登录态、或这个平台没有浏览器时为 `null`.
 *
 * 浏览器的 cookie 是整机共用的 (所有实例一份), 所以新开一个实例读 [sites] 上的 cookie, 读完就关.
 * 新实例不指定 User-Agent, 与应用内授权、网页登录弹窗用的是同一个 (平台浏览器的默认值).
 */
suspend fun CaptchaBrowserFactory.bangumiWebCookies(sites: List<String>): BangumiWebCookies? {
    if (!isSupported) return null
    val browser = create(userAgent = null)
    return try {
        val cookies = browser.collectCookies(sites).associate { it.name to it.value }
        BangumiWebCookies(cookies, browser.userAgent).takeIf { it.loggedIn }
    } finally {
        browser.close()
    }
}
