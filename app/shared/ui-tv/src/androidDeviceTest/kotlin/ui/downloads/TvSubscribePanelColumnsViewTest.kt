/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import android.graphics.Color
import android.widget.FrameLayout
import android.widget.TextView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.foundation.tv.nativeview.testTextStyle
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 剧集列表的列 ([TvSubscribePanelView]): 各行对齐, 状态与靠右那句写全, 集标题占剩下的宽; 聚焦换成按键提示、状态的字变了时列不挪 */
class TvSubscribePanelColumnsViewTest {
    private val host = TvNativeTestHost()
    private lateinit var panel: TvSubscribePanelView

    private fun episode(number: Int, status: String, tag: String) = TvSubscribePanelRow.Line(
        key = "ep$number",
        cells = listOf(
            TvPanelCell("Ep $number", TvPanelCellWidth.LEAD, strong = true),
            TvPanelCell("a long title ".repeat(20), TvPanelCellWidth.FILL),
            TvPanelCell(status, TvPanelCellWidth.TRAIL),
        ),
        action = TvSubscribePanelAction.Play(number),
        tag = TvPanelCell(tag),
        focusHint = "OK: Play this one",
    )

    private val rows = listOf(episode(12, "Waiting", "Aired 2 days ago, one more day"), episode(11, "Downloading 9%", "9 min"), episode(9, "Done", "1 GB"))

    @BeforeTest
    fun setUp() {
        host.launch()
        host.onMain {
            val text = testTextStyle(24f, 32)
            val style = TvSubscribePanelStyle(
                density = 2f, title = testTextStyle(32f, 44), body = text, small = text, button = text, header = text,
                content = Color.WHITE, muted = Color.LTGRAY, faint = Color.GRAY, warn = Color.RED,
                focusContainer = Color.WHITE, focusContent = Color.BLACK, buttonIdle = Color.DKGRAY,
            )
            panel = TvSubscribePanelView(host.activity, style)
            host.root.addView(panel, FrameLayout.LayoutParams(1600, 600))
            panel.setContent(rows, reset = true)
        }
        host.waitUntil("三行排出来") { panel.lineTextsForTest(2)?.all { it.isLaidOut } == true }
    }

    @AfterTest
    fun tearDown() = host.close()

    /** 第 [row] 行的四句: 集号、集标题、到了哪一步、靠右那句 */
    private fun texts(row: Int): List<TextView> = checkNotNull(panel.lineTextsForTest(row))

    private fun whole(view: TextView): Boolean = view.layout?.getEllipsisCount(0) == 0

    private fun assertAligned() {
        for (row in 1..2) {
            assertEquals(texts(0)[1].left, texts(row)[1].left, "集标题没对齐: 第 $row 行")
            assertEquals(texts(0)[2].left, texts(row)[2].left, "状态没对齐: 第 $row 行")
            assertEquals(texts(0)[3].right, texts(row)[3].right, "靠右那句没对齐: 第 $row 行")
        }
        for (row in 0..2) assertTrue(whole(texts(row)[0]) && whole(texts(row)[2]) && whole(texts(row)[3]), "第 $row 行有字没写全")
    }

    @Test
    fun `columns line up and the title takes what is left`() = host.onMain {
        assertAligned()
        // 集标题排到状态跟前为止, 装不下才省略
        assertTrue(texts(0)[1].width > 480, "集标题只有 ${texts(0)[1].width}")
        assertTrue(!whole(texts(0)[1]))
    }

    @Test
    fun `focus hints and new progress do not move the columns`() {
        val status = host.onMain { texts(2)[2].left }
        host.onMain { panel.focusRow("ep9") }
        host.waitUntil("靠右那句换成按键提示") { texts(2)[3].text == "OK: Play this one" && !panel.isLayoutRequested && whole(texts(2)[3]) }
        host.onMain {
            assertAligned()
            assertEquals(status, texts(2)[2].left)
            panel.setContent(listOf(rows[0], episode(11, "Done", "2 GB"), rows[2]), reset = false)
        }
        host.waitUntil("第 11 集下好了") { panel.lineTextsForTest(1)?.get(2)?.let { it.text == "Done" && !it.isLayoutRequested } == true }
        host.onMain {
            assertAligned()
            assertEquals(status, texts(2)[2].left)
        }
    }
}
