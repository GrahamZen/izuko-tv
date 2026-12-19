/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** 通知的来源当场重读看的是哪一样 ([tvSubscribeWatchedStates]): 只比各集的看过状态. */
class TvSubscribeWatchedChangesTest {
    private fun episode(id: Int, type: UnifiedCollectionType) =
        EpisodeCollectionInfo(EpisodeInfo(episodeId = id, type = EpisodeType.MainStory, sort = EpisodeSort(id)), type)

    @Test
    fun `marking an episode watched counts as a change`() {
        val before = createTestSubjectCollection(1, listOf(episode(7, UnifiedCollectionType.DONE), episode(8, UnifiedCollectionType.NOT_COLLECTED)), UnifiedCollectionType.DOING)
        val after = createTestSubjectCollection(1, listOf(episode(7, UnifiedCollectionType.DONE), episode(8, UnifiedCollectionType.DONE)), UnifiedCollectionType.DOING)
        assertNotEquals(tvSubscribeWatchedStates(listOf(before)), tvSubscribeWatchedStates(listOf(after)))
    }

    @Test
    fun `other fields of the subject do not count`() {
        val episodes = listOf(episode(7, UnifiedCollectionType.DONE), episode(8, UnifiedCollectionType.NOT_COLLECTED))
        val doing = createTestSubjectCollection(1, episodes, UnifiedCollectionType.DOING)
        val onHold = createTestSubjectCollection(1, episodes, UnifiedCollectionType.ON_HOLD)
        assertEquals(tvSubscribeWatchedStates(listOf(doing)), tvSubscribeWatchedStates(listOf(onHold)))
    }
}
