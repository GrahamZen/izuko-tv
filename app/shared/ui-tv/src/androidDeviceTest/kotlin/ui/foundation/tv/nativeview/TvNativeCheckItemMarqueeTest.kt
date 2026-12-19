/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.data.models.preference.TvVisualEffectsLevel
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import kotlin.test.AfterTest
import kotlin.test.Test

/**
 * 勾选网格里一项 ([TvNativeCheckItemView]) 放不下的名字: 没聚焦时截尾; 聚焦时走马灯 (TextView 的 MARQUEE, 放不下才滚), 移走又截尾.
 * 视觉效果流畅档不滚, 聚焦了也照样截尾.
 */
class TvNativeCheckItemMarqueeTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView

    @AfterTest
    fun tearDown() = host.close()

    @Test
    fun `a long name runs as a marquee while focused and is cut again when focus leaves`() {
        show(ThemeSettings.Default)
        host.waitUntil("聚焦时走马灯") { longLine()?.let { it.ellipsize == TextUtils.TruncateAt.MARQUEE && it.isSelected } == true }
        host.waitUntil("没聚焦的那一项截尾") { shortLine()?.ellipsize == TextUtils.TruncateAt.END }
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = SHORT)
        host.waitUntil("移走后截尾") { longLine()?.let { it.ellipsize == TextUtils.TruncateAt.END && !it.isSelected } == true }
        press(KeyEvent.KEYCODE_DPAD_UP, expect = LONG)
        host.waitUntil("回来又走马灯") { longLine()?.ellipsize == TextUtils.TruncateAt.MARQUEE }
    }

    @Test
    fun `the smooth visual effects level keeps a focused long name cut`() {
        show(ThemeSettings.Default.copy(tvVisualEffects = TvVisualEffectsLevel.Smooth))
        host.waitUntil("流畅档聚焦了也截尾") { longLine()?.let { it.ellipsize == TextUtils.TruncateAt.END && !it.isSelected } == true }
    }

    /** 挂上一列两项 (长名字在前, 一打开焦点在它上面) */
    private fun show(theme: ThemeSettings) {
        host.launch()
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides theme) {
                    // 根拿到的是定死的整屏约束: 包一层才定得住宽
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.width(300.dp)) {
                            TvNativeListPanel(
                                TvNativeListPanelContent(
                                    header = TvNativeDialogHeader("Pick"),
                                    items = listOf(
                                        TvNativeListItem.Check(LONG, LONG, checked = false, detail = "detail"),
                                        TvNativeListItem.Check(SHORT, SHORT, checked = true),
                                    ),
                                    look = TvNativeCheckItemLook.DENSE,
                                    landing = TvNativeLanding(target = null, token = Unit),
                                    nav = TvNativeListNav.PICK,
                                ),
                                object : TvNativeDialogListener {
                                    override fun onClick(id: String) {}
                                },
                            )
                        }
                    }
                }
            }
        }
        host.waitUntil("两项排出来、焦点在长名字上 (现在在 ${focusedText()})") { focusedText() == LONG }
    }

    private fun press(keyCode: Int, expect: String) {
        host.press(keyCode)
        host.waitUntil("按键后焦点在 $expect (现在在 ${focusedText()})") { focusedText() == expect }
    }

    /** 长名字那一项第一行的字视图; 在主线程上调 */
    private fun longLine(): TextView? = itemOf(LONG)?.lineForTest

    private fun shortLine(): TextView? = itemOf(SHORT)?.lineForTest

    private fun itemOf(key: String): TvNativeCheckItemView? =
        allViews(compose).filterIsInstance<TvNativeCheckItemView>().firstOrNull { it.key == key }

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

    private companion object {
        val LONG = "很长的番名".repeat(12)
        const val SHORT = "short"
    }
}
