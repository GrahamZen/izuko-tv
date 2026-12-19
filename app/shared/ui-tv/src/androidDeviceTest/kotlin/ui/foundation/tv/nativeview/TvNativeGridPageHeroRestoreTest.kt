/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.widget.FrameLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.LocalSketch
import me.him188.ani.app.ui.foundation.focus.rememberTvFocusScope
import me.him188.ani.app.ui.foundation.focus.rememberTvGridFocus
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.TvBackdropTreatment
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 网格页 (原生海报墙的 Compose 宿主, [TvNativeGridPageHost]) 在 hero 态里离开页面 (进播放器), 返回时页面重建: 要回到 hero 态.
 * 重建的那一帧视图刚建好, 进页恢复的送焦就可能落到卡上, 卡的聚焦回调会让状态照视图记一次 ([TvNativeGridPageState.capture]) —— 视图那时还没套上
 * hero 态的话, 存着的 hero 态就被盖成 false, 之后再也恢复不了. 这里在视图建好的同一帧 (SideEffect) 记一次, 模拟这一下.
 * 墙不动的 hero 态 (订阅页) 与照常的 hero 态都测.
 */
class TvNativeGridPageHeroRestoreTest {
    private val host = TvNativeTestHost()
    private var shown by mutableStateOf(true)
    private lateinit var state: TvNativeGridPageState

    /** 页面重建后视图建好的同一帧记一次状态 (同一帧里卡拿到焦点时宿主做的事) */
    private var captureOnCreate = false

    private fun launch(posterTop: Dp?) {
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
                            val page = rememberTvNativeGridPageState()
                            state = page
                            val cards = testCards(8)
                            TvNativeGridPageHost(
                                state = page,
                                metrics = testGridPageMetrics(),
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
                                    onCardFocused = { _, _ -> },
                                    onCardClick = { _, _ -> },
                                    onTopRowUp = { false },
                                    onGridFocusChanged = {},
                                    onScrollingChanged = {},
                                ),
                                menuFor = null,
                                heroPosterTop = posterTop,
                            )
                            SideEffect {
                                if (captureOnCreate && page.view != null) {
                                    captureOnCreate = false
                                    page.capture()
                                }
                            }
                        }
                    }
                }
            }
        }
        host.waitUntil("卡片排出来") { (state.view?.grid?.childCount ?: 0) > 0 }
    }

    @AfterTest
    fun tearDown() = host.close()

    /** 进 hero 态, 离开页面 (存下状态), 再回来 (重建), 视图建好那一帧记一次状态. */
    private fun enterHeroLeaveAndComeBack() {
        host.onMain { state.view!!.setHeroActive(true, animated = false) }
        host.waitUntil("进了 hero 态") { state.heroActive }
        host.onMain { shown = false }
        host.waitUntil("页面离开组合") { state.view?.isAttachedToWindow != true }
        host.onMain {
            captureOnCreate = true
            shown = true
        }
        host.waitUntil("页面重建, 卡片排出来") { !captureOnCreate && (state.view?.grid?.childCount ?: 0) > 0 }
    }

    @Test
    fun `a page left in the poster hero state comes back in it`() {
        launch(posterTop = 40.dp)
        enterHeroLeaveAndComeBack()
        host.waitUntil("回到了 hero 态") { state.heroActive && state.view?.heroActive == true }
        // 墙不动的 hero 态: 墙淡没, 海报画回那一张
        host.waitUntil("墙淡没、海报露着") { state.view?.wallAlpha == 0f && state.view?.heroPosterIndex == 0 }
        // 跟着墙淡的部件 (下载页的标签栏) 读的那份也是淡没的
        host.onMain { assertEquals(1f, state.heroAbove) }
        assertTrue(host.onMain { state.view!!.heroActive })
    }

    @Test
    fun `a page left in the hero state comes back in it`() {
        launch(posterTop = null)
        enterHeroLeaveAndComeBack()
        host.waitUntil("回到了 hero 态") { state.heroActive && state.view?.heroActive == true }
    }
}
