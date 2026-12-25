/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import me.him188.ani.app.ui.main.HAS_NEW_REPLIES_SCRIPT
import me.him188.ani.app.ui.main.OPEN_FEEDBACK_SCRIPT
import me.him188.ani.app.ui.main.OPEN_HELP_SCRIPT
import me.him188.ani.app.ui.main.TV_CONSOLE_FEEDBACK_PAGE
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 控制台顶栏标题右边一排圆按钮: 铃铛 (通知)、反馈、「?」(使用说明) 共用一个样式; 「反馈」从哪个标签都进设置里的那一组.
 */
class RemoteControlPageHeaderTest {
    private val page = renderRemoteControlPage(
        initialTab = "player",
        searchFormHtml = "",
        requestSectionHtml = "",
    )

    @Test
    fun `header buttons share one style`() {
        assertContains(page, """<button type="button" class="head-btn" id="help-btn" aria-label="使用说明" title="使用说明">?<span class="head-dot" hidden></span></button>""")
        assertContains(NOTICE_SCRIPT, "btn.className = 'head-btn';")
        assertContains(FEEDBACK_SCRIPT, "headBtn.className = 'head-btn';")
        // 标题占满剩下的宽度, 按钮靠右排在一起 (不靠某一颗的 margin-left: auto)
        assertContains(page, "header > span:first-child { flex: 1; min-width: 0; }")
        assertFalse(page.contains("help-dot"))
        assertFalse(page.contains("#notice-btn {"))
    }

    @Test
    fun `feedback button sits between the bell and help and opens the feedback group`() {
        // 铃铛的脚本先跑、插在「?」前面; 反馈的脚本后跑, 也插在「?」前面 = 铃铛、反馈、「?」
        assertTrue(page.indexOf(NOTICE_SCRIPT) in 0 until page.indexOf(FEEDBACK_SCRIPT))
        assertContains(FEEDBACK_SCRIPT, "document.querySelector('header').insertBefore(headBtn, document.getElementById('help-btn'));")
        assertContains(FEEDBACK_SCRIPT, "headBtn.addEventListener('click', function () { window.goSetGroup('feedback'); });")
        assertContains(page, "window.goSetGroup = function (g) {")
        // 应用「电视」面板右上角的「反馈」直接开这一组
        assertEquals("settings/feedback", TV_CONSOLE_FEEDBACK_PAGE)
        assertContains(FEEDBACK_SET_ROW, "data-group=\"feedback\"")
        // 同设置里那一行的图标
        assertContains(FEEDBACK_SCRIPT, "<path d=\"M20 2H4c")
        assertContains(FEEDBACK_SET_ROW, "<path d=\"M20 2H4c")
    }

    @Test
    fun `feedback button dot follows unread replies until the group is opened`() {
        assertContains(FEEDBACK_SCRIPT, "headDot.hidden = !unread || seen;")
        assertContains(FEEDBACK_SCRIPT, "window.loadFeedback = function () { seen = true; headDot.hidden = true; load(); };")
        val keys = REMOTE_I18N_TABLE.map { it.zh }.toSet()
        assertTrue("反馈" in keys)
    }

    /** 手机 App 内嵌打开时网页这一行藏着, App 顶上那几颗点的是它们, 反馈的红点也是读这一颗的 */
    @Test
    fun `app header drives the hidden feedback and help buttons`() {
        assertContains(FEEDBACK_SCRIPT, "headBtn.id = 'feedback-btn';")
        assertContains(FEEDBACK_SCRIPT, "headBtn.querySelector('.head-dot');")
        assertContains(OPEN_FEEDBACK_SCRIPT, "getElementById('feedback-btn')")
        assertContains(HAS_NEW_REPLIES_SCRIPT, "#feedback-btn .head-dot")
        assertContains(page, "id=\"help-btn\"")
        assertContains(OPEN_HELP_SCRIPT, "getElementById('help-btn')")
    }
}
