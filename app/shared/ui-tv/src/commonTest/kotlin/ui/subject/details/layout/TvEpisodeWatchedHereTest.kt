/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import me.him188.ani.app.data.models.preference.TvEpisodeSpecialsPlacement
import me.him188.ani.app.ui.subject.episode.list.EpisodeListUiState
import me.him188.ani.app.ui.subject.episode.list.createTestEpisodeListItem
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * 详情页的选集认本机记的看过 (TvEpisodeWatchedHere.kt): Bangumi 上没收藏的作品看过的集记在本机, 卡片与长按那一集的菜单照并好的,
 * 本机记了的给「取消看过」(发 NOT_COLLECTED, 仓库照原来没收藏去掉本机那条).
 */
class TvEpisodeWatchedHereTest {
    private fun item(id: Int, sort: Int, type: UnifiedCollectionType) =
        createTestEpisodeListItem(sort = EpisodeSort(sort), episodeId = id, collectionType = type, isBroadcast = true)

    @Test
    fun `an episode watched on this tv offers undo in the episode menu`() {
        // 审查第 20 条: 没收藏的作品本机记了第 1 集看过; 照收藏生成的菜单还是「看过」, 再按一次发的还是 DONE
        val episodes = listOf(item(101, 1, UnifiedCollectionType.NOT_COLLECTED), item(102, 2, UnifiedCollectionType.NOT_COLLECTED))
        assertEquals(UnifiedCollectionType.DONE, episodes[0].toggledCollectionType())
        val state = EpisodeListUiState("s", mainEpisodes = episodes, otherEpisodes = emptyList(), allEpisodes = episodes)
        val merged = state.withWatchedHere(setOf(101))
        assertTrue(merged.mainEpisodes[0].isDoneOrDropped)
        assertTrue(merged.allEpisodes[0].isDoneOrDropped)
        assertEquals(UnifiedCollectionType.NOT_COLLECTED, merged.mainEpisodes[0].toggledCollectionType(), "本机记的给撤销")
        assertFalse(merged.mainEpisodes[1].isDoneOrDropped)
        assertEquals(UnifiedCollectionType.DONE, merged.mainEpisodes[1].toggledCollectionType())
    }

    @Test
    fun `the player episode strip offers undo for an episode watched on this tv`() {
        // 审查第 20 条 (第十四轮): 没收藏的作品本机记了第 1 集看过; 播放器选集条照收藏生成的菜单再按一次还是发 DONE
        val episodes = listOf(item(101, 1, UnifiedCollectionType.NOT_COLLECTED), item(102, 2, UnifiedCollectionType.NOT_COLLECTED))
        val state = EpisodeListUiState("s", mainEpisodes = episodes, otherEpisodes = emptyList(), allEpisodes = episodes)
        val strip = tvPlayerStripEpisodes(state, setOf(101), TvEpisodeSpecialsPlacement.AfterMain, playingEpisodeId = 102)
        assertEquals(listOf(101, 102), strip.map { it.episodeId })
        assertEquals(UnifiedCollectionType.NOT_COLLECTED, strip[0].toggledCollectionType(), "本机记的给撤销")
        assertEquals(UnifiedCollectionType.DONE, strip[1].toggledCollectionType())
        // 还没读出来的: 没有卡
        assertEquals(emptyList(), tvPlayerStripEpisodes(null, setOf(101), TvEpisodeSpecialsPlacement.AfterMain, playingEpisodeId = null))
    }

    @Test
    fun `episodes already watched or dropped in the collection stay as they are`() {
        val dropped = item(103, 3, UnifiedCollectionType.DROPPED)
        assertSame(dropped, dropped.withWatchedHere(setOf(103)))
        val state = EpisodeListUiState("s", mainEpisodes = listOf(dropped), otherEpisodes = emptyList(), allEpisodes = listOf(dropped))
        assertSame(state, state.withWatchedHere(emptySet()), "本机没记的不动")
    }
}
