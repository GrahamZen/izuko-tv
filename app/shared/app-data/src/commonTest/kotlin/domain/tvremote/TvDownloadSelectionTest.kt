/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.domain.media.fetch.MediaFetchSession
import me.him188.ani.app.domain.media.selector.LanSourceWait
import me.him188.ani.app.domain.media.selector.testFramework.FetchMediaSelectorTestSuite
import me.him188.ani.app.domain.media.selector.testFramework.runFetchMediaSelectorTestSuite
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.MediaProperties
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind.WEB
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.FileSize
import me.him188.ani.test.DisabledOnNative
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 选源时「配对的电视上下好的」那一步: 等谁、不等谁 ([selectTvDownload]) */
@DisabledOnNative
class TvDownloadSelectionTest {
    @BeforeTest
    @AfterTest
    fun forgetFailures() = LanSourceWait.reset()

    private fun FetchMediaSelectorTestSuite.init() {
        initSubject("Example Series") { episodeId = 101 }
        preferenceApi.savedUserPreference.value = MediaPreference.Any
        preferenceApi.mediaSelectorSettings.value = MediaSelectorSettings.AllVisible
    }

    /** [tv] 上下好的第 [episodeId] 集. 测试夹具只收它自己那个数据源编号的资源, 交出时再换成数据源的 */
    private fun FetchMediaSelectorTestSuite.downloaded(tv: String, episodeId: String): DefaultMedia = (TvDownloadedMedia.create(
        tv,
        TvDownloadedFile(
            "f$episodeId", episodeId, EpisodeSort(1), title = "raw", path = "v/f/raw.mp4", extension = "mp4",
            properties = MediaProperties(null, null, emptyList(), "", "", FileSize.Unspecified, null),
        ),
        MediaFetchRequest("1", "101", subjectNames = listOf("Example Series"), episodeSort = EpisodeSort(1), episodeName = ""),
    ) as DefaultMedia).copy(mediaSourceId = media().mediaSourceId)

    context(scope: TestScope)
    private fun FetchMediaSelectorTestSuite.start(session: MediaFetchSession) =
        scope.async(start = CoroutineStart.UNDISPATCHED) { selectTvDownload(session, selector) }

    context(scope: TestScope)
    private fun testScope(): TestScope = scope

    @Test
    fun `the TV is waited for while an online source is ready`() = runFetchMediaSelectorTestSuite {
        init()
        val (_, session, sources) = configureFetchSession {
            object {
                val online by web()
                val tv by web(location = MediaSourceLocation.Lan, mediaSourceId = TvDownloadedMedia.sourceIdOf("tv1"))
            }
        }
        val selected = start(session)
        sources.online.complete(media(kind = WEB, subjectName = "Example Series"))
        testScope().runCurrent()
        assertFalse(selected.isCompleted)
        sources.tv.complete(downloaded("tv1", "102"), downloaded("tv1", "101"))
        assertTrue(selected.await())
        assertEquals("izuko-tv:tv1:f101", selector.selected.value?.mediaId)
    }

    @Test
    fun `an unreachable TV is given up and not waited for next time`() = runFetchMediaSelectorTestSuite {
        init()
        val (_, session, sources) = configureFetchSession {
            object {
                val tv by web(location = MediaSourceLocation.Lan, mediaSourceId = TvDownloadedMedia.sourceIdOf("tv1"))
            }
        }
        val selected = start(session)
        sources.tv.fail()
        assertFalse(selected.await())
        assertNull(selector.selected.value)

        val (_, next) = configureFetchSession {
            object {
                val tv by web(location = MediaSourceLocation.Lan, mediaSourceId = TvDownloadedMedia.sourceIdOf("tv1"))
            }
        }
        val again = start(next)
        testScope().runCurrent()
        assertTrue(again.isCompleted)
        assertFalse(again.await())
    }

    @Test
    fun `one TV with the episode is enough and one without it changes nothing`() = runFetchMediaSelectorTestSuite {
        init()
        val (_, session, sources) = configureFetchSession {
            object {
                val without by web(location = MediaSourceLocation.Lan, mediaSourceId = TvDownloadedMedia.sourceIdOf("tv1"))
                val with by web(location = MediaSourceLocation.Lan, mediaSourceId = TvDownloadedMedia.sourceIdOf("tv2"))
                val asleep by web(location = MediaSourceLocation.Lan, mediaSourceId = TvDownloadedMedia.sourceIdOf("tv3"))
            }
        }
        val selected = start(session)
        sources.without.complete(downloaded("tv1", "102"))
        testScope().runCurrent()
        assertFalse(selected.isCompleted)
        sources.with.complete(downloaded("tv2", "101"))
        assertTrue(selected.await())
        assertEquals("izuko-tv:tv2:f101", selector.selected.value?.mediaId)
    }

    @Test
    fun `without a paired TV the step does nothing`() = runFetchMediaSelectorTestSuite {
        init()
        val (_, session, sources) = configureFetchSession {
            object {
                val nas by web(location = MediaSourceLocation.Lan)
            }
        }
        val selected = start(session)
        assertTrue(selected.isCompleted)
        assertFalse(selected.await())
        sources.nas.complete(media(kind = WEB, subjectName = "Example Series"))
    }
}
