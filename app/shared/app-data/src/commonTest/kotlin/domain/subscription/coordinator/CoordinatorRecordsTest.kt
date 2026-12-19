/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.subscription.AiredFacts
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeMedia
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeSearch
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.EpisodeTrouble
import me.him188.ani.app.domain.subscription.FoundMedia
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SelectionRequest
import me.him188.ani.app.domain.subscription.SubscriptionAiring
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionCoordinatorRecords
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.TestDownloads
import me.him188.ani.app.domain.subscription.TestRecordFiles
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionNews
import me.him188.ani.app.domain.subscription.rules.EpisodeEdit
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.TestPick
import me.him188.ani.app.domain.subscription.media
import me.him188.ani.app.domain.subscription.found
import me.him188.ani.app.domain.subscription.trouble
import me.him188.ani.app.domain.subscription.search
import me.him188.ani.app.domain.subscription.rules.RequestRef
import me.him188.ani.app.domain.subscription.rules.RuleFixtures

/** 协调器读写记录的那一层 ([CoordinatorRecords]), 照订阅记录的存法实现 ([SubscriptionCoordinatorRecords]): 引擎写的 R4、R6.3–R6.8、R7、R8、R9 */
class CoordinatorRecordsTest {
    /** 还没有版本、什么都还没记下的那一集的当前请求 (照版本取, 7.1b) */
    private val bare = RequestRef(0, 0)

    /** 订阅记录的文件 */
    private val files = TestRecordFiles()

    private var now = 1_000L

    /** 1 号用户档在用这台电视 (一个进程) */
    private inner class Tv(scope: TestScope) {
        val store = files.store { now }
        val facts = SubscriptionAiring(local = { ids -> ids.associateWith { AiringState.AIRING } }, series = { null }, clock = { now })
        val commands = SubscriptionCommands(store, facts, airedFacts = { AiredFacts(emptyList(), emptySet()) }, supervisor = TestDownloads(scope).supervisor)
        val records = SubscriptionCoordinatorRecords(store)
    }

    private fun pick(key: String) = PickedVersion(TorrentLineage("bt", null, key, "1080P", listOf("CHS")), "group $key")

    @Test
    fun `the snapshot has every subscribed show with its records`() = runTest {
        val tv = Tv(this)
        tv.commands.subscribe(1, SubscriptionOrigin.User)
        tv.commands.requestEpisodes(1, setOf(11), SubscriptionOrigin.User)
        tv.records.versionPicked(1, pick("a"))
        val subject = tv.records.snapshot().subjects.getValue(1)
        assertEquals(1_000L, subject.subscribedAtMillis)
        assertEquals(DownloadSwitch(), subject.download)
        assertEquals(EpisodeState.WANT, subject.episode(11).state)
        assertEquals(VersionNews(1_000), subject.news)
        assertEquals(SelectionRequest(SubscriptionOrigin.User, 1_000), subject.request)
    }

    @Test
    fun `E3 a picked version is news only the first time and a miss keeps when it started`() = runTest {
        val tv = Tv(this)
        tv.commands.subscribe(1, SubscriptionOrigin.User)
        now = 2_000
        tv.records.versionMissed(1, VersionMiss(2_000, listOf("720P")))
        now = 3_000
        tv.records.versionMissed(1, VersionMiss(3_000, listOf("720P")))
        val miss = tv.records.snapshot().subjects.getValue(1).version.miss!!
        assertEquals(2_000, miss.sinceMillis)
        assertEquals(2_000, miss.toldAtMillis)
        now = 4_000
        tv.records.versionPicked(1, pick("a"))
        assertEquals(VersionNews(4_000), tv.records.snapshot().subjects.getValue(1).news, "查完没有之后又查到也是第一次有了版本")
        tv.commands.markSeen(setOf(1), SubscriptionOrigin.User)
        tv.records.versionPicked(1, pick("b"))
        assertNull(tv.records.snapshot().subjects.getValue(1).news, "看过以后换的不再是新的")
    }

    @Test
    fun `picking the version in use again keeps when it came into use and moves only when it was chosen`() = runTest {
        val tv = Tv(this)
        tv.commands.subscribe(1, SubscriptionOrigin.User)
        tv.records.versionPicked(1, pick("a").copy(pickedAtMillis = 1_000, chosenAtMillis = 1_000))
        tv.records.versionPicked(1, pick("a").copy(pickedAtMillis = 5_000, chosenAtMillis = 5_000))
        val same = tv.records.snapshot().subjects.getValue(1).version.auto!!
        assertEquals(1_000, same.pickedAtMillis, "挑回同一路: 成了用的那一路的时刻照旧")
        assertEquals(5_000, same.chosenAt)
        tv.records.versionPicked(1, pick("b").copy(pickedAtMillis = 7_000, chosenAtMillis = 7_000))
        assertEquals(7_000, tv.records.snapshot().subjects.getValue(1).version.auto!!.pickedAtMillis, "换了一路从这一刻算")
    }

    @Test
    fun `A54 R6_6 R6_7 R6_8 written by the engine read back after a restart`() = runTest {
        val tv = Tv(this)
        tv.commands.subscribe(1, SubscriptionOrigin.User)
        tv.records.episodesEdited(
            1, 1_000,
            mapOf(
                11 to listOf(EpisodeEdit.Found(bare, FoundMedia("m11", "k", 900), settled = true)),
                12 to listOf(EpisodeEdit.Late(bare, "k", 950, unreachable = true), EpisodeEdit.SearchStarted(bare, 960), EpisodeEdit.SearchLooked(bare, 970)),
                13 to listOf(EpisodeEdit.Failed(bare, "m13", FailWhy.STUCK, 980, dead = false, remind = true, stalledAfterHours = 2)),
            ),
        )
        // 应用被收掉重启: 照存下的
        val restarted = Tv(this).records.snapshot().subjects.getValue(1)
        assertEquals(FoundMedia("m11", "k", 900), restarted.episode(11).found)
        assertEquals(EpisodeTrouble(TroubleKind.LATE, 950, lineageKey = "k", unreachable = true), restarted.episode(12).trouble)
        assertEquals(EpisodeSearch(960, lookedAtMillis = 970), restarted.episode(12).search)
        assertEquals(EpisodeTrouble(TroubleKind.FAILED, 980, mediaId = "m13", failWhy = FailWhy.STUCK, stalledAfterHours = 2), restarted.episode(13).trouble)
    }

