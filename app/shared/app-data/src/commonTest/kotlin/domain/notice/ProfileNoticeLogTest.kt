/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.notice

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.data.models.notice.NoticeLog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileNoticeLogTest {
    /** 一个档的文件: [content] 为 null = 还没有文件; [writable] 为 false 时写不进 */
    private class MemoryStore(var content: NoticeLog? = null) : ProfileNoticeLog.Store {
        var writable = true
        var writes = 0

        override suspend fun read(): NoticeLog? = content

        override suspend fun write(log: NoticeLog): Boolean {
            writes++
            if (!writable) return false
            content = log
            return true
        }
    }

    private fun notice(key: String, at: Long) = Notice("test", key, at, emptyMap())

    @Test
    fun `without a file a profile starts empty`() = runTest {
        val log = ProfileNoticeLog(MemoryStore())
        assertEquals(NoticeLog.Empty, log.flow.first())
    }

    @Test
    fun `a profile reads its own file`() = runTest {
        val own = NoticeLog(seen = mapOf("mine" to 5L))
        assertEquals(own, ProfileNoticeLog(MemoryStore(own)).flow.first())
    }

    @Test
    fun `two profiles keep their own records`() = runTest {
        val first = MemoryStore()
        val second = MemoryStore()
        val firstLog = ProfileNoticeLog(first)
        val secondLog = ProfileNoticeLog(second)

        firstLog.update { copy(read = read + ("a" to 20L)) }

        assertEquals(setOf("a"), firstLog.flow.first().read.keys)
        assertEquals(NoticeLog.Empty, secondLog.flow.first())
        assertEquals(setOf("a"), first.content?.read?.keys)
        assertNull(second.content)
    }

    @Test
    fun `reading writes nothing and an update that changes nothing writes nothing`() = runTest {
        val store = MemoryStore()
        val log = ProfileNoticeLog(store)

        log.flow.first()
        log.update { this }

        assertEquals(0, store.writes)
    }

    @Test
    fun `when the file cannot be written the log in memory is still used`() = runTest {
        val store = MemoryStore().apply { writable = false }
        val log = ProfileNoticeLog(store)

        log.update { copy(seen = seen + ("a" to 1L)) }
        log.update { copy(seen = seen + ("b" to 2L)) }

        assertEquals(setOf("a", "b"), log.flow.first().seen.keys)
        assertNull(store.content)
        assertEquals(2, store.writes)
    }

    @Test
    fun `updates made at the same time are not lost`() = runTest {
        val store = MemoryStore()
        val log = ProfileNoticeLog(store)

        (1..50).map { i -> async { log.update { copy(seen = seen + ("k$i" to i.toLong())) } } }.awaitAll()

        assertEquals(50, log.flow.first().seen.size)
        assertEquals(50, store.content?.seen?.size)
    }

    @Test
    fun `seen and read in one profile do not show in another`() = runTest {
        val first = Notices(ProfileNoticeLog(MemoryStore()), now = { 100 })
        val second = Notices(ProfileNoticeLog(MemoryStore()), now = { 100 })
        val shared = notice("shared", 50)
        first.post(shared)
        second.post(shared)

        first.markRead(listOf(shared))

        assertTrue(first.all.first().single().read)
        val inSecond = second.all.first().single()
        assertFalse(inSecond.read)
        assertFalse(inSecond.seen)
    }
}
