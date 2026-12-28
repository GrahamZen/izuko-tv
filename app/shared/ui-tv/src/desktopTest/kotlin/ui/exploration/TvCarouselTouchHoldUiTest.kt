/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeHeroSource
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeHeroText
import me.him188.ani.app.ui.foundation.tv.wall.TV_PAD_HERO_CROSSFADE_HALFWAY
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

/** 手指按着 iPad 的轮播: 正淡入下一部时按下, 画面当场回到还看得见的那一部; 按着到放手之间报给页面 (页面据此不自动翻) */
class TvCarouselTouchHoldUiTest {
    private val time = TestTimeSource()
    private val hold = TvCarouselTouchHold(time)
    private var index by mutableIntStateOf(0)
    private var taps = 0

    /** 图还是上一部的 (页面上图比「哪一部」晚一两帧换过来) */
    private var lagging by mutableStateOf(false)

    private fun AniComposeUiTest.setCarousel() {
        hold.onReturn = { index = it }
        setContent {
            val areaBottomPx = with(LocalDensity.current) { 300.dp.toPx() }
            ProvideCompositionLocalsForPreview {
                CompositionLocalProvider(LocalTvTouchInputEnabled provides true) {
                    Box(
                        Modifier.size(900.dp, 600.dp).testTag(PAGE)
                            .tvCarouselTouchHold(true, hold, TV_PAD_HERO_CROSSFADE_HALFWAY) { it.y < areaBottomPx }
                            .pointerInput(Unit) { detectTapGestures { taps++ } },
                    ) {
                        TvPadCarouselLayer(
                            source(index), count = 1, selected = 0, textStart = 40.dp, pageWidth = 900.dp,
                            modifier = Modifier.fillMaxSize(), hideLeaving = { hold.returned },
                        )
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun source(index: Int) = TvNativeHeroSource(
        backdrop = null, dimming = lagging, rawSubjectId = index, text = TvNativeHeroText(index, TITLES[index], infoReady = true),
    )

    /** 自动翻到下一部, 过了 [millis] */
    private fun AniComposeUiTest.autoAdvance(millis: Long) {
        mainClock.autoAdvance = false
        hold.onAutoAdvanced(index)
        lagging = true
        index++
        repeat(2) { mainClock.advanceTimeByFrame() }
        lagging = false
        mainClock.advanceTimeBy(millis)
        time += millis.milliseconds
    }

    private fun AniComposeUiTest.pressCarousel() {
        onNodeWithTag(PAGE).performTouchInput { down(Offset(width / 2f, height / 4f)) }
        repeat(4) { mainClock.advanceTimeByFrame() }
    }

    private fun AniComposeUiTest.pixels(): IntArray = onNodeWithTag(PAGE).captureToImage().run {
        IntArray(width * height).also { readPixels(it) }
    }

    private fun AniComposeUiTest.assertShown(vararg indexes: Int) =
        TITLES.forEachIndexed { i, title -> onAllNodesWithText(title).assertCountEquals(if (i in indexes) 1 else 0) }

    @Test
    fun `the previous picture stays under the new one while it fades in`() = runAniComposeUiTest {
        setCarousel()
        val before = pixels().first() ushr 24
        autoAdvance(0)
        repeat(40) {
            mainClock.advanceTimeByFrame()
            val alpha = pixels().first() ushr 24
            assertTrue(alpha >= before, "frame $it: $alpha < $before")
        }
        mainClock.advanceTimeBy(1000)
        assertShown(1)
    }

    @Test
    fun `pressing early in the fade shows only the previous one again`() = runAniComposeUiTest {
        setCarousel()
        val before = pixels()
        autoAdvance(200)
        assertFalse(before.contentEquals(pixels()))
        pressCarousel()
        assertTrue(hold.pressed)
        assertEquals(0, index)
        // 几帧之内那一部的图就只剩翻页之前那张 (没有字的那一角), 字随后淡回来
        assertEquals(before.first(), pixels().first())
        mainClock.advanceTimeBy(1000)
        assertContentEquals(before, pixels())
        assertShown(0)
    }

    @Test
    fun `pressing late in the fade keeps the new one`() = runAniComposeUiTest {
        setCarousel()
        autoAdvance(400)
        pressCarousel()
        assertTrue(hold.pressed)
        assertEquals(1, index)
        mainClock.advanceTimeBy(1000)
        assertShown(1)
    }

    @Test
    fun `the press is reported until the finger lifts and taps still work`() = runAniComposeUiTest {
        setCarousel()
        onNodeWithTag(PAGE).performTouchInput { down(Offset(width / 2f, height / 4f)) }
        waitForIdle()
        assertTrue(hold.pressed)
        onNodeWithTag(PAGE).performTouchInput { up() }
        waitForIdle()
        assertFalse(hold.pressed)
        assertEquals(1, taps)
    }

    @Test
    fun `pressing below the carousel does not hold it`() = runAniComposeUiTest {
        setCarousel()
        onNodeWithTag(PAGE).performTouchInput { down(Offset(width / 2f, height * 0.9f)) }
        waitForIdle()
        assertFalse(hold.pressed)
    }

    private companion object {
        const val PAGE = "page"
        val TITLES = listOf("First show", "Second show", "Third show")
    }
}
