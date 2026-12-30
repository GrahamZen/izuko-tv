/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.ui.geometry.Rect
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** 列表页的图已经整屏铺着时点开详情页 ([TvHeroZoomHandoff.Session.inPlace]): 首屏搭好之前画面不动. */
class TvHeroZoomInPlaceTest {
    private val owner = Any()

    private fun open(inPlace: Boolean): TvHeroZoomHandoff.Session {
        TvHeroZoomHandoff.publish(owner, SUBJECT, URL, Rect(0f, 0f, 100f, 50f), inPlace = inPlace)
        TvHeroZoomHandoff.detailsUrlProvider = { URL }
        assertTrue(TvHeroZoomHandoff.willZoom(SUBJECT))
        return assertNotNull(TvHeroZoomHandoff.session)
    }

    private fun millis(ms: Int) = START + ms * 1_000_000L

    @AfterTest
    fun reset() {
        TvHeroZoomHandoff.session?.let { TvHeroZoomHandoff.endSession(it) }
        TvHeroZoomHandoff.retract(owner)
        TvHeroZoomHandoff.detailsUrlProvider = null
    }

    @Test
    fun `stays still until the motion starts`() {
        val s = open(inPlace = true)
        s.start(START)
        assertEquals(0f, s.progress(millis(200)))
        s.startMotion(millis(200))
        assertEquals(0f, s.progress(millis(200)))
        assertTrue(s.progress(millis(300)) > 0f)
        assertEquals(1f, s.progress(millis(200 + TV_HERO_IN_PLACE_MILLIS)), 1e-4f)
    }

    @Test
    fun `covers the list page as soon as its picture is up`() {
        val s = open(inPlace = true)
        assertEquals(0f, s.scrimAlpha)
        assertFalse(TvHeroZoomHandoff.covering)
        s.start(START)
        assertEquals(1f, s.scrimAlpha)
        assertTrue(TvHeroZoomHandoff.covering)
    }

    @Test
    fun `a picture that has to grow starts moving right away`() {
        val s = open(inPlace = false)
        s.start(START)
        assertTrue(s.progress(millis(100)) > 0f)
        assertEquals(1f, s.progress(millis(TV_HERO_ZOOM_MILLIS)), 1e-4f)
    }

    private companion object {
        const val SUBJECT = 42
        const val URL = "backdrop"
        const val START = 1_000_000_000L
    }
}
