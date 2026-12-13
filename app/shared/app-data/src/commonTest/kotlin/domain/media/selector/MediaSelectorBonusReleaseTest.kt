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
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 单独发布的 BD 特典 (「[特典08]」「[EX01]」, 见 [isBonusTitle]) 不是正片的某一集: 选第 13 集时它们集号不符, 自动选源不挑;
 * 捎带特典的合集照旧含这一集. 标题是加速世界 (已完结) 在动漫花园上搜到的形状, 过一遍标题解析再进选源器.
 */
@OptIn(UnsafeOriginalMediaAccess::class)
class MediaSelectorBonusReleaseTest {
    private val parser = RawTitleParser.getDefault()

    private fun SimpleMediaSelectorTestSuite.initAccelWorld(episode: Int) {
        initSubject("加速世界") {
            aliases("アクセル・ワールド", "Accel World")
            episodeSort = EpisodeSort(episode)
            episodeEp = EpisodeSort(episode)
        }
        preferenceApi.mediaSelectorContext.value = preferenceApi.mediaSelectorContext.value.copy(subjectFinished = true)
    }

    private var id = 0

    private fun SimpleMediaSelectorTestSuite.add(title: String, alliance: String, languages: List<String> = listOf("CHT")): DefaultMedia =
        mediaApi.addMedia(
            createTestDefaultMedia(
                mediaId = "dmhy.${id++}",
                mediaSourceId = "dmhy",
                originalUrl = "https://example.com/$id",
                download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:dmhy$id"),
                originalTitle = title,
                publishedTime = 0,
                properties = createTestMediaProperties(subtitleLanguageIds = languages, resolution = "720P", alliance = alliance),
                episodeRange = parser.parse(title).episodeRange,
                location = MediaSourceLocation.Online,
                kind = MediaSourceKind.BitTorrent,
            ),
        )

    private suspend fun SimpleMediaSelectorTestSuite.candidateOf(media: DefaultMedia): MaybeExcludedMedia =
        selector.filteredCandidates.first().single { it.original === media }

    @Test
    fun `numbered bonus releases are not episode 13`() = runSimpleMediaSelectorTestSuite {
        initAccelWorld(episode = 13)
        val bonus = add("[Gold][加速世界Accel World][特典08][BIG5][BDRip][720P]", alliance = "Gold")
        val ex = add("【DHR動研字幕組】[加速世界_Accel World][EX01][繁體外掛字幕][BDrip][1080P][AVC_Hi10P_Flac][MKV]", alliance = "DHR動研字幕組")
        val pack = add("【梦幻恋樱字幕组】★4月新番[Accel World][加速世界][第01-24话][繁简字幕][1280x720][X264][AAC][MKV]", alliance = "梦幻恋樱字幕组", listOf("CHS", "CHT"))
        val withBonus = add("【Sakura❀Cafe&漫猫字幕组】Accel World 加速世界 第01-24话END+OVA+Drama CD 720P_简体字幕（完結合集）", alliance = "Sakura❀Cafe&漫猫字幕组", listOf("CHS"))

        for (media in listOf(bonus, ex)) {
            val candidate = candidateOf(media)
            assertIs<MaybeExcludedMedia.Excluded>(candidate, media.originalTitle)
            assertIs<MediaExclusionReason.EpisodeMismatch>(candidate.exclusionReason, media.originalTitle)
        }
        for (media in listOf(pack, withBonus)) {
            assertIs<MaybeExcludedMedia.Included>(candidateOf(media), media.originalTitle)
        }
        val picked = assertNotNull(selector.trySelectDefault())
        assertTrue(picked in listOf(pack, withBonus), picked.originalTitle)
    }

    @Test
    fun `with only bonus releases nothing is picked`() = runSimpleMediaSelectorTestSuite {
        initAccelWorld(episode = 13)
        add("[Gold][加速世界Accel World][特典08][BIG5][BDRip][720P]", alliance = "Gold")
        add("【DHR動研字幕組】[加速世界_Accel World][EX01][繁體外掛字幕][BDrip][1080P][AVC_Hi10P_Flac][MKV]", alliance = "DHR動研字幕組")
        assertTrue(selector.trySelectDefault() == null)
    }
}
