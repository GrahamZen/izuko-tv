/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.session.auth

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.content.TextContent
import io.ktor.http.contentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.IOException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.him188.ani.app.data.models.preference.BangumiMirrorHosts
import me.him188.ani.app.data.models.preference.ProxyConfig
import me.him188.ani.app.data.network.setCookieHeaders
import me.him188.ani.app.domain.foundation.BangumiEchTransport
import me.him188.ani.app.domain.foundation.BangumiLoginPath
import me.him188.ani.app.domain.foundation.BangumiRoute
import me.him188.ani.app.domain.foundation.BangumiRouting
import me.him188.ani.app.domain.media.fetch.toClientProxyConfig
import me.him188.ani.utils.ktor.engineFallbackDns
import me.him188.ani.utils.ktor.getPlatformKtorEngine
import me.him188.ani.utils.ktor.proxy
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random

/**
 * 在电视上替用户登录 Bangumi 网页并生成个人令牌 ([BangumiLoginPath.TV_WEB_LOGIN]): 用户在 Web 控制台填邮箱、密码与验证码,
 * 电视经它连得上的线路登录, 再像官网「个人令牌」页那样生成一个 [TOKEN_DAYS] 天的令牌, 交给
 * [BangumiOAuthManager.loginWithPersonalToken]. 个人令牌不用续期, 之后只剩镜像能连时也照样能用.
 *
 * 令牌名带这台电视的标识 ([tokenName]): 生成之前先撤掉同名的旧令牌 (重装、重新登录留下的), 退出登录时撤掉自己的
 * ([revokeOnLogout]), 用户的令牌列表里不会越积越多. 撤销后 bgm 服务端最长还会认它一天 (认证结果缓存 24 小时).
 *
 * **只走代理得了主站、又不经第三方的线路** (官方 / 自建 / 加密直连, 见 [BangumiRoute.servesMainSite] 与 [BangumiRoute.thirdParty]):
 * 账号密码只经过手机到电视这段局域网, 再直达 bgm. 一条都没有 (只开着社区镜像) 时这条路不可用.
 *
 * 用的是 bgm 网站本身的表单: 登录页的 `formhash` 与图片验证码 (`/signup/captcha`, 与会话 cookie 绑定, 提交一次就作废),
 * `/FollowTheRabbit` 登录成功时下发 `chii_auth`. 生成令牌的接口 (next 子域 `/demo/access-tokens`) 认这个 cookie,
 * 但它与登录时的 User-Agent 绑在一起: 登录与生成必须用同一个客户端. 生成还要带新建令牌页下发的 CSRF 令牌
 * (见 [createToken]). 网站改版时这里跟着改.
 *
 * cookie 与跳转自己管 ([newClient] 不跟跳转、不存 cookie): 共用客户端按请求的域名存 cookie, 加密直连改写过的域名
 * 对不上 bgm 下发的 `.bgm.tv`.
 *
 * 登录成功时把网站的登录态连同 User-Agent ([USER_AGENT]) 交给 [saveWebCookies] 存下 (见 [BangumiWebCookies]):
 * 发单集吐槽走网站自己的评论框, 要的是它. 只为发吐槽登录网站时不生成令牌 ([submit] 的 `generateToken`).
 *
 * 已经登录的设备还能用自己的令牌替配对过的设备生成一个 ([issueToken]), 不用再输账号密码.
 */
