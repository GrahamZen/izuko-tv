/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.subscription.VersionMode
import kotlin.test.Test
import kotlin.test.assertEquals

/** 逐部查看读各部 ([TvSubscribeReviewReads]): 开读了的读完为止, 换一部不从头再读 */
class TvSubscribeReviewReadsTest {
    private fun details(title: String) = TvSubscribeReviewDetails(
        title, TvSubscribeHeadline.Unknown, TvSubscribeOptions(finished = false, hasAired = false, aired = emptyList()), TvDownloadPick.Off,
        TvSubscribeReviewVersions(VersionMode.AUTO),
    )

    @Test
    fun `a read in flight is awaited again instead of restarted when the shown work changes`() = runTest {
        val calls = mutableMapOf<Int, Int>()
        val gate = CompletableDeferred<Unit>()
        val reads = TvSubscribeReviewReads(backgroundScope) { id ->
            calls[id] = (calls[id] ?: 0) + 1
            if (id == 2) gate.await()
            details("w$id")
        }
        val got = mutableMapOf<Int, TvSubscribeReviewDetails>()
        // 看着 1, 读完 1 接着读相邻的 2 (2 读得慢)
        val first = launch { reads.readIn(listOf(1, 2, 3), has = { it in got }, put = { id, d -> got[id] = d }) }
        runCurrent()
        assertEquals(setOf(1), got.keys)
        // 换到 2: 调的那一次被取消, 新的一次接着等 2
        first.cancel()
        launch { reads.readIn(listOf(2, 3, 1), has = { it in got }, put = { id, d -> got[id] = d }) }
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertEquals(setOf(1, 2, 3), got.keys)
        assertEquals(mapOf(1 to 1, 2 to 1, 3 to 1), calls)
    }

    @Test
    fun `the newly shown work is read at once instead of after the one in flight`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val reads = TvSubscribeReviewReads(backgroundScope) { id ->
            if (id == 2) gate.await()
            details("w$id")
        }
        val got = mutableMapOf<Int, TvSubscribeReviewDetails>()
        val first = launch { reads.readIn(listOf(2, 3), has = { it in got }, put = { id, d -> got[id] = d }) }
        runCurrent()
        first.cancel()
        // 跳到 3: 不等还在读的 2
        launch { reads.readIn(listOf(3, 2), has = { it in got }, put = { id, d -> got[id] = d }) }
        runCurrent()
        assertEquals(setOf(3), got.keys)
        gate.complete(Unit)
        runCurrent()
        assertEquals(setOf(2, 3), got.keys)
    }

    @Test
    fun `a failed read is reported and tried again on the next pass`() = runTest {
        var fail = true
        val failed = mutableListOf<Int>()
        val reads = TvSubscribeReviewReads(backgroundScope, onFailed = { id, _ -> failed += id }) { id ->
            if (fail) error("unreadable")
            details("w$id")
        }
        val got = mutableMapOf<Int, TvSubscribeReviewDetails>()
        reads.readIn(listOf(1), has = { it in got }, put = { id, d -> got[id] = d })
        assertEquals(listOf(1), failed)
        assertEquals(emptySet(), got.keys)
        fail = false
        reads.readIn(listOf(1), has = { it in got }, put = { id, d -> got[id] = d })
        assertEquals(setOf(1), got.keys)
    }
}
