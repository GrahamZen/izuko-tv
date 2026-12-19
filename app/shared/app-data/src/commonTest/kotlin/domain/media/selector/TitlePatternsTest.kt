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
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TitlePatternsTest {
    private fun media(title: String, alliance: String = "组"): Media = createTestDefaultMedia(
        mediaId = title,
        mediaSourceId = "dmhy",
        originalUrl = "https://example.com",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:1"),
        originalTitle = title,
        publishedTime = 0,
        properties = createTestMediaProperties(alliance = alliance),
        episodeRange = null,
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.BitTorrent,
    )

    private fun patterns(excluded: List<String>? = null, required: List<String>? = null) =
        TitlePatterns(MediaPreference.PlatformDefault.copy(excludedTitlePatterns = excluded, requiredTitlePatterns = required))

    @Test
    fun `nothing is excluded without patterns`() {
        assertFalse(patterns().excludes(media("[组] 番 01")))
        assertFalse(patterns(emptyList(), emptyList()).excludes(media("[组] 番 01")))
    }

    @Test
    fun `an excluded keyword in the title or the line name excludes`() {
        val p = patterns(excluded = listOf("720P", "Baha"))
        assertTrue(p.excludes(media("[组] 番 01 [720P]")))
        assertTrue(p.excludes(media("番 01", alliance = "Baha")))
        assertFalse(p.excludes(media("[组] 番 01 [1080P]")))
    }

    @Test
    fun `required keywords exclude titles matching none of them`() {
        val p = patterns(required = listOf("1080P", "简"))
        assertFalse(p.excludes(media("[组] 番 01 [1080P]")))
        assertFalse(p.excludes(media("[组] 番 01 [简日]")))
        assertTrue(p.excludes(media("[组] 番 01 [720P][繁日]")))
    }

    @Test
    fun `blank patterns are ignored and invalid regexes match literally`() {
        val p = patterns(excluded = listOf("", "  ", "[合集"))
        assertTrue(p.excludes(media("[合集][番]")))
        assertFalse(p.excludes(media("[组] 番 01")))
    }

    @Test
    fun `disc image titles are recognised`() {
        assertTrue(isDiscImageTitle("[BDMV] 番 Vol.1"))
        assertTrue(isDiscImageTitle("番 [BDISO]"))
        assertTrue(isDiscImageTitle("番 DVDISO 合集"))
        assertTrue(isDiscImageTitle("番 原盘"))
        assertTrue(isDiscImageTitle("番 日版原盤"))
        assertFalse(isDiscImageTitle("[组] 番 01 [1080P][简日内嵌]"))
        assertFalse(isDiscImageTitle("Isolation 01"))
    }
}
