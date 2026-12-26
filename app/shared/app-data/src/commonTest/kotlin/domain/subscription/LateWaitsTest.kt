/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import me.him188.ani.app.domain.media.selector.SourceCategory
import kotlin.test.Test
import kotlin.test.assertEquals

/** 「断更等待时间」([LateWaits]): 从哪一刻算起与等多久各选各的 */
class LateWaitsTest {
    private val categories = listOf(SourceCategory.BT, SourceCategory.DRIVE, SourceCategory.WEB)

    @Test
    fun `the factory wait starts from the usual time`() {
        assertEquals(LateWaitFrom.USUAL, LateWaits().from)
        assertEquals(listOf(24, 24, 6), categories.map { LateWaits().of(it) })
    }

    @Test
    fun `changing the hours keeps the start and changing the start keeps the hours`() {
        val longer = LateWaits().with(SourceCategory.BT, 72)
        assertEquals(LateWaitFrom.USUAL, longer.from)
        assertEquals(listOf(72, 24, 6), categories.map { longer.of(it) })
        val aired = longer.copy(from = LateWaitFrom.AIRED)
        assertEquals(listOf(72, 24, 6), categories.map { aired.of(it) })
        // 从播出算的改回出厂的时长: 照旧从播出算
        assertEquals(LateWaitFrom.AIRED, aired.with(SourceCategory.BT, 24).from)
    }

    @Test
    fun `hours that are not an option read as the factory ones`() {
        assertEquals(24, LateWaits(btHours = 5).of(SourceCategory.BT))
        assertEquals(6, LateWaits(webHours = 5).of(SourceCategory.WEB))
    }
}
