/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.SelectionItem
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.app.domain.subscription.schedule.SelectionProgress
import me.him188.ani.app.domain.subscription.view.pickingViewOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 通知要的另几样 (TvSubscribeNoticeExtras.kt、TvSubscribeNoticeSources.kt): 「N 部作品已有版本」列哪几部、什么时候算新的, 「暂时没有版本」列哪几部. */
class TvSubscribeNoticeExtrasTest {
    private val now = 10_000_000L

    private fun item(id: Int, foundAt: Long) = TvSubscribeReviewItem(
        id, "s$id", finished = false, foundAtMillis = foundAt, mode = VersionMode.AUTO, version = testPicked("A"), download = false,
    )

    @Test
    fun `the notice keeps its time while the batch is still being looked up`() {
        val first = listOf(item(1, foundAt = 100))
        // 这一批第一部有了版本时还没列过、还在查: 先不列
        assertNull(tvSubscribeReviewNoticeTime(first, held = true, previous = null))
        // 列过的: 还在查时停在上次的时刻, 不算新的
        val more = first + item(2, foundAt = 200)
        assertEquals(50L, tvSubscribeReviewNoticeTime(more, held = true, previous = 50L))
        // 查完了: 挪到最晚有了版本的那一部, 弹一次; 连载中、已完结合成一条
        assertEquals(300L, tvSubscribeReviewNoticeTime(more + item(3, foundAt = 300).copy(finished = true), held = false, previous = 50L))
        assertNull(tvSubscribeReviewNoticeTime(emptyList(), held = false, previous = 50L), "一部都没有不列")
    }

    @Test
    fun `the batch is held while new subscriptions are looked up or queued`() {
        val running = SelectionProgress(current = listOf(SelectionItem(1, "s1", SelectionKind.NEW)), queued = listOf(SelectionItem(2, "s2", SelectionKind.NEW)))
        assertTrue(tvSubscribeReviewHeld(pickingViewOf(running), importsUnsettled = emptySet()))
        // 上次列不成、等着再来的不算; 重挑的不算; 没排着的不算
        val retrying = SelectionProgress(queued = listOf(SelectionItem(2, "s2", SelectionKind.NEW, retryAtMillis = now + 1000)))
        assertFalse(tvSubscribeReviewHeld(pickingViewOf(retrying), importsUnsettled = emptySet()))
        assertFalse(tvSubscribeReviewHeld(pickingViewOf(SelectionProgress(current = listOf(SelectionItem(1, "s1", SelectionKind.RELIST)))), importsUnsettled = emptySet()))
        assertFalse(tvSubscribeReviewHeld(pickingViewOf(SelectionProgress()), importsUnsettled = emptySet()))
    }

    @Test
    fun `an import batch moves the notice time once after every show has its first verdict`() {
        // 审查第 16 条: 一次导入两部, 第一部选完版本 (100000), 第二部还在导入队列里取分集、选版本器空着
        val idle = pickingViewOf(SelectionProgress())
        val first = listOf(item(1, foundAt = 100_000))
        assertTrue(tvSubscribeReviewHeld(idle, importsUnsettled = setOf(2)))
        val whileImporting = tvSubscribeReviewNoticeTime(first, held = tvSubscribeReviewHeld(idle, importsUnsettled = setOf(2)), previous = null)
        assertNull(whileImporting, "这一批还有没出首轮结论的: 先不列, 不算新的")
        // 第二部 20 秒后选完: 这一批都出了首轮结论, 时刻只挪这一次
        val both = first + item(2, foundAt = 120_000)
        assertEquals(120_000L, tvSubscribeReviewNoticeTime(both, held = tvSubscribeReviewHeld(idle, importsUnsettled = emptySet()), previous = whileImporting))
        // 列过的: 导入还有没出结论的时停在上次的时刻
        assertEquals(50L, tvSubscribeReviewNoticeTime(both, held = tvSubscribeReviewHeld(idle, importsUnsettled = setOf(3)), previous = 50L))
    }

    @Test
    fun `the subscribe toast counts the shows the background is still looking up`() {
        val running = SelectionProgress(
            current = listOf(SelectionItem(1, "s1", SelectionKind.NEW, userAsked = true)),
            queued = listOf(
                SelectionItem(2, "s2", SelectionKind.NEW),
                SelectionItem(3, "s3", SelectionKind.NEW),
                SelectionItem(4, "s4", SelectionKind.NEW, retryAtMillis = now + 1000),
                SelectionItem(5, "s5", SelectionKind.NEW),
            ),
        )
        // 1 是刚订上的 (用户按的, 不算); 4 上次列不成、等着再来, 不算; 连载中、已完结不分
        assertEquals(3, tvSubscribeBackgroundBatch(pickingViewOf(running), importsUnsettled = emptySet(), except = setOf(1)))
        // 用户按的别的作品不算后台的
        val asked = SelectionProgress(queued = listOf(SelectionItem(2, "s2", SelectionKind.NEW, userAsked = true)))
        assertEquals(0, tvSubscribeBackgroundBatch(pickingViewOf(asked), importsUnsettled = emptySet(), except = setOf(1)))
        // 导入还没出首轮结论的也算 (还在队列里的 6、选版本器里也在查的 2 只算一次)
        assertEquals(4, tvSubscribeBackgroundBatch(pickingViewOf(running), importsUnsettled = setOf(2, 6), except = setOf(1)))
    }

