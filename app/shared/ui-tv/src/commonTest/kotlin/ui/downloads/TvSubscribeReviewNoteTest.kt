/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.NoDownloadNotice
import me.him188.ani.app.domain.subscription.SubscribeDefaults
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_review_note
import me.him188.ani.app.ui.lang.tv_subscribe_review_note_aired
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 订阅弹窗底下那一句里新订上的那一截: 照「播出后」通知时写播出后通知, 平常写找到版本后通知 */
class TvSubscribeReviewNoteTest {
    private fun settings(notice: NoDownloadNotice, airing: DownloadMode, finished: DownloadMode) =
        SubscriptionSettings(noDownloadNotice = notice, defaults = SubscribeDefaults(airing = airing, finished = finished))

    @Test
    fun `the note follows the work itself when its download is known`() {
        val mixed = settings(NoDownloadNotice.AIRED, DownloadMode.AUTO, DownloadMode.OFF)
        // 这一部下载: 照常查版本; 不下载: 照播出时间通知
        assertEquals(Lang.tv_subscribe_review_note, tvSubscribeReviewNoteOf(mixed, selfAuto = true))
        assertEquals(Lang.tv_subscribe_review_note_aired, tvSubscribeReviewNoteOf(mixed, selfAuto = false))
        // 不知道这一部下不下: 两类默认不一样时说不准, 不写
        assertNull(tvSubscribeReviewNoteOf(mixed))
    }

    @Test
    fun `without the work the note follows both defaults`() {
        assertEquals(Lang.tv_subscribe_review_note_aired, tvSubscribeReviewNoteOf(settings(NoDownloadNotice.AIRED, DownloadMode.OFF, DownloadMode.OFF)))
        assertEquals(Lang.tv_subscribe_review_note, tvSubscribeReviewNoteOf(settings(NoDownloadNotice.AIRED, DownloadMode.AUTO, DownloadMode.AUTO)))
        // 选「找到资源后」时一律照常
        assertEquals(Lang.tv_subscribe_review_note, tvSubscribeReviewNoteOf(settings(NoDownloadNotice.FOUND, DownloadMode.OFF, DownloadMode.OFF), selfAuto = false))
        assertEquals(Lang.tv_subscribe_review_note, tvSubscribeReviewNoteOf(null))
    }
}
