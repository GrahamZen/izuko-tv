/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind.DOWNLOAD
import me.him188.ani.app.domain.subscription.schedule.VersionPreview
import me.him188.ani.app.domain.subscription.schedule.VersionPreviewState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * 确认弹窗在后台算预览 ([TvSubscribeReviewPreviewJobs]): 每一部各自收; 换一部时留下的不重算, 新露出来的才开始算;
 * 算好了的离开再回来直接用; 看着的那一部先算, 别的等它有着落; 换了一部等的跟着换, 换走的那一部算不出来也不耽误别的.
 */
class TvSubscribeReviewPreviewJobsTest {
    private val started = mutableListOf<Int>()

    /** 一部算 3 秒, 算出一个版本 */
    private fun preview(subjectId: Int, kind: VersionPreferenceKind) = flow {
        started += subjectId
        emit(VersionPreviewState.Pending)
        delay(3_000)
        emit(VersionPreviewState.Ready(VersionPreview(testPicked("Group $subjectId", "bt"), null)))
    }

    @Test
    fun `switching works keeps what is being worked out and only starts the newly shown one`() = runTest {
        val previews = mutableMapOf<Pair<Int, VersionPreferenceKind>, VersionPreviewState>()
        val jobs = TvSubscribeReviewPreviewJobs(backgroundScope, previews, ::preview)
        jobs.update(listOf(2 to DOWNLOAD, 3 to DOWNLOAD, 1 to DOWNLOAD))
        runCurrent()
        assertEquals(listOf(2), started, "the work on screen goes first")
        advanceTimeBy(3_001)
        assertIs<VersionPreviewState.Ready>(previews[2 to DOWNLOAD])
        assertEquals(setOf(2, 3, 1), started.toSet(), "the neighbors start once it is done")

        // 往右换一部: 3 成了看着的那一部, 4 新露出来; 2、3 已经算好或在算, 不重算
        jobs.update(listOf(3 to DOWNLOAD, 4 to DOWNLOAD, 2 to DOWNLOAD))
        advanceTimeBy(10_000)
        assertEquals(listOf(2, 3, 1, 4), started, "only the newly shown work is started")
        assertIs<VersionPreviewState.Ready>(previews[4 to DOWNLOAD])

        // 4 算好了以后离开, 回来时直接用
        jobs.update(listOf(3 to DOWNLOAD))
        jobs.update(listOf(4 to DOWNLOAD, 3 to DOWNLOAD))
        advanceTimeBy(10_000)
        assertEquals(listOf(2, 3, 1, 4), started, "a work worked out before is not worked out again")
        jobs.cancel()
    }

    /** 1 一直算不出来 (停在在算), 别的照 [preview] */
    private fun firstStuck(subjectId: Int, kind: VersionPreferenceKind) = if (subjectId != 1) preview(subjectId, kind) else flow {
        started += subjectId
        emit(VersionPreviewState.Pending)
        awaitCancellation()
    }

    @Test
    fun `a stuck work left behind does not hold up the next ones`() = runTest {
        val previews = mutableMapOf<Pair<Int, VersionPreferenceKind>, VersionPreviewState>()
        val jobs = TvSubscribeReviewPreviewJobs(backgroundScope, previews, ::firstStuck)
        jobs.update(listOf(1 to DOWNLOAD, 2 to DOWNLOAD))
        advanceTimeBy(10_000)
        assertEquals(listOf(1), started, "the neighbor waits while the work on screen is being worked out")

        // 快速往右翻两部: 1 离开 (停下, 一直没算出来), 停在 3
        jobs.update(listOf(2 to DOWNLOAD, 3 to DOWNLOAD, 1 to DOWNLOAD))
        runCurrent()
        jobs.update(listOf(3 to DOWNLOAD, 4 to DOWNLOAD, 2 to DOWNLOAD))
        advanceTimeBy(10_000)
        for (subjectId in listOf(2, 3, 4)) assertIs<VersionPreviewState.Ready>(previews[subjectId to DOWNLOAD], "work $subjectId")
        jobs.cancel()
    }

