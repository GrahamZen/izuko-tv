/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import kotlinx.datetime.TimeZone
import me.him188.ani.app.domain.foundation.BangumiOutage
import me.him188.ani.app.domain.notice.Notices
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class TvBangumiOutageNoticeTest {
    @Test
    fun `the start is a clock time today and carries the date otherwise`() {
        val start = Instant.parse("2026-12-05T14:19:00Z").toEpochMilliseconds()
        assertEquals("14:19", outageClockText(start, start + 3 * 3_600_000L, TimeZone.UTC))
        assertEquals("12-05 14:19", outageClockText(start, start + 24 * 3_600_000L, TimeZone.UTC))
    }

    @Test
    fun `the outage length is rounded to whole minutes and split into hours`() {
        assertEquals(0 to 1, outageDuration(10_000L))
        assertEquals(0 to 45, outageDuration(45 * 60_000L + 20_000L))
        assertEquals(4 to 20, outageDuration((4 * 60 + 19) * 60_000L + 40_000L))
        assertEquals(2 to 0, outageDuration(2 * 3_600_000L))
    }

    @Test
    fun `one notice per outage timed at its start with the status page`() {
        val notice = TvBangumiOutageNotice.noticeOf(BangumiOutage(setOf("api.bgm.tv"), 1_000L, "https://bgmstat.us"))
        assertEquals(TvBangumiOutageNotice.id, notice.key)
        assertEquals(1_000L, notice.atMillis)
        assertEquals(mapOf("page" to "https://bgmstat.us", "since" to "1000"), notice.args)
        val unknownStart = TvBangumiOutageNotice.noticeOf(BangumiOutage(setOf("api.bgm.tv"), null, "https://bgmstat.us"))
        assertEquals(Notices.UNKNOWN_TIME, unknownStart.atMillis)
        assertEquals(mapOf("page" to "https://bgmstat.us"), unknownStart.args)
    }
}
