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
import io.ktor.client.plugins.timeout
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import me.him188.ani.app.data.models.preference.BangumiMirrorHosts
import me.him188.ani.app.domain.foundation.BangumiRoute
import me.him188.ani.app.domain.foundation.BangumiRouting
import me.him188.ani.app.domain.session.auth.BangumiWebCookies
import me.him188.ani.app.domain.session.auth.BangumiWebLogin
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/**
 * 单集吐槽发到 Bangumi 网站 (bgm.tv) 自己的评论框.
 *
 * 新接口 (`POST /p1/episodes/{id}/comments`) 要过 Cloudflare 验证码, 令牌还得有 `write:topic` 权限; 网站的评论框两样都不要,
 * 认的是网站的登录态 ([BangumiWebCookies]). 所以这里带着网页登录, 照网站自己的「快速吐槽」那样提交:
 * 1. 打开这一集的页面 (`/ep/{id}`): 取评论框 (`id="ReplyForm"`) 里的 `formhash` 与 `lastview`, 核对网站上登着的是不是应用当前的账号
 *    (页面脚本里的 `CHOBITS_UID`; 没登录时是 `0`, 页面上也没有评论框);
 * 2. `POST /subject/ep/{id}/new_reply?ajax=1`, 网站回 JSON (`"status":"ok"` 与新楼层的 `pst_id`).
 *
 * 回复某一楼时多带 `topic_id` / `related` / `sub_reply_uid` / `post_uid`, 值照抄页面上那一楼「回复」链接里的
 * `subReply('ep', 分集, 楼层, 楼中楼, …)`; 网站与新接口的楼层编号是同一套. 回复楼中楼的某一条时挂在它所在的那一楼下面,
 * 网页那样在正文前加引用不做.
 *
 * 网页登录可能有好几份 ([webSessions]: 存下的与应用内浏览器里的), 按顺序找第一份登着当前账号的, 找到的交给 [rememberWorking] 存下;
 * 都不是就要用户登录一次网站 ([Result.NeedWebLogin]). 线路同 [BangumiWebLogin]: 只走直达主站、不经第三方的 (官方 / 自建 / 加密直连), 网页登录不发给社区镜像.
 * 网站改版时这里跟着改.
 */
