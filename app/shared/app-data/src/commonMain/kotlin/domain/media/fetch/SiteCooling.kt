/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.fetch

import io.ktor.client.plugins.ResponseException
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import me.him188.ani.app.data.persistent.JsonUserDataFile
import me.him188.ani.app.data.repository.RepositoryAuthorizationException
import me.him188.ani.app.data.repository.RepositoryRateLimitedException
import me.him188.ani.app.domain.devicemigration.DataFileRule
import me.him188.ani.app.domain.devicemigration.DeviceMigrationFileRules
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAuthException
import me.him188.ani.app.domain.mediasource.rule.SiteIpBlockedException
import me.him188.ani.app.domain.mediasource.web.BlockReason
import me.him188.ani.app.domain.mediasource.web.BlockedException
import me.him188.ani.app.domain.mediasource.web.WebPageCaptchaException
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/**
 * 站点在拦人时的冷却, 按站点 ([siteOf]) 记: 冷却中查这个站的数据源不发请求 (查源时记成 [SiteCoolingException], 见 [CoolingFetch]).
 * 查成一次清零. 存在 [FILE_NAME]: 进程被杀后不重新撞被拦的站.
 *
 * 什么算拦人、冷多久见 [siteBlockOf]:
 * - 拒绝访问 (401 / 403)、限流 (429 没带 Retry-After)、拦截页: 1 小时, 连着再被拦 6 小时, 之后 24 小时;
 * - 拉黑这个网络的封禁页 (456、[SiteIpBlockedException]): 6 小时起, 再被拦 24 小时;
 * - 带 Retry-After 的 (429、503): 照它冷, 不升档.
 * 连不上、超时、5xx (没带 Retry-After)、验证码、404、要账号的事 (网盘登录) 都不算.
 */
class SiteCooling internal constructor(
    private val store: Store,
    private val clock: () -> Long = { currentTimeMillis() },
    /** 什么算拦人、怎么冷 (单测换掉它, 不用造 HTTP 响应) */
    private val blockOf: (Throwable) -> SiteBlock? = { siteBlockOf(it) },
) {
    internal interface Store {
        suspend fun read(): SiteCoolingState?
        suspend fun write(state: SiteCoolingState): Boolean
    }

    private val lock = Mutex()

    @Volatile
    private var loaded = false
    private val mutableEntries = MutableStateFlow<Map<String, SiteCooldown>>(emptyMap())

    /** 各站的冷却记录; 冷却过了的也在, 直到查成一次 */
    val entries: StateFlow<Map<String, SiteCooldown>> = mutableEntries.asStateFlow()

    /** [site] 冷却到几点; 不在冷却中为 null */
    suspend fun coolingUntil(site: String): Long? {
        load()
        return mutableEntries.value[site]?.untilMillis?.takeIf { it > clock() }
    }

    /** 查 [site] 出了错 [error]: 是站点在拦人时记下并返回这一条, 不是为 null */
    suspend fun failed(site: String, error: Throwable): SiteCooldown? {
        val block = blockOf(error) ?: return null
        val now = clock()
        val entry = update { entries ->
            val previous = entries[site]?.failures ?: 0
            val next = when (block) {
                is SiteBlock.RetryAfter -> SiteCooldown(previous, now + block.duration.inWholeMilliseconds, reasonOf(error))
                is SiteBlock.Escalating -> (previous + 1).let { failures ->
                    SiteCooldown(failures, now + cooldownFor(failures, block.ipBlock).inWholeMilliseconds, reasonOf(error))
                }
            }
            entries + (site to next)
        }.getValue(site)
        logger.info { "Site $site is blocking requests (${entry.reason}), cooling down until ${entry.untilMillis}" }
        return entry
    }

    /** 查 [site] 查成了: 清零 */
    suspend fun succeeded(site: String) {
        load()
        if (site !in mutableEntries.value) return
        update { it - site }
    }

    private suspend fun load() {
        if (loaded) return
        lock.withLock {
            if (loaded) return
            mutableEntries.value = store.read()?.sites.orEmpty()
            loaded = true
        }
    }

    private suspend fun update(transform: (Map<String, SiteCooldown>) -> Map<String, SiteCooldown>): Map<String, SiteCooldown> {
        load()
        return lock.withLock {
            val next = transform(mutableEntries.value)
            mutableEntries.value = next
            store.write(SiteCoolingState(next))
            next
        }
    }

    companion object {
        const val FILE_NAME = "site_cooling.json"

        /** 换电视时这个文件不搬: 冷却跟着这台的网络 (见 [DeviceMigrationFileRules]) */
        val deviceMigrationRules: DeviceMigrationFileRules = DeviceMigrationFileRules(listOf(DataFileRule.Excluded(FILE_NAME)))

        /** 第 [failures] 次连着被拦后冷多久: 一般的 1 → 6 → 24 小时; 拉黑网络的封禁页 6 → 24 小时 */
        fun cooldownFor(failures: Int, ipBlock: Boolean): Duration = when {
            ipBlock -> if (failures <= 1) 6.hours else 24.hours
            failures <= 1 -> 1.hours
            failures == 2 -> 6.hours
            else -> 24.hours
        }

        /** Retry-After 最长照它冷多久 (写得离谱的照这个算) */
        internal val MAX_RETRY_AFTER: Duration = 24.hours

        private val logger = logger<SiteCooling>()

        private fun reasonOf(e: Throwable): String = (e.message?.takeIf { it.isNotBlank() }?.take(120) ?: e::class.simpleName).orEmpty()

        internal fun inFile(file: SystemPath): SiteCooling = SiteCooling(FileSiteCoolingStore(file))
    }
}

