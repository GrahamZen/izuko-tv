/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.ui.subject.episode

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import me.him188.ani.app.navigation.EpisodePageRequests
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class PlayerPageStateTest {
    private val route = NavRoutes.EpisodeDetail(1, 5)

    private class Scene(
        /** 活着的会话各在播哪一集 */
        val sessions: MutableMap<Long, Int>,
        val page: () -> PlayerPageState,
        /** 被更深的页面盖住 (播放页不组合, 状态留着) / 回来 */
        val cover: (Boolean) -> Unit,
        val idle: () -> Unit,
    )

    private fun scene(block: Scene.() -> Unit) = runAniComposeUiTest {
        val sessions = mutableMapOf<Long, Int>()
        var covered by mutableStateOf(false)
        lateinit var page: PlayerPageState
        EpisodePageRequests.record(route)
        setContent {
            val holder = rememberSaveableStateHolder()
            if (!covered) holder.SaveableStateProvider("player") { page = rememberPlayerPageState(route) { sessions[it] } }
        }
        waitForIdle()
        Scene(sessions, { page }, { covered = it; waitForIdle() }, { waitForIdle() }).block()
    }

    @Test
    fun `coming back keeps the episode switched to inside the page`() = scene {
        page().episodeId = 4
        cover(true)
        cover(false)
        assertEquals(4, page().episodeId)
        assertEquals(0, page().reopened)
    }

    @Test
    fun `coming back follows the session that moved on while the page was covered`() = scene {
        page().sessionId = 77
        page().episodeId = 4
        sessions[77] = 4
        cover(true)
        sessions[77] = 6
        cover(false)
        assertEquals(6, page().episodeId)
        assertEquals(0, page().reopened)
    }

    @Test
    fun `coming back keeps its own episode when the session is gone`() = scene {
        page().sessionId = 77
        page().episodeId = 4
        cover(true)
        sessions[78] = 6
        cover(false)
        assertEquals(4, page().episodeId)
    }

    @Test
    fun `opening the episode of the route again returns to it`() = scene {
        page().sessionId = 77
        page().episodeId = 4
        sessions[77] = 4
        cover(true)
        EpisodePageRequests.record(route)
        cover(false)
        assertEquals(5, page().episodeId)
        assertEquals(1, page().reopened)
        // 回来以后再换集、再回来, 不会又被拽回去
        page().episodeId = 6
        cover(true)
        sessions[77] = 6
        cover(false)
        assertEquals(6, page().episodeId)
        assertEquals(1, page().reopened)
    }

    @Test
    fun `opening it again while the page is showing also returns to it`() = scene {
        page().episodeId = 4
        EpisodePageRequests.record(route)
        idle()
        assertEquals(5, page().episodeId)
        assertEquals(1, page().reopened)
    }

    @Test
    fun `opening the episode the session already moved to keeps the session`() = scene {
        page().sessionId = 77
        page().episodeId = 4
        cover(true)
        sessions[77] = 5
        EpisodePageRequests.record(route)
        cover(false)
        assertEquals(5, page().episodeId)
        assertEquals(0, page().reopened)
    }

    @Test
    fun `a page just opened asks the TV to play once`() = scene {
        assertTrue(page().onCreatePlayer(1, TV))
        // 从更深的页退回来, 会话已经没了, 播放器重新建: 用户没点播放
        cover(true)
        cover(false)
        assertFalse(page().onCreatePlayer(1, TV))
        // 又点开了一次
        cover(true)
        EpisodePageRequests.record(route)
        cover(false)
        assertTrue(page().onCreatePlayer(1, TV))
    }

    @Test
    fun `a page restored after the process was killed does not ask the TV to play`() {
        // 这个进程里没点开过这一页
        val restored = PlayerPageState(episodeId = 5, seenRequest = 1000L)
        restored.onRequest(null, 5)
        assertFalse(restored.onCreatePlayer(1, TV))
        // 之后在这一页上切回手机、再切到电视: 是用户要的
        assertTrue(restored.onCreatePlayer(1, null))
        assertTrue(restored.onCreatePlayer(1, TV))
    }

    private companion object {
        const val TV = "http://192.168.1.20:8790"
    }
}
