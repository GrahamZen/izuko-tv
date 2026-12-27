/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import me.him188.ani.app.domain.tvremote.TvRemoteNotice
import me.him188.ani.app.ui.notice.TvNoticeCategory
import kotlin.test.Test
import kotlin.test.assertEquals

/** 电视上的通知按哪个类别画 (见 TouchTvPanelNotices.kt) */
class TouchTvPanelNoticesTest {
    private fun category(name: String?) =
        TvRemoteNotice(key = "k", kind = "k", title = "", atMillis = 0, category = name).category()

    @Test
    fun `the category comes from the tv and an unknown one counts as an announcement`() {
        assertEquals(TvNoticeCategory.Update, category(TvNoticeCategory.Update.name))
        for (name in listOf(null, "Whatever")) assertEquals(TvNoticeCategory.Announcement, category(name))
    }
}
