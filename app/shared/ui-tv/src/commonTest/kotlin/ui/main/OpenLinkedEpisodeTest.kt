/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.NavRoutes
import kotlin.test.Test
import kotlin.test.assertEquals

/** 单集链接 ([openLinkedEpisode]): 先查它属于哪个条目再开播放页. */
class OpenLinkedEpisodeTest {
    private val main = NavRoutes.Main(MainScreenPage.Exploration)
    private val stack = mutableStateListOf<NavRoutes>(main)
    private val navigator = AniNavigator().apply { setBackStack(stack) }
    private val shown = mutableListOf<String>()

    private suspend fun TestScope.open(findSubject: suspend (Int) -> Int?) = openLinkedEpisode(
        episodeId = 102,
        navigator,
        findSubject,
        showOpening = { shown += "opening" },
        showNotFound = { shown += "not found" },
        showError = { shown += "error ${it.message}" },
    )

    @Test
    fun `the episode opens in its subject without a message when the lookup is quick`() = runTest {
        open { id -> if (id == 102) 12 else null }
        assertEquals(listOf(main, NavRoutes.EpisodeDetail(12, 102)), stack.toList())
        assertEquals(emptyList(), shown)
    }

    @Test
    fun `a slow lookup says it is opening`() = runTest {
        open {
            delay(EPISODE_LOOKUP_SLOW * 2)
            12
        }
        assertEquals(listOf("opening"), shown)
        assertEquals(listOf(main, NavRoutes.EpisodeDetail(12, 102)), stack.toList())
    }

    @Test
    fun `a missing episode and a failed lookup stay on the page and say so`() = runTest {
        open { null }
        open { error("offline") }
        assertEquals(listOf("not found", "error offline"), shown)
        assertEquals(listOf<NavRoutes>(main), stack.toList())
    }
}
