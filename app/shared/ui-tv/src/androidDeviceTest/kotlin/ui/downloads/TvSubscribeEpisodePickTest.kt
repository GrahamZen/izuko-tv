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
import androidx.compose.ui.platform.ComposeView
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeButtonView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCheckItemView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCheckView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChipView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanelView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 「已播出的 N 集」开的选集弹窗 ([TvSubscribeEpisodePickDialog]) 列全部已播出的正片: 本机有的 (下好的、在下的) 勾着、压淡、焦点不落;
 * 看过的 (没开「下载已看剧集」) 一打开不勾、能勾上; 一打开落能勾的第一集, 按键跳过压淡的; 「已选 N / M」只算能勾的;
 * 「全选」旁边「只选未看剧集」勾上没看过的、去掉看过的; 按确定交回的只有能勾的里勾着的.
 */
class TvSubscribeEpisodePickTest {
    private val host = TvNativeTestHost()
    private var picked: Set<Int>? = null

    /** 两列: 第 1 集下好了、第 2 集在下 (锁着); 第 3 集看过了 (能勾, 一打开不勾), 第 4、5 集没看过 (勾着) */
    private val options = TvSubscribeOptions(
        finished = false, hasAired = true,
        aired = listOf(
            episode(1, state = TvDownloadEpisodeState.DONE),
            episode(2, state = TvDownloadEpisodeState.DOWNLOADING),
            episode(3, watched = true),
            episode(4),
            episode(5),
        ),
    )

    @BeforeTest
    fun setUp() {
        host.launch()
        host.onMain {
            val compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default) {
                    TvSubscribeEpisodePickDialog(
                        TvDownloadWork(SUBJECT, "Work"), options, TvDownloadPick(on = true),
                        onPick = { picked = it },
                        onDismiss = {},
                    )
                }
            }
        }
        host.waitUntil("选集弹窗画出来、落在能勾的第一集 (现在在 ${host.onMain { focusedKey() }})", timeoutMillis = 8000) { focusedKey() == key(3) }
    }

    @AfterTest
    fun tearDown() = host.close()

    @Test
    fun `episodes on this device are locked and watched ones open unchecked but can be picked`() {
        host.onMain {
            val items = checkItems()
            assertEquals((1..5).map { key(it) }, items.map { it.key }, "已播出的都列出来")
            for (episode in 1..2) {
                val item = items.single { it.key == key(episode) }
                assertFalse(item.isFocusable, "本机有的第 $episode 集不能聚焦")
                assertTrue(item.isChecked, "本机有的第 $episode 集勾着")
            }
            val watched = items.single { it.key == key(3) }
            assertTrue(watched.isFocusable && !watched.isChecked, "看过的第 3 集能勾, 一打开不勾")
            assertTrue(items.filter { it.key == key(4) || it.key == key(5) }.all { it.isFocusable && it.isChecked })
            assertTrue(countText().contains("2 / 3"), "只数能勾的三集 (现在写 ${countText()})")
            assertTrue(unwatchedChip() != null, "能勾的里有看过的: 「全选」旁边有「只选未看剧集」")
        }
    }

    @Test
    fun `a watched episode can be checked and unwatched only drops it again`() {
        // 落在看过的第 3 集: 按确定勾上
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("勾上了第 3 集 (现在写 ${host.onMain { countText() }})") { countText().contains("3 / 3") }
        // 第 3 集在第二行左边: 按下落第 5 集, 按确定去掉勾
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = key(5))
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("去掉了第 5 集 (现在写 ${host.onMain { countText() }})") { countText().contains("2 / 3") }
        // 往上回第 3 集; 再往上第一行都在本机, 出去到「全选」
        press(KeyEvent.KEYCODE_DPAD_UP, expect = key(3))
        host.press(KeyEvent.KEYCODE_DPAD_UP)
        host.waitUntil("第一行都改不了: 按上到「全选」(现在在 ${host.onMain { focusedKey() }})") { focusedIsSelectAll() }
        // 往右到「只选未看剧集」, 按了: 看过的第 3 集去掉勾, 没看过的第 4、5 集勾上
        host.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("到了「只选未看剧集」") { panel()?.findFocus() === unwatchedChip() }
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("只勾着没看过的 (现在写 ${host.onMain { countText() }})") {
            val items = checkItems()
            items.single { it.key == key(3) }.isChecked.not() && items.filter { it.key == key(4) || it.key == key(5) }.all { it.isChecked }
        }
        // 按下回到刚才那一集 (第 3 集), 再勾上它, 到「完成」交回
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = key(3))
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("勾上了第 3 集 (现在写 ${host.onMain { countText() }})") { countText().contains("3 / 3") }
        host.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("到了「完成」") { focusedIsButton() }
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("交回勾着的 (现在 $picked)") { picked != null }
        assertEquals(setOf(103, 104, 105), picked, "交回的是分集 id, 看过的第 3 集也在")
    }

    private fun press(keyCode: Int, expect: String) {
        host.press(keyCode)
        host.waitUntil("按键后焦点在 $expect (现在在 ${host.onMain { focusedKey() }})") { focusedKey() == expect }
    }

    /**
     * 此刻画在屏幕上的列表框 (弹窗在自己的窗口里), 只认拿着窗口焦点的窗口: 弹窗里先有焦点、窗口焦点后到, 这之间按的键送进下面的活动窗口,
     * 弹窗收不到. 窗口焦点到了才算打开好; 没有为 null
     */
    private fun panel(): TvNativeListPanelView? =
        WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.firstNotNullOfOrNull { window ->
            allViews(window).firstOrNull { it is TvNativeListPanelView && it.isShown } as TvNativeListPanelView?
        }

    /** 下面几个都在主线程上调 (waitUntil 里、onMain 里) */
    private fun checkItems(): List<TvNativeCheckItemView> = panel()?.let { allViews(it).filterIsInstance<TvNativeCheckItemView>() }.orEmpty()

    /** 焦点所在那一集的键; 焦点不在网格里为 null */
    private fun focusedKey(): String? = (panel()?.findFocus() as? TvNativeCheckItemView)?.key

    private fun focusedIsSelectAll(): Boolean = panel()?.findFocus() is TvNativeCheckView

    private fun focusedIsButton(): Boolean = panel()?.findFocus() is TvNativeButtonView

    /** 「全选」旁边那颗「只选未看剧集」; 没有为 null */
    private fun unwatchedChip(): TvNativeChipView? =
        panel()?.let { allViews(it).filterIsInstance<TvNativeChipView>().firstOrNull { view -> view.chip?.id == tvBatchPickActionId(TV_SUBSCRIBE_PICK_UNWATCHED) } }

    /** 「全选」那一排写勾了几集的那一段 */
    private fun countText(): String =
        panel()?.let { allViews(it).firstNotNullOfOrNull { v -> (v as? TextView)?.text?.toString()?.takeIf { text -> " / " in text } } }.orEmpty()

    private fun allViews(root: View): List<View> {
        val found = ArrayList<View>()
        fun walk(v: View) {
            found += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return found
    }

    private fun key(episode: Int) = tvBatchPickItemId(100 + episode)

    private fun episode(sort: Int, watched: Boolean = false, state: TvDownloadEpisodeState = TvDownloadEpisodeState.NONE) =
        TvDownloadEpisode(SUBJECT, 100 + sort, "$sort", "", watched, state)

    private companion object {
        const val SUBJECT = 1
    }
}
