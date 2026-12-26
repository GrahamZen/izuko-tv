/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.serialization.json.Json
import me.him188.ani.app.domain.media.selector.SourceCategory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** 「断更等待时间」([LateWaits]): 从哪一刻算起与等多久各选各的; 没有 [LateWaits.from] 的旧记录怎么读 */
class LateWaitsTest {
    private fun read(json: String) = Json.decodeFromString<LateWaits>(json)

    @Test
    fun `the factory wait starts from the usual time`() {
        assertEquals(LateWaitFrom.USUAL, LateWaits().startsFrom)
        assertEquals(LateWaitFrom.USUAL, read("{}").startsFrom)
        assertEquals(listOf(24, 24, 6), listOf(SourceCategory.BT, SourceCategory.DRIVE, SourceCategory.WEB).map { LateWaits().of(it) })
    }

    @Test
    fun `an older record with changed hours keeps counting from the airing`() {
        val waits = read("""{"bt":72}""")
        assertEquals(LateWaitFrom.AIRED, waits.startsFrom)
        assertEquals(72, waits.of(SourceCategory.BT))
    }

    @Test
    fun `an older record by the past pace reads as six hours after the usual time`() {
        val waits = read("""{"bt":null,"drive":72}""")
        assertEquals(LateWaitFrom.USUAL, waits.startsFrom)
        assertEquals(6, waits.of(SourceCategory.BT))
        assertEquals(72, waits.of(SourceCategory.DRIVE))
    }

    @Test
    fun `changing the hours keeps the start and changing the start keeps the hours`() {
        val longer = LateWaits().with(SourceCategory.BT, 72)
        assertEquals(LateWaitFrom.USUAL, longer.startsFrom)
        val aired = longer.startingFrom(LateWaitFrom.AIRED)
        assertEquals(LateWaitFrom.AIRED, aired.startsFrom)
        assertEquals(72, aired.of(SourceCategory.BT))
        // 从播出算的改回出厂的时长: 照旧从播出算
        assertEquals(LateWaitFrom.AIRED, read("""{"bt":72}""").with(SourceCategory.BT, 24).startsFrom)
    }

    @Test
    fun `choosing what is already chosen changes nothing`() {
        val waits = LateWaits()
        assertSame(waits, waits.with(SourceCategory.BT, 24))
        assertSame(waits, waits.startingFrom(LateWaitFrom.USUAL))
    }

    @Test
    fun `hours that are not an option read as the factory ones`() {
        assertEquals(24, LateWaits(bt = 5).of(SourceCategory.BT))
        assertEquals(6, LateWaits(web = 5).of(SourceCategory.WEB))
    }
}
