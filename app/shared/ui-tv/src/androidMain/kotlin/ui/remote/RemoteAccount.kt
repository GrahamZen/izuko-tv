/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.data.models.user.calculateDisplay
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.data.repository.user.UserRepository
import me.him188.ani.app.domain.foundation.BangumiEndpointProvider
import me.him188.ani.app.domain.foundation.BangumiLoginPath
import me.him188.ani.app.domain.foundation.LoadError
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.session.InvalidSessionReason
import me.him188.ani.app.domain.session.SessionState
import me.him188.ani.app.domain.session.SessionStateProvider
import me.him188.ani.app.domain.session.auth.BangumiOAuthConstants
import me.him188.ani.app.domain.session.auth.BangumiOAuthManager
import me.him188.ani.app.domain.session.auth.BangumiOAuthRelay
import me.him188.ani.app.domain.settings.ProxyProvider
import me.him188.ani.app.domain.settings.unreachableProxyOf
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.foundation.lan.LanHttpResponse
import me.him188.ani.app.ui.foundation.lan.escapeHtml
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.koin.mp.KoinPlatform
import java.net.URLDecoder
import kotlin.coroutines.coroutineContext
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Web 控制台「设置」标签顶上的**账号**: 电视登录的是谁, 以及**从手机上发起电视的登录**.
 *
 * 账号就是 Bangumi 账号. 授权完 Bangumi 跳回的是**电视本机的回环地址** (`127.0.0.1:41890`,
 * 见 [BangumiOAuthConstants]), 而回环由**浏览器所在的那台设备**解析 —— 手机上打开同一个链接, 授权完跳到的是
 * 手机自己的那个端口, 电视永远收不到 code. 走 Ani 服务器的那版能让手机直接登录, 靠的正是服务器接回调再中转,
 * 直连之后没有这个中转站.
 *
 * 所以这里给几条路, 网页上按 [BangumiEndpointProvider.loginPath] 只露出当前走得通的那条:
 * - **手机授权** (直连时的默认): 这个构建带了中转应用的凭据、手机又是经内网 IPv4 连的控制台时 (`phoneRelay`), 把中转应用
 *   ([BangumiOAuthRelay]) 的授权链接交给手机打开, 授权完 Worker 把手机跳回电视的 [relayReturn]. 跳不回来时网页上换成账号密码那条.
 *   授权完停住的那个地址整个粘回来 (`api/account/login/callback`) 也能换 token ([BangumiOAuthManager.submitCallbackUrl]),
 *   网页上不给入口, 留作手动兜底.
 * - **电视授权** (`where=tv`): 让电视弹出授权页 (挂在应用根部的 `BangumiOAuthDialogHost`, 电视在哪一页都能弹),
 *   用遥控器完成. 电视上打字麻烦, 所以不是默认.
 * - **个人令牌** (`api/account/token`): 经镜像时唯一的一条. 在 Bangumi 官网生成令牌粘过来, 见 [BangumiOAuthManager.loginWithPersonalToken].
 * - **账号密码** (`api/account/weblogin/`): 经加密直连时唯一的一条, 直连而手机授权跳不回来时也用它. 手机上填账号密码,
 *   电视替用户登录网页并生成个人令牌, 见 [RemoteWebLogin].
 *
 * 同一时间只等一次: 再点一次 = 放弃上一次、重新开始. 等 [LOGIN_TIMEOUT] 还没结果就放弃.
 */
