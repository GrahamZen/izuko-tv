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
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.NoDownloadNotice
import me.him188.ani.app.domain.subscription.SelectionRequest
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.coordinator.mayNotifyNewEpisodes
import me.him188.ani.app.domain.subscription.facts.QuerySource
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.day
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.episode
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.hour
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.id
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.record
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.subject
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 产品设计 11.1a「不下载作品的新集通知」选「播出后」(A230–A236): 不下载的作品不在后台选版本、不顺着用的那一路看、不判断更,
 * 正片到了首发时刻或在全站最新列表里出现了就算能看. 每条都对照出厂的「找到资源后」.
 */
class AiredOnlyNoticeTest {
    private val aired = SubscriptionSettings(noDownloadNotice = NoDownloadNotice.AIRED)
    private val found = SubscriptionSettings()
    private val off = DownloadSwitch(on = false)
    private val noVersion = SubscribedVersion(createdAtMillis = airOf(1))

    /** 追平到第 1 集: 第 2 集 (已播出) 与第 3 集 (还没播出) 是在盯的那一批 */
    private val caughtUp = listOf(episode(1, watched = true), episode(2, tracked = true), episode(3, tracked = true))

    @Test
    fun `aired only picks no version for a show that downloads nothing`() {
        val asked = SelectionRequest(SubscriptionOrigin.User, airOf(1))
        val input = input(subject(version = noVersion, download = off, request = asked), episodes = caughtUp, settings = aired)
        assertNull(selectionWantOf(input, now))
        assertNull(versionWaitOf(input, now))
        // 你按的那一次当场算办完, 不记没有能查的集
        assertTrue(judge(input, now).any { it is Verdict.RequestHandled })
        assertTrue(judge(input, now).none { it is Verdict.Unlisted })
        // 对照: 找到资源后照常选
        assertNotNull(selectionWantOf(input.copy(settings = found), now))
    }

    @Test
    fun `an episode you asked to download still picks a version`() {
        val input = input(
            subject(version = noVersion, download = off, episodes = mapOf(id(2) to record(EpisodeState.WANT))),
            episodes = caughtUp, settings = aired,
        )
        assertTrue(input.askedAny)
        assertNotNull(selectionWantOf(input, now))
    }

    @Test
    fun `aired only does not look along the version for tracked episodes`() {
        val input = input(subject(download = off), episodes = caughtUp, settings = aired)
        assertTrue(needsOf(input, now).none { it.key is NeedKey.Look })
        assertFalse(input.episodeViews(now).single { it.episodeId == id(2) }.watching)
        // 对照: 找到资源后顺着用的那一路看第 2 集
        assertTrue(needsOf(input.copy(settings = found), now).any { it.key == NeedKey.Look(RuleFixtures.SUBJECT, id(2)) })
    }

    @Test
    fun `an aired episode is watchable from its release time without a version`() {
        val input = input(subject(version = noVersion, download = off), episodes = caughtUp, settings = aired)
        val status = statusOf(input, now, null)
        val second = status.episodes.single { it.episodeId == id(2) }
        assertEquals(EpisodeStage.AVAILABLE, second.stage)
        assertTrue(second.byAiring)
        assertEquals(episode(2).releaseMillis, second.watchableAtMillis)
        assertTrue(status.airedOnly)
        // 还没播出的第 3 集不算
        assertNull(status.episodes.single { it.episodeId == id(3) }.watchableAtMillis)
        // 对照: 找到资源后没有版本就等版本
        val plain = statusOf(input.copy(settings = found), now, null).episodes.single { it.episodeId == id(2) }
        assertEquals(EpisodeStage.NO_VERSION, plain.stage)
        assertNull(plain.watchableAtMillis)
    }

