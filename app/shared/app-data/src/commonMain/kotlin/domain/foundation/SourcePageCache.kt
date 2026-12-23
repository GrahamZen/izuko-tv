/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.foundation

import io.ktor.client.HttpClientConfig
import io.ktor.client.call.HttpClientCall
import io.ktor.client.call.save
import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.isSaved
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.statement.readRawBytes
import io.ktor.client.utils.EmptyContent
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.OutgoingContent
import io.ktor.http.contentLength
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * 数据源页面的短时共用 (数据源的 client 装 [SourcePageCacheFeature]): 同一个地址 (连同 Cookie、Referer、Accept、User-Agent 与这次指定的 UA)
 * 的 GET, 在有效期 ([ttl], 至多 [MAX_TTL]) 内再要照上一次的回应给; 正在要的等它回来一起用. 跨条目、跨源共用: 同系列几部一起订、一部的几个搜索名、
 * 选版本与列版本挨着查时, 同一页只要一次. 网页抓取、规则、JSON 接口源自己另有一层站点回应记忆
 * ([me.him188.ani.app.domain.mediasource.search.SiteSearchMemory]), 这一层补上 BT 站、网盘分享搜索这些直接发请求的源.
 *
 * - 记的: 成功 (2xx)、文字类 (网页、JSON、XML、RSS)、不超过 [MAX_ENTRY_BYTES] 的回应, 共至多 [MAX_BYTES], 超了先丢早的.
 *   不是 GET 的、带请求体的、带 Range 或 Authorization 的不记也不共用; 要的人要求边读边处理 (回应没存进内存, 见 Ktor 的 `skipSavingBody`) 的不记.
 * - 新旧: 查询中心交来的查询带「要晚于」([SourcePageFreshness], 见 `QueryExecution`), 早于那一刻要的不用 (正在要的那一次也一样);
 *   没带的 (播放时选源等) 有效期内的都用.
 * - 正在要的那一次: 回应不能共用 (太大、不是文字) 或那一次被取消时, 等着的各自再要; 连不上、出错时等着的拿同一个错 (同一刻同一个地址);
 *   不成功的回应 (4xx / 5xx) 只给正在等的, 不记.
 * - 手动重新查询时随搜索缓存清空 ([clear]); 有效期跟用户设的搜索缓存有效期走 (设成 0 不记).
 *
 * 装在建 client 时 ([SourcePageCacheFeatureHandler]), 在记请求日志的那一层外面: 日志里的仍只是真发出去的请求, 用上的另记一行「reused」.
 */
