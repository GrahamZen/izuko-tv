/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector

import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** [MediaSelectionDecider.findPreferred] 只按偏好挑, [MediaSelectionDecider.findByPreference] 挑不出时兜底 */
class MediaSelectionDeciderPreferredTest {
    private val context = MediaSelectorContext.EmptyForPreview.copy(
        sourceCategories = mapOf("bt" to SourceCategory.BT, "web" to SourceCategory.WEB),
    )
    private val preference = MediaPreference.Empty.copy(fallbackResolutions = listOf("1080P"), fallbackSubtitleLanguageIds = listOf("CHS"))

    private fun media(id: String, sourceId: String, kind: MediaSourceKind, resolution: String, languages: List<String>, alliance: String = "组"): Media =
        createTestDefaultMedia(
            mediaId = id,
            mediaSourceId = sourceId,
            originalUrl = "https://example.com/$id",
            download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$id"),
            originalTitle = "[组] 番 01 [$resolution]",
            publishedTime = 0,
            properties = createTestMediaProperties(resolution = resolution, alliance = alliance, subtitleLanguageIds = languages),
            episodeRange = EpisodeRange.single(EpisodeSort(1)),
            location = MediaSourceLocation.Online,
            kind = kind,
        )

    private fun included(vararg media: Media) = media.map {
        MaybeExcludedMedia.Included(it, MatchMetadata(MatchMetadata.SubjectMatchKind.EXACT, MatchMetadata.EpisodeMatchKind.SORT, 100))
    }

    private val settings = MediaSelectorSettings.Default.withKindOrder(listOf(SourceCategory.BT, SourceCategory.WEB))

    @Test
    fun `nothing meeting the preference gives no preferred pick but still a fallback`() {
        val low = media("bt-480", "bt", MediaSourceKind.BitTorrent, "480P", listOf("CHT"))
        val candidates = included(low)
        assertNull(MediaSelectionDecider.findPreferred(candidates, preference, listOf("组"), context, settings))
        assertEquals(low, MediaSelectionDecider.findByPreference(candidates, preference, listOf("组"), context, settings))
    }

    @Test
    fun `a match is the same pick either way`() {
        val low = media("bt-480", "bt", MediaSourceKind.BitTorrent, "480P", listOf("CHT"))
        val good = media("web-1080", "web", MediaSourceKind.WEB, "1080P", listOf("CHS"))
        val candidates = included(low, good)
        assertEquals(good, MediaSelectionDecider.findPreferred(candidates, preference, listOf("组"), context, settings))
        assertEquals(good, MediaSelectionDecider.findByPreference(candidates, preference, listOf("组"), context, settings))
    }

    // 验收 A170: 偏好字幕组里写了不成正则的 (只写「*」、括号不成对): 按字面比, 照常挑, 不抛 (播放与订阅选版本同一处)
    @Test
    fun `a preferred subtitle group that is not a valid pattern is matched as plain text`() {
        val sakura = media("bt-sakura", "bt", MediaSourceKind.BitTorrent, "1080P", listOf("CHS"), alliance = "桜都")
        val meow = media("bt-meow", "bt", MediaSourceKind.BitTorrent, "1080P", listOf("CHS"), alliance = "[喵萌]")
        val candidates = included(sakura, meow)
        val alliances = listOf("桜都", "[喵萌]")
        fun pick(patterns: List<String>) = MediaSelectionDecider.findPreferred(candidates, preference.copy(alliancePatterns = patterns), alliances, context, settings)
        // 一条都对不上的照常挑 (同没写偏好字幕组)
        assertEquals(pick(emptyList()), pick(listOf("*")))
        assertEquals(pick(emptyList()), pick(listOf("(桜都")))
        // 不成正则的照字面对上
        assertEquals(meow, pick(listOf("*", "[喵萌")))
        // 成对: 合法的照旧按正则, 先后照写的
        assertEquals(sakura, pick(listOf("桜.", "喵萌")))
        assertEquals(meow, pick(listOf("喵萌", "桜.")))
    }

    @Test
    fun `the fallback keeps to the categories in the order`() {
        val web = media("web-480", "web", MediaSourceKind.WEB, "480P", listOf("CHT"))
        val btOnly = MediaSelectorSettings.Default.withKindOrder(listOf(SourceCategory.BT))
        assertNull(MediaSelectionDecider.findByPreference(included(web), preference, listOf("组"), context, btOnly))
    }
}