    @Test
    fun `the found versions notice lists unseen shows with a version and writes what they download`() {
        val autoA = testSubscription(auto = testPicked("A"), downloading = true)
        val off = testSubscription(auto = testPicked("B"), downloading = false, finished = true)
        val noVersion = testSubscription()
        val subscriptions: Map<Int, SubscribedSubject> = mapOf(1 to autoA, 2 to off, 3 to noVersion, 4 to autoA)
        val snapshot = TvSubscribeSnapshot(
            subscriptions,
            status = testStatus(testSubject(1, toDownload = 3), testSubject(2, toDownload = 5)),
            subjects = subscriptions.mapValues { (id, _) -> TvSubscribeSubject("s$id", null) },
            news = mapOf(1 to 100L, 2 to 50L, 3 to 70L),
        )
        // 3 还没有用的那一路 (不列); 4 看过了 (不在 news 里)
        val items = tvSubscribeReviewItems(snapshot).associateBy { it.subjectId }
        assertEquals(setOf(1, 2), items.keys)
        assertEquals(100L, items.getValue(1).foundAtMillis)
        assertTrue(items.getValue(1).download)
        assertEquals(3, items.getValue(1).episodes, "自动下载的写要下几集已播出的")
        assertFalse(items.getValue(2).download)
        assertNull(items.getValue(2).episodes, "不下载的不写集数")
        assertTrue(items.getValue(2).finished, "类照订上时记的")
        // 本机没有下好的: 不写「已有下载」
        assertFalse(items.getValue(1).hasDownloads)
        // 本机有这部下好的正片 (本机那一路里有它) 时标上几集, 不管用的是不是那一路
        val marked = tvSubscribeReviewItems(snapshot, downloaded = mapOf(2 to 5)).associateBy { it.subjectId }
        assertFalse(marked.getValue(1).hasDownloads)
        assertTrue(marked.getValue(2).hasDownloads)
        assertEquals(5, marked.getValue(2).downloadedEpisodes)
    }

    @Test
    fun `shows without a version are listed until they have one`() {
        val missing = testSubscription(miss = VersionMiss(5, listOf("720P", "720P")))
        val found = testSubscription(mode = VersionMode.PINNED, pinned = testPicked("P"))
        val snapshot = snapshotOf(mapOf(1 to missing, 2 to found, 3 to missing))
        val items = tvSubscribeMissingItems(snapshot, mapOf(1 to 100L, 2 to 200L, 3 to 300L, 9 to 400L))
        // 此刻有了用的那一路的 (2) 当场不列, 不再订阅的 (9) 不列; 变成这样晚的在前; 带着数据层记下的那一份
        assertEquals(listOf(3, 1), items.map { it.subjectId })
        assertEquals(listOf("720P", "720P"), items.first().miss?.found)
        assertEquals(MissReason.NO_MATCH, items.first().reason)
        // 还没有能查的集的也在这一条里, 带上为什么
        val unread = testSubscription(miss = VersionMiss(5, reason = MissReason.UNREAD))
        assertEquals(MissReason.UNREAD, tvSubscribeMissingItems(snapshotOf(mapOf(4 to unread)), mapOf(4 to 100L)).single().reason)
    }

    @Test
    fun `a version in use that is late is not listed as having no version`() {
        // 用着的版本 (自动、指定一样) 某一集断更: 在「出了问题」那一条里, 不在这里; 这里只有还没定下版本的
        val auto = testSubscription(auto = testPicked("A"), miss = VersionMiss(50, listOf("720P")))
        val pinned = testSubscription(mode = VersionMode.PINNED, pinned = testPicked("P"))
        val told = testSubscription(miss = VersionMiss(5))
        val late = testProblem(TroubleKind.LATE)
        val snapshot = TvSubscribeSnapshot(
            mapOf(1 to auto, 2 to pinned, 3 to told),
            status = testStatus(
                testSubject(1, testEpisode(10, "7", EpisodeStage.DOWNLOADED), testProblemEpisode(11, late, sort = "8")),
                testSubject(2, testProblemEpisode(20, late, sort = "3")),
            ),
            subjects = mapOf(1 to TvSubscribeSubject("s1", null), 2 to TvSubscribeSubject("s2", null), 3 to TvSubscribeSubject("s3", null)),
        )
        assertEquals(listOf(3), tvSubscribeMissingItems(snapshot, mapOf(3 to 100L)).map { it.subjectId })
    }

    private fun snapshotOf(subscriptions: Map<Int, SubscribedSubject>) =
        TvSubscribeSnapshot(subscriptions, status = null, subjects = subscriptions.mapValues { (id, _) -> TvSubscribeSubject("s$id", null) })
}
