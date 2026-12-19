/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.recyclerview.widget.RecyclerView
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.LocalSketch
import me.him188.ani.app.ui.foundation.focus.rememberTvFocusScope
import me.him188.ani.app.ui.foundation.focus.rememberTvGridFocus
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.TvBackdropTreatment
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageCallbacks
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageHost
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageState
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.foundation.tv.nativeview.rememberTvNativeGridPageState
import me.him188.ani.app.ui.foundation.tv.nativeview.testCards
import me.him188.ani.app.ui.foundation.tv.nativeview.testGridPageMetrics
import me.him188.ani.app.ui.foundation.tv.nativeview.testTextStyle
import me.him188.ani.app.ui.foundation.tv.nativeview.view
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 订阅详情的列表里左右换番, 宿主是 Compose (网格页 [TvNativeGridPageHost], 列表是挂在它上面的扩展 [TvSubscribePanelExtension]):
 * 换番后页面在下一次组合里推新那部的行 (行键全换, 同 TvSubscribeHeroContent), 列表要在新内容画出来的那一帧就把焦点放在新那部的第一行上 ——
 * 中间画出一帧焦点停在列表自己身上 (哪一行都不亮) 或掉到列表外面, 就是焦点框闪一下.
 */
class TvSubscribeHeroFlipFocusTest {
    private val host = TvNativeTestHost()
    private lateinit var state: TvNativeGridPageState
    private lateinit var panel: TvSubscribePanelExtension

    /** hero 那一部 (网格报的聚焦那张), 页面按它推列表 */
    private var hero by mutableIntStateOf(0)

    /** 列表每画一次, 画的那一刻焦点在哪: 行键 / 「list」= 停在列表自己身上 / 「out」= 不在列表里 */
    private val draws = mutableListOf<String>()

    private fun rowsOf(subject: Int) = (3 downTo 1).map { episode ->
        TvSubscribePanelRow.Line("s$subject-ep$episode", listOf(TvPanelCell("ep $episode"), TvPanelCell("done")), TvSubscribePanelAction.Play(subject * 100 + episode))
    }

    @BeforeTest
    fun setUp() {
        host.launch()
        host.onMain {
            val text = testTextStyle(24f, 32)
            val panelStyle = TvSubscribePanelStyle(
                density = host.activity.resources.displayMetrics.density,
                title = testTextStyle(32f, 44), body = text, small = text, button = text, header = text,
                content = AndroidColor.WHITE, muted = AndroidColor.LTGRAY, faint = AndroidColor.GRAY,
                warn = AndroidColor.RED, focusContainer = AndroidColor.WHITE, focusContent = AndroidColor.BLACK,
                buttonIdle = AndroidColor.DKGRAY, track = AndroidColor.DKGRAY, progress = AndroidColor.BLUE,
            )
            panel = TvSubscribePanelExtension(host.activity, panelStyle)
            panel.heroTopPx = 40
            panel.cardWidthPx = 120
            panel.cardHeightPx = 180
            for (button in TvSubscribeButton.entries) panel.buttons.setLabel(button, button.name)
            panel.setInfo("title", TvSubscribeLine("version"), TvSubscribeLine("preference"), "airing")
            panel.setHeader("episodes", "stats")
            val compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(
                    LocalSketch provides host.sketch,
                    LocalThemeSettings provides ThemeSettings.Default,
                ) {
                    val page = rememberTvNativeGridPageState()
                    state = page
                    val cards = remember { testCards(8) }
                    TvNativeGridPageHost(
                        state = page,
                        metrics = testGridPageMetrics(heroLinePx = -80),
                        cardWidth = 120.dp,
                        gridKey = 0,
                        slideDirection = { _, _ -> 0 },
                        items = cards,
                        cards = cards,
                        focusableCount = { cards.size },
                        heroEnabled = true,
                        badge = null,
                        fadeColor = Color.Black,
                        treatment = TvBackdropTreatment(),
                        gridFocus = rememberTvGridFocus(rememberTvFocusScope()),
                        farJump = { false },
                        onFarJumpConsumed = {},
                        callbacks = TvNativeGridPageCallbacks(
                            onCardFocused = { index, _ -> hero = index },
                            onCardClick = { _, _ -> },
                            onTopRowUp = { false },
                            onGridFocusChanged = {},
                            onScrollingChanged = {},
                        ),
                        menuFor = null,
                        extensions = remember { listOf(panel) },
                        heroPosterTop = 40.dp,
                    )
                    HeroContent(hero)
                }
            }
        }
        host.waitUntil("卡片排出来") { (state.view?.grid?.childCount ?: 0) > 0 }
        host.onMain { state.view!!.focusItem(0) }
        host.waitUntil("焦点到第一张") { state.view?.grid?.focusedChild != null }
    }

    /** 同 TvSubscribeHeroContent: hero 那部换了就换内容 (滚回顶、焦点回第一行), 在组合提交时推给列表 */
    @Composable
    private fun HeroContent(subject: Int) {
        val pushed = remember { intArrayOf(-1) }
        val rows = rowsOf(subject)
        SideEffect {
            panel.panel.setContent(rows, reset = pushed[0] != subject)
            pushed[0] = subject
        }
    }

    @AfterTest
    fun tearDown() = host.close()

    private fun waitRow(rowKey: String) = host.waitUntil("焦点到列表 $rowKey") { panel.panel.focusedPosition() == rowKey }

    /** 列表画的那一刻记下焦点在哪 (列表的装饰在列表画行之前画) */
    private fun probeDraws() {
        val list = panel.panel.findRecycler() ?: error("列表里没有 RecyclerView")
        list.addItemDecoration(
            object : RecyclerView.ItemDecoration() {
                override fun onDraw(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
                    val focused = parent.findFocus()
                    draws += when {
                        focused == null -> "out"
                        focused === parent -> "list"
                        else -> panel.panel.focusedPosition() ?: "out"
                    }
                }
            },
        )
    }

    private fun View.findRecycler(): RecyclerView? {
        if (this is RecyclerView) return this
        if (this !is ViewGroup) return null
        for (i in 0 until childCount) getChildAt(i).findRecycler()?.let { return it }
        return null
    }

    @Test
    fun `flipping in the list never draws a frame without a focused row`() {
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("进了 hero 态") { state.heroActive }
        host.waitUntil("焦点到按钮") { panel.buttons.focusedButton() != null }
        host.press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("s0-ep3")
        host.onMain { probeDraws() }
        for (subject in 1..4) {
            host.press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitRow("s$subject-ep3")
        }
        val drawn = host.onMain { draws.toList() }
        assertTrue(drawn.size >= 4, "列表至少画了几次: $drawn")
        assertEquals(emptyList(), drawn.filter { !it.startsWith("s") }, "画出来时焦点不在任何一行上: $drawn")
    }
}
