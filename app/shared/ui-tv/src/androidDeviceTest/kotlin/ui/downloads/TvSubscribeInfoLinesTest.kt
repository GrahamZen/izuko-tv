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
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.foundation.tv.nativeview.testTextStyle
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 订阅详情卡右边的几行 ([TvSubscribePanelExtension.setInfo]): 从上到下是番名、放送、版本、更新状态 (或偏好); 四行在按钮上面放得下, 番名再长也不把最后一行挤掉;
 * 空着的行不占地方, 番名底下那一行离得一样远; 更新状态里提醒的那段在前.
 */
class TvSubscribeInfoLinesTest {
    private val host = TvNativeTestHost()
    private lateinit var panel: TvSubscribePanelExtension
    private val density get() = host.activity.resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).roundToInt()

    @BeforeTest
    fun setUp() {
        host.launch()
        host.onMain {
            fun text(size: Int, line: Int) = testTextStyle(size * density, dp(line))
            panel = TvSubscribePanelExtension(
                host.activity,
                TvSubscribePanelStyle(
                    density = density, title = text(24, 32), body = text(16, 24), small = text(14, 20), button = text(14, 20), header = text(16, 24),
                    content = Color.WHITE, muted = Color.LTGRAY, faint = Color.GRAY, warn = Color.RED, focusContainer = Color.WHITE, focusContent = Color.BLACK,
                    buttonIdle = Color.DKGRAY,
                ),
            )
        }
    }

    @AfterTest
    fun tearDown() = host.close()

    /** 看得见的几行, 从上到下; 高照 1080p 电视上那张卡 (173dp) 减去按钮 (44dp) 与间隔 (8dp) */
    private fun lines(): List<TextView> {
        val info = panel.views.first() as ViewGroup
        info.measure(View.MeasureSpec.makeMeasureSpec(dp(690), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dp(173 - 44 - 8), View.MeasureSpec.EXACTLY))
        info.layout(0, 0, info.measuredWidth, info.measuredHeight)
        return (0 until info.childCount).map { info.getChildAt(it) as TextView }.filter { it.visibility == View.VISIBLE }
    }

    @Test
    fun `four lines fit above the buttons even with a long title`() = host.onMain {
        panel.setInfo("很长的作品名".repeat(12), "airing", TvSubscribeLine("route", label = "version"), TvSubscribeLine("looking", "ep 11 late", "update"))
        val lines = lines()
        assertEquals(listOf("airing", "route", "looking"), lines.drop(1).mapIndexed { i, view -> listOf("airing", "route", "looking")[i].takeIf { it in view.text }.orEmpty() })
        assertTrue(lines.last().text.contains("ep 11 late · looking"), "提醒的那段在前: ${lines.last().text}")
        for (line in lines) {
            assertEquals(1, line.lineCount.coerceAtMost(line.maxLines), "各占一行: ${line.text}")
            assertTrue(line.height >= line.layout.getLineBottom(0), "字没被压矮: ${line.text} ${line.height} < ${line.layout.getLineBottom(0)}")
        }
        assertTrue(lines.last().bottom <= dp(173 - 44 - 8), "最后一行在按钮上面: ${lines.last().bottom}")
    }

    @Test
    fun `empty lines take no room and the first line keeps its distance from the title`() = host.onMain {
        panel.setInfo("title", "airing", TvSubscribeLine("route"), TvSubscribeLine(""))
        val withAiring = lines()
        assertEquals(3, withAiring.size)
        val gap = withAiring[1].top - withAiring[0].bottom
        panel.setInfo("title", "", TvSubscribeLine("route"), TvSubscribeLine(""))
        val withoutAiring = lines()
        assertEquals(2, withoutAiring.size)
        assertEquals(gap, withoutAiring[1].top - withoutAiring[0].bottom)
        // 行少时长番名可以写两行
        panel.setInfo("很长的作品名".repeat(12), "airing", TvSubscribeLine("route"), TvSubscribeLine(""))
        assertEquals(2, lines().first().maxLines)
    }
}
