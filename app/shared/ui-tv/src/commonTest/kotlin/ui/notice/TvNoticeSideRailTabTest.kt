/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.domain.notice.NoticeEntry
import kotlin.test.Test
import kotlin.test.assertEquals

/** 点侧边栏的「通知」开在哪个签 ([tvNoticeSideRailTab]). */
class TvNoticeSideRailTabTest {
    private object ListedKind : TvNoticeKind {
        override val id: String = "listed"
        override val category: TvNoticeCategory = TvNoticeCategory.Announcement
        override suspend fun title(notice: Notice): String = notice.key
        override fun destination(notice: Notice): TvNoticeDestination? = null
    }

    /** 在「我的反馈」签里看的 (同反馈的回复): 不列在「通知」签里 */
    private object FeedbackKind : TvNoticeKind {
        override val id: String = "feedback-reply"
        override val category: TvNoticeCategory = TvNoticeCategory.Feedback
        override val tab: String = FEEDBACK
        override suspend fun title(notice: Notice): String = notice.key
        override fun destination(notice: Notice): TvNoticeDestination? = null
    }

    private fun shown(kind: TvNoticeKind, key: String) =
        TvShownNotice(NoticeEntry(Notice(kind.id, key, 1), pending = false, seen = true), key, kind)

    private val tabs = listOf(FEEDBACK)

    @Test
    fun `an empty notices tab opens the feedback tab on a remote`() {
        assertEquals(FEEDBACK, tvNoticeSideRailTab(emptyList(), touch = false, tabs))
        assertEquals(FEEDBACK, tvNoticeSideRailTab(listOf(shown(FeedbackKind, "reply")), touch = false, tabs))
    }

    @Test
    fun `any listed notice opens the notices tab`() {
        val list = listOf(shown(FeedbackKind, "reply"), shown(ListedKind, "a"))
        assertEquals(TvNoticeTab.NOTICES, tvNoticeSideRailTab(list, touch = false, tabs))
    }

    @Test
    fun `touch or unresolved notices or no other tab open the notices tab`() {
        assertEquals(TvNoticeTab.NOTICES, tvNoticeSideRailTab(emptyList(), touch = true, tabs))
        assertEquals(TvNoticeTab.NOTICES, tvNoticeSideRailTab(null, touch = false, tabs))
        assertEquals(TvNoticeTab.NOTICES, tvNoticeSideRailTab(emptyList(), touch = false, emptyList()))
    }

    private companion object {
        const val FEEDBACK = "feedback"
    }
}
