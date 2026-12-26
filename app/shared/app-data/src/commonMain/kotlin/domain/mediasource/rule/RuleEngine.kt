/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.rule

import io.ktor.http.Url
import io.ktor.http.decodeURLQueryComponent
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.him188.ani.app.domain.mediasource.MediaListFilters
import me.him188.ani.app.domain.mediasource.directapi.JsonNode
import me.him188.ani.app.domain.mediasource.directapi.applyTransforms
import me.him188.ani.app.domain.mediasource.directapi.decodeBase64Lenient
import me.him188.ani.app.domain.mediasource.directapi.selectByPath
import me.him188.ani.app.domain.mediasource.directapi.stringByPath
import me.him188.ani.app.domain.mediasource.search.SiteBangumiIds
import me.him188.ani.app.domain.mediasource.search.SubjectSearchPlan
import me.him188.ani.app.domain.mediasource.search.TranslatedPages
import me.him188.ani.app.domain.mediasource.toSimplifiedChinese
import me.him188.ani.app.domain.mediasource.web.BlockedException
import me.him188.ani.app.domain.mediasource.web.PageExpectation
import me.him188.ani.datasources.api.util.namedGroup
import me.him188.ani.utils.xml.Document
import me.him188.ani.utils.xml.Element
import me.him188.ani.utils.xml.Html
import kotlin.coroutines.cancellation.CancellationException

/**
 * 规则源发请求的方式. 4xx / 5xx 也作为响应返回 (由引擎判为失败), 网络错误抛异常.
 */
fun interface RuleHttp {
    suspend fun request(request: RuleHttpRequest): RuleHttpResponse
}

data class RuleHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    /** 为 `null` 表示没有请求体. */
    val body: String?,
    val contentType: String?,
    /** 怎样认出响应是站点的验证页; 规则没写标志时只认常见的. */
    val expectation: PageExpectation<Document> = PageExpectation.AnyContent,
)

data class RuleHttpResponse(
    /** 跟随重定向之后的地址. */
    val finalUrl: String,
    val status: Int,
    val text: String,
    /** 响应设的 Cookie (`Set-Cookie` 里的 `名=值`, 不含属性). */
    val cookies: List<String> = emptyList(),
)

/** 站点上的一个条目. */
data class RuleSubject(
    val name: String,
    val url: String,
    /** 站点给的别名 ([RuleStep.JsonSubjects.aliasPath]), 不含 [name]. 只拿来认部 ([SubjectSearchPlan.nameWithSiteAliases]). */
    val aliases: List<String> = emptyList(),
    /** 站点上的条目 id ([RuleStep.JsonSubjects.idPath]), 另取别名 ([RuleEngine.siteAliases]) 用; 只在配了 [RuleStep.JsonSubjects.aliasUrl] 时记下. */
    val id: String? = null,
    /** 站点给的 Bangumi 条目编号 ([SiteBangumiIds], 不用配置), 认部用. */
    val bangumiId: Int? = null,
)

/** 站点上的一集. */
data class RuleEpisode(val name: String, val url: String)

/** 一条线路. 站点没有线路名时 [name] 为 `null`. */
data class RuleChannel(val name: String?, val episodes: List<RuleEpisode>)

/** 详情段的结果: 线路与剧集, 条目页的标题 (段里第一次请求回来的页面的 `<title>`、`og:title`, 认中文译名的页用, 见 [TranslatedPages]). */
class RuleDetail(val channels: List<RuleChannel>, val pageTitles: List<String>)

/** 播放段的结果. */
sealed interface RulePlayResult {
    /** 取到了视频地址. */
    data class Direct(val url: String, val headers: Map<String, String>) : RulePlayResult

    /** 规则要求交给 WebView 嗅探. */
    data object Sniff : RulePlayResult

    /** 没取到. */
    data object Failed : RulePlayResult

    /** 没取到, 站点明确说要登录才能播 ([message] 是站点的原话, 见 [RuleLoginRequired]). */
    data class LoginRequired(val message: String) : RulePlayResult
}

/**
 * 执行到某一步时的状态. 每一步产出新的状态, [RuleStep.First] 的分支失败时丢弃它的状态.
 */
internal data class RuleState(
    val value: String,
    val variables: Map<String, String>,
    /** 这一段的输入地址 (条目页 / 剧集页). 搜索段为 `null`. */
    val inputUrl: String?,
    /** 解析相对地址的基准. */
    val pageUrl: String,
    val mediaHeaders: Map<String, String> = emptyMap(),
    val removedMediaHeaders: Set<String> = emptySet(),
    val subjects: List<RuleSubject>? = null,
    val channels: List<RuleChannel>? = null,
    val sniffVideo: Boolean = false,
    /** 这一段的请求带的 [RuleHttpRequest.expectation]. */
    val expectation: PageExpectation<Document> = PageExpectation.AnyContent,
)

/**
 * 站点出错 (HTTP 5xx). 与 4xx (站点说没有这一页) 不同, 不能当成「搜不到 / 这页没有剧集」:
 * 这一段没有别的分支取到结果时抛给调用方, 调用方不把这次记成空结果.
 */
class RuleServerErrorException(val status: Int, val url: String) : Exception("HTTP $status $url")

/**
 * 每一步的执行记录, 用于日志与调试. [ok] 为 `false` 时 [detail] 是失败原因.
 */
fun interface RuleTraceListener {
    fun onStep(label: String, ok: Boolean, detail: String)
}

/**
 * 按 [RuleConfig] 执行搜索、详情、播放三段.
 */
