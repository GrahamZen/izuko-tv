/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 订阅详情「同系列作品」按番记着取到过的 ([TvSubscribeSeriesSeen]): 订阅详情返回重建时按钮当场出, 不晚出、不挤动按钮行. */
class TvSubscribeSeriesSeenTest {
    @Test
    fun `a show seen before has its series right away when the details come back`() = runTest {
        val seen = TvSubscribeSeriesSeen<String>()
        assertNull(seen.peek(1))
        // 头一回: 停在这一部一会儿再取 (左右翻过去的不发请求)
        val first = seen.flowOf(1, delayMillis = 800) { flowOf("works of $it") }.toList()
        assertEquals(listOf("works of 1"), first)
        assertEquals(800, currentTime)
        assertEquals("works of 1", seen.peek(1))

        // 返回重建: 取到过的当场有 (组合时就用它), 照旧马上再取一遍、有变化跟着换, 不再等
        val start = currentTime
        val again = seen.flowOf(1, delayMillis = 800) { flowOf("new works of $it") }.toList()
        assertEquals(listOf("works of 1", "new works of 1"), again)
        assertEquals(start, currentTime)
        assertEquals("new works of 1", seen.peek(1))
        // 别的番照旧等
        assertNull(seen.peek(2))
    }

    @Test
    fun `a settled result is not replaced by the partial one fetched again`() = runTest {
        // 读完的以 done 结尾; 再取时先出的半截 (partial) 不给也不记, 读完的那份照常换上
        val seen = TvSubscribeSeriesSeen<String> { it.endsWith("done") }
        seen.flowOf(1, delayMillis = 0) { flowOf("partial", "1 done") }.toList()
        assertEquals("1 done", seen.peek(1))
        val again = seen.flowOf(1, delayMillis = 0) { flowOf("partial", "2 done") }.toList()
        assertEquals(listOf("1 done", "2 done"), again)
        assertEquals("2 done", seen.peek(1))
        // 没记着读完的: 半截照给, 读完了跟着换
        val fresh = seen.flowOf(2, delayMillis = 0) { flowOf("partial", "3 done") }.toList()
        assertEquals(listOf("partial", "3 done"), fresh)
    }
}
