/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.query.QueryExecution
import me.him188.ani.app.domain.media.query.SourceAnswerTimes
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.facts.QuerySource
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.day
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.episode
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.hour
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.id
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.otherSitesDown
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.subject
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.unanswered
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 本机的源 (本机缓存、设备上的文件夹) 总答得上来, 不算「答上来」(J3.3、J4.2 / J4.3) */
class LocalAnswersTest {
    private val sources = listOf(
        QuerySource("dmhy", "BT 站一", SourceCategory.BT, webView = false),
        QuerySource("mikan", "BT 站二", SourceCategory.BT, webView = false),
        QuerySource("local-cache", "本地缓存", null, webView = false),
    )

    @Test
    fun `A23 J3_3 only the local cache answering the selection means no source answered - again in 30 minutes`() {
        // 本机缓存答上来了 (空的), 两个外面的站都超时
        val answered = answeredOutside(listOf("local-cache"), sources)
        assertEquals(0, answered)
        val run = SelectionRun(now - hour, SelectionKind.NEW, userAsked = false, episodeId = id(2), fetchedAfter = 0, sources = sources.mapTo(HashSet()) { it.id })
        val input = input(subject = subject(version = SubscribedVersion()), memory = SubjectMemory(subscribedAtMillis = airOf(1), selection = run))
            .copy(selection = VersionsAnswer(0, emptyList(), null, asked = 3, answered = answered, fetchedAt = now))
        val verdicts = judge(input, now)
        assertEquals(now + SelectionQueue.RETRY.inWholeMilliseconds, verdicts.filterIsInstance<Verdict.SelectionUnanswered>().single().retryAtMillis)
        assertTrue(verdicts.none { it is Verdict.Missing }, "not recorded as nothing meeting the preference")
        // 有一个外面的站答上来了才算
        assertEquals(1, answeredOutside(listOf("local-cache", "mikan"), sources))
    }

    @Test
    fun `J3_3 a selection timed out with a source still unanswered and nothing meeting the preference tries again in 30 minutes`() {
        // 站一答了 (空的), 站二断网没答上来, 10 分钟到了
        val run = SelectionRun(now - hour, SelectionKind.NEW, userAsked = false, episodeId = id(2), fetchedAfter = 0, sources = setOf("dmhy", "mikan"))
        val memory = SubjectMemory(subscribedAtMillis = airOf(1), selection = run)
        val partial = VersionsAnswer(0, emptyList(), null, asked = 2, answered = 1, fetchedAt = now, complete = false)
        val verdicts = judge(input(subject = subject(version = SubscribedVersion()), memory = memory).copy(selection = partial), now)
        assertEquals(now + SelectionQueue.RETRY.inWholeMilliseconds, verdicts.filterIsInstance<Verdict.SelectionUnanswered>().single().retryAtMillis)
        assertTrue(verdicts.none { it is Verdict.Missing }, "not recorded as nothing meeting the preference")
        // 各源都答过了、挑不出: 照查完没有记
        val complete = partial.copy(answered = 2, complete = true)
        assertTrue(judge(input(subject = subject(version = SubscribedVersion()), memory = memory).copy(selection = complete), now).any { it is Verdict.Missing })
    }

    @Test
    fun `A23 J4_3 only the local cache answering in the last hour does not count as other sources answering`() {
        val times = SourceAnswerTimes()
        times.record("local-cache", QueryExecution.Outcome.Found(emptyList()), now - 10 * 60_000)
        val except = notOthers("dmhy", sources)
        assertEquals(setOf("dmhy", "local-cache"), except)
        val othersAnswered = times.answeredSince(now - hour, except)
        assertFalse(othersAnswered)
        // 用的那一路没答上来、过了预计更新时刻: 照 J4.3 什么都不判; 别的外面的站答上来过才照 J4.2 判断更
        val t = airOf(2) + 3 * day
        fun lateWhen(others: Boolean) = judge(
            input(subject = subject(download = DownloadSwitch()), episodes = listOf(episode(2, at = t, tracked = true)), looks = mapOf(unanswered(2, t)), othersAnswered = others).otherSitesDown(2, t),
            t,
        ).filterIsInstance<Verdict.Late>()
        assertTrue(lateWhen(othersAnswered).isEmpty())
        assertEquals(listOf("J4.2"), lateWhen(true).map { it.row })
        times.record("mikan", QueryExecution.Outcome.Found(emptyList()), now - 10 * 60_000)
        assertTrue(times.answeredSince(now - hour, except))
    }
}
