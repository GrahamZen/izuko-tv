/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.feedback

import me.him188.ani.app.data.models.feedback.FeedbackKind
import me.him188.ani.app.data.models.feedback.FeedbackRecord
import me.him188.ani.app.data.models.feedback.FeedbackState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class FeedbackBellsTest {
    private fun millis(iso: String) = Instant.parse(iso).toEpochMilliseconds()

    private fun ticket(issue: Int, updated: String?, state: FeedbackState = FeedbackState.OPEN, token: String? = "t$issue") =
        FeedbackRecord(FeedbackKind.TICKET, issue, submittedAt = 0, state = state, token = token, remoteUpdated = updated)

    @Test
    fun `digest matches the workflow script`() {
        // 同 tools/ticket-worker/tickets-repo/.github/scripts/test_ring_bell.py
        assertEquals("2b8c72eca8081ef0", FeedbackBells.digest("t1"))
        assertEquals("40a968c2f2f94465", FeedbackBells.digest("0123456789abcdef0123456789abcdef"))
    }

    @Test
    fun `bells are read from the comment block only`() {
        val notes = "应用内通知: 应用读这里的 notices.txt\r\n" +
            "2b8c72eca8081ef0 2026-12-01T00:00:00Z\r\n\r\n" +
            "<!-- izuko-bells\r\n" +
            "2b8c72eca8081ef0 2026-12-04T10:05:00Z\r\n" +
            "not a bell\r\n" +
            "1c84beeda45cd04d not-a-time\r\n" +
            "1c84beeda45cd04d 2026-12-03T08:00:00Z\r\n" +
            "-->\r\n" +
            "40a968c2f2f94465 2026-12-04T11:00:00Z\r\n"
        assertEquals(
            mapOf("2b8c72eca8081ef0" to millis("2026-12-04T10:05:00Z"), "1c84beeda45cd04d" to millis("2026-12-03T08:00:00Z")),
            FeedbackBells.parse(notes),
        )
    }

    @Test
    fun `notes without the block have no bells`() {
        assertEquals(emptyMap(), FeedbackBells.parse(""))
        assertEquals(emptyMap(), FeedbackBells.parse("应用内通知: 应用读这里的 notices.txt"))
    }

    @Test
    fun `only open tickets whose bell is later than the last known update ring`() {
        val bells = mapOf(
            FeedbackBells.digest("t1") to millis("2026-12-04T10:05:00Z"),
            FeedbackBells.digest("t2") to millis("2026-12-04T10:00:00Z"),
            FeedbackBells.digest("t3") to millis("2026-12-04T10:05:00Z"),
            FeedbackBells.digest("t4") to millis("2026-12-04T10:05:00Z"),
            FeedbackBells.digest("t6") to millis("2026-12-04T10:05:00Z"),
        )
        val records = listOf(
            ticket(1, "2026-12-04T10:00:00Z"), // 之后维护者动过
            ticket(2, "2026-12-04T10:00:00Z"), // 已经查到过这次
            ticket(3, "2026-12-04T10:00:00Z", state = FeedbackState.ACCEPTED), // 已结束
            ticket(4, updated = null), // 还没查到过
            ticket(5, "2026-12-04T09:00:00Z"), // 没有门铃
            ticket(6, "2026-12-04T09:00:00Z", token = null),
            FeedbackRecord(FeedbackKind.LOGO, 1, submittedAt = 0),
        )
        assertEquals(listOf(1, 4), FeedbackBells.rung(records, bells).map { it.issue })
        assertEquals(emptyList(), FeedbackBells.rung(records, emptyMap()))
    }
}
