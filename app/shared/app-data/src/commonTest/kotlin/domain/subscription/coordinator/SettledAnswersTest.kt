/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals

/** 到头了的查询: 在等的子协程在各自的线程上交答案, 循环同时在去掉不要了的; 交了的一个都不丢 */
class SettledAnswersTest {
    @Test
    fun `answers put from many threads while the loop trims are all kept`() = runTest {
        val answers = SettledAnswers<Int, Int>()
        val keys = (0 until 4000).toSet()
        withContext(Dispatchers.Default) {
            val trimming = launch { while (isActive) answers.retain(keys) }
            List(8) { worker -> launch { for (key in worker until keys.size step 8) answers.put(key, key) } }.joinAll()
            trimming.cancelAndJoin()
        }
        assertEquals(keys, answers.value.keys)
    }

    @Test
    fun `keys no longer wanted are dropped`() = runTest {
        val answers = SettledAnswers<Int, String>()
        answers.put(1, "a")
        answers.put(2, "b")
        answers.put(3, "c")
        answers.retain(setOf(1, 3))
        assertEquals(mapOf(1 to "a", 3 to "c"), answers.value)
        answers.remove(setOf(1))
        assertEquals(mapOf(3 to "c"), answers.value)
        answers.clear()
        assertEquals(emptyMap(), answers.value)
    }
}
