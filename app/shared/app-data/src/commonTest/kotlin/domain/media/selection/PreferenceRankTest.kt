/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaPreference.Companion.ANY_FILTER
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 一条资源在偏好里的档: 分辨率、字幕语言、字幕组各在那一列的位置 */
class PreferenceRankTest {
    private fun media(alliance: String, resolution: String = "1080P", languages: List<String> = listOf("CHS")): Media = createTestDefaultMedia(
        mediaId = "$alliance-$resolution",
        mediaSourceId = "dmhy",
        originalUrl = "https://example.com/$alliance",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$alliance"),
        originalTitle = "[$alliance] 孤独摇滚",
        publishedTime = 0,
        properties = createTestMediaProperties(alliance = alliance, resolution = resolution, subtitleLanguageIds = languages),
        episodeRange = null,
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.BitTorrent,
    )

    private val default = MediaPreference.PlatformDefault

    @Test
    fun `resolution and subtitle language are their places in the fallback lists`() {
        // 出厂: 2160P、1440P、1080P、720P; 简中、繁中
        assertEquals(PreferenceRank(2, 0, 0), PreferenceRank.of(media("喵萌"), default))
        assertEquals(PreferenceRank(0, 1, 0), PreferenceRank.of(media("喵萌", resolution = "2160P", languages = listOf("CHT")), default))
        // 不在偏好里的没有档
        assertNull(PreferenceRank.of(media("喵萌", resolution = "480P"), default))
        assertNull(PreferenceRank.of(media("喵萌", languages = listOf("JPN")), default))
        // 这部作品记的分辨率与字幕语言只有那一项; 任意的什么都对得上
        assertNull(PreferenceRank.of(media("喵萌", resolution = "2160P"), default.copy(resolution = "1080P")))
        assertEquals(PreferenceRank(0, 0, 0), PreferenceRank.of(media("喵萌", resolution = "480P", languages = listOf("JPN")), default.copy(resolution = ANY_FILTER, subtitleLanguageId = ANY_FILTER)))
    }

    @Test
    fun `subtitle groups rank by the first pattern they match and unmatched ones come last`() {
        val listed = default.copy(alliancePatterns = listOf("豌豆", "字幕组", "LoliHouse"))
        assertEquals(0, PreferenceRank.of(media("豌豆字幕组"), listed)?.alliance)
        assertEquals(1, PreferenceRank.of(media("北宇治字幕组"), listed)?.alliance)
        assertEquals(2, PreferenceRank.of(media("LoliHouse"), listed)?.alliance)
        assertEquals(3, PreferenceRank.of(media("喵萌奶茶屋"), listed)?.alliance)
        // 那一列空着: 都一档
        assertEquals(0, PreferenceRank.of(media("喵萌奶茶屋"), default)?.alliance)
    }

    @Test
    fun `a group remembered for the work is first and every other group is one tier after it`() {
        val remembered = default.copy(alliance = "豌豆字幕组", alliancePatterns = listOf("喵萌", "LoliHouse"))
        assertEquals(0, PreferenceRank.of(media("豌豆字幕组"), remembered)?.alliance)
        assertEquals(1, PreferenceRank.of(media("喵萌奶茶屋"), remembered)?.alliance)
        assertEquals(1, PreferenceRank.of(media("LoliHouse"), remembered)?.alliance)
    }

    // 验收 A170: 偏好字幕组里写了不成正则的 (只写「*」、方括号不成对): 按字面比, 不抛; 合法的照旧按正则, 先后照写的
    @Test
    fun `a subtitle group pattern that is not a valid regex ranks by plain text`() {
        val listed = default.copy(alliancePatterns = listOf("*", "[喵萌", "Loli.*"))
        assertEquals(0, PreferenceRank.of(media("*组"), listed)?.alliance)
        assertEquals(1, PreferenceRank.of(media("[喵萌]奶茶屋"), listed)?.alliance)
        assertEquals(2, PreferenceRank.of(media("LoliHouse"), listed)?.alliance)
        assertEquals(3, PreferenceRank.of(media("豌豆字幕组"), listed)?.alliance)
    }
}