class SourcePageCache(
    private val ttl: suspend () -> Duration,
    private val clock: () -> Long = { currentTimeMillis() },
    private val maxBytes: Long = MAX_BYTES,
) {
    private class Stored(val call: HttpClientCall, val fetchedAtMillis: Long, val bytes: Int)

    /** 正在要的一次: 开始的时刻, 回来的可共用的回应 (不能共用为 null) */
    private class Pending(val startedAtMillis: Long) {
        val result = CompletableDeferred<HttpClientCall?>()
    }

    private val lock = SynchronizedObject()
    private val stored = LinkedHashMap<String, Stored>()
    private val pending = HashMap<String, Pending>()
    private var storedBytes = 0L

    /** 记着的全丢掉 (手动重新查询); 正在要的照常回来, 回来的照记 */
    fun clear() = synchronized(lock) {
        stored.clear()
        storedBytes = 0
    }

    /** 记着几页、共多少字节 */
    fun usage(): Pair<Int, Long> = synchronized(lock) { stored.size to storedBytes }

    /** 交给 [proceed] 真发前先看记着的、正在要的 (见 [SourcePageCache]) */
    internal suspend fun send(request: HttpRequestBuilder, proceed: suspend (HttpRequestBuilder) -> HttpClientCall): HttpClientCall {
        val key = keyOf(request) ?: return proceed(request)
        val ttlMillis = ttl().inWholeMilliseconds
        if (ttlMillis <= 0) return proceed(request)
        val notBefore = currentCoroutineContext()[SourcePageFreshness]?.notBeforeMillis
        while (true) {
            val now = clock()
            var hit: Stored? = null
            var running: Pending? = null
            var mine: Pending? = null
            synchronized(lock) {
                val kept = stored[key]
                if (kept != null && now - kept.fetchedAtMillis >= ttlMillis) {
                    stored.remove(key)
                    storedBytes -= kept.bytes
                }
                val fresh = stored[key]?.takeIf { notBefore == null || it.fetchedAtMillis >= notBefore }
                val inFlight = pending[key]?.takeIf { notBefore == null || it.startedAtMillis >= notBefore }
                when {
                    fresh != null -> hit = fresh
                    inFlight != null -> running = inFlight
                    else -> mine = Pending(now).also { pending[key] = it }
                }
            }
            hit?.let {
                logger.info { "Source page: reused GET ${request.url} (fetched ${(now - it.fetchedAtMillis) / 1000}s ago)" }
                return it.call
            }
            running?.let { other ->
                // 那一次取消了或回应不能共用: 各自再要 (再看一遍, 可能另有人在要)
                val shared = other.result.await() ?: return@let
                logger.info { "Source page: shared the running GET ${request.url}" }
                return shared
            }
            mine?.let { return fetch(key, it, request, proceed) }
        }
    }

    private suspend fun fetch(
        key: String,
        mine: Pending,
        request: HttpRequestBuilder,
        proceed: suspend (HttpRequestBuilder) -> HttpClientCall,
    ): HttpClientCall {
        var shared: HttpClientCall? = null
        var failure: Throwable? = null
        try {
            val call = proceed(request)
            val saved = shareableOrNull(call) ?: return call
            shared = saved.first
            if (call.response.status.isSuccess()) keep(key, Stored(saved.first, mine.startedAtMillis, saved.second))
            return saved.first
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            failure = e
            throw e
        } finally {
            synchronized(lock) { if (pending[key] === mine) pending.remove(key) }
            if (failure != null) mine.result.completeExceptionally(failure) else mine.result.complete(shared)
        }
    }

    private fun keep(key: String, entry: Stored) = synchronized(lock) {
        stored.remove(key)?.let { storedBytes -= it.bytes }
        stored[key] = entry
        storedBytes += entry.bytes
        val iterator = stored.values.iterator()
        while (storedBytes > maxBytes && iterator.hasNext()) {
            storedBytes -= iterator.next().bytes
            iterator.remove()
        }
    }

    /** [call] 能共用时存进内存的那一份与字节数; 不是文字、太大、要的人要边读边处理的为 null */
    private suspend fun shareableOrNull(call: HttpClientCall): Pair<HttpClientCall, Int>? {
        val response = call.response
        if (!response.isSaved) return null
        val type = response.contentType() ?: return null
        if (!isText(type)) return null
        if ((response.contentLength() ?: 0) > MAX_ENTRY_BYTES) return null
        val saved = call.save()
        val bytes = saved.response.readRawBytes().size
        return if (bytes > MAX_ENTRY_BYTES) null else saved to bytes
    }

    companion object {
        /** 至多记这么久: 重复的请求多半隔不到 5 分钟 (同系列一起订、几个搜索名、选版本与列版本挨着查), 再久的是到点重查, 要新的 */
        val MAX_TTL: Duration = 5.minutes

        /** 一页至多这么大 */
        const val MAX_ENTRY_BYTES: Int = 1024 * 1024

        /** 共至多这么多 */
        const val MAX_BYTES: Long = 8L * 1024 * 1024

        /** 地址与会影响回应的请求头 */
        private val KEY_HEADERS = listOf(HttpHeaders.Cookie, HttpHeaders.Referrer, HttpHeaders.Accept, HttpHeaders.AcceptLanguage, HttpHeaders.UserAgent)

        private val logger = logger<SourcePageCache>()

        /** 这个请求能不能记、能不能共用; 能时给出它的键 */
        internal fun keyOf(request: HttpRequestBuilder): String? {
            if (request.method != HttpMethod.Get) return null
            if (request.headers.contains(HttpHeaders.Range) || request.headers.contains(HttpHeaders.Authorization)) return null
            val body = request.body
            if (body is OutgoingContent && body !is EmptyContent) return null
            return buildString {
                append(request.url.buildString())
                for (name in KEY_HEADERS) request.headers[name]?.let { append('\n').append(name).append(':').append(it) }
                request.attributes.getOrNull(RequestUserAgentAttribute)?.let { append("\nUA:").append(it) }
            }
        }

        private fun isText(type: ContentType): Boolean = type.contentType == "text" ||
            (type.contentType == "application" && (type.contentSubtype in TEXT_APPLICATION_TYPES || type.contentSubtype.endsWith("+json") || type.contentSubtype.endsWith("+xml")))

        private val TEXT_APPLICATION_TYPES = setOf("json", "xml", "javascript", "x-javascript")
    }
}

/**
 * 这一次要的页面要晚于 [notBeforeMillis] (查询中心的「要晚于」, 见 [SourcePageCache]): 早于这一刻要的不用. 查询中心真发查询时放进协程上下文,
 * 数据源在这个协程里发的请求都照它.
 */
class SourcePageFreshness(val notBeforeMillis: Long) : AbstractCoroutineContextElement(SourcePageFreshness) {
    companion object Key : CoroutineContext.Key<SourcePageFreshness>
}

/** 数据源的 client 装上页面短时共用 ([SourcePageCache]) */
val SourcePageCacheFeature = ScopedHttpClientFeatureKey<SourcePageCache>("SourcePageCache")

/**
 * 在建 client 时装 ([applyToConfig]): 这时装的在请求日志 (建好以后才装) 的外面, 用上记着的不算一次请求, 日志里的仍只是真发的.
 * 也在跳转那一层的里面: 跳转的每一步各按各的地址记.
 */
object SourcePageCacheFeatureHandler : ScopedHttpClientFeatureHandler<SourcePageCache>(SourcePageCacheFeature) {
    override fun applyToConfig(config: HttpClientConfig<*>, value: SourcePageCache) {
        config.install(
            createClientPlugin("SourcePageCache") {
                on(Send) { request -> value.send(request) { proceed(it) } }
            },
        )
    }
}
