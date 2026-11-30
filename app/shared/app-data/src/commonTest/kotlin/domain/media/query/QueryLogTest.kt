/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import kotlin.test.Test
import kotlin.test.assertEquals

class QueryLogTest {
    @Test
    fun `entries keep their key and only the latest are kept`() {
        var now = 0L
        val log = QueryLog(capacity = 3, clock = { now++ })
        val a = QueryKey("dmhy", "search:1:whole:n=x")
        val b = QueryKey("mikan", "search:1:whole:n=x")
        log.add(a, Urgency.Periodic, QueryLog.Event.Submitted)
        log.add(b, Urgency.Event, QueryLog.Event.Submitted)
        log.add(b, Urgency.Event, QueryLog.Event.Merged, "into $a")
        log.add(a, Urgency.Periodic, QueryLog.Event.Sent)
        assertEquals(listOf(QueryLog.Event.Submitted, QueryLog.Event.Merged, QueryLog.Event.Sent), log.entries().map { it.event })
        assertEquals(listOf(QueryLog.Event.Sent), log.entriesOf(a).map { it.event })
        assertEquals("into $a", log.entriesOf(b).last().detail)
    }
}