    /**
     * 1 的分集表读得出、这一集的查询资料一时读不出 (审查第 28 条): 先在算, 再没准备好 (1 分钟后再读), 到点读得出了接着算 3 秒算出版本;
     * 别的照 [preview]
     */
    private fun firstNotReady(subjectId: Int, kind: VersionPreferenceKind) = if (subjectId != 1) preview(subjectId, kind) else flow {
        started += subjectId
        emit(VersionPreviewState.Pending)
        emit(VersionPreviewState.NotReady(retryAtMillis = 60_000))
        delay(60_000)
        emit(VersionPreviewState.Pending)
        delay(3_000)
        emit(VersionPreviewState.Ready(VersionPreview(testPicked("Group 1", "bt"), null)))
    }

    @Test
    fun `a work whose episode is not ready lets the neighbors start and shows its result once it recovers`() = runTest {
        val previews = mutableMapOf<Pair<Int, VersionPreferenceKind>, VersionPreviewState>()
        val jobs = TvSubscribeReviewPreviewJobs(backgroundScope, previews, ::firstNotReady)
        jobs.update(listOf(1 to DOWNLOAD, 2 to DOWNLOAD, 3 to DOWNLOAD))
        advanceTimeBy(3_001)
        assertIs<VersionPreviewState.NotReady>(previews[1 to DOWNLOAD])
        // 看着的那一部没准备好算有着落: 相邻的照常算, 不等它
        assertEquals(listOf(1, 2, 3), started)
        assertIs<VersionPreviewState.Ready>(previews[2 to DOWNLOAD])
        assertIs<VersionPreviewState.Ready>(previews[3 to DOWNLOAD])
        // 不换一部、不重开: 到点读得出了自己出结果, 不从头再算
        advanceTimeBy(60_000)
        assertIs<VersionPreviewState.Ready>(previews[1 to DOWNLOAD])
        assertEquals(1, started.count { it == 1 })
        jobs.cancel()
    }

    @Test
    fun `a waiting neighbor starts at once when it becomes the shown one`() = runTest {
        val previews = mutableMapOf<Pair<Int, VersionPreferenceKind>, VersionPreviewState>()
        val jobs = TvSubscribeReviewPreviewJobs(backgroundScope, previews, ::preview)
        jobs.update(listOf(1 to DOWNLOAD, 2 to DOWNLOAD))
        runCurrent()
        assertEquals(listOf(1), started)
        // 1 还在算时换到 2: 2 不再等 1, 1 是相邻的照样接着算
        jobs.update(listOf(2 to DOWNLOAD, 1 to DOWNLOAD))
        runCurrent()
        assertEquals(listOf(1, 2), started)
        advanceTimeBy(3_001)
        assertIs<VersionPreviewState.Ready>(previews[1 to DOWNLOAD])
        assertIs<VersionPreviewState.Ready>(previews[2 to DOWNLOAD])
        jobs.cancel()
    }

    @Test
    fun `a preference change drops what was worked out for that set so it is worked out again`() = runTest {
        val previews = mutableMapOf<Pair<Int, VersionPreferenceKind>, VersionPreviewState>()
        val jobs = TvSubscribeReviewPreviewJobs(backgroundScope, previews, ::preview)
        jobs.update(listOf(1 to DOWNLOAD))
        advanceTimeBy(3_001)
        assertIs<VersionPreviewState.Ready>(previews[1 to DOWNLOAD])
        jobs.update(listOf(2 to DOWNLOAD))
        advanceTimeBy(3_001)
        // 弹窗里改了下载那套: 照旧那套算好的作废; 回来照新的再算
        jobs.invalidate(DOWNLOAD)
        assertNull(previews[1 to DOWNLOAD])
        jobs.update(listOf(1 to DOWNLOAD))
        advanceTimeBy(3_001)
        assertEquals(listOf(1, 2, 1), started)
        assertIs<VersionPreviewState.Ready>(previews[1 to DOWNLOAD])
        jobs.cancel()
    }

    @Test
    fun `a neighbor left before its turn stops and starts over when shown again`() = runTest {
        val previews = mutableMapOf<Pair<Int, VersionPreferenceKind>, VersionPreviewState>()
        val jobs = TvSubscribeReviewPreviewJobs(backgroundScope, previews, ::preview)
        jobs.update(listOf(1 to DOWNLOAD, 2 to DOWNLOAD))
        runCurrent()
        // 1 还没算好就换走: 2 不再算
        jobs.update(listOf(5 to DOWNLOAD))
        advanceTimeBy(10_000)
        assertEquals(listOf(1, 5), started)
        assertNull(previews[2 to DOWNLOAD])
        jobs.cancel()
    }
}
