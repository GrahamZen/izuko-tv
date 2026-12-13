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
import me.him188.ani.datasources.api.topic.titles.isBonusTitle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 单独发布的 BD 特典不是正片的某一集, 也不是季度全集, 见 [isBonusTitle] */
class BonusTitleParserTest : PatternBasedTitleParserTestSuite() {
    @Test
    fun `a numbered bonus is that special not that episode`() {
        val r = parse("[Gold][加速世界Accel World][特典08][BIG5][BDRip][720P]")
        assertEquals("SP08..SP08", r.episodeRange.toString())
        assertEquals("720P", r.resolution.toString())
        val range = r.episodeRange!!
        assertFalse(EpisodeSort(8) in range)
        assertFalse(EpisodeSort(13) in range)
        assertEquals("SP02..SP02", parse("[字幕组][某番][映像特典02][BDRip][1080P]").episodeRange.toString())
        assertEquals("SP03..SP03", parse("[字幕组][某番][特典映像 3][BDRip][1080P]").episodeRange.toString())
        assertEquals("SP08..SP08", parse("[字幕组] 某番 特典08 BDRip 1080P").episodeRange.toString())
    }

    @Test
    fun `a bracketed EX number is a special`() {
        val r = parse("【DHR動研字幕組】[加速世界_Accel World][EX01][繁體外掛字幕][BDrip][1080P][AVC_Hi10P_Flac][MKV]")
        assertEquals("SP01..SP01", r.episodeRange.toString())
        assertEquals("1080P", r.resolution.toString())
        assertEquals("SP02..SP02", parse("[字幕组][某番][ex02][BDRip]").episodeRange.toString())
    }

    @Test
    fun `an unnumbered bonus BD is not a season pack`() {
        assertNull(parse("[Gold][加速世界Accel World][特典][BIG5][BDRip][720P]").episodeRange)
        assertNull(parse("[字幕组][某番][映像特典][BDRip][1080P]").episodeRange)
        assertTrue(isBonusTitle("[Gold][加速世界Accel World][特典][BIG5][BDRip][720P]"))
    }

    @Test
    fun `EX outside brackets is left alone`() {
        assertFalse(isBonusTitle("[字幕组] 某番 EX01 [BDRip 1080P]"))
        assertEquals("S?", parse("[字幕组] 某番 EX01 [BDRip 1080P]").episodeRange.toString())
        assertEquals("05..05", parse("[字幕组][某番 EX][05][1080P]").episodeRange.toString())
    }

    @Test
    fun `collections that carry bonuses keep their episodes`() {
        val withBonus = parse("[DBD-Raws][小市民系列/Shoushimin Series][01-10TV全集+特典映像][1080P][BDRip][HEVC-10bit][简繁日双语外挂][FLAC][MKV]").episodeRange
        assertTrue(withBonus != null && EpisodeSort(1) in withBonus && EpisodeSort(10) in withBonus, withBonus.toString())
        val withOva = parse("[DBD-Raws&四魂字幕组][未来日记/Mirai Nikki/みらいにっき][01-26全集+OVA+特典][1080P][BDRip][HEVC-10bit][简繁外挂字幕][FLAC][MKV]").episodeRange
        assertTrue(withOva != null && EpisodeSort(26) in withOva, withOva.toString())
        // 正片 + 特典的剧场版照旧是季号不明的一季
        assertEquals("S?", parse("[DBD-Raws][剧场版 魔法科高中的劣等生 呼唤繁星的少女][正片+特典映像][1080P][BDRip][HEVC-10bit][简繁外挂][FLAC+DTS][MKV]").episodeRange.toString())
        assertEquals("S?", parse("【四魂制作组】[Mirai Nikki 未来日记][BDRIP][BIG5_GB][720P_MKV][全集]（附特典）").episodeRange.toString())
        assertFalse(isBonusTitle("[DBD-Raws][剧场版][正片+特典映像][1080P][BDRip]"))
    }

    @Test
    fun `a bonus word next to an episode number stays that special`() {
        assertEquals("SP01..SP01", parse("[DBD-Raws] [龙猫] [特典映像] [01][1080P][BDRip][HEVC-10bit][AC3]").episodeRange.toString())
    }
}