    @Test
    fun `the site-wide feed makes the next episode watchable before the schedule says`() {
        val seen = now - hour
        val input = input(subject(version = noVersion, download = off), episodes = caughtUp, settings = aired).copy(feedHits = mapOf(id(3) to seen))
        val third = statusOf(input, now, null).episodes.single { it.episodeId == id(3) }
        assertEquals(seen, third.watchableAtMillis)
        assertTrue(third.byAiring)
        // 列表里出现过的不再等
        assertTrue(airedFeedWaitsOf(input, now).none { it.episodeId == id(3) })
    }

    @Test
    fun `an episode the site-wide feed has before the schedule is tracked for the notice`() {
        val input = input(subject(version = noVersion, download = off), episodes = caughtUp, settings = aired)
        val hit = input.copy(feedHits = mapOf(id(3) to now - hour))
        assertTrue(statusOf(hit, now, null).episodes.single { it.episodeId == id(3) }.tracked)
        // 对照: 列表里还没有的还没播出的集不在盯
        assertFalse(statusOf(input, now, null).episodes.single { it.episodeId == id(3) }.tracked)
    }

    @Test
    fun `an episode counted by air time asks for the watched progress`() {
        val input = input(subject(version = noVersion, download = off), episodes = caughtUp, settings = aired)
        assertTrue(mayNotifyNewEpisodes(input, now))
        // 只有列表里先出的那一集 (第 2 集已看) 也要对
        val ahead = listOf(episode(1, watched = true), episode(2, watched = true), episode(3, tracked = true))
        val early = input(subject(version = noVersion, download = off), episodes = ahead, settings = aired)
        assertTrue(mayNotifyNewEpisodes(early.copy(feedHits = mapOf(id(3) to now - hour)), now))
        assertFalse(mayNotifyNewEpisodes(early, now))
        // 对照: 找到资源后没查到就不对
        assertFalse(mayNotifyNewEpisodes(input.copy(settings = found), now))
    }

    @Test
    fun `the next episode waits in the site-wide feeds within eight days of its release`() {
        val feeds = listOf(
            QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false, siteFeed = true),
            QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false, siteFeed = true),
            QuerySource("nofeed", "没有列表", SourceCategory.BT, webView = false),
            QuerySource("quiet", "不后台查", SourceCategory.BT, webView = false, background = false, siteFeed = true),
            QuerySource("web", "在线站", SourceCategory.WEB, webView = true, siteFeed = true),
        )
        val input = input(subject(version = noVersion, download = off), episodes = caughtUp, settings = aired, sources = feeds)
        assertEquals(listOf(id(3)), airedFeedWaitsOf(input, now).map { it.episodeId })
        assertEquals(listOf("dmhy", "mikan"), airedFeedSourcesOf(feeds))
        // 首发还在 8 天以外的不等
        val early = airOf(3) - 9 * day
        assertTrue(airedFeedWaitsOf(input, early).isEmpty())
        // 对照: 找到资源后不这样等
        assertTrue(airedFeedWaitsOf(input.copy(settings = found), now).isEmpty())
    }

    @Test
    fun `aired only wakes at the next release`() {
        val input = input(subject(version = noVersion, download = off), episodes = caughtUp, settings = aired)
        val wake = nextWakeAt(input, now)
        assertNotNull(wake)
        assertTrue(wake <= episode(3).releaseMillis)
    }

    @Test
    fun `a show that downloads is not aired only`() {
        val input = input(subject(), episodes = caughtUp, settings = aired)
        assertFalse(input.airedOnly)
        assertTrue(statusOf(input, now, null).episodes.none { it.byAiring })
    }

    @Test
    fun `no episodes to look for is not recorded when aired only`() {
        val input = input(subject(version = noVersion, download = off), episodes = emptyList(), settings = aired)
            .copy(unlisted = MissReason.NO_EPISODES, listingDueMillis = airOf(1))
        assertTrue(judge(input, now).none { it is Verdict.Unlisted })
        // 对照: 找到资源后记下
        assertTrue(judge(input.copy(settings = found), now).any { it is Verdict.Unlisted })
    }
}