class RuleEngine(
    private val config: RuleConfig,
    private val http: RuleHttp,
    private val trace: RuleTraceListener? = null,
) {
    /** 按关键词搜索, 返回站点上的条目. 搜不到返回空列表; 请求出错且没有分支成功时抛出那个错误. */
    suspend fun search(keyword: String): List<RuleSubject> {
        if (config.search.isEmpty()) return emptyList()
        val state = runStage(
            "search",
            config.search,
            RuleState(
                value = keyword,
                variables = mapOf(VAR_KEYWORD to keyword),
                inputUrl = null,
                pageUrl = config.baseUrl,
                expectation = searchPageExpectation,
            ),
        ) ?: return emptyList()
        return state.subjects.orEmpty()
    }

    /** 搜索段的页面怎样算正常、怎样算站点的验证页 ([RuleStep.Subjects.captcha]) */
    private val searchPageExpectation: PageExpectation<Document> = run {
        val steps = config.search.withBranchSteps().filterIsInstance<RuleStep.Subjects>()
        val captcha = steps.map { it.captcha.trim() }.filter { it.isNotEmpty() }.distinct()
        if (captcha.isEmpty()) PageExpectation.AnyContent else PageExpectation.MarkedPage(steps.flatMap { it.list }.distinct(), captcha)
    }

    /** 搜索段里第一个配了 [RuleStep.JsonSubjects.aliasUrl] 的条目列表步骤 */
    private val aliasStep: RuleStep.JsonSubjects? =
        config.search.withBranchSteps().filterIsInstance<RuleStep.JsonSubjects>().firstOrNull { it.aliasUrl.isNotBlank() }

    /** 能另取站点别名 ([siteAliases]) */
    val hasAliasLookup: Boolean get() = aliasStep != null

    /**
     * 按 [RuleStep.JsonSubjects.aliasUrl] 另取站点给 [subjects] 的别名, 并进各条目的 [RuleSubject.aliases]: 模板里有 `{ids}` 时一个请求取全部,
     * 有 `{id}` 时每个条目一个请求 (最多 [ALIAS_CONCURRENCY] 个同时, 最多取 [MAX_ALIAS_LOOKUPS] 个条目). 没配置、请求出错时那些条目原样返回.
     */
    suspend fun siteAliases(subjects: List<RuleSubject>): List<RuleSubject> {
        val step = aliasStep ?: return subjects
        val ids = subjects.mapNotNull { it.id }.distinct().take(MAX_ALIAS_LOOKUPS)
        if (ids.isEmpty()) return subjects
        val found: Map<String, List<String>> = if ("{ids}" in step.aliasUrl) {
            aliasesFrom(step, mapOf("ids" to ids.joinToString(",")))
        } else coroutineScope {
            val gate = Semaphore(ALIAS_CONCURRENCY)
            ids.map { id -> async { gate.withPermit { aliasesFrom(step, mapOf("id" to id)) } } }.awaitAll()
                .fold(emptyMap()) { acc, map -> acc + map }
        }
        return subjects.map { subject ->
            val extra = found[subject.id].orEmpty().filter { it != subject.name }
            if (extra.isEmpty()) subject else subject.copy(aliases = (subject.aliases + extra).distinct())
        }
    }

    /** 请求一次 [RuleStep.JsonSubjects.aliasUrl] (模板变量 [variables]), 返回条目 id 到别名. 出错时为空. */
    private suspend fun aliasesFrom(step: RuleStep.JsonSubjects, variables: Map<String, String>): Map<String, List<String>> {
        val state = RuleState(value = "", variables = variables, inputUrl = null, pageUrl = config.baseUrl)
        val url = RuleText.resolveUrl(config.baseUrl, substitute(step.aliasUrl, state)) ?: return emptyMap()
        val response = try {
            http.request(RuleHttpRequest("GET", RuleText.normalizeUrl(url), requestHeaders(state, emptyMap()), null, null))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            trace?.onStep("aliases", false, e.toString())
            return emptyMap()
        }
        if (response.status >= 400) {
            trace?.onStep("aliases", false, "HTTP ${response.status} $url")
            return emptyMap()
        }
        val items = runCatching { jsonItems(response.text, step.aliasListPath) }.getOrElse { return emptyMap() }
        return items.mapNotNull { item ->
            val id = item.stringByPath(step.idPath)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            id to jsonItemAliases(item, step.aliasPath, item.stringByPath(step.namePath).orEmpty())
        }.toMap()
    }

    /** 打开条目页, 返回线路与剧集. */
    suspend fun detail(subjectUrl: String): List<RuleChannel> = detailPage(subjectUrl).channels

    /** 打开条目页, 返回线路与剧集及页面标题 ([RuleDetail]). */
    suspend fun detailPage(subjectUrl: String): RuleDetail {
        if (config.detail.isEmpty()) return RuleDetail(emptyList(), emptyList())
        val stage = StageErrors()
        val state = runStage(
            "detail",
            config.detail,
            RuleState(
                value = subjectUrl,
                variables = mapOf(VAR_SUBJECT_URL to subjectUrl),
                inputUrl = subjectUrl,
                pageUrl = subjectUrl,
            ),
            stage,
        )
        val titles = stage.firstResponse?.let(TranslatedPages::titlesOfHtml).orEmpty()
        return RuleDetail(state?.channels.orEmpty(), titles)
    }

    /** 从剧集页取视频地址. 只有 id 的剧集 ([episodeIdUrl]) 从 id 开始. */
    suspend fun play(episodeUrl: String): RulePlayResult {
        val stage = StageErrors()
        val episodeId = episodeIdOf(episodeUrl) ?: episodeUrl
        val state = runStage(
            "play",
            config.play,
            RuleState(
                value = episodeId,
                variables = mapOf(VAR_EPISODE_URL to episodeUrl, VAR_EPISODE_ID to episodeId),
                inputUrl = episodeUrl,
                pageUrl = episodeUrl,
            ),
            stage,
        ) ?: return playFailed(stage)
        if (state.sniffVideo) return RulePlayResult.Sniff
        val value = state.value.trim()
        // 地址里的空格是允许的 (站点给的直链常带空格, 规整时会编码), 换行与 `<` 说明还是页面内容
        if (value.isEmpty() || value.length > MAX_URL_LENGTH || value.any { it == '\n' || it == '\r' || it == '<' }) {
            trace?.onStep("play", false, "最后的值不是地址: ${RuleText.preview(value)}")
            return playFailed(stage)
        }
        val url = RuleText.resolveUrl(state.pageUrl, value) ?: run {
            trace?.onStep("play", false, "最后的值不是地址: ${RuleText.preview(value)}")
            return playFailed(stage)
        }
        return RulePlayResult.Direct(RuleText.normalizeUrl(url), mediaHeaders(state, url))
    }

    /** 播放段没取到地址: 最后一次请求回来的内容里站点说了要登录时为 [RulePlayResult.LoginRequired] */
    private fun playFailed(stage: StageErrors): RulePlayResult =
        stage.lastResponse?.let(RuleLoginRequired::messageOf)?.let { RulePlayResult.LoginRequired(it) } ?: RulePlayResult.Failed

    /**
     * 播放 [videoUrl] 时的请求头: 规则的 [RuleConfig.headers] (视频地址常常要求与页面相同的 Referer), 缺的再用 [RuleConfig.matchVideo] 的补上,
     * 最后是播放段里 [RuleStep.MediaHeaders] 写的.
     *
     * 视频在对象存储 ([OBJECT_STORAGE_HOST_SUFFIXES]) 上时前两样里的 `Referer` 不带: 存储桶按 Referer 白名单防盗链, 默认放行不带 Referer 的请求,
     * 站点的播放器也不带; 带上规则里站点的 Referer 反而可能被拒. [RuleStep.MediaHeaders] 写明的照带.
     * 视频在 [NO_REFERER_HOSTS] 上时一律不带 `Referer`, [RuleStep.MediaHeaders] 写明的也去掉: 这些地址带任何外站的 Referer 都回 404.
     */
    private fun mediaHeaders(state: RuleState, videoUrl: String): Map<String, String> {
        val headers = linkedMapOf<String, String>()
        fun putIfAbsent(name: String, value: String) {
            if (value.isNotBlank() && headers.keys.none { it.equals(name, ignoreCase = true) }) headers[name] = value
        }
        for ((name, value) in config.headers) putIfAbsent(name, substitute(value, state))
        val defaults = config.matchVideo.addHeadersToVideo
        putIfAbsent("User-Agent", defaults.userAgent)
        putIfAbsent("Referer", defaults.referer)
        val host = runCatching { Url(videoUrl).host.lowercase() }.getOrDefault("")
        if (OBJECT_STORAGE_HOST_SUFFIXES.any { host.endsWith(it) }) {
            headers.keys.filter { it.equals("Referer", ignoreCase = true) }.forEach { headers.remove(it) }
        }
        for ((name, value) in state.mediaHeaders) {
            headers.keys.firstOrNull { it.equals(name, ignoreCase = true) }?.let { headers.remove(it) }
            headers[name] = value
        }
        for (removed in state.removedMediaHeaders) {
            headers.keys.filter { it.equals(removed, ignoreCase = true) }.forEach { headers.remove(it) }
        }
        if (host in NO_REFERER_HOSTS) {
            headers.keys.filter { it.equals("Referer", ignoreCase = true) }.forEach { headers.remove(it) }
        }
        return headers
    }

    /** 记录这一段里最后一个异常: 所有分支都失败时把它抛出去, 让调用方知道是请求出错而不是没结果. */
    private class StageErrors {
        var last: Exception? = null

        /** 这一段最后一次请求回来的内容 (没取到地址时看站点是不是说了要登录) */
        var lastResponse: String? = null

        /** 这一段第一次请求回来的内容 (详情段是条目页本身, 取页面标题) */
        var firstResponse: String? = null

        /** 搜索接口答了, 只是没有要找的条目 (见 [RuleStep.Subjects.captcha]) */
        var searchAnswered = false
    }

    private suspend fun runStage(
        name: String,
        steps: List<RuleStep>,
        initial: RuleState,
        errors: StageErrors = StageErrors(),
    ): RuleState? {
        val result = runSteps(steps, initial, name, errors)
        if (result == null) errors.last?.let { throw it }
        return result
    }

    private suspend fun runSteps(
        steps: List<RuleStep>,
        initial: RuleState,
        path: String,
        errors: StageErrors,
    ): RuleState? {
        var state = initial
        for ((index, step) in steps.withIndex()) {
            val label = "$path[$index] ${opName(step)}"
            val next = try {
                runStep(step, state, label, errors)
            } catch (e: CancellationException) {
                throw e
            } catch (e: BlockedException) {
                // 被站点验证挡住要让调用方知道 (界面上提示去验证), 不当作这一步没取到
                throw e
            } catch (e: Exception) {
                errors.last = e
                trace?.onStep(label, false, e.toString())
                null
            } ?: return null
            state = next
            // 要求嗅探之后结果就是「交给 WebView」, 后面的步骤 (包括外层的) 都不再执行
            if (state.sniffVideo) return state
        }
        return state
    }

    private fun fail(label: String, reason: String): RuleState? {
        trace?.onStep(label, false, reason)
        return null
    }

    private fun ok(label: String, state: RuleState, detail: String = RuleText.preview(state.value)): RuleState {
        trace?.onStep(label, true, detail)
        return state
    }

    private fun variablesOf(state: RuleState): Map<String, String> =
        buildMap {
            put(VAR_BASE_URL, config.baseUrl)
            put(VAR_PAGE_URL, state.pageUrl)
            putAll(state.variables)
            put(VAR_VALUE, state.value)
        }

    private fun substitute(template: String, state: RuleState): String =
        RuleText.substitute(template, variablesOf(state))

    private suspend fun runStep(step: RuleStep, state: RuleState, label: String, errors: StageErrors): RuleState? =
        when (step) {
            is RuleStep.Fetch -> fetch(state, label, errors, step.url, step.method, step.headers, step.body, step.contentType, step.cookies)
            is RuleStep.Sniff -> when (step.goal) {
                RuleStep.Sniff.GOAL_HTML -> fetch(state, label, errors, step.url, "GET", PAGE_HEADERS, "", "", "")
                else -> ok(label, state.copy(sniffVideo = true), "交给 WebView 嗅探")
            }

            is RuleStep.Select -> select(state, label, step)
            is RuleStep.Regex -> {
                val regex = RuleText.regex(substitute(step.pattern, state), step.ignoreCase)
                val match = regex.find(state.value) ?: return fail(label, "没有匹配")
                // 匹配到的空串是合法的值 (例如页面里的 `"key":""`), 分组没参与匹配才算失败
                val value = groupValue(match, regex, step.group) ?: return fail(label, "没有分组 ${step.group}")
                ok(label, state.copy(value = value))
            }

            is RuleStep.Replace -> {
                val replacement = substitute(step.replacement, state)
                val value = if (step.regex) {
                    val regex = RuleText.regex(substitute(step.pattern, state))
                    if (step.first) regex.replaceFirst(state.value, replacement) else regex.replace(state.value, replacement)
                } else {
                    if (step.first) {
                        state.value.replaceFirst(step.pattern, replacement)
                    } else {
                        state.value.replace(step.pattern, replacement)
                    }
                }
                ok(label, state.copy(value = value))
            }

            is RuleStep.Json -> {
                val node = JsonNode(JSON.parseToJsonElement(state.value)).selectByPath(step.path).firstOrNull()
                val value = (node as? JsonNode)?.element?.let(::jsonText)
                if (value.isNullOrEmpty()) fail(label, "路径 ${step.path} 没有值") else ok(label, state.copy(value = value))
            }

            is RuleStep.Template -> ok(label, state.copy(value = substitute(step.value, state)))
            is RuleStep.SetVar -> {
                val value = substitute(step.value, state)
                ok(label, state.copy(variables = state.variables + (step.name to value)), "${step.name} = ${RuleText.preview(value)}")
            }

            is RuleStep.Query -> {
                val input = substitute(step.input, state)
                val value = queryParameter(input, step.name) ?: return fail(label, "地址里没有参数 ${step.name}")
                if (step.variable.isNotBlank()) {
                    ok(label, state.copy(variables = state.variables + (step.variable to value)), "${step.variable} = ${RuleText.preview(value)}")
                } else {
                    ok(label, state.copy(value = value))
                }
            }

            is RuleStep.Transforms -> {
                val value = applyTransforms(state.value, step.transforms) ?: return fail(label, "变换失败")
                ok(label, state.copy(value = value))
            }

            is RuleStep.Crypto -> crypto(state, label, step)
            is RuleStep.First -> {
                for ((index, branch) in step.branches.withIndex()) {
                    if (errors.searchAnswered && branch.hasCaptchaMark()) continue
                    runSteps(branch, state, "$label/$index", errors)?.let { return ok(label, it, "分支 $index") }
                }
                fail(label, "所有分支都失败")
            }

            is RuleStep.MacCmsPlayer -> macCmsPlayer(state, label, step)
            RuleStep.VideoUrl -> {
                val value = state.value.trim()
                if (value.startsWith("http") && value.none { it.isWhitespace() || it == '<' || it == '"' }) {
                    ok(label, state)
                } else {
                    val found = VIDEO_URL.find(value.replace("\\/", "/"))?.value ?: return fail(label, "没有找到视频地址")
                    ok(label, state.copy(value = found))
                }
            }

            is RuleStep.MediaHeaders -> ok(
                label,
                state.copy(
                    mediaHeaders = state.mediaHeaders + step.headers.mapValues { substitute(it.value, state) },
                    removedMediaHeaders = state.removedMediaHeaders + step.remove,
                ),
                "headers",
            )

            is RuleStep.Subjects -> subjects(state, label, step)
            is RuleStep.JsonSubjects -> jsonSubjects(state, label, step, errors)
            is RuleStep.Episodes -> episodes(state, label, step)
            is RuleStep.JsonEpisodes -> jsonEpisodes(state, label, step)
            is RuleStep.RegexEpisodes -> regexEpisodes(state, label, step)
            is RuleStep.MacCmsEpisodes -> macCmsEpisodes(state, label, step)
        }

    // region 请求

    private suspend fun fetch(
        state: RuleState,
        label: String,
        errors: StageErrors,
        url: String,
        method: String,
        stepHeaders: Map<String, String>,
        body: String,
        contentType: String,
        cookieVariable: String,
    ): RuleState? {
        val raw = if (url.isBlank()) state.inputUrl ?: return fail(label, "这一段没有输入地址, 要写 url") else substitute(url, state)
        val base = state.pageUrl.ifBlank { config.baseUrl }
        val absolute = RuleText.resolveUrl(base, raw) ?: return fail(label, "不是有效的地址: $raw")
        val headers = requestHeaders(state, stepHeaders)
        val bodyText = substitute(body, state).takeIf { it.isNotEmpty() }
        val type = when (contentType.trim().lowercase()) {
            "" -> if (bodyText != null) CONTENT_TYPE_FORM else null
            "form" -> CONTENT_TYPE_FORM
            "json" -> CONTENT_TYPE_JSON
            else -> contentType.trim()
        }
        val request = RuleHttpRequest(
            method.trim().uppercase().ifEmpty { "GET" }, RuleText.normalizeUrl(absolute), headers, bodyText, type, state.expectation,
        )
        val response = http.request(request).let { first ->
            val alternative = if (first.status == 403 || first.status == 404) suffixedSuggestUrl(request.url) else null
            if (alternative == null) first else http.request(request.copy(url = alternative))
        }
        errors.lastResponse = response.text
        if (errors.firstResponse == null) errors.firstResponse = response.text
        if (response.status >= 500) throw RuleServerErrorException(response.status, request.url)
        if (response.status >= 400) return fail(label, "HTTP ${response.status} ${request.url}")
        val variables = if (cookieVariable.isBlank()) {
            state.variables
        } else {
            state.variables + (cookieVariable to mergeCookies(state.variables[cookieVariable].orEmpty(), response.cookies))
        }
        return ok(
            label,
            state.copy(
                value = response.text,
                pageUrl = response.finalUrl,
                variables = variables,
            ),
            "${request.method} ${request.url} -> ${response.text.length} 字",
        )
    }

    /** 苹果 CMS 联想接口 [url] 带 `.html` 的写法 (同一个接口), 不是这个接口时为 `null`. 有的站点只放行带后缀的. */
    private fun suffixedSuggestUrl(url: String): String? =
        if (MACCMS_SUGGEST in url) url.replaceFirst(MACCMS_SUGGEST, "/ajax/suggest.html?") else null

    private fun requestHeaders(state: RuleState, stepHeaders: Map<String, String>): Map<String, String> = buildMap {
        for ((name, value) in config.headers) put(name, substitute(value, state))
        for ((name, value) in stepHeaders) {
            keys.firstOrNull { it.equals(name, ignoreCase = true) }?.let { remove(it) }
            put(name, substitute(value, state))
        }
    }

    /** `a=1; b=2` 加上新设的 Cookie, 同名的换成新的. */
    private fun mergeCookies(existing: String, cookies: List<String>): String {
        val merged = linkedMapOf<String, String>()
        for (cookie in existing.split(';') + cookies) {
            val name = cookie.substringBefore('=', "").trim()
            if (name.isNotEmpty()) merged[name] = cookie.trim()
        }
        return merged.values.joinToString("; ")
    }

    private fun queryParameter(input: String, name: String): String? {
        runCatching { Url(input).parameters[name] }.getOrNull()?.let { return it }
        // 不是完整地址 (只有查询串) 时自己找
        val match = Regex("""(?:^|[?&])${Regex.escape(name)}=([^&#]*)""").find(input) ?: return null
        return runCatching { match.groupValues[1].decodeURLQueryComponent() }.getOrNull()
    }

    // endregion

    // region 取值

    private suspend fun select(state: RuleState, label: String, step: RuleStep.Select): RuleState? {
        var document = Html.parse(state.value, state.pageUrl)
        if (step.all) {
            val values = document.select(step.css).mapTo(mutableListOf()) { valueOf(it, step.attr).trim() }
            if (step.nextPage.isNotBlank()) {
                var pageUrl = state.pageUrl
                val visited = mutableSetOf(pageUrl)
                var pages = 1
                while (pages < step.maxPages) {
                    val (next, nextUrl) = openNextPage(state, label, document, pageUrl, step.nextPage, visited, pages + 1) ?: break
                    document = next
                    pageUrl = nextUrl
                    document.select(step.css).mapTo(values) { valueOf(it, step.attr).trim() }
                    pages++
                }
            }
            val kept = values.filter { it.isNotEmpty() }.let { if (step.unique) it.distinct() else it }
            if (kept.isEmpty()) return fail(label, "没有选中 ${step.css}")
            return ok(label, state.copy(value = JsonArray(kept.map(::JsonPrimitive)).toString()), "${kept.size} 项")
        }
        val element = document.select(step.css).getOrNull(step.index) ?: return fail(label, "没有选中 ${step.css}")
        val value = valueOf(element, step.attr).trim()
        return if (value.isEmpty()) fail(label, "${step.css} 的 ${step.attr} 为空") else ok(label, state.copy(value = value))
    }

    /** 元素的内容, 取法见 [RuleStep.Select.attr]; [attr] 为空时取文本. */
    private fun valueOf(element: Element, attr: String): String = when {
        attr.isEmpty() || attr == "text" -> textOf(element)
        attr == "ownText" -> element.ownText()
        attr == "html" -> RuleText.innerHtml(element)
        attr == "outerHtml" -> element.toString()
        attr.startsWith("abs:") -> element.absUrl(attr.removePrefix("abs:"))
        else -> element.attr(attr)
    }

    private fun textOf(element: Element): String =
        if (element.tagName().lowercase() in RAW_TEXT_TAGS) RuleText.innerHtml(element) else element.text()

    /**
     * 打开分页列表里 [document] 的下一页: [nextPage] 选出的链接 (取 `href`), 打开过的 ([visited]) 不再打开.
     * 没有下一页、打不开时为 `null` (后面的页打不开不连累已经取到的). [pageNumber] 是这一页的页码, 只用于日志.
     */
    private suspend fun openNextPage(
        state: RuleState,
        label: String,
        document: Document,
        pageUrl: String,
        nextPage: String,
        visited: MutableSet<String>,
        pageNumber: Int,
    ): Pair<Document, String>? {
        val next = document.select(nextPage).firstOrNull()
            ?.let { RuleText.resolveUrl(pageUrl, it.attr("href")) }
            ?.takeIf { visited.add(it) }
            ?: return null
        val response = try {
            http.request(RuleHttpRequest("GET", RuleText.normalizeUrl(next), requestHeaders(state, emptyMap()), null, null))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            trace?.onStep(label, false, "第 $pageNumber 页 $next: $e")
            return null
        }
        if (response.status >= 400) {
            trace?.onStep(label, false, "第 $pageNumber 页 HTTP ${response.status} $next")
            return null
        }
        return Html.parse(response.text, response.finalUrl) to response.finalUrl
    }

    private fun groupValue(match: MatchResult, regex: Regex, group: String): String? {
        group.trim().toIntOrNull()?.let { return match.groups[it]?.value }
        return try {
            match.namedGroup(regex, group.trim())?.value
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun jsonText(element: JsonElement): String? = when (element) {
        is JsonNull -> null
        is JsonPrimitive -> element.contentOrNull
        else -> element.toString()
    }

    /** 解不出来 (密钥不对、密文认不出) 算这一步没取到, 不当作请求出错. */
    private fun crypto(state: RuleState, label: String, step: RuleStep.Crypto): RuleState? {
        val input = substitute(step.input, state)
        val value = runCatching {
            when (step.algorithm.trim().lowercase()) {
                RuleStep.Crypto.MD5 -> RuleCrypto.md5Hex(input)
                RuleStep.Crypto.AES_CBC -> RuleCrypto.aesCbcDecrypt(input, substitute(step.key, state), substitute(step.iv, state))
                else -> return fail(label, "不支持的算法 ${step.algorithm}")
            }
        }.getOrElse { return fail(label, "${step.algorithm} 失败: ${it.message ?: it::class.simpleName}") }
        return ok(label, state.copy(value = value))
    }

    private fun macCmsPlayer(state: RuleState, label: String, step: RuleStep.MacCmsPlayer): RuleState? {
        val declaration = Regex("""\b${Regex.escape(step.variable)}\s*=""").find(state.value)
            ?: return fail(label, "页面里没有 ${step.variable}")
        val objectText = RuleText.jsonObjectAfter(state.value, declaration.range.last + 1)
            ?: return fail(label, "${step.variable} 不是对象")
        val obj = JSON.parseToJsonElement(objectText) as? JsonObject ?: return fail(label, "${step.variable} 不是对象")
        val raw = (obj[step.key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return fail(label, "${step.variable} 里没有 ${step.key}")
        val value = when ((obj["encrypt"] as? JsonPrimitive)?.contentOrNull?.trim()) {
            "1" -> RuleText.jsUnescape(raw)
            "2" -> {
                val decoded = decodeBase64Lenient(raw)?.decodeToString()
                    ?: return fail(label, "${step.key} 不是 base64")
                RuleText.jsUnescape(decoded)
            }

            else -> raw
        }
        val from = (obj["from"] as? JsonPrimitive)?.contentOrNull
        val variables = if (from != null) state.variables + ("from" to from) else state.variables
        return ok(label, state.copy(value = value, variables = variables))
    }

    // endregion

    // region 列表

    private fun subjects(state: RuleState, label: String, step: RuleStep.Subjects): RuleState? {
        val document = Html.parse(state.value, state.pageUrl)
        val cards = step.list.asSequence().map { document.select(it) }.firstOrNull { it.isNotEmpty() }
            ?: return fail(label, "没有选中条目")
        val keyword = keywordFilter(state, step.filterByKeyword)
        val subjects = cards.mapNotNull { card ->
            val link = findLink(card, step) ?: return@mapNotNull null
            val url = RuleText.resolveUrl(state.pageUrl, link.attr(step.linkAttr)) ?: return@mapNotNull null
            if (step.linkPattern.isNotEmpty() && step.linkPattern !in url) return@mapNotNull null
            val name = subjectName(card, link, step).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            if (keyword != null && keyword !in normalizeForFilter(name)) return@mapNotNull null
            RuleSubject(name, url, bangumiId = SiteBangumiIds.ofHtml(card))
        }.distinctBy { it.url }
        if (subjects.isEmpty()) {
            return fail(label, if (keyword != null) "${cards.size} 个元素里没有名字含有关键词的条目" else "${cards.size} 个元素里没有取到条目")
        }
        return ok(label, state.copy(subjects = subjects), "${subjects.size} 个条目")
    }

    private fun findLink(card: Element, step: RuleStep.Subjects): Element? {
        if (step.link.isNotBlank()) return card.select(step.link).firstOrNull()
        fun acceptable(element: Element): Boolean {
            val href = element.attr(step.linkAttr)
            if (href.isBlank() || href.startsWith("javascript:", ignoreCase = true) || href == "#") return false
            return step.linkPattern.isEmpty() || step.linkPattern in href
        }
        if (card.hasAttr(step.linkAttr) && acceptable(card)) return card
        return card.select("[${step.linkAttr}]").firstOrNull(::acceptable)
    }

    private fun subjectName(card: Element, link: Element, step: RuleStep.Subjects): String {
        if (step.name.isNotBlank()) {
            val element = card.select(step.name).firstOrNull() ?: return ""
            return valueOf(element, step.nameAttr).trim()
        }
        return sequence {
            yield(link.attr("title"))
            yield(card.attr("title"))
            yield(card.select("img[alt]").firstOrNull()?.attr("alt").orEmpty())
            yield(card.select(NAME_HINTS).firstOrNull()?.text().orEmpty())
            yield(link.text())
            yield(card.text())
        }.map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
    }

    private fun jsonSubjects(state: RuleState, label: String, step: RuleStep.JsonSubjects, errors: StageErrors): RuleState? {
        val root = JsonNode(JSON.parseToJsonElement(state.value))
        val items = jsonItems(root, step.listPath)
        val base = config.baseUrl.ifBlank { state.pageUrl }
        val keyword = keywordFilter(state, step.filterByKeyword)
        val subjects = items.mapNotNull { item ->
            val name = item.stringByPath(step.namePath)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            if (keyword != null && keyword !in normalizeForFilter(name)) return@mapNotNull null
            val url = jsonItemUrl(item, state, step.idPath, step.urlPath, step.urlTemplate, base) ?: return@mapNotNull null
            val id = item.stringByPath(step.idPath)?.trim()?.takeIf { it.isNotEmpty() && step.aliasUrl.isNotBlank() }
            RuleSubject(name, url, jsonItemAliases(item, step.aliasPath, name), id, SiteBangumiIds.ofJson(item.element))
        }.distinctBy { it.url }
        if (subjects.isEmpty()) {
            if (items.isNotEmpty() || hasList(root, step.listPath)) errors.searchAnswered = true
            return fail(label, if (keyword != null) "JSON 里没有名字含有关键词的条目" else "JSON 里没有取到条目")
        }
        return ok(label, state.copy(subjects = subjects), "${subjects.size} 个条目")
    }

    /** [item] 在 [path] 下的别名: 字符串按 [ALIAS_SEPARATOR] 拆开, 数组取每一项; 去掉首尾的空白与冒号, 不要与 [name] 相同的. */
    private fun jsonItemAliases(item: JsonNode, path: String, name: String): List<String> {
        if (path.isBlank()) return emptyList()
        return item.selectByPath(path).flatMap { node ->
            when (val element = (node as JsonNode).element) {
                is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                is JsonPrimitive -> listOfNotNull(element.contentOrNull)
                else -> emptyList()
            }
        }
            .flatMap { it.split(ALIAS_SEPARATOR) }
            .map { alias -> alias.trim { it.isWhitespace() || it == ':' || it == '：' } }
            .filter { it.isNotEmpty() && it != name }
            .distinct()
    }

    /** 按关键词筛条目时比较用的关键词; 不筛 (或这一段没有关键词) 为 `null`. */
    private fun keywordFilter(state: RuleState, enabled: Boolean): String? =
        state.variables[VAR_KEYWORD]?.takeIf { enabled }?.let(::normalizeForFilter)?.takeIf { it.isNotEmpty() }

    private fun normalizeForFilter(text: String): String =
        MediaListFilters.normalizeForCompare(text.toSimplifiedChinese()).lowercase()

    private suspend fun episodes(state: RuleState, label: String, step: RuleStep.Episodes): RuleState? {
        var document = Html.parse(state.value, state.pageUrl)
        var pageUrl = state.pageUrl
        val lists = step.lists.asSequence().map { document.select(it) }.firstOrNull { it.isNotEmpty() }
            ?: return fail(label, "没有选中剧集列表")
        val tabRegex = step.tabPattern.takeIf { it.isNotBlank() }?.let { pattern ->
            runCatching { Regex(pattern) }.getOrElse { return fail(label, "tabPattern 不是有效的正则: $it") }
        }
        val tabNames = step.tabs.asSequence().map { document.select(it) }.firstOrNull { it.isNotEmpty() }
            ?.map { tab ->
                val text = valueOf(tab, step.tabAttr).trim()
                tabRegex?.find(text)?.let { optionalGroup(it, tabRegex, "ch")?.trim() }?.takeIf { it.isNotEmpty() } ?: text
            }
            .orEmpty()

        fun episodesIn(list: Element, pageUrl: String): List<RuleEpisode> = list.select(step.items).mapNotNull { item ->
            val url = RuleText.resolveUrl(pageUrl, item.attr("href")) ?: return@mapNotNull null
            val name = item.text().trim().ifEmpty { item.attr("title").trim() }
            RuleEpisode(name, url)
        }

        val perList = lists.map { episodesIn(it, pageUrl).toMutableList() }
        var pages = 1
        if (step.nextPage.isNotBlank()) {
            val visited = mutableSetOf(pageUrl)
            while (pages < step.maxPages) {
                val (next, nextUrl) = openNextPage(state, label, document, pageUrl, step.nextPage, visited, pages + 1) ?: break
                pageUrl = nextUrl
                document = next
                val pageLists = step.lists.asSequence().map { document.select(it) }.firstOrNull { it.isNotEmpty() } ?: break
                pageLists.forEachIndexed { index, list ->
                    val collected = perList.getOrNull(index) ?: return@forEachIndexed
                    // 站点在两次翻页之间发了新集时, 后一页开头会重复前一页末尾的几集
                    val seen = collected.mapTo(HashSet()) { it.url }
                    collected.addAll(episodesIn(list, pageUrl).filter { it.url !in seen })
                }
                pages++
            }
        }
        val channels = perList.mapIndexedNotNull { index, episodes ->
            if (episodes.isEmpty()) return@mapIndexedNotNull null
            RuleChannel(tabNames.getOrNull(index)?.takeIf { it.isNotEmpty() }, if (step.reverse) episodes.reversed() else episodes)
        }
        return finishChannels(state, label, channels, pages)
    }

    private fun jsonEpisodes(state: RuleState, label: String, step: RuleStep.JsonEpisodes): RuleState? {
        val base = config.baseUrl.ifBlank { state.pageUrl }
        val subjectUrl = state.variables[VAR_SUBJECT_URL] ?: state.pageUrl
        val root = JsonNode(JSON.parseToJsonElement(state.value))
        val groups = if (step.channelsPath.isBlank()) {
            listOf(step.channelName.ifBlank { null } to jsonItems(root, step.listPath))
        } else {
            jsonItems(root, step.channelsPath).map { channel ->
                channel.stringByPath(step.channelNamePath)?.trim()?.takeIf { it.isNotEmpty() } to jsonItems(channel, step.listPath)
            }
        }
        val channels = groups.map { (name, items) ->
            val episodes = items.mapNotNull { item ->
                val url = if (step.idTemplate.isNotBlank()) {
                    val id = RuleText.substitute(step.idTemplate, itemVariables(item, state, step.idPath)).takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    episodeIdUrl(subjectUrl, id)
                } else {
                    jsonItemUrl(item, state, step.idPath, step.urlPath, step.urlTemplate, base) ?: return@mapNotNull null
                }
                item to RuleEpisode(item.stringByPath(step.namePath)?.trim().orEmpty(), url)
            }
            val ordered = if (step.reverse) episodes.reversed() else episodes
            RuleChannel(
                name,
                ordered.mapIndexed { index, (item, episode) ->
                    val episodeName = if (step.nameTemplate.isNotBlank()) {
                        RuleText.substitute(step.nameTemplate, itemVariables(item, state, step.idPath) + ("index" to "${index + 1}")).trim()
                    } else {
                        episode.name
                    }
                    if (hasEpisodeNumber(episodeName)) episode.copy(name = episodeName) else episode.copy(name = "第${index + 1}集")
                },
            )
        }
        return finishChannels(state, label, channels)
    }

    private val episodeSortRegex: Regex? by lazy {
        config.matchEpisodeSortFromName.takeIf { it.isNotBlank() }?.let { runCatching { Regex(it) }.getOrNull() }
    }

    /** 剧集名里认得出集号: 有数字, 或对得上 [RuleConfig.matchEpisodeSortFromName] (如「第一集」) */
    private fun hasEpisodeNumber(name: String): Boolean =
        name.any { it in '0'..'9' } || episodeSortRegex?.containsMatchIn(name) == true

    private fun regexEpisodes(state: RuleState, label: String, step: RuleStep.RegexEpisodes): RuleState? {
        val regex = RuleText.regex(substitute(step.pattern, state), step.ignoreCase)
        val byChannel = linkedMapOf<String?, MutableList<RuleEpisode>>()
        for (match in regex.findAll(state.value)) {
            val rawUrl = optionalGroup(match, regex, "url") ?: return fail(label, "正则里要有命名分组 url")
            val url = RuleText.resolveUrl(state.pageUrl, rawUrl) ?: continue
            val channel = optionalGroup(match, regex, "channel")?.trim()?.takeIf { it.isNotEmpty() }
            val list = byChannel.getOrPut(channel) { mutableListOf() }
            val name = optionalGroup(match, regex, "name")?.trim()?.takeIf { it.isNotEmpty() } ?: "第${list.size + 1}集"
            list.add(RuleEpisode(name, url))
        }
        return finishChannels(state, label, byChannel.map { (name, episodes) -> RuleChannel(name, episodes) })
    }

    private fun macCmsEpisodes(state: RuleState, label: String, step: RuleStep.MacCmsEpisodes): RuleState? {
        val vod = jsonItems(state.value, step.listPath).firstOrNull()?.element as? JsonObject
            ?: return fail(label, "${step.listPath.ifEmpty { "当前值" }} 里没有片子")
        fun field(key: String) = (vod[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val channels = MacCmsPlayLines.parse(field("vod_play_from"), field("vod_play_url")).map { (from, episodes) ->
            val kept = if (step.directOnly) episodes.filter { MacCmsPlayLines.isMediaUrl(it.url) } else episodes
            RuleChannel(from, kept.mapIndexed { index, episode -> RuleEpisode(episode.label.ifEmpty { "第${index + 1}集" }, episode.url) })
        }
        // sortedBy 是稳定的: 同类线路保持站点给的顺序
        val ordered = if (step.preferHls) channels.sortedBy { channel -> channel.episodes.none { MacCmsPlayLines.isHls(it.url) } } else channels
        return finishChannels(state, label, ordered)
    }

    private fun optionalGroup(match: MatchResult, regex: Regex, name: String): String? = try {
        match.namedGroup(regex, name)?.value
    } catch (_: IllegalArgumentException) {
        null
    }

    /**
     * 线路收尾: 去掉空线路; 有多条线路却没有名字时按顺序起名 (「线路1」…), 否则同名剧集的资源 id 会撞.
     */
    private fun finishChannels(state: RuleState, label: String, channels: List<RuleChannel>, pages: Int = 1): RuleState? {
        val nonEmpty = channels.filter { it.episodes.isNotEmpty() }
        if (nonEmpty.isEmpty()) return fail(label, "没有取到剧集")
        val named = if (nonEmpty.size > 1) {
            nonEmpty.mapIndexed { index, channel -> if (channel.name == null) channel.copy(name = "线路${index + 1}") else channel }
        } else {
            nonEmpty
        }
        val pagesText = if (pages > 1) ", $pages 页" else ""
        return ok(label, state.copy(channels = named), "${named.size} 条线路, ${named.sumOf { it.episodes.size }} 集$pagesText")
    }

    /** [root] 的 [path] 处是不是一个列表, 空的也算 ([jsonItems] 分不出空列表与没有这个字段) */
    private fun hasList(root: JsonNode, path: String): Boolean {
        if (path.isBlank()) return root.element is JsonArray
        val parents = if ('.' in path) root.selectByPath(path.substringBeforeLast('.')) else listOf(root)
        return parents.any { ((it as JsonNode).element as? JsonObject)?.get(path.substringAfterLast('.')) is JsonArray }
    }

    private fun jsonItems(text: String, listPath: String): List<JsonNode> = jsonItems(JsonNode(JSON.parseToJsonElement(text)), listPath)

    private fun jsonItems(root: JsonNode, listPath: String): List<JsonNode> {
        return root.selectByPath(listPath).flatMap { node ->
            val element = (node as JsonNode).element
            if (element is JsonArray) element.map(::JsonNode) else listOf(node)
        }
    }

    private fun jsonItemUrl(
        item: JsonNode,
        state: RuleState,
        idPath: String,
        urlPath: String,
        urlTemplate: String,
        base: String,
    ): String? {
        val fromPath = urlPath.takeIf { it.isNotBlank() }?.let { item.stringByPath(it) }?.takeIf { it.isNotBlank() }
        val raw = fromPath ?: urlTemplate.takeIf { it.isNotBlank() }?.let { template ->
            RuleText.substitute(template, itemVariables(item, state, idPath))
        } ?: return null
        return RuleText.resolveUrl(base, raw)
    }

    /** 列表每一项的模板能用的变量: 这一段的变量、该项的字段, 以及 `id` ([idPath] 取到的; 该项本身是字符串或数字时就是它). */
    private fun itemVariables(item: JsonNode, state: RuleState, idPath: String): Map<String, String> {
        val element = item.element
        val fields = (element as? JsonObject).orEmpty().mapNotNull { (key, value) ->
            (value as? JsonPrimitive)?.contentOrNull?.let { key to it }
        }.toMap()
        val id = if (element is JsonPrimitive) element.contentOrNull else item.stringByPath(idPath)
        return variablesOf(state) + fields + listOfNotNull(id?.let { "id" to it })
    }

    // endregion

    private fun opName(step: RuleStep): String = when (step) {
        is RuleStep.Fetch -> "fetch"
        is RuleStep.Sniff -> "sniff"
        is RuleStep.Select -> "select"
        is RuleStep.Regex -> "regex"
        is RuleStep.Replace -> "replace"
        is RuleStep.Json -> "json"
        is RuleStep.Template -> "template"
        is RuleStep.SetVar -> "set"
        is RuleStep.Query -> "query"
        is RuleStep.Transforms -> "transform"
        is RuleStep.Crypto -> "crypto"
        is RuleStep.First -> "first"
        is RuleStep.MacCmsPlayer -> "maccmsPlayer"
        RuleStep.VideoUrl -> "videoUrl"
        is RuleStep.MediaHeaders -> "mediaHeaders"
        is RuleStep.Subjects -> "subjects"
        is RuleStep.JsonSubjects -> "jsonSubjects"
        is RuleStep.Episodes -> "episodes"
        is RuleStep.JsonEpisodes -> "jsonEpisodes"
        is RuleStep.RegexEpisodes -> "regexEpisodes"
        is RuleStep.MacCmsEpisodes -> "maccmsEpisodes"
    }

    companion object {
        const val VAR_KEYWORD = "keyword"
        const val VAR_SUBJECT_URL = "subjectUrl"
        const val VAR_EPISODE_URL = "episodeUrl"
        const val VAR_EPISODE_ID = "episodeId"
        const val VAR_BASE_URL = "baseUrl"
        const val VAR_PAGE_URL = "pageUrl"
        const val VAR_VALUE = "value"

        private const val CONTENT_TYPE_FORM = "application/x-www-form-urlencoded"
        private const val CONTENT_TYPE_JSON = "application/json"
        private const val MACCMS_SUGGEST = "/ajax/suggest?"

        /**
         * 打开网页的步骤 ([RuleStep.Sniff.GOAL_HTML]) 像浏览器那样要网页. 数据源共用的 HTTP 客户端给每个请求都加上要 JSON 的 Accept,
         * 只有它时, 有的站点不回网页 (搜索要验证时只回一段 JSON 错误, 认不出验证页).
         */
        private val PAGE_HEADERS = mapOf("Accept" to "text/html,application/xhtml+xml,*/*;q=0.8")
        private const val MAX_URL_LENGTH = 8192

        /** 一个字段里列几个别名时的分隔: 两边带空白的 `/` (名字里本身的 `Fate/stay night` 不拆)、逗号、顿号、竖线 */
        private val ALIAS_SEPARATOR = Regex("""\s+/\s+|\s*[,，、|]\s*""")

        /** 另取别名时最多取这么多个条目 (搜索结果的前几个) */
        private const val MAX_ALIAS_LOOKUPS = 16

        /** 每个条目一个请求地另取别名时, 最多同时几个 (一次搜索十来个条目, 两轮取完) */
        private const val ALIAS_CONCURRENCY = 8

        /** 对象存储的域名: 阿里云 OSS、腾讯云 COS (见 [mediaHeaders]) */
        private val OBJECT_STORAGE_HOST_SUFFIXES = listOf(".aliyuncs.com", ".myqcloud.com")

        /**
         * 播放时一律不带 `Referer` 的视频域名 (见 [mediaHeaders]): QQ 群视频的直链带任何外站的 Referer 都回 404, 不带才 206
         * (七色番、DM84 的部分线路解析出这种地址, 规则里写着站点的 Referer).
         */
        private val NO_REFERER_HOSTS = setOf("groupvideo.photo.qq.com")

        private const val EPISODE_ID_MARK = "episode-id="

        /**
         * 只有 id 的剧集 ([RuleStep.JsonEpisodes.idTemplate]) 记成的地址: 条目页地址加 `#episode-id=` 与编码过的 id.
         * 资源要有地址, 片段不会发给站点; 播放段从 [episodeIdOf] 取回的 id 开始.
         */
        fun episodeIdUrl(subjectUrl: String, id: String): String =
            subjectUrl.substringBefore('#') + "#" + EPISODE_ID_MARK + id.encodeURLParameter()

        /** [episodeIdUrl] 记下的 id; 剧集有自己的地址时为 `null` */
        fun episodeIdOf(episodeUrl: String): String? =
            episodeUrl.substringAfter("#$EPISODE_ID_MARK", "").takeIf { it.isNotEmpty() }
                ?.let { runCatching { it.decodeURLQueryComponent() }.getOrNull() }

        /** 这些步骤里 (含 `first` 的各分支) 的条目列表步骤 */
        private fun List<RuleStep>.withBranchSteps(): List<RuleStep> = flatMap { step ->
            if (step is RuleStep.First) step.branches.flatMap { it.withBranchSteps() } else listOf(step)
        }

        /** 这些步骤搜的页面站点会先要验证 ([RuleStep.Subjects.captcha]) */
        private fun List<RuleStep>.hasCaptchaMark(): Boolean =
            withBranchSteps().any { it is RuleStep.Subjects && it.captcha.isNotBlank() }

        private val RAW_TEXT_TAGS = setOf("script", "style")
        private const val NAME_HINTS = "h1, h2, h3, h4, h5, h6, .title, [class*=title], [class*=name]"
        private val VIDEO_URL = Regex("""https?://[^\s"'<>\\]+?\.(?:m3u8|mp4|flv|mkv)(?:[?#][^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
        private val JSON = Json { isLenient = true }
    }
}
