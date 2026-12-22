/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.FoundMedia
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.media
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.meow
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.sakura
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.subject
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.version
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.media
import me.him188.ani.app.domain.subscription.found
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.bareRef

/** 同一个种子上的资源算同一条: 重挑排掉一路, 跟它同一个种子的那一路、那一条也不要 */
class SameReleaseTest {
    private fun hash(n: Int) = n.toString().padStart(40, '0')
    private val other = PickedVersion(TorrentLineage("dmhy", null, "别的组", "1080P", listOf("CHS")), "别的组 1080P 简中", pickedAtMillis = airOf(1))

    // 喵萌与桜都两路认到同一个种子 (同一个发布在两个组名下), 别的组是另一个种子
    private val m2 = media("m2", hash = hash(1))
    private val s2 = media("s2", alliance = "桜都", hash = hash(1))
    private val o2 = media("o2", alliance = "别的组", hash = hash(2))

    @Test
    fun `excluding one media excludes the others of the same torrent`() {
        assertEquals(setOf("m2", "s2"), SameRelease.excludedMedia(DeadMedia(setOf("m2")), listOf(m2, s2, o2)))
        // 认不出种子的只按它自己
        val web = media("w2", hash = "not-a-hash")
        assertEquals(setOf("w2"), SameRelease.excludedMedia(DeadMedia(setOf("w2")), listOf(web, m2)))
    }

    @Test
    fun `a media that failed is not taken again for the episode nor the others of its torrent`() {
        val dead = subject(episodes = mapOf(1002 to episodeRecord(dead = setOf("m2"))))
        val input = input(subject = dead)
        val view = input.episodeViews(now).single { it.episodeId == 1002 }
        assertEquals(DeadMedia(setOf("m2")), input.excludedMediaOf(view))
        // 别的一路上同一个种子的那一条 (s2) 也不要
        assertEquals(setOf("m2", "s2"), SameRelease.excludedMedia(input.excludedMediaOf(view), listOf(m2, s2, o2)))
    }

    @Test
    fun `R6_5 a torrent recorded as dead is not taken from another site even when the failed media is not among the results`() {
        // 失效时连种子一起记 (你挑的不记失效, 也不记种子)
        val failed = EpisodeEdit.Failed(bareRef, "m2", FailWhy.STUCK, now, dead = true, remind = false, hash = hash(1)).applyTo(episodeRecord())
        assertEquals(setOf(hash(1)), failed.deadHashes)
        val kept = EpisodeEdit.Failed(bareRef, "p2", FailWhy.STUCK, now, dead = false, remind = true, hash = hash(1)).applyTo(episodeRecord())
        assertTrue(kept.deadHashes.isEmpty())
        // 原来那个站这一次没答上来 (结果里没有 m2), 别的站上同一个种子 (g2) 照样不要
        val input = input(subject = subject(episodes = mapOf(1002 to failed)))
        val view = input.episodeViews(now).single { it.episodeId == 1002 }
        val g2 = media("g2", sourceId = "garden", hash = hash(1))
        assertEquals(setOf("m2", "g2"), SameRelease.excludedMedia(input.excludedMediaOf(view), listOf(g2, o2)))
    }
}
