/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.richtext

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BBCodeSummaryTest {
    @Test
    fun `text without markers stays as it is`() {
        val code = "第一段 (初代)\r\n\r\n　　第二段, 1/2 = 0.5"
        val parsed = parseBBCodeSummary(code)
        assertEquals(code, parsed.text)
        assertEquals(emptyList(), parsed.masks)
        assertEquals(code, parsed.textWithMasksCovered())
    }

    @Test
    fun `brackets that are not markers stay`() {
        assertEquals("[注] 见 [1]", parseBBCodeSummary("[注] 见 [1]").text)
    }

    @Test
    fun `markers go and the styles cover the same characters`() {
        val parsed = parseBBCodeSummary("前[b]粗[/b]中[url=https://example.com]链接[/url][size=20]大[/size](bgm38)后")
        assertEquals("前粗中链接大(bgm38)后", parsed.text)
        val style = parsed.styles.single()
        assertEquals("粗", parsed.text.substring(style.start, style.end))
        assertEquals(FontWeight.Bold, style.item.fontWeight)
    }

    @Test
    fun `masked parts are found and adjacent pieces are one mask`() {
        val parsed = parseBBCodeSummary("她是[mask]真正的[b]犯人[/b]。\n第二行[/mask]。后来[mask]和解[/mask]了")
        assertEquals("她是真正的犯人。\n第二行。后来和解了", parsed.text)
        assertEquals(listOf("真正的犯人。\n第二行", "和解"), parsed.masks.map { parsed.text.substring(it) })
        assertNull(parsed.maskAt(1))
        assertEquals(0, parsed.maskAt(2))
        assertEquals(1, parsed.maskAt(parsed.text.indexOf("和解")))
    }

    @Test
    fun `covered text never contains what the mask hides`() {
        val parsed = parseBBCodeSummary("她是[mask]犯人[/mask]。[mask]完[/mask]")
        assertEquals("她是${BBCodeSummary.MASK_BLOCK}。${BBCodeSummary.MASK_BLOCK}", parsed.textWithMasksCovered())
    }

    @Test
    fun `only hidden masks are painted over`() {
        val parsed = parseBBCodeSummary("甲[mask]乙[/mask]丙[mask]丁[/mask]")
        val styles = parsed.toAnnotatedString(Color.Gray) { it == 1 }.spanStyles
        assertEquals(listOf(3 to 4), styles.map { it.start to it.end })
        assertEquals(Color.Gray, styles.single().item.color)
        assertEquals(Color.Gray, styles.single().item.background)
    }
}
