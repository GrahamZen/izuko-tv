/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.selector.SourceCategory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 版本那行底下的一句 ([tvSubscribeVersionDetail]): 每集多大照选源器给的 (合集已照集数均摊), 「通常在电视播出后…更新」只在单集发布、两周以内时写 */
class TvSubscribeVersionDetailTest {
    private val texts = TvSubscribeVersionTexts(
        listing = "", listingCached = "", listed = "", notAired = "", noVersions = "", current = "", auto = "", autoDesc = "", moreBelow = "",
        upTo = "ep %1\$s", size = "%1\$s/ep", earlyDays = "early %1\$dd", earlyHours = "early %1\$dh", lateDays = "late %1\$dd", lateHours = "late %1\$dh",
    )

    private val gb = 1024L * 1024 * 1024

    /** 一个 BT 版本: [pack] = 列到的那一条是合集 (整季打成一个种子), 列到第 [latest] 集, 每集 [size] 大, 比电视晚 [delayHours] */
    private fun bt(pack: Boolean, latest: String, size: Long?, delayHours: Double?) = testVersion(
        "Group", SourceCategory.BT,
        // 合集的线索带整季包的资源 id
        lineage = TorrentLineage("dmhy", if (pack) "pack-1" else null, "Group", "1080P", listOf("CHS")),
        latestSort = latest, delayHours = delayHours, episodeSizeBytes = size, batch = pack,
    )

    @Test
    fun `a season pack is written per episode and without the usual timing`() {
        // 整季 12 集 3.6 GB: 一集约 0.3 GB; 合集的发布时刻是打包的时刻, 不写早晚
        val pack = bt(pack = true, latest = "12", size = 36 * gb / 10 / 12, delayHours = 100 * 24.0)
        val detail = tvSubscribeVersionDetail(pack, texts, "")
        assertTrue(detail.startsWith("ep 12 · 307.2 MB/ep"), detail)
        assertFalse("late" in detail, detail)
        assertFalse(tvSubscribeVersionTimingShown(pack))
    }

    @Test
    fun `a single episode release within two weeks writes how early or late it usually is`() {
        assertEquals("ep 8 · 600.0 MB/ep · late 6h", tvSubscribeVersionDetail(bt(pack = false, latest = "8", size = 600L * 1024 * 1024, delayHours = 6.0), texts, ""))
        assertEquals("BT · ep 8 · early 7d", tvSubscribeVersionDetail(bt(pack = false, latest = "8", size = null, delayHours = -7 * 24.0), texts, "BT"))
        assertTrue(tvSubscribeVersionTimingShown(bt(pack = false, latest = "8", size = null, delayHours = 14 * 24.0)))
    }

    @Test
    fun `the usual timing is written in days only from 24 hours on`() {
        fun timing(hours: Double) = tvSubscribeVersionTiming(hours, texts)
        assertEquals("late 12h", timing(12.0))
        assertEquals("late 23h", timing(23.4))
        assertEquals("late 1d", timing(23.9))
        assertEquals("late 1d", timing(35.9))
        assertEquals("late 2d", timing(41.9))
        assertEquals("late 2d", timing(48.0))
        assertEquals("early 12h", timing(-12.0))
        assertEquals("early 1d", timing(-24.0))
        // 不到一小时的写 1 小时
        assertEquals("late 1h", timing(0.2))
    }

    @Test
    fun `hours and days share one rule`() {
        val hour = 3_600_000L
        assertEquals(TvSubscribeSpan(12, days = false), tvSubscribeSpanOf(12 * hour))
        assertEquals(TvSubscribeSpan(23, days = false), tvSubscribeSpanOf(24 * hour - 1))
        assertEquals(TvSubscribeSpan(1, days = true), tvSubscribeSpanOf(24 * hour))
        assertEquals(TvSubscribeSpan(1, days = true), tvSubscribeSpanOf(47 * hour + 59 * 60_000))
        assertEquals(TvSubscribeSpan(1, days = false), tvSubscribeSpanOf(0))
    }

    @Test
    fun `an estimated span is rounded to the nearest hour or day`() {
        val minute = 60_000L
        val hour = 60 * minute
        assertEquals(TvSubscribeSpan(1, days = false), tvSubscribeSpanAround(0))
        assertEquals(TvSubscribeSpan(12, days = false), tvSubscribeSpanAround(12 * hour + 29 * minute))
        assertEquals(TvSubscribeSpan(13, days = false), tvSubscribeSpanAround(12 * hour + 30 * minute))
        assertEquals(TvSubscribeSpan(23, days = false), tvSubscribeSpanAround(23 * hour + 29 * minute))
        assertEquals(TvSubscribeSpan(1, days = true), tvSubscribeSpanAround(23 * hour + 30 * minute))
        assertEquals(TvSubscribeSpan(1, days = true), tvSubscribeSpanAround(36 * hour - 1))
        assertEquals(TvSubscribeSpan(2, days = true), tvSubscribeSpanAround(36 * hour))
    }

    @Test
    fun `the version list writes the details in two lines with the episode on top`() {
        val version = bt(pack = false, latest = "8", size = 600L * 1024 * 1024, delayHours = 6.0)
        assertEquals("ep 8\n600.0 MB/ep · late 6h", tvSubscribeVersionAside(version, texts, ""))
        assertEquals("BT · ep 8\n600.0 MB/ep · late 6h", tvSubscribeVersionAside(version, texts, "BT"))
        // 没有第二段时只一行
        assertEquals("ep 3", tvSubscribeVersionAside(bt(pack = false, latest = "3", size = null, delayHours = null), texts, ""))
    }

    @Test
    fun `a release long after airing and an unknown delay leave the timing out`() {
        // 完结很久以后才出的存档: 「通常在电视播出后 2732 天更新」没意义
        assertEquals("ep 12", tvSubscribeVersionDetail(bt(pack = false, latest = "12", size = null, delayHours = 2732 * 24.0), texts, ""))
        assertFalse(tvSubscribeVersionTimingShown(bt(pack = false, latest = "12", size = null, delayHours = 15 * 24.0)))
        assertEquals("ep 3", tvSubscribeVersionDetail(bt(pack = false, latest = "3", size = null, delayHours = null), texts, ""))
    }

    @Test
    fun `an unknown latest episode leaves the episode part out`() {
        // 不知道列到第几集 (标题没写集号的合集): 不写半句「更新至第 集」, 其余照写
        val unknown = bt(pack = true, latest = "", size = 600L * 1024 * 1024, delayHours = null)
        assertEquals("600.0 MB/ep", tvSubscribeVersionDetail(unknown, texts, ""))
        assertEquals("BT · 600.0 MB/ep", tvSubscribeVersionDetail(unknown, texts, "BT"))
        assertEquals("BT\n600.0 MB/ep", tvSubscribeVersionAside(unknown, texts, "BT"))
        assertEquals("", tvSubscribeVersionDetail(bt(pack = true, latest = "", size = null, delayHours = null), texts, ""))
        // 知道的照写
        assertEquals("ep 12 · 600.0 MB/ep", tvSubscribeVersionDetail(bt(pack = true, latest = "12", size = 600L * 1024 * 1024, delayHours = null), texts, ""))
    }
}
