/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/** 清空订阅测试的缓存: 照缓存记录定删哪几份, 还在恢复的等它在下载列表里出来再删 */
class SubscriptionDebugTest {
    private data class Item(val key: String, val subjectId: Int)

    @Test
    fun `caches still restoring are deleted once they are listed`() = runTest {
        // 刚启动: 下载列表还是空的
        val list = MutableStateFlow(emptyList<Item>())
        val deleted = mutableListOf<String>()
        val result = async {
            deleteOnceListed(setOf("a", "b"), list, { it.subjectId == 1 }, { it.key }, { deleted += it.key; true }, 45.seconds)
        }
        runCurrent()
        list.value = listOf(Item("a", 1), Item("other", 2))
        runCurrent()
        list.value = listOf(Item("a", 1), Item("other", 2), Item("b", 1))
        assertEquals(2 to 0, result.await())
        assertEquals(listOf("a", "b"), deleted)
    }

    @Test
    fun `caches that never show up count as not deleted`() = runTest {
        val list = MutableStateFlow(listOf(Item("a", 1)))
        assertEquals(1 to 1, deleteOnceListed(setOf("a", "b"), list, { it.subjectId == 1 }, { it.key }, { true }, 45.seconds))
    }

    @Test
    fun `a cache that cannot be deleted counts as not deleted`() = runTest {
        val list = MutableStateFlow(listOf(Item("a", 1)))
        assertEquals(0 to 1, deleteOnceListed(setOf("a"), list, { true }, { it.key }, { false }, 45.seconds))
    }

    @Test
    fun `a listed cache without a record is deleted too`() = runTest {
        // 刚建的下载, 记录还没写进去
        val list = MutableStateFlow(listOf(Item("new", 1)))
        assertEquals(1 to 0, deleteOnceListed(emptySet(), list, { it.subjectId == 1 }, { it.key }, { true }, 45.seconds))
    }
}
