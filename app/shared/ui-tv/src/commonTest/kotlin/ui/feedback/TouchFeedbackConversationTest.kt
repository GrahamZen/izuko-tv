/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.feedback

import me.him188.ani.app.data.models.feedback.FeedbackKind
import me.him188.ani.app.data.models.feedback.FeedbackRecord
import me.him188.ani.app.data.models.feedback.FeedbackRecords
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TouchFeedbackConversationTest {
    @Test
    fun `the conversation accepts only tickets and checks the issue number`() {
        val ticket = FeedbackRecord(FeedbackKind.TICKET, 7, submittedAt = 0)
        val correction = FeedbackRecord(FeedbackKind.LOGO, 7, submittedAt = 0)
        val records = FeedbackRecords(items = listOf(correction, ticket))
        assertEquals(ticket, records.touchTicketFor(TouchFeedback.Screen.Conversation(FeedbackKind.TICKET, 7)))
        assertNull(records.touchTicketFor(TouchFeedback.Screen.Conversation(FeedbackKind.TICKET, 8)))
        assertNull(records.touchTicketFor(TouchFeedback.Screen.Conversation(FeedbackKind.LOGO, 7)))
    }
}
