/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.httpdownloader

import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.authority
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/**
 * 下载地址被站点跳到别处时, 记下跳到的地址 (只在内存里): 同一个地址后面的各段直接请求跳到的那里, 不用每一段都先撞一次跳转
 * (ANi 直链的每一段都被 301 到另一个域名, 一集几十段就多几十个请求).
 *
 * - 只从成功的响应里记 ([learn]). 存盘的分段照旧记原地址, 进程重启后从原地址重新学.
 * - 请求跳到的地址出错时丢掉这一条, 当场照原地址再请求一次 ([request]): 临时跳转给的常是带时效签名的地址, 过期了照原地址再跳一次就接上;
 *   这次出错不算进分段的重试, 也不会被当成原地址被拒去换地址.
 * - 跳到别的域名时不带 `Authorization`, 同 Ktor 跟着跳转时的做法.
 */
internal class SegmentRedirects(private val maxEntries: Int = 256) {
    /** 原地址 → 跳到的地址; 按记下的先后, 超过 [maxEntries] 时丢最早的 */
    private val targets = MutableStateFlow<Map<String, String>>(emptyMap())

    /** [url] 现在请求哪里: 记着跳到的地址就是它, 否则就是 [url] 自己 */
    fun targetOf(url: String): String = targets.value[url] ?: url

    /**
     * 请求原地址为 [url] 的一段: [block] 拿到这次请求的地址与请求选项. 记着跳到的地址时先请求那里, 出错再照原地址请求一次;
     * 照原地址的那次出错原样抛出.
     */
    suspend fun <R> request(
        url: String,
        options: DownloadOptions,
        block: suspend (requestUrl: String, options: DownloadOptions) -> R,
    ): R {
        val target = targetOf(url)
        if (target == url) return block(url, options)
        try {
            return block(target, optionsFor(url, target, options))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            forget(url)
            logger.info { "Redirected link on ${authorityOf(target)} failed ($e), requesting ${authorityOf(url)} again" }
        }
        return block(url, options)
    }

    /** 为原地址 [original] 请求了 [requested] (它自己或记着的跳转地址), 收到 [response] (跟着跳转之后的那个) */
    fun learn(original: String, requested: String, response: HttpResponse) {
        if (!response.status.isSuccess()) return
        val landed = response.call.request.url.toString()
        if (landed == requested || landed == original) return
        targets.update { current ->
            val next = LinkedHashMap(current)
            next.remove(original)
            next[original] = landed
            while (next.size > maxEntries) next.remove(next.keys.first())
            next
        }
    }

    /** 不再用 [original] 记着的跳转地址 */
    fun forget(original: String) {
        targets.update { if (original in it) it - original else it }
    }

    private fun optionsFor(original: String, target: String, options: DownloadOptions): DownloadOptions {
        val sameAuthority = authorityOf(original).let { it != null && it == authorityOf(target) }
        if (sameAuthority || options.headers.keys.none { it.equals(HttpHeaders.Authorization, ignoreCase = true) }) return options
        return options.copy(headers = options.headers.filterKeys { !it.equals(HttpHeaders.Authorization, ignoreCase = true) })
    }

    private fun authorityOf(url: String): String? = try {
        Url(url).authority
    } catch (e: Exception) {
        null
    }

    private companion object {
        private val logger = logger<SegmentRedirects>()
    }
}
