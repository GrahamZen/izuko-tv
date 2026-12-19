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
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/**
 * 通知横幅弹不弹、说哪几条 ([tvNoticesToBubble]), 在场时处理掉的拿掉 ([tvNoticeBannerStillListed]), 自己淡出的倒计时只在露着时走
 * ([TvNoticeBannerCountdown]); docs/contributing/code/notices.md 5.1.
 */
class TvNoticeBubbleTest {
    private object TestKind : TvNoticeKind {
        override val id: String = "test"
        override val category: TvNoticeCategory = TvNoticeCategory.Announcement
        override suspend fun title(notice: Notice): String = notice.key
        override fun destination(notice: Notice): TvNoticeDestination? = null
    }

    /** 键以 quiet 开头的不弹气泡 */
    private object QuietKind : TvNoticeKind {
        override val id: String = "quiet"
        override val category: TvNoticeCategory = TvNoticeCategory.Announcement
        override suspend fun title(notice: Notice): String = notice.key
        override fun destination(notice: Notice): TvNoticeDestination? = null
        override fun bubbles(notice: Notice): Boolean = !notice.key.startsWith("quiet")
    }

    private fun shown(key: String, at: Long, seen: Boolean, kind: TvNoticeKind = TestKind) =
        TvShownNotice(NoticeEntry(Notice(kind.id, key, at), pending = false, seen = seen), key, kind)

    @Test
    fun `nothing pops when every notice was seen`() {
        assertTrue(tvNoticesToBubble(listOf(shown("a", 1, seen = true)), emptySet()).isEmpty())
        assertTrue(tvNoticesToBubble(emptyList(), emptySet()).isEmpty())
    }

    @Test
    fun `unseen notices pop until this batch was handled`() {
        val list = listOf(shown("a", 2, seen = false), shown("b", 1, seen = false), shown("c", 0, seen = true))
        assertEquals(listOf("a", "b"), tvNoticesToBubble(list, emptySet()).map { it.key })
        val handled = list.filter { !it.entry.seen }.map(::tvNoticeBubbleKey).toSet()
        assertTrue(tvNoticesToBubble(list, handled).isEmpty())
    }

    @Test
    fun `a notice its kind keeps quiet stays in the list without popping`() {
        val list = listOf(shown("quiet-a", 3, seen = false, QuietKind), shown("b", 2, seen = false, QuietKind), shown("c", 1, seen = false))
        assertEquals(listOf("b", "c"), tvNoticesToBubble(list, emptySet()).map { it.key })
    }

    @Test
    fun `a new notice or a later time brings back the whole unseen batch`() {
        val first = listOf(shown("a", 1, seen = false))
        val handled = first.map(::tvNoticeBubbleKey).toSet()
        val added = listOf(shown("b", 2, seen = false)) + first
        assertEquals(listOf("b", "a"), tvNoticesToBubble(added, handled).map { it.key })
        val later = listOf(shown("a", 5, seen = false))
        assertEquals(listOf("a"), tvNoticesToBubble(later, handled).map { it.key })
    }

    private object OtherKind : TvNoticeKind {
        override val id: String = "other"
        override val category: TvNoticeCategory = TvNoticeCategory.Announcement
        override suspend fun title(notice: Notice): String = notice.key
        override fun destination(notice: Notice): TvNoticeDestination? = null
    }

    @Test
    fun `the banner keeps the notices still listed in their latest version`() {
        val banner = listOf(shown("a", 1, seen = false), shown("b", 2, seen = false), shown("c", 3, seen = false))
        // 打开通知弹窗就都算看过了; b 在弹窗里处理掉了, c 又更新过一次
        val listed = listOf(shown("c", 5, seen = true), shown("a", 1, seen = true), shown("d", 4, seen = true))
        val still = tvNoticeBannerStillListed(banner, listed)
        assertEquals(listOf("a", "c"), still.map { it.key }, "the banner order stays, the handled one is gone")
        assertEquals(listOf(1L, 5L), still.map { it.notice.atMillis }, "each one is the latest listed version")
        assertTrue(still.all { it.entry.seen }, "seen but not handled notices stay")
    }

    @Test
    fun `nothing is left for the banner when every notice of it was handled`() {
        val banner = listOf(shown("a", 1, seen = false), shown("b", 2, seen = false))
        assertTrue(tvNoticeBannerStillListed(banner, listOf(shown("c", 3, seen = true))).isEmpty())
        val sameKeyOtherKind = TvShownNotice(NoticeEntry(Notice(OtherKind.id, "a", 1), pending = false, seen = true), "a", OtherKind)
        assertTrue(tvNoticeBannerStillListed(banner.take(1), listOf(sameKeyOtherKind)).isEmpty(), "a key of another kind is another notice")
    }

    @Test
    fun `the banner countdown runs only while it shows and goes on from where it paused`() {
        val time = TestTimeSource()
        val countdown = TvNoticeBannerCountdown(10.seconds, time)
        assertEquals(10.seconds, countdown.remaining, "it does not run before the banner shows")
        countdown.resume()
        time += 4.seconds
        assertEquals(6.seconds, countdown.remaining)
        // 通知弹窗盖住了横幅: 停下
        countdown.pause()
        time += 30.seconds
        assertEquals(6.seconds, countdown.remaining)
        // 弹窗关掉、横幅回来: 接着剩下的走, 不重新计
        countdown.resume()
        countdown.resume()
        time += 2.seconds
        assertEquals(4.seconds, countdown.remaining)
        time += 9.seconds
        assertEquals(Duration.ZERO, countdown.remaining)
    }
}
