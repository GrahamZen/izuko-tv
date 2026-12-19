/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.episode

import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectRecurrence
import me.him188.ani.app.data.network.schedule.SiteTimes
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class EpisodeTimelineTest {
    /** 每周六 23:00 (日本时间) 播, 第 1 集 10 月 3 日 */
    private val weekly = SubjectRecurrence(Instant.parse("2026-10-03T23:00:00+09:00"), 7.days)
    private val doublePremiere = SubjectTimeHints(doublePremiere = true)

    private fun episode(sort: Int, date: PackedDate, type: EpisodeType = EpisodeType.MainStory) =
        EpisodeInfo(100 + sort, type, airDate = date, sort = EpisodeSort(sort), ep = EpisodeSort(sort))

    private fun timeline(dates: List<PackedDate>, hints: SubjectTimeHints = SubjectTimeHints.None, recurrence: SubjectRecurrence? = weekly) =
        EpisodeTimeline.of(dates.mapIndexed { index, date -> episode(index + 1, date) }, recurrence, hints)

    private fun EpisodeTimeline.tvAirOf(sort: Int) = get(100 + sort)?.tvAir?.instant

    private fun at(iso: String) = Instant.parse(iso)

    // ---- 首周连播

    @Test
    fun `a double premiere recorded a week late moves the second and later episodes a week earlier`() {
        val times = timeline(listOf(PackedDate(2026, 10, 3), PackedDate(2026, 10, 10), PackedDate(2026, 10, 17)), hints = doublePremiere)
        assertEquals(at("2026-10-03T23:00:00+09:00"), times.tvAirOf(1))
        assertEquals(at("2026-10-03T23:00:00+09:00"), times.tvAirOf(2), "第 2 集跟第 1 集同一刻")
        assertEquals(at("2026-10-10T23:00:00+09:00"), times.tvAirOf(3))
        assertEquals(PackedDate(2026, 10, 3), times.airDateOf(episode(1, PackedDate(2026, 10, 3))))
        assertEquals(PackedDate(2026, 10, 10), times.airDateOf(episode(3, PackedDate(2026, 10, 17))), "界面写的日期也跟着提前")
    }

    @Test
    fun `a double premiere with only dates moves by whole days`() {
        val times = timeline(listOf(PackedDate(2026, 10, 3), PackedDate(2026, 10, 10)), hints = doublePremiere, recurrence = null)
        assertEquals(EpisodeAirTime(at("2026-10-03T00:00:00+09:00"), exact = false), times[102]?.tvAir)
    }

    @Test
    fun `a double premiere already recorded on one day stays as recorded`() {
        val times = timeline(listOf(PackedDate(2026, 10, 3), PackedDate(2026, 10, 3), PackedDate(2026, 10, 10)), hints = doublePremiere)
        assertEquals(at("2026-10-03T23:00:00+09:00"), times.tvAirOf(2))
        assertEquals(at("2026-10-10T23:00:00+09:00"), times.tvAirOf(3))
    }

    @Test
    fun `a show outside the double premiere table stays as recorded`() {
        val times = timeline(listOf(PackedDate(2026, 10, 3), PackedDate(2026, 10, 10)))
        assertEquals(at("2026-10-10T23:00:00+09:00"), times.tvAirOf(2))
    }

    @Test
    fun `specials keep their own dates in a double premiere`() {
        val special = episode(50, PackedDate(2026, 12, 25), EpisodeType.SP)
        val times = EpisodeTimeline.of(
            listOf(special, episode(2, PackedDate(2026, 10, 10)), episode(1, PackedDate(2026, 10, 3))),
            recurrence = null, doublePremiere,
        )
        assertEquals(at("2026-12-25T00:00:00+09:00"), times[150]?.tvAir?.instant)
        assertEquals(at("2026-10-03T00:00:00+09:00"), times[102]?.tvAir?.instant, "不照列表的先后, 照集号")
    }

    // ---- 播出与首发

    @Test
    fun `an episode with only a date counts as aired when that day in Japan ends`() {
        val times = assertNotNull(timeline(listOf(PackedDate(2026, 10, 3)), recurrence = null)[101])
        assertEquals(at("2026-10-04T00:00:00+09:00").toEpochMilliseconds(), times.airedAtMillis)
        assertEquals(times.airedAtMillis, times.releaseMillis)
    }

    @Test
    fun `an episode with a clock time counts as aired at that moment`() {
        val times = assertNotNull(timeline(listOf(PackedDate(2026, 10, 3)))[101])
        assertEquals(at("2026-10-03T23:00:00+09:00").toEpochMilliseconds(), times.airedAtMillis)
        assertEquals(times.airedAtMillis, times.releaseMillis)
    }

    @Test
    fun `a platform ahead of TV moves the release but not the TV time`() {
        val ahead = SubjectTimeHints(streamLead = 3.days)
        val exact = assertNotNull(timeline(listOf(PackedDate(2026, 10, 3)), hints = ahead)[101])
        assertEquals(at("2026-09-30T23:00:00+09:00").toEpochMilliseconds(), exact.releaseMillis)
        assertEquals(at("2026-10-03T23:00:00+09:00").toEpochMilliseconds(), exact.airedAtMillis)
        val dateOnly = assertNotNull(timeline(listOf(PackedDate(2026, 10, 3)), hints = ahead, recurrence = null)[101])
        assertEquals(at("2026-09-30T00:00:00+09:00").toEpochMilliseconds(), dateOnly.releaseMillis)
    }

    @Test
    fun `an episode without a date has no times`() {
        val times = timeline(listOf(PackedDate(2026, 10, 3), PackedDate.Invalid), hints = doublePremiere)
        assertNull(times[102])
        assertNull(times[999], "不是这部的集")
    }

    @Test
    fun `released and upcoming follow the release and neither holds without a date`() {
        val ahead = timeline(listOf(PackedDate(2026, 10, 3), PackedDate.Invalid), hints = SubjectTimeHints(streamLead = 3.days))
        val release = at("2026-09-30T23:00:00+09:00")
        assertTrue(ahead.isUpcoming(101, release - 1.minutes))
        assertFalse(ahead.isReleased(101, release - 1.minutes))
        assertTrue(ahead.isReleased(101, release), "电视还没播, 平台已经上线")
        assertFalse(ahead.isUpcoming(101, release))
        assertFalse(ahead.isReleased(102, release), "没写日期: 不当播了")
        assertFalse(ahead.isUpcoming(102, release), "也不当没播")
    }

    // ---- 资源比首发晚多久

    private fun lagOf(lags: List<Duration>, siteLag: Duration = Duration.ZERO, streamLead: Duration = Duration.ZERO) = ReleaseLag.of(lags, siteLag, streamLead)

    @Test
    fun `the shortest lag of the last four episodes counts once two are known`() {
        assertEquals(1.hours, lagOf(listOf(5.hours, 1.hours, 3.hours)))
        assertEquals(2.hours, lagOf(listOf(1.hours, 5.hours, 2.hours, 3.hours, 4.hours)), "只照最近 4 集")
        assertEquals(2.hours, lagOf(listOf(2.hours, 40.hours), siteLag = 30.minutes), "记够了不看站点")
        assertEquals(30.minutes, lagOf(listOf(5.hours), siteLag = 30.minutes), "只记着一集的照站点")
        assertEquals(Duration.ZERO, lagOf(listOf(5.hours)))
        assertEquals(Duration.ZERO, lagOf(emptyList()))
    }

    @Test
    fun `the lag stays between the release and a day after it airs on tv`() {
        assertEquals(Duration.ZERO, lagOf(listOf((-7).days, 1.hours)))
        assertEquals(24.hours, lagOf(listOf(50.hours, 60.hours)))
        // 平台早 45 小时上线, 资源等电视播出才出 (比首发晚 47 小时)
        assertEquals(47.hours, lagOf(listOf(47.hours, 48.hours), streamLead = 45.hours))
        assertEquals(69.hours, lagOf(listOf(119.hours, 120.hours), streamLead = 45.hours))
        // 资源跟着平台出的照旧不等
        assertEquals(Duration.ZERO, lagOf(listOf(Duration.ZERO, (-1).hours), streamLead = 168.hours))
    }

    @Test
    fun `the lag of the sites is counted from the tv broadcast`() {
        val exact = EpisodeAirTime(Instant.parse("2026-10-06T15:00:00Z"), exact = true)
        val dateOnly = EpisodeAirTime(Instant.parse("2026-10-05T15:00:00Z"), exact = false)
        // 站点比电视晚半小时; 只知道日期的那天过完才算首发, 早过了
        assertEquals(30.minutes, EpisodeTimes(exact, siteOffset = 30.minutes).siteLag)
        assertEquals(Duration.ZERO, EpisodeTimes(dateOnly, siteOffset = 30.minutes).siteLag)
        // 平台早一周: 跟着发的站点就是它, 或比它晚 (跟电视那个钟点)
        assertEquals(Duration.ZERO, EpisodeTimes(exact, 168.hours, siteOffset = (-168).hours).siteLag)
        assertEquals(76.hours, EpisodeTimes(exact, 75.hours, siteOffset = 1.hours).siteLag)
        assertEquals(76.hours, EpisodeTimes(dateOnly, 75.hours, siteOffset = 1.hours).siteLag)
        // 没有跟着发的站点: 有平台先上线的照电视, 没有的照首发
        assertEquals(75.hours, EpisodeTimes(exact, 75.hours).siteLag)
        assertEquals(Duration.ZERO, EpisodeTimes(exact).siteLag)
        // 比首发还早的不算提前
        assertEquals(Duration.ZERO, EpisodeTimes(exact, siteOffset = (-2).hours).siteLag)
    }

    // ---- 提示

    @Test
    fun `hints join the site times with the double premiere table`() {
        val sites = mapOf(1 to SiteTimes(3.hours, (-3).hours), 2 to SiteTimes(), 4 to SiteTimes(siteOffset = 1.hours))
        val expected = mapOf(
            1 to SubjectTimeHints(3.hours, doublePremiere = true, siteOffset = (-3).hours),
            3 to SubjectTimeHints(doublePremiere = true),
            4 to SubjectTimeHints(siteOffset = 1.hours),
        )
        assertEquals(expected, EpisodeTimeHints.hintsOf(sites, setOf(1, 3)))
    }
}
