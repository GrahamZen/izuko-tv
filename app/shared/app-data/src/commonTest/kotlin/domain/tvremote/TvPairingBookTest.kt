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
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvPairingBookTest {
    private var clock = 1_000L
    private var nextId = 0

    /** 依次出 1111、2222、3333…… */
    private var nextCode = 0
    private val book = TvPairingBook(now = { clock }, newCode = { (++nextCode % 10).toString().repeat(4) })
    private fun ask(client: String, device: String = "Phone"): TvPairingAsk = book.ask(client, device, accountId = 7, accountName = "sai") { "r${++nextId}" }

    @Test
    fun `the right code pairs and the request is no longer pending`() {
        val id = assertIs<TvPairingAsk.Asked>(ask("a")).id
        assertEquals(TvPairingState.Waiting, book.result(id))
        val shown = book.pending.value!!
        assertEquals("Phone", shown.device)
        assertEquals(7, shown.accountId)
        assertEquals("sai", shown.accountName)
        assertEquals(TvPairingSubmit.Allowed, book.submit(id, shown.code))
        assertNull(book.pending.value)
        assertEquals(TvPairingState.Allowed, book.result(id))
    }

    @Test
    fun `a wrong code is refused and the next try waits a moment without limiting tries`() {
        val id = assertIs<TvPairingAsk.Asked>(ask("a")).id
        val code = book.pending.value!!.code
        assertEquals(TvPairingSubmit.Wrong, book.submit(id, "0000"))
        // 刚输错: 这一下不比对, 照对的码也不收
        assertEquals(TvPairingSubmit.Wait(TvPairingBook.WRONG_COOLDOWN_MILLIS), book.submit(id, code))
        clock += TvPairingBook.WRONG_COOLDOWN_MILLIS
        // 不限次数: 又错了照样能接着输
        assertEquals(TvPairingSubmit.Wrong, book.submit(id, "0001"))
        clock += TvPairingBook.WRONG_COOLDOWN_MILLIS
        assertEquals(TvPairingSubmit.Allowed, book.submit(id, code))
    }

    @Test
    fun `the code changes every minute and the old one no longer works`() {
        val id = assertIs<TvPairingAsk.Asked>(ask("a")).id
        val first = book.pending.value!!.code
        clock += TvPairingBook.CODE_MILLIS - 1
        assertEquals(1L, book.tick())
        clock += 1
        book.tick()
        val second = book.pending.value!!.code
        assertNotEquals(first, second)
        assertEquals(TvPairingSubmit.Wrong, book.submit(id, first))
        clock += TvPairingBook.WRONG_COOLDOWN_MILLIS
        assertEquals(TvPairingSubmit.Allowed, book.submit(id, second))
    }

    @Test
    fun `another device is busy while one is pairing`() {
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
        // 给旧的那个交码不算数
        assertEquals(TvPairingSubmit.Ended(TvPairingState.Unknown), book.submit(first, book.pending.value!!.code))
        assertEquals(TvPairingState.Waiting, book.result(second))
    }

    @Test
    fun `asking again does not skip the wait after a wrong code`() {
        val first = assertIs<TvPairingAsk.Asked>(ask("a")).id
        assertEquals(TvPairingSubmit.Wrong, book.submit(first, "0000"))
        // 重新发起 (同一台手机, 或撤回后换个编号) 出了新码, 也照样要等完这 2 秒
        val second = assertIs<TvPairingAsk.Asked>(ask("a")).id
        assertEquals(TvPairingSubmit.Wait(TvPairingBook.WRONG_COOLDOWN_MILLIS), book.submit(second, book.pending.value!!.code))
        book.cancel("a")
        val third = assertIs<TvPairingAsk.Asked>(ask("c")).id
        assertEquals(TvPairingSubmit.Wait(TvPairingBook.WRONG_COOLDOWN_MILLIS), book.submit(third, book.pending.value!!.code))
        clock += TvPairingBook.WRONG_COOLDOWN_MILLIS
        assertEquals(TvPairingSubmit.Allowed, book.submit(third, book.pending.value!!.code))
    }

    @Test
    fun `a request not paired within five minutes expires and frees the dialog for others`() {
        val id = assertIs<TvPairingAsk.Asked>(ask("a")).id
        repeat(4) {
            clock += TvPairingBook.CODE_MILLIS
            book.tick()
        }
        clock += TvPairingBook.CODE_MILLIS - 1
        assertEquals(1L, book.tick())
        clock += 1
        assertNull(book.tick())
        assertNull(book.pending.value)
        assertEquals(TvPairingState.Expired, book.result(id))
        assertEquals(TvPairingSubmit.Ended(TvPairingState.Expired), book.submit(id, "1111"))
        assertIs<TvPairingAsk.Asked>(ask("b"))
    }

    @Test
    fun `cancelling on either side ends the request and only its own client can withdraw`() {
        val id = assertIs<TvPairingAsk.Asked>(ask("a")).id
        book.cancel("b")
        assertEquals(TvPairingState.Waiting, book.result(id))
        book.cancel("a")
        assertNull(book.pending.value)
        assertEquals(TvPairingState.Denied, book.result(id))

        val other = assertIs<TvPairingAsk.Asked>(ask("c")).id
        book.cancelOnTv(other)
        assertEquals(TvPairingState.Denied, book.result(other))
    }

    @Test
    fun `endings are kept for a while then forgotten`() {
        val id = assertIs<TvPairingAsk.Asked>(ask("a")).id
        book.cancelOnTv(id)
        clock += TvPairingBook.KEEP_MILLIS
        assertEquals(TvPairingState.Denied, book.result(id))
        clock += 1
        assertEquals(TvPairingState.Unknown, book.result(id))
    }

    @Test
    fun `random codes are four digits`() {
        repeat(50) { assertTrue(randomPairingCode().matches(Regex("[0-9]{4}"))) }
    }
}
