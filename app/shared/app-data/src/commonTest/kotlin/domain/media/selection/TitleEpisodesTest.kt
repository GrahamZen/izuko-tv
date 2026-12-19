/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.TestSubjectCollections
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals

/** 验收 A172: 「更换资源」列表大字下面的小字照资源标题认出的集数写 ([titleEpisodesOf]); 列表那一刻只有标题, 不取种子信息 */
class TitleEpisodesTest {
    private fun media(range: EpisodeRange?): Media = createTestDefaultMedia(
        mediaId = "dmhy.1",
        mediaSourceId = "dmhy",
        originalUrl = "https://example.com/1",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:1"),
        originalTitle = "[Group] Show",
        publishedTime = 0,
        properties = createTestMediaProperties(),
        episodeRange = range,
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.BitTorrent,
    )

    private fun episode(id: Int, sort: EpisodeSort, ep: Int?, type: EpisodeType = EpisodeType.MainStory) =
        EpisodeCollectionInfo(EpisodeInfo(id, type, sort = sort, ep = ep?.let { EpisodeSort(it) }), UnifiedCollectionType.WISH)

    /** 第二季: 系列第 13–24 集, 本季第 1–12 集; 还有一个特典 SP1 */
    private val secondSeason: SubjectCollectionInfo = TestSubjectCollections.first().copy(
        episodes = (1..12).map { episode(2000 + it, EpisodeSort(12 + it), it) } + episode(2099, EpisodeSort(1), null, EpisodeType.SP),
    )

    private fun of(range: EpisodeRange?, subject: SubjectCollectionInfo? = secondSeason) = titleEpisodesOf(media(range), subject)

    private fun episodeInfo(id: Int) = secondSeason.episodes.first { it.episodeInfo.episodeId == id }.episodeInfo

    @Test
    fun `a single episode title is matched to the episode by its series number or else by its number in the season`() {
        assertEquals(TitleEpisodes.Single(EpisodeSort(22), episodeInfo(2010), bySeasonNumber = false), of(EpisodeRange.single(EpisodeSort(22))))
        assertEquals(TitleEpisodes.Single(EpisodeSort(10), episodeInfo(2010), bySeasonNumber = true), of(EpisodeRange.single(EpisodeSort(10))))
        // 本季第 1 集, 不是特典 SP1
        assertEquals(TitleEpisodes.Single(EpisodeSort(1), episodeInfo(2001), bySeasonNumber = true), of(EpisodeRange.single(EpisodeSort(1))))
        // 对不上这部的哪一集; 不知道这部的分集
        assertEquals(TitleEpisodes.Single(EpisodeSort(30), null, bySeasonNumber = false), of(EpisodeRange.single(EpisodeSort(30))))
        assertEquals(TitleEpisodes.Single(EpisodeSort(22), null, bySeasonNumber = false), of(EpisodeRange.single(EpisodeSort(22)), subject = null))
    }

    @Test
    fun `a pack says it is a pack with the episodes it covers`() {
        assertEquals(TitleEpisodes.Pack(EpisodeSort(1), EpisodeSort(12), 12, hasSpecials = false), of(EpisodeRange.range(1, 12)))
        assertEquals(TitleEpisodes.Pack(EpisodeSort(1), EpisodeSort(12), 12, hasSpecials = false), of(EpisodeRange.combined(EpisodeRange.range(1, 6), EpisodeRange.range(7, 12))))
        assertEquals(
            TitleEpisodes.Pack(EpisodeSort(13), EpisodeSort(24), 12, hasSpecials = true),
            of(EpisodeRange.combined(EpisodeRange.range(13, 24), EpisodeRange.single(EpisodeSort(1, EpisodeType.SP)))),
        )
    }

    @Test
    fun `a season pack specials only and a title without episodes are told apart`() {
        assertEquals(TitleEpisodes.WholeSeason(2), of(EpisodeRange.Season(2)))
        assertEquals(TitleEpisodes.WholeSeason(null), of(EpisodeRange.unknownSeason()))
        assertEquals(TitleEpisodes.Specials(listOf(EpisodeSort(1, EpisodeType.SP))), of(EpisodeRange.single(EpisodeSort(1, EpisodeType.SP))))
        assertEquals(TitleEpisodes.Unknown, of(null))
        assertEquals(TitleEpisodes.Unknown, of(EpisodeRange.empty()))
    }
}
