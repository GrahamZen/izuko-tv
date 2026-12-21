/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import kotlinx.datetime.LocalDate
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.models.subject.Tag
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.SelectionRequest
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.day
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.episode
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.hour
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.meow
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.subject
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/** 没有能查的集 (Listing.kt): 为什么、从哪一刻起算、记成什么、告诉不告诉, 订的那一刻怎么判, 与有了分集当场查 */
class ListingTest {
    @Suppress("DEPRECATION")
    private fun collection(airDate: PackedDate, episodes: List<EpisodeCollectionInfo>): SubjectCollectionInfo =
        createTestSubjectCollection(1, episodes, UnifiedCollectionType.WISH)
            .copy(subjectInfo = SubjectInfo.Empty.copy(subjectId = 1, airDate = airDate, totalEpisodes = 12, tags = listOf(Tag("TV", 10))))

    private fun episodeInfo(sort: Int, airDate: PackedDate): EpisodeCollectionInfo =
        EpisodeCollectionInfo(EpisodeInfo(sort, EpisodeType.MainStory, airDate = airDate, sort = EpisodeSort(sort)), UnifiedCollectionType.NOT_COLLECTED)

    @Test
    fun `episodes to look for leave nothing unlisted and their absence says why`() {
        val info = collection(PackedDate(2026, 11, 20), emptyList())
        assertNull(unlistedOf(info, listOf(episode(1)), unread = false))
        assertEquals(MissReason.UNREAD, unlistedOf(null, emptyList(), unread = false), "本地连条目都没有")
        assertEquals(MissReason.NO_EPISODES, unlistedOf(info, emptyList(), unread = false))
        assertEquals(MissReason.UNREAD, unlistedOf(info, emptyList(), unread = true), "没有分集, 最近一次也没取到")
        val undated = collection(PackedDate(2026, 11, 20), listOf(episodeInfo(1, PackedDate.Invalid)))
        assertEquals(MissReason.UNDATED, unlistedOf(undated, emptyList(), unread = true), "有正片分集就不算读不到")
    }

    @Test
    fun `episodes are due once the premiere day is over in Japan and unread shows count from subscribing`() {
        val info = collection(PackedDate(2026, 11, 20), emptyList())
        // 只知道日期: 日本时间那天过完
        assertEquals(Instant.parse("2026-11-20T15:00:00Z").toEpochMilliseconds(), listingDueOf(info, MissReason.NO_EPISODES, subscribedAtMillis = 5))
        assertEquals(0, listingDueOf(collection(PackedDate.Invalid, emptyList()), MissReason.NO_EPISODES, subscribedAtMillis = 5), "没定档的不算")
        assertEquals(5, listingDueOf(null, MissReason.UNREAD, subscribedAtMillis = 5))
        assertEquals(0, listingDueOf(info, null, subscribedAtMillis = 5))
    }

    // 验收 B17
    @Test
    fun `a show without episodes is told two days after its premiere unless the subscribing toast said why`() {
        val due = airOf(1)
        val auto = SubscribedVersion(createdAtMillis = due)
        val before = due - 3 * day
        val grace = RuleTimes.PREMIERE_GRACE.inWholeMilliseconds
        assertNull(unlistedMissOf(auto, MissReason.NO_EPISODES, due, before, due - 1), "首播那一刻还没到")
        // 订的时候还没首播: 首播后两天内记着不告诉, 满两天还没有告诉
        val quiet = unlistedMissOf(auto, MissReason.NO_EPISODES, due, before, due + hour)!!
        assertTrue(quiet.waiting)
        assertEquals(MissReason.NO_EPISODES, quiet.reason)
        assertNull(unlistedMissOf(auto.copy(miss = quiet), MissReason.NO_EPISODES, due, before, due + 2 * hour), "照样记着的不重记")
        assertEquals(due + grace, unlistedToldAtOf(due, before, toasted = true))
        val told = unlistedMissOf(auto.copy(miss = quiet), MissReason.NO_EPISODES, due, before, due + grace)!!
        assertFalse(told.waiting, "满两天还没有分集")
        assertNull(unlistedMissOf(auto.copy(miss = told), MissReason.NO_EPISODES, due, before, due + grace + hour))
        // 订的时候已经首播过了: 在这台电视上订的, 订阅的提示说过为什么, 一直不告诉; 别的设备上改收藏订上的没有提示, 同样满两天告诉
        val silent = unlistedMissOf(auto, MissReason.NO_EPISODES, due, due + day, due + 5 * day)!!
        assertTrue(silent.waiting)
        assertNull(unlistedToldAtOf(due, due + day, toasted = true))
        assertTrue(unlistedMissOf(auto, MissReason.NO_EPISODES, due, due + day, due + day + 1, toasted = false)!!.waiting)
        assertFalse(unlistedMissOf(auto, MissReason.NO_EPISODES, due, due + day, due + grace, toasted = false)!!.waiting)
        // 原因变了重记, 告诉过的照旧算告诉过
        val undated = unlistedMissOf(auto.copy(miss = told), MissReason.UNDATED, due, before, due + grace + 3 * hour)!!
        assertEquals(MissReason.UNDATED, undated.reason)
        assertFalse(undated.waiting)
        // 有自动版本的、指定的、不知道什么时候该有的不管
        assertNull(unlistedMissOf(auto.copy(auto = meow), MissReason.NO_EPISODES, due, before, now))
        assertNull(unlistedMissOf(auto.copy(mode = VersionMode.PINNED, pinned = meow), MissReason.NO_EPISODES, due, before, now))
        assertNull(unlistedMissOf(auto, MissReason.NO_EPISODES, 0, before, now))
        assertTrue(auto.copy(miss = told).unlisted)
        assertTrue(auto.copy(miss = silent).unlisted)
        assertFalse(auto.copy(miss = VersionMiss(now)).unlisted, "查完了没有满足偏好的不算")
    }