internal object RemoteAccount {
    private val logger = logger<RemoteAccount>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineName("RemoteAccount"))

    private val sessionStateProvider: SessionStateProvider get() = KoinPlatform.getKoin().get()
    private val userRepository: UserRepository get() = KoinPlatform.getKoin().get()
    private val oauthManager: BangumiOAuthManager get() = KoinPlatform.getKoin().get()
    private val endpoints: BangumiEndpointProvider get() = KoinPlatform.getKoin().get()
    private val settingsRepository: SettingsRepository get() = KoinPlatform.getKoin().get()
    private val proxyProvider: ProxyProvider get() = KoinPlatform.getKoin().get()

    /** 手机发起的那次登录走到哪了. 成功后回到 Idle (登录状态看会话本身). */
    private sealed interface Login {
        data object Idle : Login

        /**
         * 等授权完成.
         * @param url 交给手机打开的授权链接; `null` = 授权页开在电视上, 手机只需要等
         * @param deadline 等到这一刻 (毫秒) 还没结果就放弃, 见 [LOGIN_TIMEOUT]; 网页上倒数给用户看
         * @param relay 走中转应用: 授权完手机自动跳回来, 粘贴只是兜底
         */
        class Waiting(val url: String?, val deadline: Long, val relay: Boolean = false) : Login

        class Failed(val message: String) : Login
    }

    private val lock = Any()

    @Volatile
    private var login: Login = Login.Idle

    /** 当前这一次登录的协程; 状态只认它写的 (见 [update]). */
    private var job: Job? = null

    /** 处理 `api/account` 下的请求; 路径或方法不认识返回 null. */
    fun handle(request: LanHttpRequest): JsonObject? {
        val get = request.method == "GET" || request.method == "HEAD"
        val post = request.method == "POST"
        return runCatching {
            when {
                request.path == "api/account" && get -> state(request)
                !post -> null
                // 本地档不能登录 (收藏只在本地库, 登录了也不会同步), 网页上本来就不给入口
                UserProfiles.current.isLocal -> result(false, tr("本地用户不能直接登录 Bangumi。想同步到 Bangumi，请在电视的「设置 → 账号」里改成 Bangumi 用户，或者在「用户」里新建一个登录 Bangumi 的用户"))
                request.path == "api/account/login" -> startLogin(request)
                request.path == "api/account/login/callback" -> submitCallback(request)
                request.path == "api/account/login/cancel" -> cancelLogin()
                request.path == "api/account/token" -> tokenLogin(request)
                request.path.startsWith("api/account/weblogin/") -> RemoteWebLogin.handle(request)
                request.path == "api/account/logout" -> logout()
                else -> null
            }
        }.getOrElse {
            logger.warn(it) { "Remote account request failed: ${request.method} ${request.path}" }
            result(false, tr("操作失败：{0}", it.message ?: it::class.simpleName))
        }
    }

    /** 查询参数 `host` 是手机打开控制台用的地址 (`location.host`), 据此判断手机授权完能不能跳回来. */
    private fun state(request: LanHttpRequest): JsonObject = runBlocking {
        // 本地档: 没有账号, 网页上只说明一句 (见 ACCOUNT_SCRIPT)
        if (UserProfiles.current.isLocal) {
            return@runBlocking buildJsonObject {
                put("ok", true)
                put("local", true)
                put("loggedIn", false)
            }
        }
        val session = withTimeoutOrNull(STATE_TIMEOUT) { sessionStateProvider.stateFlow.first() }
        // selfInfoFlow 的第一个值是本地缓存的那份, 不走网络 (等授权时每 2 秒轮询也无妨); 刚登录完可能还是 null, 下一次就有了
        val self = if (session is SessionState.Valid) {
            withTimeoutOrNull(STATE_TIMEOUT) { userRepository.selfInfoFlow.first() }
        } else {
            null
        }
        val current = login
        val mirrorCredentials = mirrorCredentialsAllowed()
        // 挂起调用都在 buildJsonObject 外面 (它的构建块不是协程)
        buildJsonObject {
            put("ok", true)
            put("loggedIn", session is SessionState.Valid)
            // 连不上 bangumi 而判成无效 (不是真的没登录): 单独说, 别让人以为被登出了
            put("offline", session is SessionState.Invalid && session.reason == InvalidSessionReason.NETWORK_ERROR)
            if (self != null) {
                put("name", self.calculateDisplay().title)
                // 头像候选: 经电视转发 (按电视的 Bangumi 连接方式取, 存下的镜像地址也能换回来) → 手机直连
                self.avatarUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    putJsonArray("avatar") {
                        add(RemoteImageProxy.proxied(url))
                        add(url)
                    }
                }
                put("bgmName", self.bangumiUsername)
            }
            // 经第三方镜像连着: 授权登录走不通, 网页上只给个人令牌那条路 (见 BangumiEndpointProvider.viaThirdPartyMirror)
            put("viaMirror", endpoints.viaThirdPartyMirror.value)
            // 「登录与收藏同步也经过镜像」开没开: 经镜像时不开就登录不了, 网页上先让用户开它
            put("mirrorCred", mirrorCredentials)
            // 生成个人令牌的页面只有官方的: 镜像上的登录页过不了 Cloudflare 人机验证 (它只认官方域名)
            putJsonArray("tokenPages") { add(BangumiOAuthConstants.PERSONAL_TOKEN_PAGE) }
            // 带了中转应用的凭据: 手机授权完会自动跳回来, 网页上的说明按这个换
            put("relay", oauthManager.relaySupported)
            // 手机授权完能跳回电视 (见 BangumiOAuthRelay): 不能时网页上给账号密码那条
            put("phoneRelay", oauthManager.relaySupported && phoneHost(request)?.let { BangumiOAuthRelay.isPrivateLanHost(it) } == true)
            RemoteWebLogin.putState(this)
            putJsonObject("login") {
                when (current) {
                    Login.Idle -> put("state", "idle")
                    is Login.Waiting -> {
                        put("state", "waiting")
                        // 非空 = 手机授权那条路, 网页要把链接打开并让用户把回调地址粘回来
                        put("url", current.url)
                        put("relay", current.relay)
                        // 还剩多久放弃 (毫秒): 给剩余时长而不是时刻, 手机与电视的钟不一定对得上
                        put("expiresIn", (current.deadline - System.currentTimeMillis()).coerceAtLeast(0))
                    }
                    is Login.Failed -> {
                        put("state", "failed")
                        put("message", current.message)
                    }
                }
            }
        }
    }

    /**
     * 发起一次授权 (放弃上一次), 之后在后台盯着结果, 结果用提示送到手机上.
     *
     * 表单 `where=tv` 时让电视弹授权页, 否则 (默认) 把授权链接交给手机打开, 见 [RemoteAccount] 的说明.
     * 表单 `host` 是手机打开控制台用的地址 (`location.host`), 中转应用靠它跳回来.
     */
    private fun startLogin(request: LanHttpRequest): JsonObject {
        val session = runBlocking { withTimeoutOrNull(STATE_TIMEOUT) { sessionStateProvider.stateFlow.first() } }
        if (session is SessionState.Valid) return result(false, tr("电视已经登录了"))
        // 网页上经镜像时本来就不给这个入口; 评论区那颗登录按钮之类的旧入口走到这里时说清楚
        if (endpoints.viaThirdPartyMirror.value) {
            return result(false, tr("现在经镜像连接 Bangumi，授权登录走不通。请在「设置 → 账号」里用个人令牌登录"))
        }
        if (endpoints.loginPath.value == BangumiLoginPath.TV_WEB_LOGIN) {
            return result(false, tr("现在经加密直连连接 Bangumi，手机打不开授权页。请在「设置 → 账号」里输入账号密码登录"))
        }
        val manager = oauthManager
        val fields = request.formFields()
        val onTv = fields["where"] == "tv"
        if (onTv && !manager.inAppBrowserSupported) {
            return result(false, tr("这台电视打不开授权页，改用手机授权"))
        }
        // 手机经内网 IPv4 连着控制台: 授权完 Worker 能把它跳回来 (公网地址、域名不跳, 见 BangumiOAuthRelay); 跳不回来的走账号密码
        val lanHost = fields["host"]?.takeIf { BangumiOAuthRelay.isPrivateLanHost(it) }
        if (!onTv && (lanHost == null || !manager.relaySupported)) {
            return result(false, tr("这里用不了手机扫码授权，请在「设置 → 账号」里输入账号密码登录"))
        }
        var url: String? = null
        var relay = false
        var configured = true
        // 在锁里起协程并登记: 它第一次 update 要拿同一把锁, 那时 job 一定已经是它
        synchronized(lock) {
            job?.cancel()
            // state 是进程内单例, 上一次的成功 / 失败会一直停在那儿, 不重置就再也起不来 (同电视授权页的做法)
            manager.resetIfFinished()
            if (onTv) {
                manager.startInAppBrowser()
            } else {
                url = lanHost?.let { manager.startRelay(it) }?.also { relay = true }
                configured = url != null
            }
            if (configured) {
                login = Login.Waiting(url, System.currentTimeMillis() + LOGIN_TIMEOUT.inWholeMilliseconds, relay)
                scope.launch { awaitResult(coroutineContext.job, manager) }.also { job = it }
            }
        }
        if (!configured) return result(false, tr("这个版本没有带 Bangumi 授权凭据，登录不了"))
        logger.info {
            "Remote control started Bangumi OAuth (${if (onTv) "on TV" else if (relay) "on phone via relay" else "on phone"})"
        }
        val authorizeUrl = url
        return buildJsonObject {
            put("ok", true)
            if (authorizeUrl != null) {
                put("url", authorizeUrl)
                put("message", tr("请在打开的页面里授权"))
            } else {
                put("message", tr("电视上已经打开 Bangumi 授权页，请用遥控器完成授权"))
            }
        }
    }

    /**
     * 手机上授权完, 把浏览器地址栏里那个**打不开的**地址整个粘回来.
     *
     * 那一跳的目标是电视本机的回环端口, 在手机上必然连接失败 —— 但失败页的地址栏里带着 `code`,
     * 交给电视就能换 token. 这是直连版让手机完成登录的唯一办法, 见 [RemoteAccount] 的说明.
     */
    private fun submitCallback(request: LanHttpRequest): JsonObject {
        val url = request.formFields()["url"].orEmpty().trim()
        if (url.isEmpty()) return result(false, tr("请粘贴授权完成后跳转到的那个地址"))
        if (!BangumiOAuthConstants.isCallback(url) && !BangumiOAuthRelay.isRelayUrl(url)) {
            val relay = (login as? Login.Waiting)?.relay == true
            return result(
                false,
                if (relay) tr("这不像授权完停住的那个页面的网址")
                else tr("这不像授权回调地址，它以 {0} 开头", BangumiOAuthConstants.CALLBACK_URL),
            )
        }
        val manager = oauthManager
        // submitCallbackUrl 自己不抛异常, 成败只体现在 state 上
        runBlocking { withTimeoutOrNull(OP_TIMEOUT) { manager.submitCallbackUrl(url) } }
            ?: return result(false, tr("换取登录凭据超时，请重试"))
        return when (val state = manager.state.value) {
            BangumiOAuthManager.State.Success -> result(true, tr("登录成功，电视已登录"))
            is BangumiOAuthManager.State.Failed -> result(
                false,
                // 换 token 失败最常见的是授权码过期或已经用过 (bangumi 回 invalid_grant),
                // 那时 LoadError 只是个 UnknownError, 照实报"未知错误"对用户没有任何帮助
                if (state.error is LoadError.UnknownError) {
                    tr("这个地址没换到登录凭据，多半是过期了或者已经用过一次。请重新开始一次。")
                } else {
                    runBlocking { failedText(state) }
                },
            )
            // 粘错了上一次的回调 (state 对不上) 会被原样忽略, 这里只能说它没生效
            else -> result(false, tr("这个地址没能完成登录，请重新开始一次"))
        }
    }

    /**
     * 手机授权完经 Worker 跳回来的那一跳: `GET /bgm-oauth?code=…&state=…` (用户拒绝时没有 code), 不带 token,
     * 见 [BangumiOAuthRelay]. 认 state、换 token, 回一页结果给手机.
     *
     * 谁都能请求这个路径, 所以**只有认出是这一次发起的** (state 对上) 才给回控制台的链接 (链接里有 token).
     * 换 token 不随这个请求取消: 超时了它照样在后台换完, 结果照常经 [awaitResult] 送到控制台.
     */
    fun relayReturn(request: LanHttpRequest): LanHttpResponse {
        RemoteI18n.refresh()
        val params = request.query.split('&').associate { pair ->
            val value = runCatching { URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8") }.getOrDefault("")
            pair.substringBefore('=') to value
        }
        val manager = oauthManager
        val submit = scope.async { manager.submitCallback(params["code"]?.ifEmpty { null }, params["state"]) }
        val accepted = runBlocking { withTimeoutOrNull(OP_TIMEOUT) { submit.await() } }
        val outcome = manager.state.value
        val console = if (accepted == true) TvRemoteControl.consolePath() else null
        val (ok, title, message) = when {
            accepted == null -> Triple(false, tr("还在登录"), tr("电视还在换取登录凭据，回到控制台看结果。"))
            accepted && outcome == BangumiOAuthManager.State.Success ->
                Triple(true, tr("登录成功"), tr("电视已登录，可以关掉这个页面了。"))
            accepted && params["code"].isNullOrEmpty() ->
                Triple(false, tr("没有完成登录"), tr("没有授权，电视没有登录。"))
            accepted && outcome is BangumiOAuthManager.State.Failed ->
                Triple(false, tr("没有完成登录"), runBlocking { failedText(outcome) })
            accepted -> Triple(false, tr("没有完成登录"), tr("回到控制台看结果。"))
            outcome == BangumiOAuthManager.State.Success -> Triple(true, tr("登录成功"), tr("电视已登录，可以关掉这个页面了。"))
            // state 对不上: 已经取消、超时、又点了一次登录, 或者不是这台电视发起的
            else -> Triple(false, tr("这次授权已经失效"), tr("回到控制台，重新点「用手机登录 Bangumi」。"))
        }
        logger.info { "Bangumi OAuth relay return: accepted=$accepted, ok=$ok" }
        return LanHttpResponse.html(relayPage(ok, title, message, console))
    }

    /** [relayReturn] 回给手机的那一页. 成功时自己关掉 (控制台用 `window.open` 开的它), 关不掉就留着回控制台的链接. */
    private fun relayPage(ok: Boolean, title: String, message: String, console: String?): String {
        val link = console?.let { "<p><a href=\"${it.escapeHtml()}#settings/account\">${tr("回到控制台").escapeHtml()}</a></p>" }.orEmpty()
        return """<!doctype html><html lang="${RemoteI18n.lang.tag}"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>${title.escapeHtml()}</title>
<style>:root{color-scheme:light dark}body{margin:0;padding:48px 24px;font:17px/1.6 system-ui,-apple-system,sans-serif;text-align:center}
h1{font-size:24px;margin:0 0 12px}p{margin:8px 0;opacity:.85}a{font-weight:600}</style></head>
<body><h1>${title.escapeHtml()}</h1><p>${message.escapeHtml()}</p>$link${if (ok) "<script>setTimeout(function(){window.close()},1500)</script>" else ""}</body></html>"""
    }

    /** 盯着 [BangumiOAuthManager.state] 直到有结果. */
    private suspend fun awaitResult(me: Job, manager: BangumiOAuthManager) {
        val outcome = withTimeoutOrNull(LOGIN_TIMEOUT) {
            manager.state.first {
                it !is BangumiOAuthManager.State.Authorizing && it !is BangumiOAuthManager.State.Exchanging
            }
        }
        when (outcome) {
            BangumiOAuthManager.State.Success -> {
                update(me, Login.Idle)
                logger.info { "Remote control login succeeded" }
                TvRemoteControl.postNotice(tr("登录成功，电视已登录"))
            }

            is BangumiOAuthManager.State.Failed -> {
                val message = failedText(outcome)
                update(me, Login.Failed(message))
                TvRemoteControl.postNotice(tr("登录没有完成：{0}", message))
            }

            BangumiOAuthManager.State.NotConfigured -> {
                update(me, Login.Failed(tr("这个版本没有带 Bangumi 授权凭据，登录不了")))
            }

            // 授权页被关掉了 (电视上关的, 或者又点了一次登录)
            BangumiOAuthManager.State.Idle -> update(me, Login.Idle)

            null -> {
                manager.cancel()
                update(me, Login.Failed(tr("等太久没有结果，请重新登录")))
                TvRemoteControl.postNotice(tr("登录没有完成：等太久没有结果，请重新登录"))
            }

            else -> {}
        }
    }

    /**
     * 用个人令牌登录 (表单 `token` + `days` = 令牌的有效天数, 与生成时选的一致). 正在等的授权作废.
     */
    private fun tokenLogin(request: LanHttpRequest): JsonObject {
        val fields = request.formFields()
        val token = fields["token"].orEmpty().trim()
        if (token.isEmpty()) return result(false, tr("请先粘贴令牌"))
        val days = fields["days"]?.toIntOrNull()?.takeIf { it in 1..MAX_TOKEN_DAYS }
            ?: return result(false, tr("有效期不对"))
        val session = runBlocking { withTimeoutOrNull(STATE_TIMEOUT) { sessionStateProvider.stateFlow.first() } }
        if (session is SessionState.Valid) return result(false, tr("电视已经登录了"))
        // 经镜像而凭证不许经过镜像: 校验请求会被留在官方 (连不上) 干等到超时, 直接说要先开哪个开关
        if (endpoints.viaThirdPartyMirror.value && !runBlocking { mirrorCredentialsAllowed() }) {
            return result(false, tr("经镜像连接时，要先打开「登录与收藏同步也经过镜像」才能登录"))
        }
        cancelLogin()
        // 包一层: 登录函数成功时返回 null, 直接交给 withTimeoutOrNull 就分不清成功与超时
        val outcome = runBlocking {
            withTimeoutOrNull(OP_TIMEOUT) { TokenLoginOutcome(oauthManager.loginWithPersonalToken(token, days)) }
        } ?: return result(false, tr("校验令牌超时，请重试"))
        val error = outcome.error ?: return result(true, tr("登录成功，电视已登录"))
        return result(
            false,
            when (error) {
                LoadError.RequiresLogin -> tr("令牌无效或已过期，请重新生成")
                LoadError.NetworkError ->
                    tr("电视连不上 Bangumi。在中国大陆请在「Bangumi 连接方式」里打开「登录与收藏同步也经过镜像」，或者设置代理")
                else -> errorText(error)
            },
        )
    }

    private class TokenLoginOutcome(val error: LoadError?)

    /** 「登录与收藏同步也经过镜像」开没开; 读不出来当成没开 (宁可多提示一句). */
    private suspend fun mirrorCredentialsAllowed(): Boolean =
        withTimeoutOrNull(STATE_TIMEOUT) { settingsRepository.bangumiEndpointSettings.flow.first() }
            ?.allowCredentialsViaMirror == true

    fun cancelLogin(): JsonObject {
        synchronized(lock) {
            job?.cancel()
            job = null
            login = Login.Idle
        }
        oauthManager.cancel()
        return result(true, tr("已取消"))
    }

    /**
     * 退出登录 (网页上先确认): 同 App 设置里的「退出登录」—— [UserRepository.clearSelfInfo] 清掉本地用户信息, 并连会话一起清.
     * 顺带放弃正在等的登录.
     */
    internal fun logout(): JsonObject {
        cancelLogin()
        runBlocking { withTimeoutOrNull(OP_TIMEOUT) { userRepository.clearSelfInfo() } }
            ?: return result(false, tr("退出登录超时，请重试"))
        logger.info { "Logged out from remote control" }
        return result(true, tr("电视已退出登录"))
    }

    /** 只有还是「当前这一次」时才改状态: 被新的一次顶掉的旧协程别把新状态冲掉. */
    private fun update(owner: Job, state: Login) {
        synchronized(lock) { if (job === owner) login = state }
    }

    /** 登录没成功的那一句: 连不上代理时直说是代理 (写成「电视连不上 Bangumi」会让人以为是 Bangumi 的问题). */
    private suspend fun failedText(state: BangumiOAuthManager.State.Failed): String {
        val proxy = withTimeoutOrNull(STATE_TIMEOUT) { proxyProvider.proxy.first() }
        return unreachableProxyOf(state.cause, proxy)
            ?.let { tr("电视上的代理 {0} 连不上：打开或关掉提供代理的应用，或者在设置的「代理」里把代理方式改成「禁用」，然后重新登录", it) }
            ?: errorText(state.error)
    }

    fun errorText(error: LoadError): String = when (error) {
        LoadError.NetworkError -> tr("网络错误，电视连不上 Bangumi")
        LoadError.ServiceUnavailable -> tr("Bangumi 暂时不可用，稍后再试")
        LoadError.RateLimited -> tr("操作太频繁，稍后再试")
        LoadError.RequiresLogin -> tr("登录状态有问题，请重试")
        LoadError.NoResults -> tr("没有拿到登录结果，请重试")
        LoadError.SubjectNotAccessible -> tr("这个条目当前账号看不到")
        is LoadError.RequestError -> error.localized
        is LoadError.UnknownError -> tr("未知错误") + (error.throwable?.message?.let { "：$it" } ?: "")
    }

    private fun phoneHost(request: LanHttpRequest): String? =
        request.query.split('&').firstOrNull { it.substringBefore('=') == "host" }
            ?.let { runCatching { URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }.getOrNull() }

    private fun result(ok: Boolean, message: String): JsonObject = buildJsonObject {
        put("ok", ok)
        put("message", message)
    }

    private val STATE_TIMEOUT = 3.seconds

    /** 退出登录等操作最多等这么久. */
    private val OP_TIMEOUT = 15.seconds

    /** 个人令牌有效期的上限 (天). */
    private const val MAX_TOKEN_DAYS = 3650

    /** 授权页打开之后等结果的上限: 电视授权页那边有人盯着不设上限, 这里没人盯着, 要有个头. */
    private val LOGIN_TIMEOUT = 10.minutes
}