class BangumiWebCommentPoster(
    /** 每次新建一个: 不跟跳转、不存 cookie、能连加密直连, User-Agent 用给的 (见 `createBangumiWebLoginClient`). */
    private val newClient: suspend (userAgent: String) -> HttpClient,
    /** 当前的线路 (见 `BangumiEndpointProvider.routing`). */
    private val routing: suspend () -> BangumiRouting,
    /** 某条线路连接失败时有没有补救, 同 [BangumiWebLogin] 的同名参数. */
    private val recover: suspend (route: BangumiRoute, cause: Throwable) -> Boolean = { _, _ -> false },
    /** 网页登录的来源, 先试的在前; 用到才取 (读应用内浏览器要开一个网页实例). */
    private val webSessions: List<suspend () -> BangumiWebCookies?>,
    /** 应用当前登录的 Bangumi 用户; 没登录为 `null`. */
    private val selfUserId: suspend () -> Int?,
    /**
     * 核对过登着当前账号的那份网页登录, 交给调用方存下 (连同它的 User-Agent): 应用内网页里的那份绑着系统 WebView 当时的 UA,
     * WebView 随系统更新后 UA 变了, 网站就当它没登录; 存下当时的 UA, 之后照它发就不受影响.
     */
    private val rememberWorking: suspend (BangumiWebCookies) -> Unit = {},
) {
    private val logger = logger<BangumiWebCommentPoster>()

    sealed interface Result {
        /** 发出去了; [commentId] 是新的那一条, 网站没回时为 `null`. */
        data class Posted(val commentId: Long?) : Result

        /** 没有登着当前账号的网页登录 (没登录过网站、登录过期, 或网站上登的是另一个账号). */
        data object NeedWebLogin : Result

        /** 网站拒绝了 (发得太快、被禁言、要回复的那一楼不在了…). [message] 是网站的原话, 没取到时为 `null`. */
        data class Rejected(val message: String?) : Result
    }

    /**
     * 发一条单集吐槽; [replyTo] 不为 `null` 时回复那一条.
     *
     * @throws BangumiWebLogin.NoRouteException 没有能带网页登录走的线路 (只开着社区镜像)
     * @throws IOException 各条线路都连不上, 或网站自己出错 (5xx)
     */
    suspend fun post(episodeId: Long, content: String, replyTo: Long? = null): Result {
        val me = selfUserId()
        if (me == null) {
            logger.info { "bgm-direct: 网页吐槽 ep=$episodeId: 应用没登录" }
            return Result.NeedWebLogin
        }
        val routes = BangumiWebLogin.candidates(routing())
        if (routes.isEmpty()) throw BangumiWebLogin.NoRouteException()
        for ((index, source) in webSessions.withIndex()) {
            // 读不到 (如浏览器起不来) 就当没有这一份
            val web = try {
                source()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.info { "bgm-direct: 网页吐槽: 读第 ${index + 1} 份网页登录失败 (${e::class.simpleName})" }
                null
            }?.takeIf { it.loggedIn } ?: continue
            val client = newClient(web.userAgent)
            try {
                val page = openEpisodePage(client, routes, web, episodeId)
                if (page.status == 404) return Result.Rejected(null)
                val parsed = parseEpisodePage(page.html)
                val form = parsed.form
                if (form == null || parsed.userId == null) {
                    logger.info { "bgm-direct: 网页吐槽 ep=$episodeId: 第 ${index + 1} 份网页登录已失效 (HTTP ${page.status})" }
                    continue
                }
                if (parsed.userId != me) {
                    logger.info { "bgm-direct: 网页吐槽 ep=$episodeId: 第 ${index + 1} 份网页登录是另一个账号" }
                    continue
                }
                rememberWorking(web)
                val reply = replyTo?.let { target ->
                    parsed.replyTarget(target) ?: run {
                        logger.info { "bgm-direct: 网页吐槽 ep=$episodeId: 页面上没有要回复的 $target" }
                        return Result.Rejected(null)
                    }
                }
                return submit(client, page.base, web, episodeId, content, form, reply).also {
                    logger.info { "bgm-direct: 网页吐槽 ep=$episodeId reply=${reply?.postId} 经 ${page.route.label}: $it" }
                }
            } finally {
                client.close()
            }
        }
        logger.info { "bgm-direct: 网页吐槽 ep=$episodeId: 没有登着当前账号的网页登录" }
        return Result.NeedWebLogin
    }

    private class EpisodePage(val route: BangumiRoute, val base: String, val status: Int, val html: String)

    /**
     * 按顺序找一条打得开这一集页面的线路, 与 [BangumiWebLogin] 开登录页一样: 后面还有线路可退时缩短超时, 加密直连配置过期时换新的再试一次.
     * 网站回出错的状态也算打不开; 404 (没有这一集) 除外.
     */
    private suspend fun openEpisodePage(
        client: HttpClient,
        routes: List<BangumiRoute>,
        web: BangumiWebCookies,
        episodeId: Long,
    ): EpisodePage {
        var lastError: Throwable? = null
        for ((index, route) in routes.withIndex()) {
            val host = route.hostFor(BangumiMirrorHosts.ORIGIN_ROOT) ?: continue
            val base = "https://$host"
            val probe = index < routes.size - 1
            try {
                val response = try {
                    fetchEpisodePage(client, base, web, episodeId, probe)
                } catch (e: IOException) {
                    if (!recover(route, e)) throw e
                    fetchEpisodePage(client, base, web, episodeId, probe = false)
                }
                val (status, html) = response
                // 网站自己出错 (炸服时的 5xx、被 Cloudflare 拦下、限速): 页面上没有评论框不是没登录, 当这条线路打不开
                if (status >= 400 && status != 404) throw IOException("HTTP $status")
                return EpisodePage(route, base, status, html)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                logger.info { "bgm-direct: 网页吐槽在 ${route.label} 上打不开分集页 (${e::class.simpleName}: ${e.message}), 试下一条" }
            }
        }
        throw IOException("Bangumi episode page is unreachable on every route", lastError)
    }

    private suspend fun fetchEpisodePage(
        client: HttpClient,
        base: String,
        web: BangumiWebCookies,
        episodeId: Long,
        probe: Boolean,
    ): Pair<Int, String> {
        val response = client.get("$base/ep/$episodeId") {
            header(HttpHeaders.Cookie, web.header())
            if (probe) {
                timeout {
                    connectTimeoutMillis = PROBE_CONNECT_MILLIS
                    socketTimeoutMillis = PROBE_SOCKET_MILLIS
                }
            }
        }
        return response.status.value to response.bodyAsText()
    }

    private suspend fun submit(
        client: HttpClient,
        base: String,
        web: BangumiWebCookies,
        episodeId: Long,
        content: String,
        form: ReplyForm,
        reply: ReplyLink?,
    ): Result {
        val response = client.submitForm(
            "$base/subject/ep/$episodeId/new_reply?ajax=1",
            replyParameters(content, form, reply),
        ) {
            header(HttpHeaders.Cookie, web.header())
            header(HttpHeaders.Referrer, "https://${BangumiMirrorHosts.ORIGIN_ROOT}/ep/$episodeId")
            header("X-Requested-With", "XMLHttpRequest")
        }
        if (response.status.value >= 500) throw IOException("HTTP ${response.status.value}")
        return parsePostResult(response.bodyAsText())
    }

    /** 这一集页面上评论框里的隐藏项. */
    internal class ReplyForm(val formhash: String, val lastview: String?)

    /** 页面上某一楼 (或楼中楼的某一条) 的「回复」链接: `subReply('ep', topicId, postId, subReplyId, subReplyUid, postUid, 类型)`. */
    internal data class ReplyLink(
        val topicId: Long,
        val postId: Long,
        val subReplyId: Long,
        val subReplyUid: Long,
        val postUid: Long,
    )

    /** [userId] 为网站上登着的用户, 没登录为 `null`; 没登录时页面上没有评论框 ([form] 为 `null`). */
    internal class ParsedEpisodePage(val userId: Int?, val form: ReplyForm?, val replyLinks: List<ReplyLink>) {
        /** 回复 [commentId] 用哪一条链接: 是一楼就是那一楼的, 是楼中楼的一条就是它自己的 (挂在它那一楼下). 页面上没有时为 `null`. */
        fun replyTarget(commentId: Long): ReplyLink? =
            replyLinks.firstOrNull { it.subReplyId == 0L && it.postId == commentId }
                ?: replyLinks.firstOrNull { it.subReplyId == commentId }
    }

    internal companion object {
        private const val PROBE_CONNECT_MILLIS = 5_000L
        private const val PROBE_SOCKET_MILLIS = 8_000L

        private val USER_ID = Regex("""CHOBITS_UID\s*=\s*(\d+)""")
        private val REPLY_FORM = Regex("""<form\b[^>]*\bid="ReplyForm"[\s\S]*?</form>""")
        private val FORMHASH = Regex("""name="formhash"\s+value="([^"]+)"""")
        private val LASTVIEW = Regex("""name="lastview"\s+value="([^"]*)"""")
        private val REPLY_LINK =
            Regex("""subReply\(\s*'ep'\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*\d+\s*\)""")
        private val POST_ID = Regex(""""pst_id"\s*:\s*"?(\d+)""")

        fun parseEpisodePage(html: String): ParsedEpisodePage {
            val userId = USER_ID.find(html)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
            val form = REPLY_FORM.find(html)?.value?.let { block ->
                val formhash = FORMHASH.find(block)?.groupValues?.get(1) ?: return@let null
                ReplyForm(formhash, LASTVIEW.find(block)?.groupValues?.get(1))
            }
            val links = REPLY_LINK.findAll(html).mapNotNull { match ->
                val (topic, post, subReply, subReplyUid, postUid) = match.destructured
                ReplyLink(
                    topicId = topic.toLongOrNull() ?: return@mapNotNull null,
                    postId = post.toLongOrNull() ?: return@mapNotNull null,
                    subReplyId = subReply.toLongOrNull() ?: return@mapNotNull null,
                    subReplyUid = subReplyUid.toLongOrNull() ?: return@mapNotNull null,
                    postUid = postUid.toLongOrNull() ?: return@mapNotNull null,
                )
            }.toList()
            return ParsedEpisodePage(userId, form, links)
        }

        /** 提交的表单: 同网页评论框 (`content` / `formhash` / `lastview` / `submit`), 回复时加上那一楼链接里的几项. */
        fun replyParameters(content: String, form: ReplyForm, reply: ReplyLink?): Parameters = Parameters.build {
            append("content", content)
            append("formhash", form.formhash)
            form.lastview?.let { append("lastview", it) }
            if (reply != null) {
                append("topic_id", reply.topicId.toString())
                append("related", reply.postId.toString())
                append("sub_reply_uid", reply.subReplyUid.toString())
                append("post_uid", reply.postUid.toString())
            }
            append("submit", "submit")
        }

        /** 网站的回应: 成功是 `{"posts":{…"pst_id":"…"…},"status":"ok"}`; 出错可能是 JSON 也可能是网页的出错页. */
        fun parsePostResult(text: String): Result {
            val json = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            if (json != null) {
                val status = (json["status"] as? JsonPrimitive)?.content
                if (status == "ok") {
                    return Result.Posted(POST_ID.find(text)?.groupValues?.get(1)?.toLongOrNull())
                }
                val message = listOf("message", "error", "msg").firstNotNullOfOrNull { key ->
                    runCatching { json[key]?.jsonPrimitive?.content }.getOrNull()?.takeIf { it.isNotBlank() }
                }
                return Result.Rejected(message)
            }
            return Result.Rejected(BangumiWebLogin.pageMessage(text))
        }
    }
}
