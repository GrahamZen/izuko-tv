/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.ui.foundation.playback.RetainedPlaybackSessionInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TouchPhonePlaybackHistoryTest {
    @Test
    fun `continue uses the retained episode or the resolved home card`() {
        val next = TvUpNextTarget(1, 14, "Series", episodeSort = "14", positionMillis = 0L, durationMillis = 0L)
        assertNull(touchPlaybackChoice(null, null, historyReady = false))
        assertEquals(TouchPlaybackChoice(null, false), touchPlaybackChoice(null, null, historyReady = true))
        assertEquals(TouchPlaybackChoice(next, false), touchPlaybackChoice(null, next, historyReady = true))
        val session = RetainedPlaybackSessionInfo(1, 12, "Series", episodeSort = "12")
        val playing = checkNotNull(touchPlaybackChoice(session, next, historyReady = false))
        assertEquals(12, playing.target?.episodeId)
        assertTrue(playing.hasSession)
    }

    @Test
    fun `cancelled startup keeps the link and the next host consumes it once`() = runTest {
        val link = TouchPhoneDeepLink.ContinueWatching
        val pending = MutableStateFlow<TouchPhoneDeepLink?>(link)
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            claimTouchLink(pending, link, flow { awaitCancellation() })
        }
        first.cancelAndJoin()
        assertEquals(link, pending.value)
        val ready = TouchPlaybackChoice(null, false)
        assertEquals(ready, claimTouchLink(pending, link, flowOf(ready)))
        assertNull(claimTouchLink(pending, link, flowOf(ready)))
        pending.value = TouchPhoneDeepLink.Search
        assertNull(claimTouchLink(pending, link, flowOf(ready)))
        assertEquals(TouchPhoneDeepLink.Search, pending.value)
    }

    @Test
    fun `clearing history cannot create a next episode and finished progress still advances`() {
        val active = EpisodeHistory(13, 40000L, subjectId = 1, durationMillis = 60000L)
        val deleted = active.copy(deletedAtMillis = 3000)
        val finished = active.copy(positionMillis = 59500L)
        assertNull(touchPlaybackHistory(listOf(deleted)))
        assertEquals(active, touchPlaybackHistory(listOf(deleted, active.copy(subjectId = null), active)))
        assertTrue(touchPlaybackHistory(listOf(finished, active))?.isFinished == true)
    }
}
