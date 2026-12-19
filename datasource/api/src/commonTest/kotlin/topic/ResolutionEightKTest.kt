/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.datasources.api.topic

import me.him188.ani.datasources.api.topic.titles.RawTitleParser
import me.him188.ani.datasources.api.topic.titles.parse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ResolutionEightKTest {
    @Test
    fun `8K tags parse as 4320P`() {
        for (tag in listOf("4320P", "4320p", "7680x4320", "8K", "8k HDR", "8K(4320P)", "WEB-DL 8K HEVC")) {
            assertEquals(Resolution.R4320P, Resolution.tryParse(tag), tag)
        }
        assertEquals("8K", Resolution.R4320P.toString())
    }

    @Test
    fun `8K inside other words is not a resolution`() {
        for (tag in listOf("FLAC 48kHz", "AAC 48K", "8Kbps", "18K")) {
            assertNull(Resolution.tryParse(tag), tag)
        }
    }

    @Test
    fun `a tag with a lower resolution keeps it`() {
        assertEquals(Resolution.R2160P, Resolution.tryParse("4K(2160P)+HDR"))
        assertEquals(Resolution.R1080P, Resolution.tryParse("1080P 48kHz"))
    }

    @Test
    fun `stored 4320P reads back as 8K and sorts above 4K`() {
        assertEquals(Resolution.R4320P, Resolution.tryParse(Resolution.R4320P.id))
        assertEquals(Resolution.R4320P, Resolution.entries.max())
    }

    @Test
    fun `an 8K release title parses as 8K`() {
        val parsed = RawTitleParser.getDefault().parse("[Group] Some Show - 01 [WEB-DL 8K HEVC 10bit][CHS]", null)
        assertEquals(Resolution.R4320P, parsed.resolution)
    }
}
