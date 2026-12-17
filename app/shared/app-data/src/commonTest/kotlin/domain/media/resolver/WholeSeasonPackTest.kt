/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.resolver

import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.titles.RawTitleParser
import me.him188.ani.datasources.api.topic.titles.parse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 标题没写集数的 BT 整包: 种子里的视频比正片少、一个都对不上时没有这一集 ([WholeSeasonPack]) */
class WholeSeasonPackTest {
    /** 标题 [release] 的资源里第 [episode] 集取哪个文件; 这部有 [mainEpisodes] 集正片 (0 = 不知道), 分集名 [title] */
    private fun pick(release: String, files: List<String>, episode: Int, mainEpisodes: Int, sort: Int = episode, title: String = "转学生"): String? {
        val range = RawTitleParser.getDefault().parse(release, null).episodeRange
        return TorrentMediaResolver.selectVideoFileEntry(
            files, { this }, episodeTitles = listOf(title), EpisodeSort(sort), EpisodeSort(episode),
            expectedVideos = WholeSeasonPack.expectedVideos(range, EpisodeSort(sort), EpisodeSort(episode), mainEpisodes),
        )
    }

    private val liveTitle = "[Group] Show Band LIVE -Stars- [BDRip 1080p HEVC-10bit FLAC]"

    /** 名字里的 10bit、x2 不是集号 */
    private val live = listOf("[Group] Show Band LIVE -Stars- [BDRip 1080p HEVC-10bit FLAC ASSx2].mkv", "Fonts.7z")
    private val seasonTitle = "[Group] Show [BDRip 1080p HEVC-10bit FLAC][Fin]"

    @Test
    fun `a concert packed without episode numbers has none of the episodes`() {
        for (episode in 1..12) assertNull(pick(liveTitle, live, episode, mainEpisodes = 12))
        // 分集没有中文名
        assertNull(pick(liveTitle, live, episode = 3, mainEpisodes = 12, title = ""))
        // 第二季 (系列第 13-24 集) 一样
        assertNull(pick(liveTitle, live, episode = 2, mainEpisodes = 12, sort = 14))
    }

    @Test
    fun `openings and previews do not count as episodes`() {
        val files = live + (1..12).map { "[Group] Show Band LIVE [NCOP$it].mkv" } + "[Group] Show Band LIVE [Preview].mkv"
        assertNull(pick(liveTitle, files, episode = 3, mainEpisodes = 12))
    }

    @Test
    fun `a whole season without numbers in its title is picked by file name`() {
        val files = (1..12).map { "[Group] Show [${it.toString().padStart(2, '0')}][1080p].mkv" }
        assertEquals(files[4], pick(seasonTitle, files, episode = 5, mainEpisodes = 12))
        // 只发了前 6 集的: 有的照取, 没有的就是没有
        assertEquals(files[4], pick(seasonTitle, files.take(6), episode = 5, mainEpisodes = 12))
        assertNull(pick(seasonTitle, files.take(6), episode = 7, mainEpisodes = 12))
    }

    @Test
    fun `the first video is still taken when nothing shows that the episode is missing`() {
        val film = listOf("Show.mkv")
        // 剧场版: 正片就一集
        assertEquals("Show.mkv", pick(seasonTitle, film, episode = 1, mainEpisodes = 1))
        // 不知道正片集数
        assertEquals("Show.mkv", pick(seasonTitle, film, episode = 3, mainEpisodes = 0))
        // 单集资源, 文件名没写集数
        assertEquals("Show.mkv", pick("[Group] Show - 03 [1080p]", film, episode = 3, mainEpisodes = 12))
        // 视频够数, 文件名看不出集数
        val unnamed = ('a'..'l').map { "Show $it.mkv" }
        assertEquals("Show a.mkv", pick(seasonTitle, unnamed, episode = 3, mainEpisodes = 12))
    }

    @Test
    fun `only a title that claims the season without listing the episode is checked`() {
        fun expected(range: EpisodeRange?) = WholeSeasonPack.expectedVideos(range, EpisodeSort(3), EpisodeSort(3), mainEpisodeCount = 12)
        assertEquals(12, expected(EpisodeRange.unknownSeason()))
        assertEquals(12, expected(EpisodeRange.season(1)))
        assertEquals(0, expected(null))
        assertEquals(0, expected(EpisodeRange.single(EpisodeSort(3))))
        assertEquals(0, expected(EpisodeRange.range(1, 12)))
        // 「01-12 + 剧场版」: 写明了有这一集
        assertEquals(0, expected(EpisodeRange.combined(EpisodeRange.range(1, 12), EpisodeRange.unknownSeason())))
    }
}
