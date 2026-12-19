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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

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

    @Test
    fun `site times are read from a bangumi-data month file`() {
        val body = """
            [{"title": "x", "type": "tv", "begin": "2026-10-03T13:30:00.000Z", "broadcast": "R/2026-10-03T13:30:00.000Z/P7D",
              "sites": [{"site": "bangumi", "id": "1"},
                        {"site": "gamer", "id": "2", "begin": "2026-09-26T13:30:00.000Z", "broadcast": "R/2026-09-26T13:30:00.000Z/P7D"}]}]
        """.trimIndent()
        val items = Json { ignoreUnknownKeys = true }.decodeFromString(ListSerializer(BangumiDataItem.serializer()), body)
        assertEquals(168.hours, items.single().streamLead())
    }
}
