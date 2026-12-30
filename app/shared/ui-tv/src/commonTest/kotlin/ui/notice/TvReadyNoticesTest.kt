/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import me.him188.ani.app.domain.subscription.schedule.basicReminderKey
import me.him188.ani.app.domain.tvremote.KnownTv
import me.him188.ani.app.domain.tvremote.TvReadyEpisodes
import me.him188.ani.app.domain.tvremote.TvRemoteNotice
import me.him188.ani.app.ui.downloads.TvSubscribeNewEpisodes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvReadyNoticesTest {
    private fun ready(subjectId: Int, vararg episodes: Int, seen: Boolean = false) = TvRemoteNotice(
        key = "subscription.newEpisode:$subjectId", kind = "subscription.newEpisode", title = "", atMillis = 1, seen = seen,
        ready = TvReadyEpisodes(subjectId, episodes.toList(), episodes.map { it.toString() }),
    )

    private fun key(subjectId: Int, episodeId: Int) = basicReminderKey(subjectId, episodeId)

    private fun plan(
        ready: List<TvRemoteNotice>,
        records: List<TvReadyRecord> = emptyList(),
        inTray: Set<String> = emptySet(),
        downloadedHere: Set<Int> = emptySet(),
        post: Boolean = true,
    ) = planTvReady(ready, records, inTray, downloadedHere, post)

    private fun TvReadyPlan.posted() = post.map { it.ready!!.subjectId }

    @Test
    fun `an episode is told once`() {
        val first = plan(listOf(ready(1, 8)))
        assertEquals(listOf(1), first.posted())
        assertEquals(listOf(TvReadyRecord(key(1, 8), told = true)), first.records)
        assertEquals(emptyList(), plan(listOf(ready(1, 8)), first.records).posted())
        // 同一批又下好了一集: 再说一次, 两集都写上
        val second = plan(listOf(ready(1, 8, 9)), first.records)
        assertEquals(listOf(1), second.posted())
        assertEquals(setOf(key(1, 8), key(1, 9)), second.records.filter { it.told }.map { it.key }.toSet())
    }

    @Test
    fun `what is already there while the app is open is only noted`() {
        val open = plan(listOf(ready(1, 8)), post = false)
        assertEquals(emptyList(), open.posted())
        assertEquals(listOf(TvReadyRecord(key(1, 8), told = false)), open.records)
        // 之后退到后台也不补发
        assertEquals(emptyList(), plan(listOf(ready(1, 8)), open.records).posted())
        // 在应用里弹了横幅的算告诉过
        assertEquals(listOf(TvReadyRecord(key(1, 8), told = true)), open.records.telling(listOf(TvReadyEpisodes(1, listOf(8), listOf("8")))))
    }

    @Test
    fun `episodes seen on the tv or downloaded on this device are not posted`() {
        assertEquals(emptyList(), plan(listOf(ready(1, 8, seen = true))).posted())
        assertEquals(listOf(2), plan(listOf(ready(1, 8), ready(2, 3)), downloadedHere = setOf(1)).posted())
    }

    @Test
    fun `a notification goes away once its episode is watched or the notice is seen`() {
        val one = TvReadyKeys.idOf(TvReadyEpisodes(1, listOf(8), listOf("8")), 5)
        val two = TvReadyKeys.idOf(TvReadyEpisodes(2, listOf(3), listOf("3")), 5)
        val records = listOf(TvReadyRecord(key(1, 8), told = true), TvReadyRecord(key(2, 3), told = true))
        assertEquals(emptySet(), plan(listOf(ready(1, 8), ready(2, 3)), records, setOf(one, two)).remove)
        assertEquals(setOf(one), plan(listOf(ready(2, 3)), records, setOf(one, two)).remove)
        assertEquals(setOf(two), plan(listOf(ready(1, 8), ready(2, 3, seen = true)), records, setOf(one, two)).remove)
    }

    @Test
    fun `the payload leads back to the episode and the tv`() {
        val id = TvReadyKeys.idOf(TvReadyEpisodes(1, listOf(8, 9), listOf("8", "9")), 1_700_000_000_000)
        assertEquals("tv-ready-1-8-1700000000000", id)
        assertEquals(1 to 8, TvReadyKeys.episodeOf(id))
        val byId = TvReadyKeys.parse(TvReadyKeys.payloadOf(id, KnownTv("http://10.0.0.5:8080/token/", "TV", tvId = "a-b@c")))!!
        assertEquals(Triple(1, 8, "a-b@c"), Triple(byId.subjectId, byId.episodeId, byId.tv))
        // 还没问到编号的电视照地址认, 不带 token
        val payload = TvReadyKeys.payloadOf(id, KnownTv("http://10.0.0.5:8080/token/"))
        assertEquals("$id@10.0.0.5:8080", payload)
        val learned = KnownTv("http://10.0.0.5:8080/token/", "TV", tvId = "a-b@c")
        assertTrue(TvReadyKeys.isTv(learned, "10.0.0.5:8080"))
        assertTrue(TvReadyKeys.isTv(learned, byId.tv))
        assertFalse(TvReadyKeys.isTv(learned, "10.0.0.6:8080"))
        assertTrue(TvReadyKeys.isPayload(payload))
        assertNull(TvReadyKeys.parse("subscription-1-8"))
        assertNull(TvReadyKeys.parse("tv-ready-x"))
    }

    @Test
    fun `records survive being written down`() {
        val records = listOf(TvReadyRecord(key(1, 8), told = true), TvReadyRecord(key(2, 3), told = false))
        assertEquals(records, decodeTvReadyRecords(encodeTvReadyRecords(records)))
        assertEquals(emptyList(), decodeTvReadyRecords(""))
    }

    @Test
    fun `the notice of this device gives way unless it downloaded the episode itself`() {
        fun own(downloaded: Boolean) =
            TvSubscribeNewEpisodeNotice.noticesOf(listOf(TvSubscribeNewEpisodes(1, "work", listOf(8 to "8", 9 to "9"), 5L, downloaded = downloaded))).single()
        val told = setOf(key(1, 8), key(1, 9))
        assertTrue(TvReadyNotices.covers(own(downloaded = false), told))
        assertFalse(TvReadyNotices.covers(own(downloaded = false), setOf(key(1, 8))))
        assertFalse(TvReadyNotices.covers(own(downloaded = true), told))
        assertFalse(TvReadyNotices.covers(own(downloaded = false), emptySet()))
    }
}
