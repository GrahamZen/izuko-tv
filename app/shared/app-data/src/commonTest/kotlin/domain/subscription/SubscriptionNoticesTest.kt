/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.app.domain.subscription.SubscriptionOrigin.User
import me.him188.ani.datasources.api.PackedDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

/**
 * 从订阅记录算出来的通知 ([SubscriptionNotices]): 新作通知整机一份, 一个系列一条, 照此刻的订阅判还列哪几部
 * (订上了的、过了一个月的不列, 关了通知不列).
 */
class SubscriptionNoticesTest {
    private var now = START

    /** 订阅记录的文件 */
    private val files = TestRecordFiles()

    /** 第 [profile] 号用户档在用这台电视 (一个进程) */
    private inner class Tv(scope: TestScope, profile: Int = 1) {
        val store = files.store(profile) { now }
        val facts = SubscriptionAiring(local = { emptyMap() }, series = { null }, clock = { now })
        val commands = SubscriptionCommands(store, facts, airedFacts = { AiredFacts(emptyList(), emptySet()) }, supervisor = TestDownloads(scope).supervisor)
        val reads = SubscriptionReads(store, clock = { now })
        val newWorks = SubscriptionNewWorks(store, series = { null })

        /** 系列 [seriesId] (没开的先开) 里发现了 [subjectIds] */
        suspend fun found(seriesId: Int, vararg subjectIds: Int) {
            if (reads.newWorksFlow.first().none { it.seriesId == seriesId }) newWorks.turnOn(seriesId, "系列 $seriesId", User)
            newWorks.recordFound(seriesId) { watch -> NewWorksCheck(subjectIds.map(::node), watch.known.orEmpty() + subjectIds.toSet()) }
        }
    }

    private fun node(id: Int) = SeriesNode(id, "新作 $id", "", "", listOf("TV"), false, PackedDate(2027, 10, 1), 12)

    // 验收 B6
    @Test
    fun `new works of a series are one notice keyed by the series with every work`() = runTest {
        val tv = Tv(this)
        tv.found(1, 2)
        now += 1000
        tv.found(1, 3)
        val notices = SubscriptionNotices(tv.reads).newWorksNotices().first()
        assertEquals(
            listOf(
                Notice(
                    kind = SubscriptionNotices.KIND_NEW_WORKS, key = SubscriptionNotices.newWorksKey(1), atMillis = START + 1000,
                    args = mapOf(
                        SubscriptionNotices.ARG_SERIES to "1",
                        SubscriptionNotices.ARG_SERIES_TITLE to "系列 1",
                        SubscriptionNotices.ARG_SUBJECTS to "2,3",
                        SubscriptionNotices.ARG_TITLES to "新作 2\n新作 3",
                    ),
                ),
            ),
            notices,
        )
        assertEquals(listOf(2 to "新作 2", 3 to "新作 3"), SubscriptionNotices.worksOf(notices.single()))
    }

    // 验收 B7
    @Test
    fun `new works are told to every profile until subscribed turned off or a month old`() = runTest {
        val a = Tv(this, profile = 1)
        a.found(1, 2, 3)
        a.found(5, 6)
        // 整机一份: 别的用户档也看得到
        val b = Tv(this, profile = 2)
        assertEquals(mapOf(1 to listOf(2, 3), 5 to listOf(6)), b.reads.newWorksToTellFlow.first().associate { (w, works) -> w.seriesId to works.map { it.subjectId } })
        // 订上了的不列; 关了通知的系列不列
        b.commands.subscribe(2, User)
        b.newWorks.turnOff(5, User)
        assertEquals(mapOf(1 to listOf(3)), b.reads.newWorksToTellFlow.first().associate { (w, works) -> w.seriesId to works.map { it.subjectId } })
        // 过了一个月不列
        now += 30.days.inWholeMilliseconds
        assertTrue(SubscriptionNotices(b.reads).newWorksNotices().first().isEmpty())
    }

    private companion object {
        /** 2027-01-15 */
        const val START = 1_800_000_000_000L
    }
}
