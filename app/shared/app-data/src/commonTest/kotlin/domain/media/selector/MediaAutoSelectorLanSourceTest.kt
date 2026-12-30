/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.domain.media.fetch.MediaFetchSession
import me.him188.ani.app.domain.media.fetch.MediaSourceFetchState
import me.him188.ani.app.domain.media.selector.testFramework.FetchMediaSelectorTestSuite
import me.him188.ani.app.domain.media.selector.testFramework.runFetchMediaSelectorTestSuite
import me.him188.ani.app.domain.media.selector.testFramework.tier
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind.WEB
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.test.DisabledOnNative
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 自动选源等本机与局域网的媒体库 (Emby、Jellyfin) 查完, 最多 [LanSourceWait.CAP], 见 [LanSourceWait].
 */
@DisabledOnNative
class MediaAutoSelectorLanSourceTest {
    @BeforeTest
    fun forgetFailures() = LanSourceWait.reset()

    @Test
    fun `an online result waits for the home network library still searching`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val (_, session, sources) = configureFetchSession {
            object {
                val online by web { tier = 0 }
                val library by web(location = MediaSourceLocation.Lan) { tier = 2 }
            }
        }
        val job = launchSelection(session)
        sources.online.complete(media(kind = WEB, subjectName = "Example Series"))
        testScope().runCurrent()
        assertNull(selector.selected.value)

        sources.library.complete(media(kind = WEB, subjectName = "Example Series", location = MediaSourceLocation.Lan))
        testScope().runCurrent()
        assertEquals(sources.library.instance.mediaSourceId, selector.selected.value?.mediaSourceId)
        assertTrue(job.isCompleted)
    }

    @Test
    fun `the online result is selected as soon as the library has nothing`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val (_, session, sources) = configureFetchSession {
            object {
                val online by web { tier = 0 }
                val library by web(location = MediaSourceLocation.Lan) { tier = 2 }
            }
        }
        val job = launchSelection(session)
        sources.online.complete(media(kind = WEB, subjectName = "Example Series"))
        sources.library.complete(emptyList<Media>())
        testScope().runCurrent()
        assertEquals(sources.online.instance.mediaSourceId, selector.selected.value?.mediaSourceId)
        assertTrue(job.isCompleted)
    }

    @Test
    fun `the online result is selected when the library fails`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val (_, session, sources) = configureFetchSession {
            object {
                val online by web { tier = 0 }
                val library by web(location = MediaSourceLocation.Lan) { tier = 2 }
            }
        }
        val job = launchSelection(session)
        sources.online.complete(media(kind = WEB, subjectName = "Example Series"))
        sources.library.fail()
        testScope().runCurrent()
        assertEquals(sources.online.instance.mediaSourceId, selector.selected.value?.mediaSourceId)
        assertTrue(job.isCompleted)
    }

    @Test
    fun `the library is waited for at most five seconds`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val (_, session, sources) = configureFetchSession {
            object {
                val online by web { tier = 0 }
                val library by web(location = MediaSourceLocation.Lan) { tier = 2 }
            }
        }
        val job = launchSelection(session)
        sources.online.complete(media(kind = WEB, subjectName = "Example Series"))
        testScope().advanceTimeBy(LanSourceWait.CAP - 1.seconds)
        testScope().runCurrent()
        assertNull(selector.selected.value)
        assertFalse(job.isCompleted)

        testScope().advanceTimeBy(2.seconds)
        testScope().runCurrent()
        assertEquals(sources.online.instance.mediaSourceId, selector.selected.value?.mediaSourceId)
        assertTrue(job.isCompleted)
    }

    @Test
    fun `without a library nothing waits`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val (_, session, sources) = configureFetchSession {
            object {
                val online by web { tier = 0 }
                val other by web { tier = 2 }
            }
        }
        val job = launchSelection(session)
        sources.online.complete(media(kind = WEB, subjectName = "Example Series"))
        testScope().runCurrent()
        assertEquals(sources.online.instance.mediaSourceId, selector.selected.value?.mediaSourceId)
        assertTrue(job.isCompleted)
    }

    @Test
    fun `a library that failed is not waited for until it works again or ten minutes pass`() {
        val failed = listOf(snapshot(MediaSourceFetchState.Failed(IllegalStateException("connection refused"), 0)))
        val searching = listOf(snapshot(MediaSourceFetchState.Working))
        LanSourceWait.observe(failed, now = 0)
        assertEquals(emptyList(), LanSourceWait.pending(searching, now = 1.minutes.inWholeMilliseconds))
        assertEquals(searching, LanSourceWait.pending(searching, now = 11.minutes.inWholeMilliseconds))

        LanSourceWait.observe(failed, now = 0)
        LanSourceWait.observe(listOf(snapshot(MediaSourceFetchState.Succeed(1))), now = 1.minutes.inWholeMilliseconds)
        assertEquals(searching, LanSourceWait.pending(searching, now = 2.minutes.inWholeMilliseconds))
        // 配对的设备不在时一直不等, 有来往就恢复, 之前查失败过的也不算了
        LanSourceWait.observe(failed, now = 0)
        LanSourceWait.setAway(searching.single().mediaSourceId, away = true)
        assertEquals(emptyList(), LanSourceWait.pending(searching, now = 60.minutes.inWholeMilliseconds))
        LanSourceWait.setAway(searching.single().mediaSourceId, away = false)
        assertEquals(searching, LanSourceWait.pending(searching, now = 1.minutes.inWholeMilliseconds))
    }

    @Test
    fun `a paused library is not waited for`() {
        assertEquals(emptyList(), LanSourceWait.pending(listOf(snapshot(MediaSourceFetchState.Paused(0))), now = 0))
    }

    private fun snapshot(state: MediaSourceFetchState) =
        MediaSourceSelectionSnapshot("library", WEB, state, emptyList(), MediaSourceLocation.Lan)

    private fun FetchMediaSelectorTestSuite.initWeb() {
        initSubject("Example Series")
        preferenceApi.savedUserPreference.value = MediaPreference.Any
        preferenceApi.mediaSelectorSettings.value = MediaSelectorSettings.AllVisible.copy(
            legacyPreferKind = WEB, preferSeasons = false, hideSingleEpisodeForCompleted = false,
        )
    }

    context(scope: TestScope)
    private fun FetchMediaSelectorTestSuite.launchSelection(session: MediaFetchSession): Job =
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            MediaAutoSelector(selector).select(
                session,
                MediaAutoSelector.Config(web = MediaAutoSelector.Web(sourceTiers = preferenceApi.sourceTiers!!)),
            )
        }

    context(scope: TestScope)
    private fun testScope(): TestScope = implicit()
}
