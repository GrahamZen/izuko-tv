/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.facts

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class RevisionMemoTest {
    private var revision = 0
    private var reads = 0
    private val memo = RevisionMemo<Int, String?> { revision }

    private suspend fun get(value: String?, during: () -> Unit = {}) = memo.get(1) {
        reads++
        during()
        value
    }

    @Test
    fun `asks once per key until the revision changes - a missing value counts`() = runTest {
        assertEquals(null, get(null))
        assertEquals(null, get("a"))
        assertEquals(1, reads)
        revision++
        assertEquals("a", get("a"))
        assertEquals("a", get("b"))
        assertEquals(2, reads)
    }

    @Test
    fun `an answer read while the revision changed is not kept`() = runTest {
        assertEquals("old", get("old") { revision++ })
        assertEquals("new", get("new"))
        assertEquals(2, reads)
    }
}
