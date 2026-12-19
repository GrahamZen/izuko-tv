/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** `api/debug/subscribe/open what=review` 的表单 ([remoteSubscribeReviewOf]) */
class RemoteDebugSubscribeReviewTest {
    @Test
    fun `review opens the given subjects from the given one or all looked up works`() {
        assertEquals(RemoteSubscribeReview.Open(emptyList(), null), remoteSubscribeReviewOf(mapOf("what" to "review")))
        assertEquals(RemoteSubscribeReview.Open(listOf(3, 1), 1), remoteSubscribeReviewOf(mapOf("subjects" to " 3, 1,", "subject" to "1")))
        assertEquals(RemoteSubscribeReview.Open(emptyList(), 7), remoteSubscribeReviewOf(mapOf("subjects" to "", "subject" to "7")))
    }

    @Test
    fun `review rejects ids that are not numbers`() {
        assertTrue(remoteSubscribeReviewOf(mapOf("subjects" to "3,x")) is RemoteSubscribeReview.Rejected)
        assertTrue(remoteSubscribeReviewOf(mapOf("subject" to "x")) is RemoteSubscribeReview.Rejected)
    }
}
