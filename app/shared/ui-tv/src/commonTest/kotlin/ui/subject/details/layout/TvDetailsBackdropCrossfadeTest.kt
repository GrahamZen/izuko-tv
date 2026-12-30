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
import kotlin.test.assertTrue

/**
 * 详情页上下换页时背景在清晰图与模糊底之间换的途中亮度怎么走 ([tvDetailsClearBackdropAlpha], [TvDetailsBackdropEasing]).
 * 亮度按画的次序算: 页面底色、清晰图、盖在最上面的模糊底.
 */
class TvDetailsBackdropCrossfadeTest {
    private val clear = 123f
    private val blurred = 74f
    private val minAlpha = 0.42f

    private fun shown(fade: Float, cover: Float = 1f, base: Float = 0f): Float {
        val clearAlpha = tvDetailsClearBackdropAlpha(fade, minAlpha, cover)
        val underBlur = clear * clearAlpha + base * (1f - clearAlpha)
        val blurAlpha = cover * fade
        return blurred * blurAlpha + underBlur * (1f - blurAlpha)
    }

    /** 60 帧一秒, 换页的每一帧背景淡出了多少. */
    private val fades: List<Float> = (0..18).map { TvDetailsBackdropEasing.transform((it * 1000f / 60 / TV_DETAILS_SWAP_MILLIS).coerceAtMost(1f)) }

    @Test
    fun `page colour never shows through while the blurred image covers the clear one`() {
        listOf(0f, 255f).forEach { base ->
            (0..100).map { it / 100f }.forEach { fade ->
                assertEquals(clear + (blurred - clear) * fade, shown(fade, base = base), 0.01f, "fade $fade base $base")
            }
        }
    }

    @Test
    fun `backdrop changes in one direction without a big step in any single frame`() {
        val leaving = fades.map { shown(it) }
        val returning = fades.map { shown(1f - it) }
        assertEquals(blurred, leaving.last(), 0.01f)
        assertEquals(clear, returning.last(), 0.01f)
        listOf(leaving.zipWithNext { a, b -> a - b }, returning.zipWithNext { a, b -> b - a }).forEach { steps ->
            assertTrue(steps.all { it >= -0.01f }, "$steps")
            assertTrue(steps.first() < (clear - blurred) * 0.05f, "$steps")
            assertTrue(steps.max() < (clear - blurred) * 0.12f, "$steps")
        }
    }

    @Test
    fun `backdrop is past halfway before the text of the episodes page shows up`() {
        val peek = TvDetailsEpisodesPeek(heroPage = 0, episodesPage = 1).apply { begin(fromPage = 0, toPage = 1) }
        val firstVisible = (0..100).map { it / 100f }.first { peek.aroundAlpha(it) > 0.02f }
        assertTrue(TvDetailsBackdropEasing.transform(firstVisible) > 0.5f, "at $firstVisible")
    }

    @Test
    fun `clear image stays at its dimmed level until the blurred one is ready`() {
        assertEquals(1f, tvDetailsClearBackdropAlpha(0f, minAlpha, cover = 0f))
        assertEquals(minAlpha, tvDetailsClearBackdropAlpha(1f, minAlpha, cover = 0f), 0.0001f)
        // 停在后面几页时模糊底才解好: 淡进来盖住, 盖满以后清晰图不画
        val covering = (0..100).map { shown(1f, cover = it / 100f) }
        assertEquals(clear * minAlpha, covering.first(), 0.01f)
        assertEquals(blurred, covering.last(), 0.01f)
        assertTrue(covering.zipWithNext { a, b -> b - a }.all { it >= -0.01f }, "$covering")
        assertEquals(0f, tvDetailsClearBackdropAlpha(1f, minAlpha, cover = 1f))
    }

    @Test
    fun `clear image is drawn in full on the first screen`() {
        listOf(0f, 0.5f, 1f).forEach { assertEquals(1f, tvDetailsClearBackdropAlpha(0f, minAlpha, it)) }
    }
}
