/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector

import kotlinx.coroutines.flow.first
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.selector.testFramework.SimpleMediaSelectorTestSuite
import me.him188.ani.app.domain.media.selector.testFramework.runSimpleMediaSelectorTestSuite
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.datasources.api.topic.titles.RawTitleParser
import me.him188.ani.datasources.api.topic.titles.isBonusTitle
import me.him188.ani.datasources.api.topic.titles.parse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 只写着「特典」、没写编号的 BD 特典 ([isBonusTitle]) 看不出含哪几集: 同 BD 分卷一样进已排除
 * ([MediaExclusionReason.UnknownVolumeEpisodes], 未标明集数), 自动选源不挑, 仍可手选.
 */
@OptIn(UnsafeOriginalMediaAccess::class)
class MediaSelectorUnnumberedBonusTest {
    private val parser = RawTitleParser.getDefault()

    private fun SimpleMediaSelectorTestSuite.add(title: String, alliance: String): DefaultMedia = mediaApi.addMedia(
        createTestDefaultMedia(
            mediaId = "dmhy.$title",
            mediaSourceId = "dmhy",
            originalUrl = "https://example.com/${title.hashCode()}",
            download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:${title.hashCode()}"),
            originalTitle = title,
            publishedTime = 0,
            properties = createTestMediaProperties(subtitleLanguageIds = listOf("CHT"), resolution = "720P", alliance = alliance),
            episodeRange = parser.parse(title).episodeRange,
            location = MediaSourceLocation.Online,
            kind = MediaSourceKind.BitTorrent,
        ),
    )

    @Test
    fun `an unnumbered bonus BD is listed as unknown episodes and can be picked by hand`() = runSimpleMediaSelectorTestSuite {
        initSubject("加速世界") {
            aliases("アクセル・ワールド", "Accel World")
            episodeSort = EpisodeSort(13)
            episodeEp = EpisodeSort(13)
        }
        val bonus = add("[Gold][加速世界Accel World][特典][BIG5][BDRip][720P]", alliance = "Gold")
        assertNull(bonus.episodeRange)

        val candidate = selector.filteredCandidates.first().single { it.original === bonus }
        assertIs<MaybeExcludedMedia.Excluded>(candidate)
        assertEquals(MediaExclusionReason.UnknownVolumeEpisodes, candidate.exclusionReason)
        assertTrue(!candidate.exclusionReason.blocksSelection)
        assertNull(selector.trySelectDefault())

        assertTrue(selector.select(bonus))
        assertEquals(bonus, assertNotNull(selector.selected.value))
    }
}
