/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.media
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.meow
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.sakura
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.version
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.source.MediaSourceTier
import kotlin.test.Test
import kotlin.test.assertEquals

/** 选版本的附加规则: 选源器认为一样好的版本里分先后 */
class VersionRulesTest {
    @Test
    fun `a finished work prefers the version with more episodes over more copies of the last one`() {
        // 都出到第 12 集: 喵萌是 1-12 的合集一份, 桜都只发了第 12 集两份
        val pack = version(meow, media("m12", episode = 12)).copy(latestEpisode = EpisodeSort(12), episodesCovered = 12)
        val last = version(sakura, media("s12", alliance = "桜都", episode = 12), occurrences = 2).copy(latestEpisode = EpisodeSort(12), episodesCovered = 1)
        assertEquals(listOf(meow.key, sakura.key), VersionRules.ranked(listOf(last, pack), airing = false, mainEpisodes = 12) { null }.map { it.key })
    }

    @Test
    fun `a finished work prefers a whole season pack over a pack of only the last episodes`() {
        // 喵萌的整季包没列集号 (没有最新一集, 算全的), 桜都的包只有第 11-12 集
        val season = version(meow, media("m-season")).copy(latestEpisode = null, episodesCovered = Int.MAX_VALUE)
        val tail = version(sakura, media("s-tail", alliance = "桜都", episode = 12)).copy(latestEpisode = EpisodeSort(12), episodesCovered = 2)
        assertEquals(listOf(meow.key, sakura.key), VersionRules.ranked(listOf(tail, season), airing = false, mainEpisodes = 12) { null }.map { it.key })
        // 连载中照旧先看有没有最新一集
        assertEquals(listOf(sakura.key, meow.key), VersionRules.ranked(listOf(season, tail), airing = true, mainEpisodes = 12) { null }.map { it.key })
    }

    @Test
    fun `a finished work prefers a pack that states every episode over one that states none`() {
        // 桜都的包写明 01-12; 喵萌的没写集数 (可能是同一部作品的演唱会), 条数更多
        val stated = version(sakura, media("s-full", alliance = "桜都", episode = 12)).copy(latestEpisode = EpisodeSort(12), episodesCovered = 12, batch = true)
        val unmarked = version(meow, media("m-live"), occurrences = 3).copy(latestEpisode = null, episodesCovered = Int.MAX_VALUE, batch = true)
        assertEquals(listOf(sakura.key, meow.key), VersionRules.ranked(listOf(unmarked, stated), airing = false, mainEpisodes = 12) { null }.map { it.key })
        // 写明的不够 (13 集的作品只写了 12 集): 没写集数的在前
        assertEquals(listOf(meow.key, sakura.key), VersionRules.ranked(listOf(stated, unmarked), airing = false, mainEpisodes = 13) { null }.map { it.key })
        // 同一路上既有没写集数的整包、也有写明了每一集的: 算写明的
        val both = unmarked.copy(coveredEpisodes = (1..12).mapTo(HashSet()) { EpisodeSort(it) })
        assertEquals(listOf(meow.key, sakura.key), VersionRules.ranked(listOf(stated, both), airing = false, mainEpisodes = 12) { null }.map { it.key })
        // 一集一集发的, 每集都有也在整包后面 (完结作品优先整季)
        val singles = stated.copy(batch = false, occurrences = 12)
        assertEquals(listOf(meow.key, sakura.key), VersionRules.ranked(listOf(singles, unmarked), airing = false, mainEpisodes = 12) { null }.map { it.key })
    }

    @Test
    fun `an airing online version of a higher tier comes before one with more copies`() {
        // 两个在线源都有最近一集, 都没有发布时间 (不知道平常晚多久): 先看阶级, 再看条数
        val high = version(meow, media("m2"), occurrences = 1)
            .copy(category = SourceCategory.WEB, tier = MediaSourceTier(0u), latestEpisode = EpisodeSort(2))
        val low = version(sakura, media("s2", alliance = "桜都"), occurrences = 3)
            .copy(category = SourceCategory.WEB, tier = MediaSourceTier(2u), latestEpisode = EpisodeSort(2))
        assertEquals(listOf(meow.key, sakura.key), VersionRules.ranked(listOf(low, high), airing = true, mainEpisodes = 12) { null }.map { it.key })
    }

    @Test
    fun `an airing version that only has a special is not ahead of one with the latest episode`() {
        // 喵萌出到第 12 集, 桜都只单独发了特典 SP01: 特典不算出到更后面
        val main = version(meow, media("m12", episode = 12)).copy(latestEpisode = EpisodeSort(12))
        val bonus = version(sakura, media("s-sp", alliance = "桜都")).copy(latestEpisode = EpisodeSort(1, EpisodeType.SP))
        assertEquals(listOf(meow.key, sakura.key), VersionRules.ranked(listOf(bonus, main), airing = true, mainEpisodes = 12) { null }.map { it.key })
    }
}
