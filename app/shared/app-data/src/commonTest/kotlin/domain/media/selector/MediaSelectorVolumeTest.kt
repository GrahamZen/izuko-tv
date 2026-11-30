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
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.selector.testFramework.SimpleMediaSelectorTestSuite
import me.him188.ani.app.domain.media.selector.testFramework.runSimpleMediaSelectorTestSuite
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.datasources.api.topic.hasSeason
import me.him188.ani.datasources.api.topic.titles.RawTitleParser
import me.him188.ani.datasources.api.topic.titles.parse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * BD 分卷 (Vol.N) 不是季度全集: 看不出含哪几集的进已排除 ([MediaExclusionReason.UnknownVolumeEpisodes]), 自动选源不挑, 仍可手选;
 * 写了集数范围的照范围. 数据是动漫花园与蜜柑上葬送的芙莉莲 (已完结) 搜到的, 标题过一遍标题解析再进选源器.
 */
@OptIn(UnsafeOriginalMediaAccess::class)
class MediaSelectorVolumeTest {
    private val parser = RawTitleParser.getDefault()

    private fun SimpleMediaSelectorTestSuite.initFrieren(episode: Int = 1) {
        initSubject("葬送的芙莉莲") {
            aliases("葬送のフリーレン", "Frieren: Beyond Journey's End", "Sousou no Frieren", "葬送的芙莉蓮")
            episodeSort = EpisodeSort(episode)
            episodeEp = EpisodeSort(episode)
        }
        preferenceApi.mediaSelectorContext.value = preferenceApi.mediaSelectorContext.value.copy(
            subjectFinished = true,
            sourceCategories = mapOf(
                "dmhy" to SourceCategory.BT,
                "mikan" to SourceCategory.BT,
                "girigiri" to SourceCategory.WEB,
                "drive" to SourceCategory.DRIVE,
            ),
        )
    }

    private var id = 0

    private fun SimpleMediaSelectorTestSuite.add(
        title: String,
        sourceId: String = "dmhy",
        alliance: String,
        languages: List<String> = listOf("CHS", "CHT"),
        kind: MediaSourceKind = MediaSourceKind.BitTorrent,
    ): DefaultMedia = mediaApi.addMedia(
        createTestDefaultMedia(
            mediaId = "$sourceId.${id++}",
            mediaSourceId = sourceId,
            originalUrl = "https://example.com/$id",
            download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$sourceId$id"),
            originalTitle = title,
            publishedTime = 0,
            properties = createTestMediaProperties(subtitleLanguageIds = languages, resolution = "1080P", alliance = alliance),
            episodeRange = parser.parse(title).episodeRange,
            location = MediaSourceLocation.Online,
            kind = kind,
        ),
    )

    private class Frieren(val vol7: DefaultMedia, val vol1: DefaultMedia, val volumes: List<DefaultMedia>)

    /** 芙莉莲第 1 集搜到的: 两卷分卷、两个整季合集、一条单集 BT, 加上在线与网盘的第 1 集 */
    private fun SimpleMediaSelectorTestSuite.addFrieren(): Frieren {
        val vol7 = add(
            "[jibaketa合成&壓制][代理商粵語]葬送的芙莉蓮 / Sousou no Frieren - Vol.7 END [粵日雙語+內封繁體中文字幕](BD 1920x1080 x264 AACx2)",
            alliance = "jibaketa合成&壓制", languages = listOf("CHT"),
        )
        val vol1 = add(
            "[jibaketa合成&壓制][代理商粵語]葬送的芙莉蓮 / Sousou no Frieren - Vol.1 [粵日雙語+內封繁體中文字幕](BD 1920x1080 x264 AACx2)",
            alliance = "jibaketa合成&壓制", languages = listOf("CHT"),
        )
        add("[7³ACG] 葬送的芙莉莲/Sousou no Frieren S01 | 01-28+SPx11 [简繁字幕] BDrip 1080p x265 OPUS 2.0", sourceId = "mikan", alliance = "7³ACG")
        add("[Prejudice-Studio] 葬送的芙莉莲 Sousou no Frieren [01-28][BiliBili WEB-DL 1080P AVC 8bit AAC MP4]", alliance = "Prejudice-Studio", languages = listOf("CHS"))
        add("【動漫國字幕組】★10月新番[葬送的芙莉蓮][01][1080P][繁體][MP4]", alliance = "動漫國字幕組", languages = listOf("CHT"))
        add("葬送的芙莉莲 01", sourceId = "girigiri", alliance = "girigiri", languages = listOf("CHS"), kind = MediaSourceKind.WEB)
        add("葬送的芙莉莲/[LoliHouse] Sousou no Frieren - 01 [WebRip 1080p HEVC-10bit AAC].mkv", sourceId = "drive", alliance = "LoliHouse", kind = MediaSourceKind.WEB)
        return Frieren(vol7, vol1, listOf(vol7, vol1))
    }