class BangumiWebLogin(
    /** 每次开始新建一个: 不跟跳转、不存 cookie、能连加密直连的域名, User-Agent 用给的 (见 [createBangumiWebLoginClient]). */
    private val newClient: suspend (userAgent: String) -> HttpClient,
    /** 当前的线路 (见 `BangumiEndpointProvider.routing`). */
    private val routing: suspend () -> BangumiRouting,
    /** 某条线路连接失败时有没有补救 (加密直连的配置过期了就换新的), 与 `BangumiRoutingFeatureHandler` 的同名参数一样. */
    private val recover: suspend (route: BangumiRoute, cause: Throwable) -> Boolean = { _, _ -> false },
    /** 生成的令牌在 Bangumi「个人令牌」列表里的名字, 每台电视一个 (`Izuko TV · 型号 设备号`). */
    val tokenName: String = TOKEN_NAME,
    /** 当前会话的令牌 (退出登录时撤掉自己的令牌、替别的设备生成令牌用它); 没登录为 `null`. */
    private val currentToken: suspend () -> String? = { null },
    /** 登录成功后存下网站的登录态 (见 [BangumiWebCookies]). */
    private val saveWebCookies: suspend (BangumiWebCookies) -> Unit = {},
    /** 退出登录时在后台撤销令牌, 不让退出等网络. */
    private val scope: CoroutineScope? = null,
    private val random: Random = Random.Default,
) {
    private val logger = logger<BangumiWebLogin>()

    /** 验证码图片. */
    class Captcha(val bytes: ByteArray, val contentType: String)

    sealed interface Result {
        /** 登录并生成了令牌, [validDays] 天后过期. */
        data class Token(val token: String, val validDays: Int) : Result

        /**
         * bgm 拒绝了 (密码或验证码不对、错太多次被暂时锁住…). [message] 是 bgm 页面上的原话, 没取到时为 `null`.
         * 验证码提交一次就作废, 再试要换一张 ([newCaptcha]).
         */
        data class Rejected(val message: String?) : Result

        /** 登录成功了, 生成令牌没成. [message] 是接口回的原话, 没取到时为 `null`. */
        data class TokenFailed(val message: String?) : Result

        /** 只登录了网站 (`generateToken = false`), 登录态已存下. */
        data object WebLoggedIn : Result
    }

    /** 现在没有能直达 Bangumi 主站、又不经第三方的线路 (只开着社区镜像). */
    class NoRouteException : IllegalStateException("No route reaches the Bangumi main site without a third party")

    /** 还没 [start] 就提交 / 换验证码 (或那一次已经结束). */
    class NotStartedException : IllegalStateException("Bangumi web login was not started")

    /** 一次登录: 选好的线路与网站下发的 cookie. */
    private class Session(val client: HttpClient, val route: BangumiRoute) {
        val base = "https://" + checkNotNull(route.hostFor(BangumiMirrorHosts.ORIGIN_ROOT))
        val nextBase = "https://" + checkNotNull(route.hostFor("next.${BangumiMirrorHosts.ORIGIN_ROOT}"))
        val cookies = linkedMapOf<String, String>()
        var formhash: String? = null

        fun webCookies() = BangumiWebCookies(cookies.toMap(), USER_AGENT)
    }

    private val lock = Mutex()
    private var session: Session? = null

    /**
     * 开始一次 (之前那次作废): 按顺序找一条打得开登录页的线路, 取一张验证码.
     *
     * @throws NoRouteException 没有能走的线路
     * @throws IOException 都连不上
     */
    suspend fun start(): Captcha = lock.withLock {
        closeSession()
        val routes = candidates(routing())
        if (routes.isEmpty()) throw NoRouteException()
        val client = newClient(USER_AGENT)
        var lastError: Throwable? = null
        for ((index, route) in routes.withIndex()) {
            val candidate = Session(client, route)
            try {
                candidate.openLoginPage(probe = index < routes.size - 1)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                logger.info { "bgm-direct: 网页登录在 ${route.label} 上打不开登录页 (${e::class.simpleName}), 试下一条" }
                continue
            }
            session = candidate
            logger.info { "bgm-direct: 网页登录走 ${route.label}" }
            return@withLock candidate.captcha()
        }
        client.close()
        throw IOException("Bangumi login page is unreachable on every route", lastError)
    }

    /**
     * 换一张验证码 (看不清, 或上一次提交之后它已作废). 重新打开登录页: `formhash` 与验证码要配同一次会话.
     *
     * @throws NotStartedException
     */
    suspend fun newCaptcha(): Captcha = lock.withLock {
        val current = session ?: throw NotStartedException()
        current.openLoginPage(probe = false)
        current.captcha()
    }

    /**
     * 提交登录; 成功则存下网站的登录态 ([saveWebCookies]), [generateToken] 时再生成令牌 (令牌生成成功才存登录态).
     *
     * @param generateToken `false` = 只登录网站 (为发单集吐槽), 成功回 [Result.WebLoggedIn]
     * @throws NotStartedException
     */
    suspend fun submit(email: String, password: String, captcha: String, generateToken: Boolean = true): Result = lock.withLock {
        val current = session ?: throw NotStartedException()
        val response = current.client.submitForm(
            current.base + "/FollowTheRabbit",
            Parameters.build {
                append("formhash", current.formhash.orEmpty())
                append("referer", "")
                append("dreferer", "")
                append("email", email)
                append("password", password)
                append("captcha_challenge_field", captcha)
                append("loginsubmit", "登录")
            },
        ) {
            cookieHeader(current)
            header(HttpHeaders.Referrer, "https://${BangumiMirrorHosts.ORIGIN_ROOT}/login")
        }
        current.absorbCookies(response)
        if (LOGIN_COOKIE !in current.cookies) {
            val message = pageMessage(response.bodyAsText())
            logger.info { "bgm-direct: 网页登录被拒: $message" }
            return@withLock Result.Rejected(message)
        }
        if (!generateToken) {
            logger.info { "bgm-direct: 网页登录成功 (只登网站), 存下登录态" }
            saveWebCookies(current.webCookies())
            closeSession()
            return@withLock Result.WebLoggedIn
        }
        logger.info { "bgm-direct: 网页登录成功, 生成个人令牌" }
        // 先撤掉这台电视以前生成的 (重装、重新登录留下的); 撤不掉不耽误这次登录
        try {
            current.revokeNamed(tokenName) { cookieHeader(current) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.info { "bgm-direct: 撤销旧令牌失败 (${e::class.simpleName}), 照常生成" }
        }
        val result = current.createToken(tokenName)
        if (result is Result.Token) {
            saveWebCookies(current.webCookies())
            closeSession()
        }
        result
    }

    /**
     * 用当前会话的令牌替名为 [name] 的设备 (它的 [tokenName]) 生成一个, 先撤掉它以前的. 按顺序试直达主站的线路.
     *
     * @return 没登录、没有能走的线路、接口拒绝时是 [Result.TokenFailed]
     * @throws IOException 都连不上
     */
    suspend fun issueToken(name: String): Result {
        val token = currentToken() ?: return Result.TokenFailed(null)
        val auth: HttpRequestBuilder.() -> Unit = { header(HttpHeaders.Authorization, "Bearer $token") }
        val routes = candidates(routing())
        if (routes.isEmpty()) return Result.TokenFailed(null)
        val client = newClient(USER_AGENT)
        try {
            var lastError: Throwable? = null
            for (route in routes) {
                try {
                    return try {
                        Session(client, route).replaceToken(name, auth)
                    } catch (e: IOException) {
                        if (!recover(route, e)) throw e
                        Session(client, route).replaceToken(name, auth)
                    }
                } catch (e: IOException) {
                    lastError = e
                    logger.info { "bgm-direct: 在 ${route.label} 上替别的设备生成令牌失败 (${e::class.simpleName}), 试下一条" }
                }
            }
            throw IOException("Bangumi token page is unreachable on every route", lastError)
        } finally {
            client.close()
        }
    }

    private suspend fun Session.replaceToken(name: String, auth: HttpRequestBuilder.() -> Unit): Result {
        // 两台设备报了同一个名字时不撤: 那是这台自己的
        if (name != tokenName) revokeNamed(name, auth)
        return createToken(name, auth)
    }

    /**
     * 退出登录前调用: 在后台撤掉这台电视生成的令牌 (按 [tokenName] 找, 用当前会话的令牌认证). 调用方不等结果, 撤不掉就算了
     * (一年后自己过期).
     *
     * @return 后台的那个任务; 没登录时为 `null`
     */
    suspend fun revokeOnLogout(): Job? {
        val token = currentToken() ?: return null
        val scope = scope ?: return null
        return scope.launch {
            try {
                val routes = candidates(routing())
                if (routes.isEmpty()) return@launch
                val client = newClient(USER_AGENT)
                try {
                    for (route in routes) {
                        try {
                            Session(client, route).revokeNamed(tokenName) { header(HttpHeaders.Authorization, "Bearer $token") }
                            return@launch
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            logger.info { "bgm-direct: 退出登录时在 ${route.label} 上撤销令牌失败 (${e::class.simpleName}), 试下一条" }
                        }
                    }
                } finally {
                    client.close()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.info { "bgm-direct: 退出登录时撤销令牌失败: ${e::class.simpleName}" }
            }
        }
    }

    /** 放弃这一次. */
    suspend fun cancel() {
        lock.withLock { closeSession() }
    }

    private fun closeSession() {
        session?.client?.close()
        session = null
    }

    /** 打开登录页, 记下 `formhash` 与 cookie. 加密直连握手被拒 (配置过期) 时换新配置再试一次. */
    private suspend fun Session.openLoginPage(probe: Boolean) {
        val response = try {
            fetch("/login", probe)
        } catch (e: IOException) {
            if (!recover(route, e)) throw e
            fetch("/login", probe)
        }
        val hash = formhash(response.bodyAsText())
            ?: throw IOException("Bangumi login page has no formhash (HTTP ${response.status.value})")
        formhash = hash
    }

    private suspend fun Session.captcha(): Captcha {
        // 地址末尾的数字只是防缓存, 与网站自己的写法一样
        val response = fetch("/signup/captcha?${random.nextLong(1_000_000_000_000L, 9_999_999_999_999L)}", probe = false)
        val bytes = response.readRawBytes()
        if (response.status.value != 200 || bytes.isEmpty()) {
            throw IOException("Bangumi captcha failed (HTTP ${response.status.value})")
        }
        return Captcha(bytes, response.contentType()?.toString() ?: "image/gif")
    }

    /**
     * 登录之后生成个人令牌, 同官网「新建个人令牌」页: 先打开新建页 (`/demo/access-token/create`), 它下发 `csrf-secret` cookie,
     * 页面表单里的 `csrf_token` 是同一个值; 提交时两样都带上 (bgm 拿它们防跨站伪造). 回应体是 JSON 字符串.
     *
     * 不带 `scope`: bgm 按默认权限 (收藏与目录的读写) 生成.
     *
     * @param auth 网页登录的 cookie 总是带上; 没有网页登录时在这里加上令牌
     */
    private suspend fun Session.createToken(name: String, auth: HttpRequestBuilder.() -> Unit = {}): Result {
        val page = client.get("$nextBase/demo/access-token/create") {
            cookieHeader(this@createToken)
            auth()
        }
        absorbCookies(page)
        val csrf = csrfToken(page.bodyAsText())
        if (page.status.value != 200 || csrf == null) {
            logger.info { "bgm-direct: 新建令牌页没有 CSRF 令牌 (HTTP ${page.status.value})" }
            return Result.TokenFailed(null)
        }
        val response = client.post("$nextBase/demo/access-tokens") {
            cookieHeader(this@createToken)
            auth()
            val body = buildJsonObject {
                put("name", name)
                put("days", TOKEN_DAYS)
                put("csrf_token", csrf)
            }
            setBody(TextContent(body.toString(), ContentType.Application.Json))
        }
        val text = response.bodyAsText()
        val token = text.trim().removeSurrounding("\"")
        if (response.status.value != 200 || !TOKEN.matches(token)) {
            logger.info { "bgm-direct: 生成个人令牌失败 (HTTP ${response.status.value})" }
            return Result.TokenFailed(ERROR_MESSAGE.find(text)?.groupValues?.get(1))
        }
        return Result.Token(token, TOKEN_DAYS)
    }

    /**
     * 撤掉名为 [name] 的令牌 (列表页 `/demo/access-token` 上找, 逐个 `DELETE`). 登录态由 [auth] 加到请求上.
     * 列表读不出来 (没登录会被 302 到登录页) 就什么都不撤.
     */
    private suspend fun Session.revokeNamed(name: String, auth: HttpRequestBuilder.() -> Unit) {
        val page = client.get("$nextBase/demo/access-token") { auth() }
        if (page.status.value != 200) return
        val ids = parseTokenList(page.bodyAsText()).filter { it.second == name }.map { it.first }
        for (id in ids) {
            val response = client.delete("$nextBase/demo/access-tokens") {
                auth()
                setBody(TextContent(buildJsonObject { put("id", id) }.toString(), ContentType.Application.Json))
            }
            logger.info { "bgm-direct: 撤销名字相同的旧令牌 $id: HTTP ${response.status.value}" }
        }
    }

    private suspend fun Session.fetch(path: String, probe: Boolean): HttpResponse =
        client.get(base + path) {
            cookieHeader(this@fetch)
            // 还不知道这条线路通不通、后面又还有线路可退: 缩短超时, 与 BangumiRoutingFeatureHandler 试线路时一样
            if (probe) {
                timeout {
                    connectTimeoutMillis = PROBE_CONNECT_MILLIS
                    socketTimeoutMillis = PROBE_SOCKET_MILLIS
                }
            }
        }.also { absorbCookies(it) }

    private fun HttpRequestBuilder.cookieHeader(session: Session) {
        if (session.cookies.isNotEmpty()) {
            header(HttpHeaders.Cookie, session.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
        }
    }

    /** 记下 `Set-Cookie`; 网站用 `deleted` / `Max-Age=0` 删 cookie. */
    private fun Session.absorbCookies(response: HttpResponse) {
        for (header in response.setCookieHeaders()) {
            val parts = header.split(';')
            val name = parts.first().substringBefore('=').trim()
            val value = parts.first().substringAfter('=', "").trim()
            if (name.isEmpty()) continue
            val expired = parts.drop(1).any { it.trim().equals("Max-Age=0", ignoreCase = true) }
            if (value.isEmpty() || value == "deleted" || expired) cookies.remove(name) else cookies[name] = value
        }
    }

    companion object {
        /** 生成的令牌在 Bangumi「个人令牌」列表里的名字, 后面接这台电视的标识 (见 [tokenName]). */
        const val TOKEN_NAME = "Izuko TV"

        /** 生成的令牌的有效期 (天). */
        const val TOKEN_DAYS = 365

        /** [routing] 下有没有这条路能走的线路. */
        fun available(routing: BangumiRouting): Boolean = candidates(routing).isNotEmpty()

        /** 带网页登录态能走的线路: 直达主站、不经第三方, 按尝试顺序. */
        internal fun candidates(routing: BangumiRouting): List<BangumiRoute> =
            routing.routes.filter { it.servesMainSite && !it.thirdParty }

        /** 登录成功时网站下发的 cookie. */
        internal const val LOGIN_COOKIE = "chii_auth"

        /**
         * 登录网站用的 User-Agent. 网站下发的登录态绑着它 (见 [BangumiWebCookies]), 存下的登录态之后发请求也用它.
         * 与 ktor 的 `BrowserUserAgent()` 同值 (以前登录一直用的是那个).
         */
        const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Ubuntu Chromium/70.0.3538.77 Chrome/70.0.3538.77 Safari/537.36"

        private const val PROBE_CONNECT_MILLIS = 5_000L
        private const val PROBE_SOCKET_MILLIS = 8_000L

        private val FORMHASH = Regex("""name="formhash"\s+value="([^"]+)"""")

        /** 新建令牌页上带 `name='csrf_token'` 的那个 `<input>`. */
        private val CSRF_INPUT = Regex("""<input\b[^>]*\bname=['"]csrf_token['"][^>]*>""")

        private val VALUE_ATTRIBUTE = Regex("""\bvalue=(?:'([^']*)'|"([^"]*)")""")

        /** 出错页上的那句话 (`<p class="text">验证码错误，请返回重试。</p>`). */
        private val MESSAGE = Regex("""<p class="text"[^>]*>([\s\S]*?)</p>""")

        private val TOKEN = Regex("[A-Za-z0-9]+")

        private val TOKEN_ITEM_NAME = Regex("""fw-bold['"]>([^<]*)<""")

        /** 接口报错时回应体里的 `"message":"…"`. */
        private val ERROR_MESSAGE = Regex(""""message"\s*:\s*"([^"]*)"""")

        internal fun formhash(html: String): String? = FORMHASH.find(html)?.groupValues?.get(1)

        /** 新建令牌页表单里的 `csrf_token` (`<input type='hidden' name='csrf_token' value='…'>`); 没有时为 `null`. */
        internal fun csrfToken(html: String): String? {
            val input = CSRF_INPUT.find(html)?.value ?: return null
            val value = VALUE_ATTRIBUTE.find(input)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() } ?: return null
            return unescapeHtml(value)
        }

        /** 令牌列表页上的 (编号, 名字): 每条是 `id='token-<编号>'` 开头的一块, 名字在其中的 `fw-bold` 里. */
        internal fun parseTokenList(html: String): List<Pair<Long, String>> =
            html.split("id='token-").drop(1).mapNotNull { block ->
                val id = block.takeWhile { it.isDigit() }.toLongOrNull() ?: return@mapNotNull null
                val name = TOKEN_ITEM_NAME.find(block)?.groupValues?.get(1) ?: return@mapNotNull null
                id to unescapeHtml(name.trim())
            }

        private fun unescapeHtml(text: String): String =
            text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'")
                .replace("&amp;", "&")

        internal fun pageMessage(html: String): String? =
            MESSAGE.find(html)?.groupValues?.get(1)
                ?.replace(Regex("<[^>]+>"), "")
                ?.replace("&nbsp;", " ")
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
    }
}

/**
 * 带网页登录态访问 Bangumi 网站用的客户端 ([BangumiWebLogin] 与 `BangumiWebCommentPoster`): 不跟跳转、不存 cookie,
 * User-Agent 用 [userAgent] (网站的登录态绑着 UA, 见 [BangumiWebCookies]), 代理与共用客户端一样, 装上 [ech] 才连得了加密直连的域名.
 */
fun createBangumiWebLoginClient(proxy: ProxyConfig?, ech: BangumiEchTransport?, userAgent: String): HttpClient =
    HttpClient(getPlatformKtorEngine()) {
        followRedirects = false
        expectSuccess = false
        install(UserAgent) { agent = userAgent }
        install(HttpTimeout) {
            requestTimeoutMillis = 60_000
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 20_000
        }
        engineFallbackDns()
        proxy(proxy?.toClientProxyConfig())
        ech?.install(this)
    }
