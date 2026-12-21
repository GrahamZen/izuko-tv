/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import android.graphics.Bitmap
import android.graphics.Color
import android.widget.FrameLayout
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.foundation.tv.nativeview.testTextStyle
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 订阅详情的列表换内容时认焦点所在的行: 焦点在新作通知那行说明上, 翻到一部剧集已经读好的作品 —— 订阅详情的内容组件重建,
 * 同一帧里先换一份行首图标 (整张列表等着重排) 再推新那部的剧集. 列表要认出焦点原来在说明那行上, 先停放、再落到新那部的入口行,
 * 不让焦点随说明那行一起被换掉而变空. 另测一样的图标换了一份位图不算变.
 */
class TvSubscribePanelIconSwapFocusTest {
    private val host = TvNativeTestHost()
    private lateinit var panel: TvSubscribePanelView

    private fun icons(color: Int): Map<TvPanelIcon, Bitmap> = TvPanelIcon.entries.associateWith {
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
    }

    private fun episodes(subject: String) = (3 downTo 1).map { episode ->
        TvSubscribePanelRow.Line(
            key = "$subject-ep$episode",
            cells = listOf(TvPanelCell("ep $episode")),
            action = TvSubscribePanelAction.Play(episode),
            entry = episode == 2,
        )
    }

    @BeforeTest
    fun setUp() {
        host.launch()
        host.onMain {
            val text = testTextStyle(24f, 32)
            val style = TvSubscribePanelStyle(
                density = host.activity.resources.displayMetrics.density,
                title = testTextStyle(32f, 44), body = text, small = text, button = text, header = text,
                content = Color.WHITE, muted = Color.LTGRAY, faint = Color.GRAY,
                warn = Color.RED, focusContainer = Color.WHITE, focusContent = Color.BLACK,
                buttonIdle = Color.DKGRAY, track = Color.DKGRAY, progress = Color.BLUE,
            )
            panel = TvSubscribePanelView(host.activity, style)
            host.root.addView(panel, FrameLayout.LayoutParams(1200, 600))
            panel.icons = icons(Color.WHITE)
            panel.setContent(listOf(TvSubscribePanelRow.Message("empty", "none yet", loading = false, focusable = true)), reset = true)
        }
        host.waitUntil("说明那行排出来") { panel.isLaidOut }
        host.onMain { panel.focusEntry() }
        host.waitUntil("焦点在说明那行") { panel.focusedPosition() == "empty" }
    }

    @AfterTest
    fun tearDown() = host.close()

    @Test
    fun `a subject pushed in the same frame as new row icons still lands on its entry row`() {
        host.onMain {
            // 画的不一样的一份: 整张列表等着重排, 这时按位置查不出焦点在哪一行
            panel.icons = icons(Color.RED)
            panel.setContent(episodes("s1"), reset = true)
            // 换内容的这一刻焦点停在列表上, 没有掉出去
            assertTrue(panel.hasFocus(), "焦点掉出了列表")
        }
        host.waitUntil("焦点到新那部的入口行") { panel.focusedPosition() == "s1-ep2" }
    }

    @Test
    fun `the same icons in fresh bitmaps are not a change`() {
        host.onMain {
            assertTrue(tvPanelIconsSame(icons(Color.WHITE), icons(Color.WHITE)))
            assertFalse(tvPanelIconsSame(icons(Color.WHITE), icons(Color.RED)))
            assertFalse(tvPanelIconsSame(icons(Color.WHITE), icons(Color.WHITE) - TvPanelIcon.entries.first()))
        }
    }
}