    private suspend fun SimpleMediaSelectorTestSuite.candidateOf(media: DefaultMedia): MaybeExcludedMedia =
        selector.filteredCandidates.first().single { it.original === media }

    private fun settings(vararg order: SourceCategory) = MediaSelectorSettings.Default.withKindOrder(order.toList())

    private fun assertVolumeNotPicked(settings: MediaSelectorSettings, pickedKind: SourceCategory?) = runSimpleMediaSelectorTestSuite {
        initFrieren()
        val frieren = addFrieren()
        preferenceApi.mediaSelectorSettings.value = settings

        for (volume in frieren.volumes) {
            val candidate = candidateOf(volume)
            assertIs<MaybeExcludedMedia.Excluded>(candidate, volume.originalTitle)
            assertEquals(MediaExclusionReason.UnknownVolumeEpisodes, candidate.exclusionReason)
            assertTrue(!candidate.exclusionReason.blocksSelection)
        }
        val picked = assertNotNull(selector.trySelectDefault())
        assertTrue(picked !in frieren.volumes, picked.originalTitle)
        pickedKind?.let { assertEquals(it, KindOrder.categoryOf(picked, preferenceApi.mediaSelectorContext.value), picked.originalTitle) }

        // 列在已排除里的那卷能手选
        assertTrue(selector.select(frieren.vol7))
        assertEquals(frieren.vol7, selector.selected.value)
    }

    @Test
    fun `with no source type order the volume is not picked`() = assertVolumeNotPicked(settings(), pickedKind = null)

    @Test
    fun `with BT first the volume is not picked`() =
        assertVolumeNotPicked(settings(SourceCategory.BT, SourceCategory.WEB, SourceCategory.DRIVE), pickedKind = SourceCategory.BT)

    @Test
    fun `with only BT and cloud drives the volume is not picked`() =
        assertVolumeNotPicked(settings(SourceCategory.BT, SourceCategory.DRIVE), pickedKind = SourceCategory.BT)

    @Test
    fun `a volume that lists its episodes follows that range`() = runSimpleMediaSelectorTestSuite {
        val title = "[jibaketa合成&壓制][代理商粵語]葬送的芙莉蓮 / Sousou no Frieren - Vol.7 [25-28] [粵日雙語+內封繁體中文字幕](BD 1920x1080 x264 AACx2)"
        initFrieren(episode = 25)
        val vol7 = add(title, alliance = "jibaketa合成&壓制", languages = listOf("CHT"))
        assertIs<MaybeExcludedMedia.Included>(candidateOf(vol7))

        initFrieren(episode = 1)
        val excluded = candidateOf(vol7)
        assertIs<MaybeExcludedMedia.Excluded>(excluded)
        assertIs<MediaExclusionReason.EpisodeMismatch>(excluded.exclusionReason)
    }

    @Test
    fun `a volume that only names specials is still unknown for regular episodes`() = runSimpleMediaSelectorTestSuite {
        initSubject("约会大作战") {
            aliases("デート・ア・ライブ", "DATE A LIVE")
        }
        // 去掉卷号后只认出 OAD: 一集正片都没有, 第 1 集可能就在里面
        val volumes = add("[ANK-Raws] DATE A LIVE VOL.01-06+OAD (BDRIP 1080P x264 Hi10P FLAC)", alliance = "ANK-Raws")
        val range = assertNotNull(volumes.episodeRange)
        assertTrue(range.knownSorts.none { it is EpisodeSort.Normal }, range.toString())
        val candidate = candidateOf(volumes)
        assertIs<MaybeExcludedMedia.Excluded>(candidate)
        assertEquals(MediaExclusionReason.UnknownVolumeEpisodes, candidate.exclusionReason)
    }

    @Test
    fun `real season packs still count as seasons`() = runSimpleMediaSelectorTestSuite {
        initFrieren()
        val s01 = add("[字幕组] 葬送的芙莉莲 Sousou no Frieren S01 [BDRip 1080P][简繁内封]", alliance = "字幕组")
        val labelled = add("[字幕组] 葬送的芙莉莲 第一季 [BDRip 1080P][简繁内封]", alliance = "字幕组")
        val ranged = add("[Prejudice-Studio] 葬送的芙莉莲 Sousou no Frieren [01-28][BiliBili WEB-DL 1080P AVC 8bit AAC MP4]", alliance = "Prejudice-Studio")
        for (pack in listOf(s01, labelled)) {
            assertTrue(pack.episodeRange?.hasSeason() == true, pack.originalTitle)
            assertIs<MaybeExcludedMedia.Included>(candidateOf(pack), pack.originalTitle)
        }
        assertIs<MaybeExcludedMedia.Included>(candidateOf(ranged))
    }
}