    @Test
    fun `E6 E7 E8 the edits keep to the rows of the design`() {
        val ref = RequestRef(0, RuleFixtures.meow.pickedAtMillis)
        val wanted = episodeRecord(state = EpisodeState.WANT)
        // E8 应用挑的: 记失效, 查到的那一条清掉
        val found = episodeRecord(state = EpisodeState.WANT, found = FoundMedia("m", "k", 1))
        val dead = EpisodeEdit.Failed(ref, "m", FailWhy.NO_INFO, 2, dead = true, remind = false).applyTo(found)
        assertEquals(setOf("m"), dead.dead)
        assertNull(dead.found)
        assertNull(dead.trouble)
        // E6 替你挑到了: 进度清掉; 你挑的请求不改
        val searching = episodeRecord(state = EpisodeState.WANT, search = EpisodeSearch(1))
        val picked = EpisodeEdit.SearchFound(ref, EpisodeMedia("x", "s", 3)).applyTo(searching)
        assertEquals("x", picked.media?.mediaId)
        assertEquals(false, picked.media?.byUser)
        assertNull(picked.search)
        val byUser = episodeRecord(state = EpisodeState.WANT, media = TestPick("u", "s", 1, byUser = true))
        assertEquals(byUser, EpisodeEdit.SearchFound(RequestRef(1, RuleFixtures.meow.pickedAtMillis), EpisodeMedia("x", "s", 3)).applyTo(byUser))
        // 规则定下以后你开了新请求的不改 (7.1b)
        assertEquals(byUser, EpisodeEdit.SearchFound(ref, EpisodeMedia("x", "s", 3)).applyTo(byUser))
        // A220 别的版本有而不满足偏好: 你要的旧集记下不成提醒你; 之后一条都没有了、挑到了满足的、用的那一路上有了都去掉
        val asked = EpisodeEdit.SearchLooked(ref, 5, outsidePreference = true).applyTo(searching)
        assertEquals(EpisodeTrouble(TroubleKind.FAILED, 5, failWhy = FailWhy.NOT_ON_VERSION), asked.trouble)
        assertEquals(EpisodeSearch(1, lookedAtMillis = 5, outsidePreference = true), asked.search)
        assertEquals(5, EpisodeEdit.SearchLooked(ref, 9, outsidePreference = true).applyTo(asked).trouble?.sinceMillis, "同一条提醒")
        assertNull(EpisodeEdit.SearchLooked(ref, 9).applyTo(asked).trouble)
        assertNull(EpisodeEdit.SearchFound(ref, EpisodeMedia("x", "s", 9)).applyTo(asked).trouble)
        assertNull(EpisodeEdit.Found(ref, FoundMedia("m", "k", 9), settled = true).applyTo(asked).trouble)
        // 断更的照断更那一条写, 不换成下不成
        val lateSearching = episodeRecord(search = EpisodeSearch(1), trouble = EpisodeTrouble(TroubleKind.LATE, 1, lineageKey = "k"))
        assertEquals(lateSearching.trouble, EpisodeEdit.SearchLooked(ref, 5, outsidePreference = true).applyTo(lateSearching).trouble)
        // E7 跳过的也改成交付; 当前请求结束
        val skipped = episodeRecord(state = EpisodeState.SKIP, trouble = EpisodeTrouble(TroubleKind.LATE, 1), search = EpisodeSearch(1))
        assertEquals(EpisodeRecord(state = EpisodeState.DELIVERED), EpisodeEdit.Delivered(ref, EpisodeState.SKIP).applyTo(skipped))
        // J4.5 照这一路办: 断更去掉、还没建下载的替你挑的清掉; J4.6 不回这一路
        val elsewhere = episodeRecord(media = TestPick("x", "s", 1, byUser = false), trouble = EpisodeTrouble(TroubleKind.LATE, 1, lineageKey = "k"))
        val settled = EpisodeEdit.Found(ref, FoundMedia("m", "k", 2), settled = true).applyTo(elsewhere)
        assertNull(settled.trouble)
        assertNull(settled.media)
        val kept = EpisodeEdit.Found(ref, FoundMedia("m", "k", 2), settled = false).applyTo(elsewhere)
        assertEquals(elsewhere.media, kept.media)
        assertEquals(elsewhere.trouble, kept.trouble)
        assertEquals(wanted, wanted)
    }

    @Test
    fun `writing the same edit again does not tell of a change`() = runTest {
        val tv = Tv(this)
        tv.commands.subscribe(1, SubscriptionOrigin.User)
        val edit = mapOf(11 to listOf<EpisodeEdit>(EpisodeEdit.Found(bare, FoundMedia("m11", "k", 900), settled = true)))
        tv.records.episodesEdited(1, 1_000, edit)
        var changes = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { tv.store.changes.collect { changes++ } }
        tv.records.episodesEdited(1, 1_000, edit)
        assertEquals(0, changes)
        assertTrue(tv.records.snapshot().subjects.getValue(1).episode(11).found != null)
    }
}
