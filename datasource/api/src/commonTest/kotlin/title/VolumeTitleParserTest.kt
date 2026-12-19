/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.datasources.api.title

import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.topic.contains
import me.him188.ani.datasources.api.topic.titles.isVolumeTitle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** BD 分卷 (Vol.N) 不是季度全集, 见 [isVolumeTitle] */
class VolumeTitleParserTest : PatternBasedTitleParserTestSuite() {
    @Test
    fun `a BD volume without episode numbers is not a season pack`() {
        val r = parse("[jibaketa合成&壓制][代理商粵語]葬送的芙莉蓮 / Sousou no Frieren - Vol.7 END [粵日雙語+內封繁體中文字幕](BD 1920x1080 x264 AACx2)")
        assertNull(r.episodeRange)
        assertEquals("1080P", r.resolution.toString())
        assertNull(parse("[ReinForce] 未来日记 Mirai Nikki - Vol.6 (BDRip 1920x1080 x264 FLAC)").episodeRange)
        assertNull(parse("[Drei-Raws][未来日记_Mirai_Nikki][Vol.3-Vol.4][BDRip][1920x1080][AVC_Hi10p_FLACx2]").episodeRange)
        assertNull(parse("[字幕组] 某番 Volume 2 [BDRip 1080P]").episodeRange)
        assertNull(parse("[字幕组] 某番 VOL 2 [Blu-Ray 1080P]").episodeRange)
    }

    @Test
    fun `volume numbers are not episode numbers`() {
        // 9 卷收了 26 集: 卷号不是集号
        assertNull(parse("【四魂制作组】[Mirai Nikki 未来日记][BDRIP][Vol.1-9][BIG5_GB][720P_MKV]").episodeRange)
        assertNull(parse("[ANK-Raws] DATE A LIVE VOL.02-03 (BDRIP 1080P x264 Hi10P FLAC)").episodeRange)
        assertEquals("07..07", parse("[字幕组] 某番 Vol 2 - 07 [1080P]").episodeRange.toString())
    }

    @Test
    fun `a BD volume that lists its episodes keeps that range`() {
        val r = parse("[jibaketa合成&壓制][代理商粵語]葬送的芙莉蓮 / Sousou no Frieren - Vol.7 [25-28] [粵日雙語+內封繁體中文字幕](BD 1920x1080 x264 AACx2)")
        assertEquals("25..28", r.episodeRange.toString())
        assertEquals("25..28", parse("[字幕组] 某番 Vol 7 [25-28][BDRip 1080P]").episodeRange.toString())
    }

    @Test
    fun `real season packs are still seasons`() {
        assertEquals("S1", parse("[字幕组] 葬送的芙莉莲 Sousou no Frieren S01 [BDRip 1080P]").episodeRange.toString())
        // 没有集数也没有卷号的 BD 照旧当季度全集 (「第一季」本来就认成季号不明的一季)
        assertEquals("S?", parse("[字幕组] 葬送的芙莉莲 第一季 [BDRip 1080P][简繁内封]").episodeRange.toString())
        assertEquals("S?", parse("[字幕组] 葬送的芙莉莲 [BDRip 1080P][简繁内封]").episodeRange.toString())
        val pack = parse("[7³ACG] 葬送的芙莉莲/Sousou no Frieren S01 | 01-28+SPx11 [简繁字幕] BDrip 1080p x265 OPUS 2.0").episodeRange
        assertTrue(pack != null && EpisodeSort(1) in pack && EpisodeSort(28) in pack, pack.toString())
    }

    @Test
    fun `volume marks are told from other words`() {
        assertTrue(isVolumeTitle("Vol.7 END"))
        assertTrue(isVolumeTitle("[Vol.01_09]"))
        assertTrue(isVolumeTitle("vol7"))
        assertTrue(isVolumeTitle("Volume 3"))
        assertTrue(isVolumeTitle("[Vol.3-Vol.4]"))
        assertFalse(isVolumeTitle("[字幕组] Revolution 2 [01]"))
        assertFalse(isVolumeTitle("[字幕组] 某番 Vol [BDRip]"))
    }
}
