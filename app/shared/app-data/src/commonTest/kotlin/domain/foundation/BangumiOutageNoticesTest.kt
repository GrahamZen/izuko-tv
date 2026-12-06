/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.foundation

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.notice.NoticeLog
import me.him188.ani.app.data.network.BangumiStatusReport
import me.him188.ani.app.data.repository.user.Settings
import me.him188.ani.app.domain.notice.Notices
import kotlin.test.Test
import kotlin.test.assertEquals

/** [BangumiOutageNotices]: 恢复时发「已恢复」, 又出故障时撤掉. */
class BangumiOutageNoticesTest {
    private class MemorySettings<T>(initial: T) : Settings<T> {
        val state = MutableStateFlow(initial)
        override val flow: Flow<T> get() = state
        override suspend fun set(value: T) {
            state.value = value
        }
    }

    private fun report(down: Boolean) = BangumiStatusReport(
        updatedAtMillis = 0,
        components = listOf(BangumiStatusReport.Component("api.bgm.tv", "guest", down, if (down) 1_000L else null)),
        page = "https://bgmstat.us",
    )

    @Test
    fun `a recovery posts one message and the next outage takes it back`() = runTest {
        val answers = ArrayDeque(listOf(report(down = true), report(down = false), report(down = true)))
        val stats = BangumiRouteStats { testScheduler.currentTime }
        val watch = BangumiOutageWatch(stats, { _ -> answers.removeFirstOrNull() ?: report(down = true) }, backgroundScope) { testScheduler.currentTime }
        val notices = Notices(MemorySettings(NoticeLog.Empty), now = { testScheduler.currentTime })
        backgroundScope.launch { BangumiOutageNotices.follow(watch, notices) }
        runCurrent()
        val fail = { stats.allRoutesFailed("api.bgm.tv", "/v0/subjects/12", listOf(BangumiRoute.Origin), "timeout") }

        fail()
        runCurrent()
        assertEquals(emptyList(), notices.all.first().map { it.notice.key })

        advanceTimeBy(BangumiOutageWatch.RECHECK_INTERVAL_MILLIS + 1)
        val recovered = notices.all.first().single().notice
        assertEquals(BangumiOutageNotices.RECOVERED_KIND, recovered.kind)
        assertEquals(BangumiOutageWatch.RECHECK_INTERVAL_MILLIS, recovered.atMillis)
        assertEquals("1000", recovered.args[BangumiOutageNotices.ARG_SINCE])

        advanceTimeBy(BangumiOutageWatch.CHECK_INTERVAL_MILLIS)
        fail()
        runCurrent()
        assertEquals(emptyList(), notices.all.first().map { it.notice.key })
    }
}
