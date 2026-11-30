/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.fetch

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.SubjectSearchKeywords
import me.him188.ani.app.data.models.subject.SubjectSeriesInfo
import me.him188.ani.app.data.models.subject.TestSubjectCollections
import me.him188.ani.app.data.persistent.createTestPreferencesDataStore
import me.him188.ani.app.data.persistent.database.dao.createMemoryPreferredWebMediaSourceDao
import me.him188.ani.app.data.repository.media.EpisodePreferencesRepositoryImpl
import me.him188.ani.app.domain.episode.SubjectEpisodeInfoBundle
import me.him188.ani.datasources.api.source.MediaFetchRequest
import kotlin.test.Test
import kotlin.test.assertEquals

class FetchRequestsTest {
    private val preferences = EpisodePreferencesRepositoryImpl(
        store = createTestPreferencesDataStore(),
        preferredWebMediaSourceDao = createMemoryPreferredWebMediaSourceDao(),
        defaultMediaPreference = flowOf(MediaPreference.Empty),
    )

    private val subject = TestSubjectCollections.first()
    private val bundle = SubjectEpisodeInfoBundle(
        subjectId = subject.subjectInfo.subjectId,
        episodeId = subject.episodes.first().episodeInfo.episodeId,
        subjectCollectionInfo = subject,
        episodeCollectionInfo = subject.episodes.first(),
        seriesInfo = SubjectSeriesInfo.Fallback,
        subjectCompleted = false,
    )

    private val created = MediaFetchRequest.create(
        subject.subjectInfo,
        subject.episodes.first().episodeInfo,
        episodes = subject.episodes.map { it.episodeInfo },
        seriesInfo = SubjectSeriesInfo.Fallback,
    )

    @Test
    fun `without a name map or edited names the request is the one created from the bundle`() = runTest {
        assertEquals(created, episodeFetchRequest(bundle, map = null, preferences))
    }

    @Test
    fun `names the user edited for the subject replace the search names but not the names used to recognize it`() = runTest {
        preferences.setSearchKeywords(bundle.subjectId, SubjectSearchKeywords(listOf("短名", "别名")))

        val request = episodeFetchRequest(bundle, map = null, preferences)
        assertEquals(listOf("短名", "别名"), request.subjectNames)
        assertEquals("短名", request.subjectNameCN)
        assertEquals(created.nameHints, request.nameHints)
        assertEquals(request, episodeFetchRequest(bundle, map = null, preferences))
    }
}
