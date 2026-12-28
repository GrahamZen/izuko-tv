/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** 从详情页返回时整屏图盖着列表页, 列表页的侧边栏仍要一直看得见 ([TvHeroShrinkRail]). */
class TvHeroShrinkRailTest {
    private val owner = Any()

    @AfterTest
    fun reset() {
        TvHeroZoomHandoff.shrink?.let { TvHeroZoomHandoff.endShrink(it) }
        TvHeroZoomHandoff.session?.let { TvHeroZoomHandoff.endSession(it) }
        TvHeroZoomHandoff.retract(owner)
        TvHeroZoomHandoff.detailsUrlProvider = null
        TvHeroZoomHandoff.shrinkHideKey = null
        TvHeroZoomHandoff.shrinkHiddenKey = null
    }

    private fun beginReturn(): TvHeroZoomHandoff.Shrink {
        TvHeroZoomHandoff.publish(owner, SUBJECT, URL, Rect(0f, 0f, 100f, 100f), inPlace = true)
        TvHeroZoomHandoff.detailsUrlProvider = { URL }
        assertTrue(TvHeroZoomHandoff.willZoom(SUBJECT))
        assertNotNull(TvHeroZoomHandoff.session).start(1L)
        assertTrue(TvHeroZoomHandoff.beginShrink(SUBJECT, null) {})
        return assertNotNull(TvHeroZoomHandoff.shrink)
    }

    private fun ComposeUiTest.railPixel(): Color = onNodeWithTag(ROOT).captureToImage().toPixelMap().let {
        it[it.width / 10, it.height / 2]
    }

    @Test
    fun `the rail stays visible over the full screen picture while returning`() = runAniComposeUiTest {
        var listShown by mutableStateOf(true)
        var pictureShown by mutableStateOf(false)
        setContent {
            Box(Modifier.size(100.dp).testTag(ROOT)) {
                // 列表页: 缩回期间整页不画 (见 PageForegroundNavEntryDecorator)
                Box(Modifier.size(100.dp).graphicsLayer { alpha = if (listShown) 1f else 0f }.background(Color.White)) {
                    Box(Modifier.offset(y = 40.dp).size(20.dp).tvHeroZoomRailSource().background(Color.Red))
                }
                if (pictureShown) Box(Modifier.size(100.dp).background(Color.Blue))
                TvHeroShrinkRail(TvHeroZoomHandoff.shrink)
            }
        }
        assertEquals(Color.Red, railPixel())

        val shrink = runOnIdle { beginReturn() }
        runOnIdle {
            TvHeroZoomHandoff.armShrink(shrink)
            listShown = false
            pictureShown = true
        }
        assertEquals(Color.Red, railPixel())

        // 撤层之后只有列表页自己的那条
        runOnIdle { TvHeroZoomHandoff.endShrink(shrink) }
        assertEquals(Color.Blue, railPixel())
    }

    /** 播放完回到详情页再返回: 列表页落地后才重建, 之前用详情页自己的那条. */
    @Test
    fun `the details rail stands in until the list page is rebuilt`() = runAniComposeUiTest {
        var listAlive by mutableStateOf(false)
        var detailsAlive by mutableStateOf(true)
        setContent {
            Box(Modifier.size(100.dp).testTag(ROOT)) {
                if (detailsAlive) {
                    Box(Modifier.offset(y = 40.dp).size(20.dp).tvHeroZoomRailSource(ofDetails = true).background(Color.Green))
                }
                if (listAlive) Box(Modifier.offset(y = 40.dp).size(20.dp).tvHeroZoomRailSource().background(Color.Red))
                Box(Modifier.size(100.dp).background(Color.Blue))
                TvHeroShrinkRail(TvHeroZoomHandoff.shrink)
            }
        }
        val shrink = runOnIdle { beginReturn() }
        runOnIdle { TvHeroZoomHandoff.armShrink(shrink, rebuildList = true) }
        assertEquals(Color.Green, railPixel())

        runOnIdle { detailsAlive = false }
        assertEquals(Color.Blue, railPixel())

        runOnIdle { listAlive = true }
        assertEquals(Color.Red, railPixel())
    }

    private companion object {
        const val SUBJECT = 42
        const val URL = "backdrop"
        const val ROOT = "root"
    }
}
