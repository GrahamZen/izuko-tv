/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.comment

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.http.parseUrlEncodedParameters
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import me.him188.ani.app.domain.foundation.BangumiRoute
import me.him188.ani.app.domain.foundation.BangumiRouting
import me.him188.ani.app.domain.session.auth.BangumiWebCookies
import me.him188.ani.app.domain.session.auth.BangumiWebLogin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 单集吐槽发到 Bangumi 网站的评论框: 认网页登录、核对账号、表单与回复的字段、网站的回应、线路. 对面是按真站写的假网站. */
class BangumiWebCommentPosterTest {
    /**
     * 假的 bgm.tv 分集页与评论框. 按真站: 登录态是 `chii_auth`; 页面脚本里 `CHOBITS_UID` 是登着的用户 (没登录是 0, 也没有评论框);
     * 每一楼与楼中楼都有一条 `subReply(...)` 回复链接; `POST /subject/ep/{id}/new_reply?ajax=1` 回 JSON.
     */
    private class FakeSite {
        /** `chii_auth` 的值 -> 登着的用户. */
        val accounts = mapOf("authA" to ME, "authB" to OTHER)

        var unreachable: (host: String) -> Boolean = { false }

        /** 分集页回的状态; 不是 200 时回的是没有用户号与评论框的出错页. */
        var pageStatus: (host: String) -> HttpStatusCode = { HttpStatusCode.OK }

        /** 不为 null 时评论框这样回 (出错页之类). */
        var replyResponse: (MockRequestHandleScope.() -> HttpResponseData)? = null

        val hosts = mutableListOf<String>()
        val posts = mutableListOf<Map<String, String>>()
        val postRequests = mutableListOf<HttpRequestData>()

        /** 每次新建一个 (同真实的 newClient): 发送端用完一份网页登录就关掉它的客户端. */
        fun client() = HttpClient(MockEngine) {
            followRedirects = false
            install(HttpTimeout)
            engine { addHandler { handle(it) } }
        }

