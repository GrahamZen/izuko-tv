/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.subject.episode.list.createTestEpisodeListItem
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertSame

class TvEpisodeGridStateTest {
    @Test
    fun markingAnEpisodeKeepsTheGridUntilTheLayoutOrSectionChanges() {
        val host = TvNativeTestHost()
        host.launch()
        try {
            var episodes by mutableStateOf((1..120).map {
                createTestEpisodeListItem(episodeId = it, collectionType = UnifiedCollectionType.NOT_COLLECTED)
            })
            var numbers by mutableStateOf(false)
            var shown: LazyGridState? = null
            var marked = false
            host.onMain {
                val view = ComposeView(host.activity)
                host.root.addView(view)
                view.setContent {
                    val items = episodes
                    val grid = rememberAllEpisodesGridState(items, numbers, selectedIndex = 0)
                    SideEffect {
                        shown = grid
                        marked = items.any { it.isDoneOrDropped }
                    }
                }
            }
            host.waitUntil("初始选集网格") { shown != null }
            val initial = host.onMain { shown }
            host.onMain {
                episodes = episodes.map { if (it.episodeId == 84) it.copy(collectionType = UnifiedCollectionType.DONE) else it }
            }
            host.waitUntil("第 84 集已看") { marked }
            assertSame(initial, host.onMain { shown })
            host.onMain { numbers = true }
            host.waitUntil("集号布局重新对齐") { shown !== initial }
            val numbered = host.onMain { shown }
            host.onMain { episodes = episodes.take(15) }
            host.waitUntil("换分段重新对齐") { shown !== numbered }
        } finally {
            host.close()
        }
    }
}
