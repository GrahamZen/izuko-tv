/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.domain.subscription.DownloadChoice
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanelView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.Toaster
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 逐部查看弹窗在别的页面上 ([TvSubscribeReviewDialog] 的 hidden: 简介里按了「查看详情」进了详情页) 撤掉窗口、状态都留着, 回来照原样 (还是看着的那一部);
 * dismissed (从详情页去了别处) 时照常关掉.
 */
class TvSubscribeReviewAwayTest {
    private val host = TvNativeTestHost()
    private val scope = MainScope()
    private var hidden by mutableStateOf(false)
    private var dismissed by mutableStateOf(false)
    private var closes = 0

    private class FakeSource(ids: List<Int>) : TvSubscribeReviewSource {
        override val works: Flow<List<TvSubscribeReviewWork>?> = MutableStateFlow(ids.map { TvSubscribeReviewWork(it) })
        override suspend fun detailsOf(subjectId: Int): TvSubscribeReviewDetails = TvSubscribeReviewDetails(
            title = "Work $subjectId",
            headline = TvSubscribeHeadline.Airing(aired = 3, total = 12),
            options = TvSubscribeOptions(finished = false, hasAired = true),
            initialDownload = TvDownloadPick.Off,
            versions = TvSubscribeReviewVersions(VersionMode.AUTO, auto = testPicked("ANi 1080P", "bt")),
        )

        override suspend fun save(subjectId: Int, version: VersionChoice?, download: DownloadChoice?) {}
    }

    @BeforeTest
    fun setUp() {
        host.launch()
        host.onMain {
            val compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default, LocalToaster provides NoToasts) {
                    TvSubscribeReviewDialog(
                        FakeSource(listOf(1, 2, 3)), subjectIds = emptyList(), startSubjectId = null, scope = scope,
                        onDismiss = { closes++ },
                        versionPicker = {},
                        hidden = hidden,
                        dismissed = dismissed,
                    )
                }
            }
        }
        host.waitUntil("逐部查看弹窗画出来、看着第 1 部", timeoutMillis = 8000) { title() == "Work 1" }
    }

    @AfterTest
    fun tearDown() {
        host.onMain { scope.cancel() }
        host.close()
    }

    @Test
    fun `the dialog leaves the screen on another page and comes back on the same work`() {
        // 一打开焦点在「保存」上 (底部那一排的头上): 再按右换到第 2 部
        host.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("换到第 2 部") { title() == "Work 2" }
        host.onMain { hidden = true }
        host.waitUntil("在别的页面上: 窗口撤掉") { shownPanel() == null }
        host.onMain { hidden = false }
        host.waitUntil("回来还看着第 2 部", timeoutMillis = 5000) { title() == "Work 2" }
        assertEquals(0, closes, "撤掉窗口不算关掉")
    }

    @Test
    fun `a dismissed dialog closes`() {
        host.onMain { dismissed = true }
        host.waitUntil("关掉") { closes == 1 }
        host.waitUntil("窗口撤掉") { shownPanel() == null }
    }

    /** 此刻画在屏幕上的确认页 (各窗口里找, 看窗口撤没撤); 没有为 null */
    private fun shownPanel(): TvNativeOptionPanelView? = panelIn(WindowInspector.getGlobalWindowViews())

    /**
     * 拿着窗口焦点的确认页 (读标题、按键前等它): 弹窗里先有焦点、窗口焦点后到, 这之间按的键送进下面的活动窗口, 弹窗收不到.
     * 窗口焦点到了才算打开好; 没有为 null
     */
    private fun panel(): TvNativeOptionPanelView? = panelIn(WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() })

    private fun panelIn(windows: List<View>): TvNativeOptionPanelView? =
        windows.firstNotNullOfOrNull { window ->
            allViews(window).firstOrNull { it is TvNativeOptionPanelView && it.isShown } as TvNativeOptionPanelView?
        }

    /** 确认页标题写的作品名 (照假数据源的「Work N」认); 没有为 null */
    private fun title(): String? =
        panel()?.let { allViews(it).firstNotNullOfOrNull { v -> (v as? TextView)?.text?.toString()?.takeIf { text -> text.startsWith("Work ") } } }

    private object NoToasts : Toaster {
        override fun toast(text: String) = Unit
    }

    private fun allViews(root: View): List<View> {
        val found = ArrayList<View>()
        fun walk(v: View) {
            found += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return found
    }
}
