/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 首屏 ⇄ 选集页时选集卡升到哪、其余内容多透明 ([TvDetailsEpisodesPeek]). 页序: 首屏 0, 选集 1, 人物 2. */
class TvDetailsEpisodesPeekTest {
    private val peek = TvDetailsEpisodesPeek(heroPage = 0, episodesPage = 1)
    private val steps = (0..100).map { it / 100f }

    @Test
    fun `going down raises the cards first and shows the rest afterwards`() {
        peek.begin(fromPage = 0, toPage = 1)
        assertTrue(peek.crossing)
        assertEquals(0f, peek.raised(0f))
        assertEquals(1f, peek.raised(1f), 0.001f)
        steps.zipWithNext { a, b -> assertTrue(peek.raised(b) >= peek.raised(a), "progress $b") }
        // 其余内容开始显出来时卡片已走过大半
        assertEquals(0f, peek.aroundAlpha(0.4f))
        assertTrue(peek.raised(0.4f) > 0.6f, "raised = ${peek.raised(0.4f)}")
        assertEquals(1f, peek.aroundAlpha(1f))
    }

    @Test
    fun `going up fades the rest out and lowers the cards back`() {
        peek.begin(fromPage = 1, toPage = 0)
        assertTrue(peek.crossing)
        assertEquals(1f, peek.raised(0f))
        assertEquals(0f, peek.raised(1f), 0.001f)
        assertEquals(1f, peek.aroundAlpha(0f))
        assertEquals(0f, peek.aroundAlpha(0.35f), 0.001f)
    }

    @Test
    fun `peeking cards are dimmed and brighten while they rise`() {
        assertEquals(0.5f, peek.cardsAlpha(0f))
        assertEquals(1f, peek.cardsAlpha(1f))
        assertTrue(peek.cardsAlpha(0.6f) > peek.cardsAlpha(0.3f))
    }

    @Test
    fun `turning around continues from what is on screen`() {
        for (down in listOf(true, false)) {
            peek.begin(fromPage = if (down) 0 else 1, toPage = if (down) 1 else 0)
            val raised = peek.raised(0.3f)
            val around = peek.aroundAlpha(0.3f)
            peek.begin(fromPage = if (down) 1 else 0, toPage = if (down) 0 else 1, interruptedAt = 0.3f)
            assertEquals(raised, peek.raised(0f), 0.001f)
            assertEquals(around, peek.aroundAlpha(0f), 0.001f)
            assertEquals(if (down) 0f else 1f, peek.raised(1f), 0.001f)
            assertEquals(if (down) 0f else 1f, peek.aroundAlpha(1f), 0.001f)
        }
    }

    @Test
    fun `swaps between other pages leave the episodes page as it is`() {
        for ((from, to) in listOf(1 to 2, 2 to 1, 2 to 3)) {
            peek.begin(from, to)
            assertFalse(peek.crossing)
            assertFalse(peek.atHero)
            steps.forEach {
                assertEquals(1f, peek.raised(it), "$from-$to")
                assertEquals(1f, peek.aroundAlpha(it), "$from-$to")
            }
        }
    }

    @Test
    fun `jumping between the hero and a later page keeps only the peeking edge`() {
        for ((from, to) in listOf(0 to 2, 3 to 0)) {
            peek.begin(from, to)
            assertFalse(peek.crossing)
            assertTrue(peek.atHero)
            steps.forEach {
                assertEquals(0f, peek.raised(it), "$from-$to")
                assertEquals(0f, peek.aroundAlpha(it), "$from-$to")
            }
        }
    }
}