    // 验收 B16 / B17
    @Test
    fun `subscribing tells why a show has nothing to look for yet`() {
        val now = Instant.parse("2026-12-04T12:00:00Z")
        val today = LocalDate(2026, 12, 4)
        val aired = collection(PackedDate(2026, 11, 20), emptyList())
        assertEquals(NothingToLookFor.NO_EPISODES, nothingToLookForAtSubscribing(aired, unread = false, now, today))
        assertEquals(NothingToLookFor.UNREAD, nothingToLookForAtSubscribing(aired, unread = true, now, today))
        assertEquals(NothingToLookFor.UNREAD, nothingToLookForAtSubscribing(null, unread = true, now, today))
        assertNull(nothingToLookForAtSubscribing(null, unread = false, now, today))
        val undated = collection(PackedDate(2026, 11, 20), listOf(episodeInfo(1, PackedDate.Invalid), episodeInfo(2, PackedDate.Invalid)))
        assertEquals(NothingToLookFor.UNDATED, nothingToLookForAtSubscribing(undated, unread = false, now, today))
        // 还没首播、没定档的: 开播后查, 列了分集的也一样
        assertEquals(NothingToLookFor.NOT_AIRED, nothingToLookForAtSubscribing(collection(PackedDate(2027, 1, 5), emptyList()), unread = false, now, today))
        assertEquals(NothingToLookFor.NOT_AIRED, nothingToLookForAtSubscribing(collection(PackedDate.Invalid, emptyList()), unread = false, now, today))
        val upcoming = collection(PackedDate(2027, 1, 5), listOf(episodeInfo(1, PackedDate(2027, 1, 5))))
        assertEquals(NothingToLookFor.NOT_AIRED, nothingToLookForAtSubscribing(upcoming, unread = false, now, today))
        // 有写了日期的正片
        val dated = collection(PackedDate(2026, 11, 20), listOf(episodeInfo(1, PackedDate(2026, 11, 20))))
        assertNull(nothingToLookForAtSubscribing(dated, unread = false, now, today))
    }

    // 验收 B16
    @Test
    fun `the judge records a show without episodes at its premiere and looks it up once it has some`() {
        val due = airOf(1)
        val bare = input(subject = subject(version = SubscribedVersion(createdAtMillis = due)), episodes = emptyList())
            .copy(unlisted = MissReason.NO_EPISODES, listingDueMillis = due)
        fun missOf(input: RuleInput, at: Long) = judge(input, at).filterIsInstance<Verdict.Unlisted>().single().miss
        // 订上的时刻 (fixtures 里是第 1 集那一刻) 不早于首播: 在这台电视上按的一直不告诉 (订阅的提示说过了), 不是这台电视上按的 (没有那条提示) 满两天告诉
        val pressed = bare.copy(subject = bare.subject.copy(request = SelectionRequest(SubscriptionOrigin.User, due)))
        val silent = missOf(pressed, due + hour)
        assertTrue(silent.waiting)
        assertTrue(missOf(pressed, due + 5 * day).waiting)
        val elsewhere = bare.copy(subject = bare.subject.copy(request = SelectionRequest(SubscriptionOrigin.UserElsewhere, due)))
        assertTrue(missOf(elsewhere, due + hour).waiting)
        assertFalse(missOf(elsewhere, due + 2 * day).waiting)
        // 首播之前就订了的: 首播那一刻记下 (不告诉), 满两天告诉; 醒在这两个时刻
        val early = bare.copy(subject = bare.subject.copy(subscribedAtMillis = due - day))
        assertEquals(due, nextWakeAt(early, due - hour))
        val quiet = missOf(early, due + hour)
        assertTrue(quiet.waiting)
        val recorded = early.copy(subject = early.subject.copy(version = early.subject.version.copy(miss = quiet)))
        assertEquals(due + 2 * day, nextWakeAt(recorded, due + hour))
        assertFalse(missOf(recorded, due + 2 * day).waiting)
        // 有了分集: 当场当新订阅查
        val listed = input(subject = subject(version = SubscribedVersion(miss = silent, createdAtMillis = due)))
        assertEquals(SelectionKind.NEW, selectionWantOf(listed, now)?.kind)
    }

    // 验收 A137 (第十轮审查 #5): 分集只有占位、日期全空时已播出的那一批读不出 (保留待补), 不当成一集都没播
    @Test
    fun `the aired episodes of a premiered work whose episodes have no dates yet are unknown`() {
        val now = Instant.parse("2026-12-10T00:00:00Z")
        val placeholders = collection(PackedDate(2026, 11, 20), listOf(episodeInfo(1, PackedDate.Invalid), episodeInfo(2, PackedDate.Invalid)))
        assertNull(airedEpisodesOf(placeholders, now, finished = false))
        // 日期补齐了: 播出了的两集都在 (照 E14 补下订阅前已播的)
        val dated = collection(PackedDate(2026, 11, 20), listOf(episodeInfo(1, PackedDate(2026, 11, 20)), episodeInfo(2, PackedDate(2026, 11, 27))))
        assertEquals(listOf(1, 2), airedEpisodesOf(dated, now, finished = false)?.map { it.first })
        // 还没首播: 确定一集都没播
        val future = collection(PackedDate(2027, 1, 20), listOf(episodeInfo(1, PackedDate.Invalid)))
        assertEquals(emptyList(), airedEpisodesOf(future, now, finished = false))
    }
}