        private fun MockRequestHandleScope.handle(request: HttpRequestData): HttpResponseData {
            val host = request.url.host
            hosts += host
            if (unreachable(host)) throw IOException("blocked: $host")
            val cookies = request.headers[HttpHeaders.Cookie].orEmpty().split("; ").filter { it.isNotEmpty() }
                .associate { it.substringBefore('=') to it.substringAfter('=') }
            val user = accounts[cookies["chii_auth"]]
            val path = request.url.encodedPath
            return when {
                path == "/ep/$EP" && request.method == HttpMethod.Get -> {
                    val status = pageStatus(host)
                    if (status == HttpStatusCode.OK) html(page(user)) else respond("<html><h1>error</h1></html>", status)
                }

                path == "/subject/ep/$EP/new_reply" && request.method == HttpMethod.Post -> {
                    postRequests += request
                    posts += (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
                        .parseUrlEncodedParameters().entries().associate { it.key to it.value.first() }
                    replyResponse?.invoke(this) ?: respond(
                        """{"posts":{"main":{"900":{"pst_id":"900","pst_mid":"$EP","pst_uid":"$ME","is_self":true}}},"timestamp":1797897668,"status":"ok"}""",
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, "application/json; charset=utf-8"),
                    )
                }

                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        /** 同真站的分集页: 脚本里的用户号、一楼 (500) 与它下面的一条楼中楼 (501) 的回复链接、登录时的评论框. */
        private fun page(user: Int?): String = buildString {
            append("<script>var SHOW_ROBOT = '0', CHOBITS_UID = ${user ?: 0}, CHOBITS_USERNAME = 'u';</script>")
            append("""<div id="post_500" class="row_reply"><a href="javascript:void(0);" onclick="subReply('ep', $EP, 500, 0, ${user ?: 0}, 4199, 0)">回复</a>""")
            append("""<div id="post_501" class="sub_reply_bg"><a onclick="subReply('ep',$EP,500,501,77,4199,1)">回复</a></div></div>""")
            if (user != null) {
                append(
                    """
                    <form id="ReplyForm" name="new_comment" method="post" action="/subject/ep/$EP/new_reply">
                        <input type="hidden" name="formhash" value="fh1" />
                        <input type="hidden" name="lastview" value="1797890000" />
                        <textarea name="content" id="content" cols="45" rows="6" class="reply newReply"></textarea>
                    <input class="inputBtn" value="写好了" name="submit" type="submit" />
                    </form>
                    """.trimIndent(),
                )
            }
        }

        private fun MockRequestHandleScope.html(body: String) =
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"))
    }

    private fun web(auth: String?, userAgent: String = "ua-$auth") =
        BangumiWebCookies(listOfNotNull(auth?.let { "chii_auth" to it }, "chii_sid" to "sid").toMap(), userAgent)

    private fun poster(
        site: FakeSite,
        vararg sessions: suspend () -> BangumiWebCookies?,
        routes: List<BangumiRoute> = listOf(BangumiRoute.Origin),
        me: Int? = ME,
        clientAgents: MutableList<String> = mutableListOf(),
        remembered: MutableList<BangumiWebCookies> = mutableListOf(),
    ) = BangumiWebCommentPoster(
        newClient = { userAgent ->
            clientAgents += userAgent
            site.client()
        },
        routing = { BangumiRouting(routes) },
        webSessions = sessions.toList(),
        selfUserId = { me },
        rememberWorking = { remembered += it },
    )

    @Test
    fun `remembers the web login that turned out to be the current account`() = runTest {
        val site = FakeSite()
        val remembered = mutableListOf<BangumiWebCookies>()
        poster(site, { web("expired") }, { web("authB") }, { web("authA", userAgent = "webview-ua-1") }, remembered = remembered).post(EP, "c")

        // 过期的、另一个账号的不存; 存下的带着它当时的 UA
        assertEquals(listOf(web("authA", userAgent = "webview-ua-1")), remembered)
    }

    @Test
    fun `does not remember anything when no web login works`() = runTest {
        val remembered = mutableListOf<BangumiWebCookies>()
        poster(FakeSite(), { web("expired") }, remembered = remembered).post(EP, "c")
        assertTrue(remembered.isEmpty())
    }

    @Test
    fun `posts through the site form with the web login of the current account`() = runTest {
        val site = FakeSite()
        val agents = mutableListOf<String>()
        val result = poster(site, { web("authA") }, clientAgents = agents).post(EP, "好看", replyTo = null)

        assertEquals(BangumiWebCommentPoster.Result.Posted(900), result)
        assertEquals(listOf("ua-authA"), agents)
        assertEquals(
            mapOf("content" to "好看", "formhash" to "fh1", "lastview" to "1797890000", "submit" to "submit"),
            site.posts.single(),
        )
        val request = site.postRequests.single()
        assertEquals("1", request.url.parameters["ajax"])
        assertTrue(request.headers[HttpHeaders.Cookie].orEmpty().contains("chii_auth=authA"))
        assertEquals("https://bgm.tv/ep/$EP", request.headers[HttpHeaders.Referrer])
        assertEquals("XMLHttpRequest", request.headers["X-Requested-With"])
    }

    @Test
    fun `skips a web login of another account`() = runTest {
        val site = FakeSite()
        val agents = mutableListOf<String>()
        val result = poster(site, { web("authB") }, { web("authA") }, clientAgents = agents).post(EP, "c")

        assertEquals(BangumiWebCommentPoster.Result.Posted(900), result)
        assertEquals(listOf("ua-authB", "ua-authA"), agents)
        assertEquals(1, site.posts.size)
    }

    @Test
    fun `needs web login when no web login is for the current account`() = runTest {
        val site = FakeSite()
        // 没有登录态的不去开页面; 过期的 (网站当没登录) 与另一个账号的都不发
        val result = poster(site, { null }, { web(null) }, { web("expired") }, { web("authB") }).post(EP, "c")

        assertEquals(BangumiWebCommentPoster.Result.NeedWebLogin, result)
        assertTrue(site.posts.isEmpty())
        assertEquals(2, site.hosts.size)
    }

    @Test
    fun `needs web login when the app is not logged in`() = runTest {
        val site = FakeSite()
        assertEquals(BangumiWebCommentPoster.Result.NeedWebLogin, poster(site, { web("authA") }, me = null).post(EP, "c"))
        assertTrue(site.hosts.isEmpty())
    }

    @Test
    fun `reply carries the floor fields from the page`() = runTest {
        val site = FakeSite()
        assertIs<BangumiWebCommentPoster.Result.Posted>(poster(site, { web("authA") }).post(EP, "同意", replyTo = 500))

        val form = site.posts.single()
        assertEquals("同意", form["content"])
        assertEquals("$EP", form["topic_id"])
        assertEquals("500", form["related"])
        assertEquals("$ME", form["sub_reply_uid"])
        assertEquals("4199", form["post_uid"])
        assertEquals("fh1", form["formhash"])
    }

    @Test
    fun `reply to a sub reply goes under its floor`() = runTest {
        val site = FakeSite()
        assertIs<BangumiWebCommentPoster.Result.Posted>(poster(site, { web("authA") }).post(EP, "c", replyTo = 501))

        val form = site.posts.single()
        assertEquals("500", form["related"])
        assertEquals("77", form["sub_reply_uid"])
        assertEquals("4199", form["post_uid"])
    }

    @Test
    fun `reply to a floor missing from the page is rejected without posting`() = runTest {
        val site = FakeSite()
        assertEquals(BangumiWebCommentPoster.Result.Rejected(null), poster(site, { web("authA") }).post(EP, "c", replyTo = 999))
        assertTrue(site.posts.isEmpty())
    }

    @Test
    fun `site error page is rejected with its message`() = runTest {
        val site = FakeSite().apply {
            replyResponse = {
                respond(
                    """<div id="colunmNotice"><p class="text">发言过于频繁，请稍后再试</p></div>""",
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"),
                )
            }
        }
        assertEquals(
            BangumiWebCommentPoster.Result.Rejected("发言过于频繁，请稍后再试"),
            poster(site, { web("authA") }).post(EP, "c"),
        )
    }

    @Test
    fun `a web login source that fails to load is skipped`() = runTest {
        val site = FakeSite()
        val result = poster(site, { throw IllegalStateException("no browser") }, { web("authA") }).post(EP, "c")
        assertEquals(BangumiWebCommentPoster.Result.Posted(900), result)
    }

    @Test
    fun `falls back to encrypted direct when the origin is unreachable`() = runTest {
        val site = FakeSite().apply { unreachable = { it == "bgm.tv" } }
        val result = poster(site, { web("authA") }, routes = listOf(BangumiRoute.Origin, BangumiRoute.Ech)).post(EP, "c")

        assertEquals(BangumiWebCommentPoster.Result.Posted(900), result)
        assertEquals("bgm.tv", site.hosts.first())
        assertEquals(BangumiRoute.Ech.HOST_ROOT, site.postRequests.single().url.host)
        // 来源页照写原站
        assertEquals("https://bgm.tv/ep/$EP", site.postRequests.single().headers[HttpHeaders.Referrer])
    }

    @Test
    fun `falls back to the next route when the site answers with an error`() = runTest {
        val site = FakeSite().apply { pageStatus = { if (it == "bgm.tv") HttpStatusCode.BadGateway else HttpStatusCode.OK } }
        val result = poster(site, { web("authA") }, routes = listOf(BangumiRoute.Origin, BangumiRoute.Ech)).post(EP, "c")
        assertEquals(BangumiWebCommentPoster.Result.Posted(900), result)
    }

    @Test
    fun `an error page on every route is a network error and does not ask for a web login`() = runTest {
        for (status in listOf(HttpStatusCode.InternalServerError, HttpStatusCode.ServiceUnavailable, HttpStatusCode.Forbidden, HttpStatusCode.TooManyRequests)) {
            val site = FakeSite().apply { pageStatus = { status } }
            assertFailsWith<IOException> { poster(site, { web("authA") }).post(EP, "c") }
            assertTrue(site.posts.isEmpty())
        }
    }

    @Test
    fun `an episode that does not exist is rejected`() = runTest {
        val site = FakeSite().apply { pageStatus = { HttpStatusCode.NotFound } }
        assertEquals(BangumiWebCommentPoster.Result.Rejected(null), poster(site, { web("authA") }).post(EP, "c"))
    }

    @Test
    fun `a server error while posting is a network error`() = runTest {
        val site = FakeSite().apply { replyResponse = { respond("<html></html>", HttpStatusCode.BadGateway) } }
        assertFailsWith<IOException> { poster(site, { web("authA") }).post(EP, "c") }
    }

    @Test
    fun `web login is never sent to a community mirror`() = runTest {
        val site = FakeSite()
        assertFailsWith<BangumiWebLogin.NoRouteException> {
            poster(site, { web("authA") }, routes = listOf(BangumiRoute.Mirror("mirror.example"))).post(EP, "c")
        }
        assertTrue(site.hosts.isEmpty())
    }

    @Test
    fun `parse post result`() {
        assertEquals(
            BangumiWebCommentPoster.Result.Posted(2287587),
            BangumiWebCommentPoster.parsePostResult(
                """{"posts":{"main":{"2287587":{"pst_id":"2287587","pst_mid":"933864"}}},"timestamp":1797897668,"status":"ok"}""",
            ),
        )
        assertEquals(BangumiWebCommentPoster.Result.Posted(null), BangumiWebCommentPoster.parsePostResult("""{"status":"ok"}"""))
        assertEquals(
            BangumiWebCommentPoster.Result.Rejected("too fast"),
            BangumiWebCommentPoster.parsePostResult("""{"status":"error","message":"too fast"}"""),
        )
        assertEquals(BangumiWebCommentPoster.Result.Rejected(null), BangumiWebCommentPoster.parsePostResult("<html></html>"))
    }

    @Test
    fun `episode page of a visitor has no user and no form`() {
        val parsed = BangumiWebCommentPoster.parseEpisodePage("<script>var CHOBITS_UID = 0, CHOBITS_USERNAME = '';</script><p>登录后才能吐槽</p>")
        assertNull(parsed.userId)
        assertNull(parsed.form)
        assertFalse(parsed.replyLinks.any())
    }

    private companion object {
        const val EP = 933864L
        const val ME = 1291976
        const val OTHER = 4242
    }
}
