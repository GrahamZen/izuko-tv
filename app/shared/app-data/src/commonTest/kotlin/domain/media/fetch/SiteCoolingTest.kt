/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.fetch

import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import me.him188.ani.app.data.repository.RepositoryAuthorizationException
import me.him188.ani.app.data.repository.RepositoryRateLimitedException
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAuthException
import me.him188.ani.app.domain.mediasource.rule.SiteIpBlockedException
import me.him188.ani.app.domain.mediasource.web.BlockReason
import me.him188.ani.app.domain.mediasource.web.BlockedException
import me.him188.ani.app.domain.mediasource.web.PageExpectation
import me.him188.ani.app.domain.mediasource.web.SolveRequest
import me.him188.ani.app.domain.mediasource.web.WebCaptchaKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class SiteCoolingTest {
    internal class MemoryStore(var state: SiteCoolingState? = null) : SiteCooling.Store {
        override suspend fun read(): SiteCoolingState? = state
        override suspend fun write(state: SiteCoolingState): Boolean {
            this.state = state
            return true
        }
    }

    private class Case {
        val store = MemoryStore()
        var now = 0L
        val cooling = SiteCooling(store, clock = { now })
    }

    /** 带 HTTP 状态码 (与 Retry-After) 的错, 给 [siteBlockOf] 的注入取 */
    private class HttpError(val status: Int, val retryAfter: Long? = null) : Exception("HTTP $status")

    private fun blockOf(error: Throwable) = siteBlockOf(
        error,
        statusOf = { (it as? HttpError)?.status },
        retryAfterOf = { (it as? HttpError)?.retryAfter },
    )

    @Test
    fun `refused requests escalate from one to six to twenty four hours`() = runTest {
        val case = Case()
        assertEquals(1.hours.inWholeMilliseconds, case.cooling.failed("a.example", RepositoryRateLimitedException())!!.untilMillis)
        case.now = 2.hours.inWholeMilliseconds
        assertEquals(case.now + 6.hours.inWholeMilliseconds, case.cooling.failed("a.example", RepositoryAuthorizationException())!!.untilMillis)
        assertEquals(case.now + 24.hours.inWholeMilliseconds, case.cooling.failed("a.example", RepositoryRateLimitedException())!!.untilMillis)
        assertEquals(case.now + 24.hours.inWholeMilliseconds, case.cooling.coolingUntil("a.example"))
        // 别的站不受影响
        assertNull(case.cooling.coolingUntil("b.example"))
    }

    @Test
    fun `an ip block page starts at six hours and then twenty four`() = runTest {
        val case = Case()
        assertEquals(6.hours.inWholeMilliseconds, case.cooling.failed("a.example", SiteIpBlockedException("a.example"))!!.untilMillis)
        assertEquals(24.hours.inWholeMilliseconds, case.cooling.failed("a.example", SiteIpBlockedException("a.example"))!!.untilMillis)
        assertEquals(SiteBlock.Escalating(ipBlock = true), blockOf(HttpError(456)))
    }

    @Test
    fun `a success clears the site`() = runTest {
        val case = Case()
        case.cooling.failed("a.example", RepositoryRateLimitedException())
        case.cooling.succeeded("a.example")
        assertNull(case.cooling.coolingUntil("a.example"))
        // 清零后再被拦又从 1 小时起
        assertEquals(1.hours.inWholeMilliseconds, case.cooling.failed("a.example", RepositoryRateLimitedException())!!.untilMillis)
    }

    @Test
    fun `retry after is followed without escalating`() {
        assertEquals(SiteBlock.RetryAfter(120.seconds), blockOf(HttpError(429, retryAfter = 120)))
        assertEquals(SiteBlock.RetryAfter(30.minutes), blockOf(HttpError(503, retryAfter = 30.minutes.inWholeSeconds)))
        // 写得离谱的按上限算
        assertEquals(SiteBlock.RetryAfter(SiteCooling.MAX_RETRY_AFTER), blockOf(HttpError(429, retryAfter = 100.hours.inWholeSeconds)))
        // 没带 Retry-After 的 429 照常升档
        assertEquals(SiteBlock.Escalating(ipBlock = false), blockOf(HttpError(429)))
    }

    @Test
    fun `a retry after cools as asked and does not count as one more refusal`() = runTest {
        val store = MemoryStore()
        var block: SiteBlock = SiteBlock.RetryAfter(2.minutes)
        val cooling = SiteCooling(store, clock = { 0L }, blockOf = { block })
        assertEquals(2.minutes.inWholeMilliseconds, cooling.failed("a.example", RuntimeException())!!.untilMillis)
        assertEquals(0, store.state!!.sites.getValue("a.example").failures)
        // 之后真被拦: 还是从第一档起
        block = SiteBlock.Escalating(ipBlock = false)
        assertEquals(1.hours.inWholeMilliseconds, cooling.failed("a.example", RuntimeException())!!.untilMillis)
    }

    @Test
    fun `server errors timeouts captchas and account problems are not blocks`() {
        assertNull(blockOf(HttpError(500)))
        assertNull(blockOf(HttpError(502)))
        assertNull(blockOf(HttpError(503)))
        assertNull(blockOf(IOException("timeout")))
        assertNull(blockOf(CloudDriveAuthException("expired")))
        assertNull(blockOf(HttpError(404)))
        // 包在别的错里的照里面的认
        assertIs<SiteBlock.Escalating>(blockOf(IllegalStateException("wrapped", HttpError(403))))
    }

    @Test
    fun `web block pages cool by their reason and captchas do not`() {
        fun blocked(reason: BlockReason) = BlockedException(
            reason,
            SolveRequest(mediaSourceId = "web", pageUrl = "https://a.example/search", kind = WebCaptchaKind.Cloudflare, expectation = PageExpectation.AnyContent),
        )
        assertNull(blockOf(blocked(BlockReason.Captcha(WebCaptchaKind.Cloudflare))))
        assertNull(blockOf(blocked(BlockReason.NotFound)))
        assertEquals(SiteBlock.Escalating(ipBlock = false), blockOf(blocked(BlockReason.Forbidden(403))))
        assertEquals(SiteBlock.Escalating(ipBlock = false), blockOf(blocked(BlockReason.RateLimited(retryAfter = null))))
        assertEquals(SiteBlock.RetryAfter(90.seconds), blockOf(blocked(BlockReason.RateLimited(retryAfter = 90.seconds))))
    }

    @Test
    fun `cooling survives a restart`() = runTest {
        val case = Case()
        case.cooling.failed("a.example", RepositoryRateLimitedException())
        val restarted = SiteCooling(case.store, clock = { case.now })
        assertEquals(1.hours.inWholeMilliseconds, restarted.coolingUntil("a.example"))
        case.now = 2.hours.inWholeMilliseconds
        assertNull(restarted.coolingUntil("a.example"))
    }
}
