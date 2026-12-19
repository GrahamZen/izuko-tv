/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.subscription.EpisodeRequest
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.Subscription
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.SUBJECT
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.copy
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.id
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.meow
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.record
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.subject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 订阅设计 O5a: 下载管理里勾上交付过、本机只有别的版本那一份的集, 按「下载」照当前版本再下一份, 下好了才交付, 原来那份留着 */
class OtherVersionOnlyTest {
    /** 第 2 集下好的一份: 别的版本的 (另一路的订阅建的) */
    private val otherRoute = copy("other", mediaId = "x2", finished = true, lineageKey = "another route")

    /** 第 2 集下好的一份: 你自己缓存的, 认不出从哪一路下的 */
    private val ownCache = copy("mine", mediaId = "y2", owner = DownloadOwner.Other, finished = true)

    private fun only(vararg copies: SupervisedDownload, current: String? = null, inUse: Boolean = true) =
        otherVersionOnly(SUBJECT, id(2), copies.toList(), meow.takeIf { inUse }, current)

    @Test
    fun `A204 O5a only finished copies of other versions count`() {
        assertTrue(only(otherRoute), "另一路下好的")
        assertTrue(only(ownCache), "认不出哪一路的算别的版本")
        assertTrue(only(otherRoute, ownCache))
    }

    @Test
    fun `A204 O5a a finished copy of the version in use or nothing finished does not count`() {
        assertFalse(only(copy("route", finished = true, lineageKey = meow.key)), "建它的请求记的就是用的那一路")
        assertFalse(only(ownCache, current = "y2"), "就是用的那一路上查到的那一条")
        assertFalse(only(otherRoute, copy("route", finished = true, lineageKey = meow.key)), "别的版本与用的那一路各有一份")
        assertFalse(only(copy("other", lineageKey = "another route")), "别的版本的没下完")
        assertFalse(only(copy("other", finished = true, lineageKey = "another route", presence = Presence.GONE)), "那一份已经没了")
        assertFalse(only(), "本机没有")
        assertFalse(only(otherRoute, inUse = false), "还没有用的那一路")
    }

    @Test
    fun `A204 O5a ticking it opens a new request on the version in use and keeps the others as before`() {
        val before = Subscription(
            subscribedAtMillis = airOf(1),
            episodes = mapOf(id(1) to record(EpisodeState.DELIVERED), id(2) to record(EpisodeState.DELIVERED), id(3) to record(EpisodeState.SKIP)),
        )
        val after = before.requested(setOf(id(2), id(3)), otherVersionOnly = setOf(id(2)), now = now, chosenAt = meow.pickedAtMillis)
        assertEquals(EpisodeState.REPLACE, after.episode(id(2)).state, "再下一份, 下好了才交付")
        assertEquals(EpisodeRequest(id = now, chosenAt = meow.pickedAtMillis), after.episode(id(2)).request, "新请求照用的那一路取, 不带你挑的")
        // 对照: 别的照原来的记「要」, 没勾的不动
        assertEquals(EpisodeState.WANT, after.episode(id(3)).state)
        assertEquals(EpisodeState.DELIVERED, after.episode(id(1)).state, "没勾的不动")
        assertEquals(EpisodeState.WANT, before.requested(setOf(id(2))).episode(id(2)).state, "不是只有别的版本的照旧记「要」")
        assertEquals(EpisodeState.WANT, before.requested(setOf(id(3)), otherVersionOnly = setOf(id(3)), now = now).episode(id(3)).state, "不是交付过的照旧记「要」")
    }

    @Test
    fun `A204 O5a the episode asked again is looked up and not delivered by the copy of the other version`() {
        val replacing = Subscription(subscribedAtMillis = airOf(1), episodes = mapOf(id(2) to record(EpisodeState.DELIVERED)))
            .requested(setOf(id(2)), otherVersionOnly = setOf(id(2)), now = now, chosenAt = meow.pickedAtMillis)
        val asked = input(subject = subject(episodes = replacing.episodes), downloads = listOf(otherRoute))
        assertTrue(judge(asked, now).none { it is Verdict.Delivered && it.episodeId == id(2) }, "别的版本那一份不算交付")
        assertTrue(needsOf(asked, now).any { it.key == NeedKey.Look(asked.subjectId, id(2)) }, "去用的那一路上找这一集")
        assertTrue(otherRoute.cacheId in asked.downloads.map { it.cacheId }, "原来那份留着")
    }

    @Test
    fun `A204 O5a the status tells a delivered episode holding only other versions`() {
        val delivered = subject(episodes = mapOf(id(2) to record(EpisodeState.DELIVERED)))
        fun of(vararg downloads: SupervisedDownload) =
            statusOf(input(subject = delivered, downloads = downloads.toList()), now, null).episodes.single { it.episodeId == id(2) }
        assertTrue(of(otherRoute).otherVersionOnly)
        assertFalse(of(copy("route", finished = true, lineageKey = meow.key)).otherVersionOnly, "对照: 用的那一路的")
        val wanted = subject(episodes = mapOf(id(2) to record(EpisodeState.WANT)))
        assertFalse(
            statusOf(input(subject = wanted, downloads = listOf(otherRoute)), now, null).episodes.single { it.episodeId == id(2) }.otherVersionOnly,
            "对照: 没交付过的不标",
        )
    }
}