/** [SiteCooling] 的一条: 连着被拦了 [failures] 次 (照 Retry-After 冷的不加), 冷却到 [untilMillis] */
@Serializable
data class SiteCooldown(val failures: Int, val untilMillis: Long, val reason: String = "")

@Serializable
internal data class SiteCoolingState(val sites: Map<String, SiteCooldown> = emptyMap())

private class FileSiteCoolingStore(file: SystemPath) : SiteCooling.Store {
    private val json = JsonUserDataFile(file, SiteCoolingState.serializer())
    override suspend fun read(): SiteCoolingState? = json.read()
    override suspend fun write(state: SiteCoolingState): Boolean = json.write(state)
}

/** 站点在冷却 (见 [SiteCooling]): 会话里查这个站的源记成出错 (`MediaSourceFetchState.Failed` 的 cause), 写明冷却到 [untilMillis] */
class SiteCoolingException(val site: String, val untilMillis: Long, cause: Throwable? = null) :
    Exception("Site $site is cooling down until $untilMillis after blocking requests", cause)

/** 站点拦人的两种冷法 */
internal sealed interface SiteBlock {
    /** 按连着被拦的次数升档; [ipBlock] 为拉黑这个网络的封禁页 */
    data class Escalating(val ipBlock: Boolean) : SiteBlock

    /** 照站点给的 Retry-After */
    data class RetryAfter(val duration: Duration) : SiteBlock
}

/**
 * 查一个站出的错 [error] 是不是站点在拦人、怎么冷 (见 [SiteCooling]); 不是为 null. 包在别的错里的照里面的认.
 * [statusOf] 取 HTTP 状态码, [retryAfterOf] 取 Retry-After 的秒数 (不是 HTTP 响应的错、没带时为 null).
 */
internal fun siteBlockOf(
    error: Throwable,
    statusOf: (Throwable) -> Int? = { (it as? ResponseException)?.response?.status?.value },
    retryAfterOf: (Throwable) -> Long? = { (it as? ResponseException)?.response?.headers?.get(HttpHeaders.RetryAfter)?.trim()?.toLongOrNull() },
): SiteBlock? {
    val chain = generateSequence(error) { it.cause?.takeIf { cause -> cause !== it } }.take(8).toList()
    if (chain.any { it is CloudDriveAuthException || it is WebPageCaptchaException }) return null
    for (e in chain) {
        when (e) {
            is SiteIpBlockedException -> return SiteBlock.Escalating(ipBlock = true)
            is RepositoryRateLimitedException, is RepositoryAuthorizationException -> return SiteBlock.Escalating(ipBlock = false)
            // 网页源的拦截页: 验证码要人过、404 不是拦人
            is BlockedException -> return when (val reason = e.reason) {
                is BlockReason.Captcha, BlockReason.NotFound -> null
                is BlockReason.RateLimited -> reason.retryAfter?.takeIf { it.isPositive() }
                    ?.let { SiteBlock.RetryAfter(it.coerceAtMost(SiteCooling.MAX_RETRY_AFTER)) }
                    ?: SiteBlock.Escalating(ipBlock = false)

                is BlockReason.Forbidden -> SiteBlock.Escalating(ipBlock = false)
            }
        }
        val status = statusOf(e) ?: continue
        val retryAfter = retryAfterOf(e)?.takeIf { it > 0 }?.seconds?.coerceAtMost(SiteCooling.MAX_RETRY_AFTER)
        return when {
            (status == 429 || status == 503) && retryAfter != null -> SiteBlock.RetryAfter(retryAfter)
            status == 456 -> SiteBlock.Escalating(ipBlock = true)
            status == 401 || status == 403 || status == 429 -> SiteBlock.Escalating(ipBlock = false)
            else -> null
        }
    }
    return null
}
