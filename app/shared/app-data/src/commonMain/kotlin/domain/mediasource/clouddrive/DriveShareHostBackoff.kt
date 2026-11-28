/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.clouddrive

import io.ktor.http.Url
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * 分享搜索的结果页链出去的站 (详情页、跳转页所在的站, 不是源自己的搜索站) 挂了时的退避, 按 host 记, 只在内存里 (整个进程一份, 几个分享搜索源常链到同一批站):
 * - 打它出了站点错误 ([ShareSiteUnavailableException]: 5xx、连不上、域名解析不了、超时), 而同一次搜索里别的站通 (搜索页回了) 时记一次:
 *   冷 [FIRST_COOLDOWN], 连着再出错加倍, 最多 [MAX_COOLDOWN]; 网断了、DNS 全挂时搜索页本身就回不来, 不会记;
 * - 冷着的站不发请求 ([cooling]);
 * - 打通一次 (回了, 哪怕是 4xx) 清零.
 */
internal class DriveShareHostBackoff(private val now: () -> Long = { currentTimeMillis() }) {
    private class Entry(val failures: Int, val untilMillis: Long)

    private val entries = MutableStateFlow<Map<String, Entry>>(emptyMap())

    /** [host] 还在冷却 */
    fun cooling(host: String): Boolean = (entries.value[host]?.untilMillis ?: 0L) > now()

    /** 打 [host] 出了站点错误 (调用方确认同一次里别的站通) */
    fun failed(host: String) {
        entries.update { current ->
            val failures = (current[host]?.failures ?: 0) + 1
            current + (host to Entry(failures, now() + cooldownFor(failures).inWholeMilliseconds))
        }
    }

    /** [host] 回了: 清零 */
    fun answered(host: String) {
        if (host in entries.value) entries.update { it - host }
    }

    companion object {
        val FIRST_COOLDOWN: Duration = 30.minutes
        val MAX_COOLDOWN: Duration = 6.hours

        /** 连着出错 [failures] 次之后冷多久: 30 分钟起, 每次加倍, 最多 6 小时 */
        fun cooldownFor(failures: Int): Duration {
            var cooldown = FIRST_COOLDOWN
            repeat((failures - 1).coerceIn(0, 8)) { cooldown *= 2 }
            return cooldown.coerceAtMost(MAX_COOLDOWN)
        }

        /** 整个进程一份 */
        val Default = DriveShareHostBackoff()

        /** [url] 的站; 认不出为 null */
        fun hostOf(url: String): String? = runCatching { Url(url).host }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}
