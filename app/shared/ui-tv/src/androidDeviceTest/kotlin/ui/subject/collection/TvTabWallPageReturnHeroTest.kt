/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.collection

import android.view.KeyEvent
import android.widget.FrameLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.LocalSketch
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.TvBackdropTreatment
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageHost
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.foundation.tv.nativeview.rememberTvNativeGridPageState
import me.him188.ani.app.ui.foundation.tv.nativeview.testCards
import me.him188.ani.app.ui.foundation.tv.nativeview.testGridPageMetrics
import me.him188.ani.app.ui.main.TvPosterWallPreviewPage
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 标签页骨架 ([TvTabWallPage], 订阅页、追番页) 从播放器 / 详情页返回时整页重新组合: hero 那部 ([TvTabWallScope.hero]) 第一帧就是要恢复焦点的那张卡,
 * 不等原生网格建好、焦点落到卡上报回来. 那段 hero 空着时订阅详情只有空架子 (没有标题、列表, 播放键写尚未开播), 背景图与焦点都跟着晚.
 */
class TvTabWallPageReturnHeroTest {
    private val host = TvNativeTestHost()
    private var shown by mutableStateOf(true)

    /** 每次组合时 hero 是哪部 */
    private var shownHero: Int? = null

    /** 下一次组合 (返回后的第一帧) 记下 hero 是哪部 */
    private var recordFirstFrame = false

    /** 页面离开组合了几次 */
    private var disposed = 0
    private var firstFrameHero: Int? = -1

    @BeforeTest
    fun setUp() {
        host.launch()
        host.onMain {
            val compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(
                    LocalSketch provides host.sketch,
                    LocalThemeSettings provides ThemeSettings.Default,
                ) {
                    val pages = rememberSaveableStateHolder()
                    if (shown) {
                        pages.SaveableStateProvider("page") {
                            val state = rememberTvNativeGridPageState()
                            TvTabWallPage(
                                nativeState = state,
                                tabs = listOf(0, 1),
                                gridTab = { 0 },
                                showGridTab = {},
                                gridKeyOf = { it },
                                counts = { SUBJECTS.size },
                                label = { "tab $it" },
                                items = TvTabWallListItems { SUBJECTS },
                                subjectIdOf = { it },
                                onOpen = {},
                                onPlay = {},
                                onRefresh = {},
                                page = "test",
                                wallScalePage = TvPosterWallPreviewPage.COLLECTION,
                            ) {
                                val current = hero()
                                DisposableEffect(Unit) { onDispose { disposed++ } }
                                SideEffect {
                                    shownHero = current
                                    if (recordFirstFrame) {
                                        recordFirstFrame = false
                                        firstFrameHero = current
                                    }
                                }
                                TvNativeGridPageHost(
                                    state = nativeState,
                                    metrics = testGridPageMetrics(),
                                    cardWidth = 120.dp,
                                    gridKey = gridKey,
                                    slideDirection = slideDirection,
                                    items = SUBJECTS,
                                    cards = CARDS,
                                    focusableCount = { SUBJECTS.size },
                                    heroEnabled = true,
                                    badge = null,
                                    fadeColor = Color.Black,
                                    treatment = TvBackdropTreatment(),
                                    gridFocus = gridFocus,
                                    farJump = farJump,
                                    onFarJumpConsumed = onFarJumpConsumed,
                                    callbacks = callbacks,
                                    menuFor = null,
                                    landingIndex = landingIndex,
                                    // 页面的标签栏 (原生, 挂在网格页上)
                                    extensions = extensions,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @AfterTest
    fun tearDown() = host.close()

    @Test
    fun `the hero is the card being restored from the first frame after coming back`() {
        // 新进本页落在标签上; 下到卡片墙, 右移到第 4 张
        host.waitUntil("卡片排出来、hero 是第一张") { shownHero == SUBJECTS[0] }
        host.press(KeyEvent.KEYCODE_DPAD_DOWN)
        repeat(3) { host.press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        host.waitUntil("hero 跟到第 4 张 (现在是 $shownHero)") { shownHero == SUBJECTS[3] }

        host.onMain { shown = false }
        host.waitUntil("页面离开组合") { disposed == 1 }
        host.onMain {
            recordFirstFrame = true
            shown = true
        }
        host.waitUntil("返回后组合了一帧") { !recordFirstFrame }
        assertEquals(SUBJECTS[3], host.onMain { firstFrameHero }, "返回后第一帧 hero 就是要恢复的那张")
        host.waitUntil("焦点落回第 4 张, hero 还是它 (现在是 $shownHero)") { shownHero == SUBJECTS[3] }
    }

    private companion object {
        val SUBJECTS = List(8) { 100 + it }
        val CARDS = testCards(SUBJECTS.size)
    }
}
