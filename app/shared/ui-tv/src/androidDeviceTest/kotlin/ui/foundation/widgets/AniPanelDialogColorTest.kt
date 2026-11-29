/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.Window
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.tv.TvAniUiBehavior
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 面板弹窗自己的底色 ([aniPanelDialogColor]): 单独开的是半透明的玻璃底; 在另一个玻璃面板里开的 (面板里再开一个面板、面板里开的确认框) 是实底,
 * 下面那个面板的字不透上来. 把各弹窗窗口的画面拷出来 (PixelCopy), 量面板里一块空地方的不透明度.
 */
class AniPanelDialogColorTest {
    private val host = TvNativeTestHost()
    private var inside by mutableStateOf<Inside?>(null)
    private val probes = ConcurrentHashMap<String, Probe>()

    /** 外面那个面板里再开的那一层 */
    private enum class Inside { PANEL, ALERT }

    /** 一块空地方: 画它的视图 [view]、它所在窗口的根视图 [root] 与它中心在窗口里的位置 */
    private class Probe(val view: View, val root: View, val x: Int, val y: Int)

    @BeforeTest
    fun setUp() {
        host.launch()
        host.onMain {
            val compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default, LocalAniUiBehavior provides TvAniUiBehavior) {
                    AniCenteredPanelDialog(onDismissRequest = {}, heightFraction = null) {
                        Probe(OUTER)
                        when (inside) {
                            Inside.PANEL -> AniCenteredPanelDialog(onDismissRequest = {}, heightFraction = null) { Probe(INNER) }
                            Inside.ALERT -> AniAlertDialog(onDismissRequest = {}, confirmButton = { Probe(INNER) }, text = { Text("Delete?") })
                            null -> {}
                        }
                    }
                }
            }
        }
        host.waitUntil("外面那个面板画出来") { probes[OUTER] != null }
    }

    @AfterTest
    fun tearDown() = host.close()

    /** 面板里一块空的方块, 记下它在窗口里的位置 */
    @Composable
    private fun Probe(tag: String) {
        val view = LocalView.current
        Box(
            Modifier.size(96.dp).onGloballyPositioned { c ->
                val p = c.positionInWindow()
                probes[tag] = Probe(view, view.rootView, (p.x + c.size.width / 2).toInt(), (p.y + c.size.height / 2).toInt())
            },
        )
    }

    @Test
    fun `a panel opened on its own is translucent glass`() {
        val alpha = alphaAt(OUTER)
        assertTrue(alpha in 200..250, "单独开的面板半透明 (玻璃底), 不透明度 $alpha")
    }

    @Test
    fun `a panel opened inside another panel is solid`() {
        host.onMain { inside = Inside.PANEL }
        host.waitUntil("里面那个面板画出来") { probes[INNER] != null }
        assertEquals(255, alphaAt(INNER), "面板里再开的面板实底")
        assertTrue(alphaAt(OUTER, focused = false) < 255, "外面那个照旧半透明")
    }

    @Test
    fun `a confirm opened inside a panel is solid`() {
        host.onMain { inside = Inside.ALERT }
        host.waitUntil("确认框画出来") { probes[INNER] != null }
        assertEquals(255, alphaAt(INNER), "面板里开的确认框实底")
    }

    /**
     * [tag] 那块空地方的不透明度: 把它所在的弹窗窗口拷出来取中心那一点. 窗口排好以后再拷; [focused] 时还等它拿到焦点 (最上面那一层,
     * 等它开场画完; 下面那层拿不到焦点, 不等).
     */
    private fun alphaAt(tag: String, focused: Boolean = true): Int {
        host.waitUntil("$tag 所在的窗口排好") { probes[tag]?.root?.let { it.isAttachedToWindow && it.width > 0 && (!focused || it.hasWindowFocus()) } == true }
        val probe = assertNotNull(probes[tag])
        val window = assertNotNull(host.onMain { windowOf(probe.view) }, "找不到 $tag 所在的弹窗窗口")
        val bitmap = host.onMain { Bitmap.createBitmap(probe.root.width, probe.root.height, Bitmap.Config.ARGB_8888) }
        val done = CountDownLatch(1)
        var result = -1
        host.onMain {
            PixelCopy.request(window, bitmap, { r -> result = r; done.countDown() }, Handler(Looper.getMainLooper()))
        }
        assertTrue(done.await(5, TimeUnit.SECONDS), "拷窗口画面超时")
        assertEquals(PixelCopy.SUCCESS, result, "拷窗口画面失败")
        return Color.alpha(bitmap.getPixel(probe.x, probe.y))
    }

    /** 弹窗内容视图往上找到实现了 [DialogWindowProvider] 的那一级 (同 DialogWindowDimAmount) */
    private fun windowOf(view: View): Window? {
        var node: View? = view
        while (node != null) {
            (node as? DialogWindowProvider)?.let { return it.window }
            node = node.parent as? View
        }
        return null
    }

    private companion object {
        const val OUTER = "outer"
        const val INNER = "inner"
    }
}
