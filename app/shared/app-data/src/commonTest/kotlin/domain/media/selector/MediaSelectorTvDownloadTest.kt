/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector

import kotlinx.coroutines.flow.first
import me.him188.ani.app.domain.media.selector.testFramework.RecordedMediaSelectorEvent.OnBeforeSelect
import me.him188.ani.app.domain.media.selector.testFramework.RecordedMediaSelectorEvent.OnSelect
import me.him188.ani.app.domain.media.selector.testFramework.SimpleMediaSelectorTestSuite
import me.him188.ani.app.domain.media.selector.testFramework.collectEvents
import me.him188.ani.app.domain.media.selector.testFramework.runSimpleMediaSelectorTestSuite
import me.him188.ani.app.domain.tvremote.TvDownloadedFile
import me.him188.ani.app.domain.tvremote.TvDownloadedMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaProperties
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.topic.FileSize
import me.him188.ani.test.TestContainer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 配对的电视上下好的视频 ([TvDownloadedMedia]) 在选源器里: 只按这一集认, 选它不改偏好 */
@TestContainer
class MediaSelectorTvDownloadTest {
    private fun SimpleMediaSelectorTestSuite.tvFile(id: String, episodeId: String, sort: Int): Media = TvDownloadedMedia.create(
        tv = "tv1",
        // 标题里没有作品名、集号, 也不知道有没有字幕
        file = TvDownloadedFile(
            id, episodeId, EpisodeSort(sort), title = "raw", path = "v/$id/raw.mp4", extension = "mp4",
            properties = MediaProperties(null, null, emptyList(), "", "", FileSize.Unspecified, null),
        ),
        query = MediaFetchRequest(
            subjectId = "1", episodeId = "101", subjectNames = listOf(initApi.subjectName),
            episodeSort = EpisodeSort(1), episodeName = "", catalogSubjectName = initApi.subjectName,
        ),
    )

    @Test
    fun `only the files of this episode are offered and nothing else filters them`() = runSimpleMediaSelectorTestSuite {
        initSubject("Example Series") { episodeId = 101 }
        val mine = tvFile("a", "101", 1)
        // 集号都是 1, 是另一集 (如特别篇)
        mediaApi.addMedia(mine, tvFile("b", "201", 1), tvFile("c", "102", 2))
        assertEquals(listOf(mine), selector.filteredCandidatesMedia.first())
    }

    @Test
    fun `choosing a file on the TV by hand does not become a preference`() = runSimpleMediaSelectorTestSuite {
        initSubject("Example Series") { episodeId = 101 }
        val mine = tvFile("a", "101", 1)
        mediaApi.addMedia(mine)
        val before = selector.mediaSourceId.finalSelected.first()
        val collected = selector.collectEvents { assertTrue(selector.select(mine)) }
        assertEquals(mine, selector.selected.value)
        collected.assertOrder(OnBeforeSelect::class, OnSelect::class)
        assertEquals(before, selector.mediaSourceId.finalSelected.first())
    }
}
