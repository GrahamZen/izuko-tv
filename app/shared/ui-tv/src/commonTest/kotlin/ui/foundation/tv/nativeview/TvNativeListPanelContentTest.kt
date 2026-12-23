/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import kotlin.test.Test
import kotlin.test.assertFailsWith

/**
 * 列表框底部那一排 (左边一句、右边按钮) 只有勾选网格量、排、走得到 (见 [TvNativeListPanelContent]): 一行一项的列表给了不画、焦点也落不上
 * (12-15 连环认集的「不属于任何一集」就这样看不见), 所以建内容时就不收.
 */
class TvNativeListPanelContentTest {
    private val header = TvNativeDialogHeader("title")

    @Test
    fun `a one row list refuses footer buttons it would never draw`() {
        assertFailsWith<IllegalArgumentException> {
            TvNativeListPanelContent(header, items = emptyList(), buttons = listOf(TvNativeButtonSpec("none", "None")))
        }
    }

    @Test
    fun `a one row list refuses a footer row of checks it would never draw`() {
        assertFailsWith<IllegalArgumentException> {
            TvNativeListPanelContent(header, items = emptyList(), footerRow = TvNativeListRow("row", listOf(TvNativeCheck("check", "Check", checked = false))))
        }
        // 对照: 勾选网格收
        TvNativeListPanelContent(header, items = emptyList(), nav = TvNativeListNav.PICK, footerRow = TvNativeListRow("row", listOf(TvNativeCheck("check", "Check", checked = false))))
    }

    @Test
    fun `a one row list refuses a footer sentence it would never draw`() {
        assertFailsWith<IllegalArgumentException> { TvNativeListPanelContent(header, items = emptyList(), summary = "footer") }
    }

    @Test
    fun `a pick grid keeps its footer`() {
        TvNativeListPanelContent(header, items = emptyList(), nav = TvNativeListNav.PICK, summary = "footer", buttons = listOf(TvNativeButtonSpec("ok", "OK")))
    }
}
