/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/**
 * 列表的落点 ([TvNativeLanding]) 在要落的那一项还没有时: 先落后备 (同版本列表一打开、版本还没列出来时落「更改版本偏好」), 挂着;
 * 同一个令牌下内容补全、要落的那一项出来了 (还多出了签) 就落过去. 版本列表一打开焦点落在现在用的那一行靠它.
 */
class TvNativeListPanelLandingTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView
    private var content by mutableStateOf(empty())

    @BeforeTest
    fun setUp() = host.launch()

    @AfterTest
    fun tearDown() = host.close()

    @Test
    fun `the landing waits on the fallback until the target row arrives`() {
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.width(900.dp).height(600.dp)) { TvNativeListPanel(content, NoopListener) }
                    }
                }
            }
        }
        host.waitUntil("列表还空着: 先落「$EDIT」(现在在 ${focusedText()})") { focusedText() == EDIT }
        // 存着的清单列出来: 现在用的是第二行, 同时多出了签
        host.onMain { content = listed(target = "v-2") }
        host.waitUntil("版本列出来以后落到现在用的那一行 (现在在 ${focusedText()})", timeoutMillis = 5000) { focusedText() == "Version 2" }
    }

    private fun empty() = TvNativeListPanelContent(
        header = TvNativeDialogHeader("Versions", "Listing", loading = true, trailing = listOf(TvNativeChip(EDIT, EDIT, role = TvNativeChipRole.OPENS))),
        items = emptyList(),
        landing = TvNativeLanding(target = null, fallback = listOf(EDIT), token = TOKEN),
    )

    private fun listed(target: String) = TvNativeListPanelContent(
        header = TvNativeDialogHeader("Versions", "Listing", loading = true, trailing = listOf(TvNativeChip(EDIT, EDIT, role = TvNativeChipRole.OPENS))),
        items = (1..3).map { TvNativeListItem.Choice("v-$it", "Version $it", highlighted = "v-$it" == target) },
        tabs = listOf(TvNativeGlassTab("kind-BT", "BT", detail = "3"), TvNativeGlassTab("kind-WEB", "Web", detail = "2")),
        selectedTab = "kind-BT",
        landing = TvNativeLanding(target = target, fallback = listOf("kind-BT", EDIT), token = TOKEN),
    )

    /** 焦点所在那一项的字; 在主线程上调 */
    private fun focusedText(): String? = (allViews(compose).firstOrNull { it is TvNativeListPanelView } as TvNativeListPanelView?)?.focusedText()

    private fun allViews(root: View): List<View> {
        val found = ArrayList<View>()
        fun walk(v: View) {
            found += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return found
    }

    private object NoopListener : TvNativeDialogListener {
        override fun onClick(id: String) {}
    }

    private companion object {
        const val EDIT = "Edit preferences"
        const val TOKEN = "open"
    }
}
