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

    private fun media(id: String, sourceId: String, kind: MediaSourceKind, resolution: String, languages: List<String>): Media =
        createTestDefaultMedia(
            mediaId = id,
            mediaSourceId = sourceId,
            originalUrl = "https://example.com/$id",
            download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$id"),
            originalTitle = "[组] 番 01 [$resolution]",
            publishedTime = 0,
            properties = createTestMediaProperties(resolution = resolution, alliance = "组", subtitleLanguageIds = languages),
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

    @Test
    fun `the fallback keeps to the categories in the order`() {
        val web = media("web-480", "web", MediaSourceKind.WEB, "480P", listOf("CHT"))
        val btOnly = MediaSelectorSettings.Default.withKindOrder(listOf(SourceCategory.BT))
        assertNull(MediaSelectionDecider.findByPreference(included(web), preference, listOf("组"), context, btOnly))
    }
}
