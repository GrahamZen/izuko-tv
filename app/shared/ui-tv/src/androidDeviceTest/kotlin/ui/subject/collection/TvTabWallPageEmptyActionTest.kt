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
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.LocalSketch
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.TvBackdropTreatment
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGlassTabView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageHost
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.foundation.tv.nativeview.rememberTvNativeGridPageState
import me.him188.ani.app.ui.foundation.tv.nativeview.testGridPageMetrics
import me.him188.ani.app.ui.main.TvPosterWallPreviewPage
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/**
 * 标签页骨架 ([TvTabWallPage]) 一张卡都没有、空页上有个按钮 (订阅页一部没订时的「开始使用」, 挂 [TvTabWallScope.emptyAction]):
 * 标签行按下落到这个按钮, 按上回到标签行. 原生网格是空的, 默认方向搜索到不了画在网格上面的按钮.
 */
class TvTabWallPageEmptyActionTest {
    private val host = TvNativeTestHost()
    private var buttonFocused by mutableStateOf(false)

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
                    val state = rememberTvNativeGridPageState()
                    TvTabWallPage(
                        nativeState = state,
                        tabs = listOf(0, 1),
                        gridTab = { 0 },
                        showGridTab = {},
                        gridKeyOf = { it },
                        counts = { 0 },
                        label = { "tab $it" },
                        items = TvTabWallListItems { emptyList<Int>() },
                        subjectIdOf = { it },
                        onOpen = {},
                        onPlay = {},
                        onRefresh = {},
                        page = "test",
                        wallScalePage = TvPosterWallPreviewPage.COLLECTION,
                    ) {
                        TvNativeGridPageHost(
                            state = nativeState,
                            metrics = testGridPageMetrics(),
                            cardWidth = 120.dp,
                            gridKey = gridKey,
                            slideDirection = slideDirection,
                            items = emptyList<Int>(),
                            cards = emptyList(),
                            focusableCount = { 0 },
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
                        ) {
                            Box(
                                Modifier.align(Alignment.Center).size(160.dp, 48.dp)
                                    .then(emptyAction)
                                    .onFocusChanged { buttonFocused = it.isFocused }
                                    .focusable(),
                            )
                        }
                    }
                }
            }
        }
    }

    @AfterTest
    fun tearDown() = host.close()

    /** 焦点在原生标签栏的一个签上; 在主线程上调 */
    private val tabFocused: Boolean get() = host.root.findFocus() is TvNativeGlassTabView

    @Test
    fun `the tab row goes down to the button on an empty page and comes back up`() {
        // 新进本页落在标签上 (没有卡; 签是原生玻璃标签栏, 挂在网格页上)
        host.waitUntil("新进本页焦点在选中的签上") { tabFocused }
        host.press(KeyEvent.KEYCODE_DPAD_DOWN)
        host.waitUntil("标签行按下落到空页上的按钮") { buttonFocused }
        host.press(KeyEvent.KEYCODE_DPAD_UP)
        host.waitUntil("按上回到选中的签") { tabFocused && !buttonFocused }
        // 回到的是标签行: 再按下又落到按钮
        host.press(KeyEvent.KEYCODE_DPAD_DOWN)
        host.waitUntil("再按下又落到按钮") { buttonFocused }
    }
}
