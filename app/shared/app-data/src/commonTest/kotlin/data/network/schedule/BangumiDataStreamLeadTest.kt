/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.network.schedule

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class BangumiDataStreamLeadTest {
    private fun item(tv: String?, vararg sites: Pair<String, String?>) =
        BangumiDataItem(begin = tv, sites = sites.map { (site, begin) -> BangumiDataSite(site, "", begin) })

    @Test
    fun `the earliest streaming site gives the lead`() {
        val lead = item(
            "2026-10-03T13:30:00.000Z",
            "bangumi" to null,
            "gamer" to "2026-09-26T13:30:00.000Z",
            "netflix" to "2026-10-01T13:30:00.000Z",
        ).streamLead()
        assertEquals(168.hours, lead)
    }

    @Test
    fun `a site start years ahead is taken as a mistake`() {
        val lead = item(
            "2026-07-04T11:30:00.000Z",
            "muse_tw" to "2022-04-22T15:00:34.000Z",
            "crunchyroll" to "2026-07-03T11:30:00.000Z",
        ).streamLead()
        assertEquals(24.hours, lead)
    }

    @Test
    fun `no lead when sites start with or after the broadcast or have no time`() {
        val later = item(
            "2026-10-03T13:30:00.000Z",
            "bilibili" to "2026-10-03T14:00:00.000Z",
            "dmhy" to null,
            "unext" to "",
        )
        assertEquals(Duration.ZERO, later.streamLead())
        assertEquals(Duration.ZERO, item(null, "gamer" to "2026-09-26T13:30:00.000Z").streamLead())
    }

    @Test
    fun `A218 a site nobody releases from does not count as early`() {
        val only = item("2026-10-09T14:30:00.000Z", "unext" to "2026-09-18T00:00:00.000Z", "gamer" to "2026-10-09T16:00:00.000Z")
        assertEquals(Duration.ZERO, only.streamLead())
        val withAnother = item("2026-10-06T15:00:00.000Z", "unext" to "2026-09-18T00:00:00.000Z", "crunchyroll" to "2026-10-04T15:00:00.000Z")
        assertEquals(48.hours, withAnother.streamLead())
    }

    // ---- 资源跟着发的站点比电视晚多久

    @Test
    fun `the earliest site that resources follow gives the offset`() {
        val tv = "2026-10-06T15:00:00.000Z"
        assertEquals(30.minutes, item(tv, "gamer" to "2026-10-06T16:30:00.000Z", "crunchyroll" to "2026-10-06T15:30:00.000Z").siteOffset())
        assertEquals((-168).hours, item(tv, "gamer" to "2026-09-29T15:00:00.000Z", "viu" to "2026-10-06T15:00:00.000Z").siteOffset())
        // 日本的站点、Netflix 与 ABEMA 不算
        assertNull(item(tv, "danime" to tv, "unext" to tv, "nicovideo" to tv, "netflix" to "2026-10-05T17:00:00.000Z", "abema" to tv).siteOffset())
        assertNull(item(null, "gamer" to tv).siteOffset())
    }

    @Test
    fun `a site more than three hours after the broadcast or a month before it does not count`() {
        val tv = "2026-10-06T15:00:00.000Z"
        assertEquals(3.hours, item(tv, "gamer" to "2026-10-06T18:00:00.000Z").siteOffset())
        assertNull(item(tv, "gamer" to "2026-10-13T15:00:00.000Z").siteOffset())
        assertNull(item(tv, "viu" to "2026-10-06T18:01:00.000Z").siteOffset())
        assertNull(item(tv, "muse_tw" to "2022-04-22T15:00:34.000Z").siteOffset())
    }

    @Test
    fun `the cache keeps both numbers and tells works without such a site apart`() {
        val cache = AnimeScheduleCache(streamLeads = mapOf(1 to 3_600_000L, 2 to 0L), siteOffsets = mapOf(1 to -3_600_000L))
        assertEquals(mapOf(1 to SiteTimes(1.hours, (-1).hours), 2 to SiteTimes()), cache.siteTimes())
        assertEquals(SiteTimes(), cache.siteTimesOf(3))
    }

    @Test
    fun `site times are read from a bangumi-data month file`() {
        val body = """
            [{"title": "x", "type": "tv", "begin": "2026-10-03T13:30:00.000Z", "broadcast": "R/2026-10-03T13:30:00.000Z/P7D",
              "sites": [{"site": "bangumi", "id": "1"},
                        {"site": "gamer", "id": "2", "begin": "2026-09-26T13:30:00.000Z", "broadcast": "R/2026-09-26T13:30:00.000Z/P7D"}]}]
        """.trimIndent()
        val items = Json { ignoreUnknownKeys = true }.decodeFromString(ListSerializer(BangumiDataItem.serializer()), body)
        assertEquals(168.hours, items.single().streamLead())
        assertEquals((-168).hours, items.single().siteOffset())
    }
}
