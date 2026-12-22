/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import me.him188.ani.app.data.repository.RepositoryRateLimitedException
import me.him188.ani.app.domain.media.query.QueryCenterFixture.Companion.search
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAuthException
import me.him188.ani.app.domain.mediasource.web.WebCaptchaKind
import me.him188.ani.app.domain.mediasource.web.WebPageCaptchaException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class QueryOutcomeTest {
    @Test
    fun `a refusal cools the site and queries to it send nothing until then`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.error = RepositoryRateLimitedException("429")
        val first = fixture.center.submit(search())
        advanceUntilIdle()
        val cooling = assertIs<QueryState.Cooling>(first.value)
        assertEquals(1.hours.inWholeMilliseconds, cooling.untilMillis)

        // 冷却里: 直接给冷却到几点, 不发请求
        fixture.error = null
        advanceTimeBy(10.minutes)
        assertIs<QueryState.Cooling>(fixture.center.submit(search(fetchedAfter = currentTime, urgency = Urgency.Event)).also { advanceUntilIdle() }.value)
        assertEquals(1, fixture.fetches)

        // 到点以后照常发, 查成清零
        advanceTimeBy(1.hours)
        val after = fixture.center.submit(search(fetchedAfter = currentTime))
        advanceUntilIdle()
        assertIs<QueryState.Done>(after.value)
        assertEquals(2, fixture.fetches)
        assertNull(fixture.cooling.coolingUntil("dmhy"))
    }

    @Test
    fun `an unreachable site is neither cooled nor stored and background queries leave it alone for a few minutes`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.error = IOException("connect timed out")
        val state = assertIs<QueryState.Failed>(fixture.center.submit(search()).also { advanceUntilIdle() }.value)
        assertEquals(FailureKind.Unreachable, state.kind)
        assertNull(fixture.cooling.coolingUntil("dmhy"))
        fixture.error = null
        // 几分钟以内同一个站上不是用户按的 (别的作品也一样): 照那一次的原因答, 不发
        val again = assertIs<QueryState.Failed>(fixture.center.submit(search(subjectId = 2, urgency = Urgency.Event)).also { advanceUntilIdle() }.value)
        assertEquals(FailureKind.Unreachable, again.kind)
        assertEquals("connect timed out", again.reason)
        assertEquals(1, fixture.fetches)
        // 用户按的照查
        fixture.center.submit(search(subjectId = 3, urgency = Urgency.Interactive))
        advanceUntilIdle()
        assertEquals(2, fixture.fetches)
    }

    @Test
    fun `an unreachable site is tried again after a few minutes or once a query to it succeeds`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.error = IOException("connect timed out")
        fixture.center.submit(search())
        advanceUntilIdle()
        fixture.error = null
        advanceTimeBy(5.minutes)
        fixture.center.submit(search(subjectId = 2))
        advanceUntilIdle()
        assertEquals(2, fixture.fetches)

        // 用户按的那一次查成了: 不再记着连不上
        fixture.error = IOException("connect timed out")
        fixture.center.submit(search(subjectId = 3))
        advanceUntilIdle()
        fixture.error = null
        fixture.center.submit(search(subjectId = 4, urgency = Urgency.Interactive))
        advanceUntilIdle()
        fixture.center.submit(search(subjectId = 5))
        advanceUntilIdle()
        assertEquals(5, fixture.fetches)
    }

    @Test
    fun `a captcha needs the user and is not cooled or retried`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.error = WebPageCaptchaException("https://example.com/search", WebCaptchaKind.Cloudflare)
        assertEquals(QueryState.NeedsCaptcha, fixture.center.submit(search()).also { advanceUntilIdle() }.value)
        assertNull(fixture.cooling.coolingUntil("dmhy"))
        assertEquals(1, fixture.fetches)
    }

    @Test
    fun `an expired drive login holds the query until the account changes`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.error = CloudDriveAuthException(driveId = "pan")
        val state = fixture.center.submit(search())
        // 挡着时每 30 秒看一次, advanceUntilIdle 停不下来: 按时间推
        runCurrent()
        assertEquals(QueryState.Held(QueryHold.DriveLogin("pan")), state.value)
        // 用账号查的不算站点拦人
        assertNull(fixture.cooling.coolingUntil("dmhy"))

        // 登录好了: 当场接着查 (同一个站隔 3 秒)
        fixture.error = null
        fixture.accounts.emit(Unit)
        runCurrent()
        advanceTimeBy(SiteQueue.SITE_GAP)
        runCurrent()
        assertIs<QueryState.Done>(state.value)
        assertEquals(2, fixture.fetches)
    }

    @Test
    fun `a used up hour holds background queries until the oldest send is an hour old`() = runTest {
        val fixture = QueryCenterFixture(this)
        repeat(SiteBudget.PER_HOUR - SiteBudget.RESERVE) { fixture.budget.recordSent("dmhy") }
        val periodic = fixture.center.submit(search())
        runCurrent()
        assertEquals(QueryState.Held(QueryHold.Budget(1.hours.inWholeMilliseconds)), periodic.value)
        assertEquals(0, fixture.fetches)
        // 用户按的还有留着的那两次
        val interactive = fixture.center.submit(search(subjectId = 2, urgency = Urgency.Interactive))
        runCurrent()
        advanceTimeBy(5_000)
        assertIs<QueryState.Done>(interactive.value)
        advanceTimeBy(1.hours)
        advanceUntilIdle()
        assertIs<QueryState.Done>(periodic.value)
    }

    @Test
    fun `while playing only bulk queries wait`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.playing.value = true
        val bulk = fixture.center.submit(search(urgency = Urgency.Bulk))
        val periodic = fixture.center.submit(search(subjectId = 2))
        // 挡着时每 30 秒看一次, advanceUntilIdle 停不下来: 按时间推
        runCurrent()
        assertEquals(QueryState.Held(QueryHold.Playing), bulk.value)
        assertIs<QueryState.Done>(periodic.value)
        // 播放停了: 当场接着 (同一个站隔 3 秒)
        fixture.playing.value = false
        runCurrent()
        advanceTimeBy(SiteQueue.SITE_GAP)
        runCurrent()
        assertIs<QueryState.Done>(bulk.value)
    }
}
