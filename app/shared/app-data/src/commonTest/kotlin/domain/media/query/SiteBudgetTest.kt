/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class SiteBudgetTest {
    internal class MemoryStore(var state: SiteBudgetState? = null) : SiteBudget.Store {
        override suspend fun read(): SiteBudgetState? = state
        override suspend fun write(state: SiteBudgetState): Boolean {
            this.state = state
            return true
        }
    }

    private class Case {
        var now = 10.hours.inWholeMilliseconds
        val store = MemoryStore()
        val budget = SiteBudget(store, clock = { now })

        suspend fun send(times: Int) = repeat(times) {
            budget.recordSent("dmhy.org")
            now += 1.minutes.inWholeMilliseconds
        }
    }

    @Test
    fun `the last two of an hour are kept for events and the user`() = runTest {
        val case = Case()
        val first = case.now
        case.send(28)
        // 定期的、选版本的到 28 次停, 第 1 次满一小时以后能再发
        assertEquals(first + 1.hours.inWholeMilliseconds, case.budget.blockedUntil("dmhy.org", Urgency.Periodic))
        assertEquals(first + 1.hours.inWholeMilliseconds, case.budget.blockedUntil("dmhy.org", Urgency.Bulk))
        assertNull(case.budget.blockedUntil("dmhy.org", Urgency.Event))
        assertNull(case.budget.blockedUntil("dmhy.org", Urgency.Interactive))
        case.send(2)
        assertEquals(first + 1.hours.inWholeMilliseconds, case.budget.blockedUntil("dmhy.org", Urgency.Interactive))
        // 别的站不受影响
        assertNull(case.budget.blockedUntil("mikanani.me", Urgency.Bulk))
    }

    @Test
    fun `sends older than an hour no longer count`() = runTest {
        val case = Case()
        case.send(28)
        case.now += 1.hours.inWholeMilliseconds
        assertNull(case.budget.blockedUntil("dmhy.org", Urgency.Periodic))
        assertEquals(0, case.budget.usedOf("dmhy.org"))
    }

    @Test
    fun `the ledger survives a restart`() = runTest {
        val case = Case()
        case.send(28)
        val restarted = SiteBudget(case.store, clock = { case.now })
        assertNotNull(restarted.blockedUntil("dmhy.org", Urgency.Periodic))
        restarted.recordSent("dmhy.org")
        assertEquals(29, case.store.state?.sent?.get("dmhy.org")?.size)
    }

    @Test
    fun `clearing a site lets it send again and counting goes on`() = runTest {
        val case = Case()
        suspend fun send(site: String, times: Int) = repeat(times) {
            case.budget.recordSent(site)
            case.now += 1.minutes.inWholeMilliseconds
        }
        send("site-a", 30)
        send("site-b", 1)
        assertNotNull(case.budget.blockedUntil("site-a", Urgency.Interactive))
        // 只清一个站: 别的站照旧
        assertEquals(1, case.budget.clear("site-a"))
        assertNull(case.budget.blockedUntil("site-a", Urgency.Bulk))
        assertEquals(1, case.budget.usedOf("site-b"))
        // 清了以后照常记数, 记进文件
        send("site-a", 2)
        assertEquals(2, case.budget.usedOf("site-a"))
        assertEquals(2, case.store.state?.sent?.get("site-a")?.size)
        // 不给站时全清
        assertEquals(2, case.budget.clear())
        assertEquals(emptyMap(), case.budget.usage())
    }
}
