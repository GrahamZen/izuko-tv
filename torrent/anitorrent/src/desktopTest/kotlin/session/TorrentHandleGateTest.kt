package me.him188.ani.app.torrent.anitorrent.session

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 释放句柄等在途的原生调用做完, 释放以后的调用不进原生层 (见 [TorrentHandleGate]) */
class TorrentHandleGateTest {
    @Test
    fun `calls after the release return the released value and never reach the native layer`() {
        val gate = TorrentHandleGate()
        assertEquals(1, gate.call(0) { 1 })
        var removed = 0
        assertTrue(gate.release { removed++ })
        assertFalse(gate.release { removed++ }, "released once only")
        assertEquals(1, removed)
        val reached = AtomicBoolean(false)
        assertEquals(0, gate.call(0) { reached.set(true); 1 })
        assertEquals("released", gate.callOrElse({ "released" }) { reached.set(true); "native" })
        assertFalse(reached.get())
    }

    @Test
    fun `the release waits for the call in flight`() {
        val gate = TorrentHandleGate()
        val inCall = CountDownLatch(1)
        val finishCall = CountDownLatch(1)
        val order = mutableListOf<String>()
        val caller = thread {
            gate.call(Unit) {
                inCall.countDown()
                finishCall.await(10, TimeUnit.SECONDS)
                synchronized(order) { order += "call done" }
            }
        }
        assertTrue(inCall.await(10, TimeUnit.SECONDS))
        val releaser = thread { gate.release { synchronized(order) { order += "released" } } }
        releaser.join(300)
        assertTrue(releaser.isAlive, "the release does not go ahead while a call is in flight")
        finishCall.countDown()
        caller.join(10_000)
        releaser.join(10_000)
        assertEquals(listOf("call done", "released"), order)
    }

    @Test
    fun `a call made on the releasing thread does not block`() {
        val gate = TorrentHandleGate()
        var seen = -1
        gate.release { seen = gate.call(0) { 1 } }
        assertEquals(0, seen)
    }
}
