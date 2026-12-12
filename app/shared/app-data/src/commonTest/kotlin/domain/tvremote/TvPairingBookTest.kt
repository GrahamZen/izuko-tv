/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class TvPairingBookTest {
    private var clock = 1_000L
    private var nextId = 0
    private val book = TvPairingBook(now = { clock })
    private fun ask(client: String, device: String = "Phone"): TvPairingAsk = book.ask(client, device) { "r${++nextId}" }

    @Test
    fun `an allowed request reports allowed and is no longer pending`() {
        val id = assertIs<TvPairingAsk.Asked>(ask("a")).id
        assertEquals(TvPairingState.Waiting, book.result(id))
        assertEquals("Phone", book.pending.value?.device)
        book.answer(id, allow = true)
        assertNull(book.pending.value)
        assertEquals(TvPairingState.Allowed, book.result(id))
    }

    @Test
    fun `another device is busy while one is being asked`() {
        val id = assertIs<TvPairingAsk.Asked>(ask("a")).id
        assertEquals(TvPairingAsk.Busy, ask("b"))
        assertEquals(id, book.pending.value?.id)
    }

    @Test
    fun `the same client asking again replaces its own request`() {
        val first = assertIs<TvPairingAsk.Asked>(ask("a")).id
        val second = assertIs<TvPairingAsk.Asked>(ask("a")).id
        assertEquals(second, book.pending.value?.id)
        assertEquals(TvPairingState.Unknown, book.result(first))
        // 答旧的那个不算数
        book.answer(first, allow = true)
        assertEquals(TvPairingState.Waiting, book.result(second))
    }

    @Test
    fun `an unanswered request expires and frees the dialog for others`() {
        val id = assertIs<TvPairingAsk.Asked>(ask("a")).id
        clock += TvPairingBook.TIMEOUT_MILLIS - 1
        assertEquals(1L, book.expireIfDue())
        clock += 1
        assertNull(book.expireIfDue())
        assertNull(book.pending.value)
        assertEquals(TvPairingState.Expired, book.result(id))
        assertIs<TvPairingAsk.Asked>(ask("b"))
    }

    @Test
    fun `a cancelled request reads as denied and only its own client can cancel`() {
        val id = assertIs<TvPairingAsk.Asked>(ask("a")).id
        book.cancel("b")
        assertEquals(TvPairingState.Waiting, book.result(id))
        book.cancel("a")
        assertNull(book.pending.value)
        assertEquals(TvPairingState.Denied, book.result(id))
    }

    @Test
    fun `answers are kept for a while then forgotten`() {
        val id = assertIs<TvPairingAsk.Asked>(ask("a")).id
        book.answer(id, allow = false)
        clock += TvPairingBook.KEEP_MILLIS
        assertEquals(TvPairingState.Denied, book.result(id))
        clock += 1
        assertEquals(TvPairingState.Unknown, book.result(id))
    }
}
