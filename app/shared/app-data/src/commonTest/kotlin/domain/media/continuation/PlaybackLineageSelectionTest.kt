/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.continuation

import me.him188.ani.app.domain.media.selector.KindOrder
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.repository.media.PlaybackLineageRepository
import me.him188.ani.app.domain.media.fetch.MediaFetchSession
import me.him188.ani.app.domain.media.selector.testFramework.FetchMediaSelectorTestSuite
import me.him188.ani.app.domain.media.selector.testFramework.runFetchMediaSelectorTestSuite
import me.him188.ani.app.domain.media.selector.testFramework.tier
import me.him188.ani.app.domain.mediasource.clouddrive.DriveShareLocation
import me.him188.ani.app.platform.DevSwitches
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind.LocalCache
import me.him188.ani.datasources.api.source.MediaSourceKind.WEB
import me.him188.ani.test.DisabledOnNative
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@DisabledOnNative
class PlaybackLineageSelectionTest {
    private val lineage = DriveShareLineage("drive-share", "testdrive", DriveShareLocation("s1", "", "番", "d1", emptyList()))

    /** 线索上的资源 = 字幕组位置写着「线索」的; 直接去取时给出 [resolution]. */
    private class FakeContinuation(
        var resolution: LineageResolution = LineageResolution.NotFound,
        private val quick: Boolean = false,
        /** 直接去取一直取不完 (站点卡住) */
        private val hang: Boolean = false,
    ) : EpisodeContinuation {
        var resolves = 0
        override fun owns(media: Media) = false
        override suspend fun lineageOf(media: Media): PlaybackLineage? = null
        override fun continues(lineage: PlaybackLineage, candidate: Media) = candidate.properties.alliance == ON_LINEAGE
        override suspend fun resolve(lineage: PlaybackLineage, request: MediaFetchRequest): LineageResolution {
            resolves++
            if (hang) awaitCancellation()
            return resolution
        }
        override fun isQuickToResolve(lineage: PlaybackLineage) = quick
    }

    /** 记在会话里那个叫 drive 的数据源上的线索 */
    private val lineageOnDrive = DriveShareLineage("drive", "testdrive", DriveShareLocation("s1", "", "番", "d1", emptyList()))

    private fun FetchMediaSelectorTestSuite.initWeb() {
        initSubject("Example Series")
        preferenceApi.savedUserPreference.value = MediaPreference.Any
        preferenceApi.mediaSelectorSettings.value = MediaSelectorSettings.AllVisible.copy(
            kindOrder = KindOrder.fromLegacy(WEB), preferSeasons = false, hideSingleEpisodeForCompleted = false,
        )
    }

    private suspend fun FetchMediaSelectorTestSuite.select(
        repository: PlaybackLineageRepository,
        continuation: EpisodeContinuation,
        session: MediaFetchSession,
    ): Boolean = PlaybackLineageSelection(repository, continuation)
        .select(SUBJECT_ID, preferenceApi.mediaSelectorContext.value.episodeInfo!!, session, selector)

    @AfterTest
    fun resetSwitch() {
        DevSwitches.lineageWorkingResults.set("1")
    }

    @Test
    fun `the lineage candidate wins over source tiers and preferences`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineage) }
        val (_, session, sources) = configureFetchSession {
            object {
                val best by web { tier = 0 }
                val drive by web { tier = 3 }
            }
        }
        sources.best.complete(media(kind = WEB, subjectName = "Example Series", alliance = "线路"))
        sources.drive.complete(
            media(kind = WEB, subjectName = "Example Series", alliance = "别的版本"),
            media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE),
        )
        testScope().runCurrent()

        assertTrue(select(repository, FakeContinuation(), session))
        assertEquals(ON_LINEAGE, selector.selected.value?.properties?.alliance)
    }

    @Test
    fun `the lineage step takes the network copy even with a cache on the lineage`() = runFetchMediaSelectorTestSuite {
        // 缓存播不播在缓存那一步定 (EpisodeCacheSelection); 走到线索这一步说明这回不播缓存
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineage) }
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
                val cache by localCache()
            }
        }
        sources.drive.complete(media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE))
        sources.cache.complete(media(kind = LocalCache, subjectName = "Example Series", alliance = ON_LINEAGE))
        testScope().runCurrent()

        assertTrue(select(repository, FakeContinuation(), session))
        assertEquals(WEB, selector.selected.value?.kind)
    }

    @Test
    fun `not among the candidates - resolved directly from the lineage`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineage) }
        val (_, session, sources) = configureFetchSession {
            object {
                val other by web()
            }
        }
        sources.other.complete(media(kind = WEB, subjectName = "Example Series", alliance = "线路"))
        testScope().runCurrent()
        val resolved = media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE)

        assertTrue(select(repository, FakeContinuation(LineageResolution.Found(resolved)), session))
        assertEquals(resolved, selector.selected.value)
    }

    @Test
    fun `a resolved resource the selector excludes is not selected`() = runFetchMediaSelectorTestSuite {
        // 直接取回来的不在候选里, 照样要过过滤规则 (这里是条目名对不上)
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineage) }
        val (_, session, sources) = configureFetchSession {
            object {
                val other by web()
            }
        }
        sources.other.complete(media(kind = WEB, subjectName = "Example Series", alliance = "线路"))
        testScope().runCurrent()
        val continuation = FakeContinuation(LineageResolution.Found(media(kind = WEB, subjectName = "完全无关的番", alliance = ON_LINEAGE)))

        assertFalse(select(repository, continuation, session))
        assertNull(selector.selected.value)
        assertEquals(1, continuation.resolves)
    }

    @Test
    fun `a quick lineage is resolved without waiting for its source to finish`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineageOnDrive) }
        val (_, session, _) = configureFetchSession {
            object {
                val drive by web()
            }
        }
        // 网盘源还在整轮搜
        testScope().runCurrent()
        val resolved = media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE)
        val start = testScope().currentTime

        assertTrue(select(repository, FakeContinuation(LineageResolution.Found(resolved), quick = true), session))
        assertEquals(resolved, selector.selected.value)
        assertTrue(testScope().currentTime - start < 10_000)
    }

    @Test
    fun `a quick lineage that cannot be opened this time waits for its source in the session`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineageOnDrive) }
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
            }
        }
        // 会话里这个源边查边交出了线索上的这一集
        sources.drive.emitEarly(media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE))
        testScope().runCurrent()
        val continuation = FakeContinuation(LineageResolution.Unavailable, quick = true)

        assertTrue(select(repository, continuation, session))
        assertEquals(ON_LINEAGE, selector.selected.value?.properties?.alliance)
        assertEquals(1, continuation.resolves)
    }

    @Test
    fun `a quick lineage whose direct lookup hangs is taken from the session as soon as its source hands it over`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineageOnDrive) }
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
            }
        }
        // 会话里这个源 (读搜索缓存) 先交出了线索上的这一集, 直接开记下的页却卡着
        sources.drive.emitEarly(media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE))
        testScope().runCurrent()
        val continuation = FakeContinuation(quick = true, hang = true)
        val start = testScope().currentTime

        assertTrue(select(repository, continuation, session))
        assertEquals(ON_LINEAGE, selector.selected.value?.properties?.alliance)
        assertTrue(testScope().currentTime - start < 1_000)
    }

    @Test
    fun `a quick lineage without this episode is settled at once`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineageOnDrive) }
        val (_, session, _) = configureFetchSession {
            object {
                val drive by web()
            }
        }
        // 会话里这个源还在整轮搜: 快取已经说了没有这一集, 不等它
        testScope().runCurrent()
        val continuation = FakeContinuation(LineageResolution.NotFound, quick = true)
        val start = testScope().currentTime

        assertFalse(select(repository, continuation, session))
        assertTrue(testScope().currentTime - start < 1_000)
        assertEquals(1, continuation.resolves)
    }

    @Test
    fun `a lineage source that finished without the episode is not searched again`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineageOnDrive) }
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
            }
        }
        sources.drive.complete(media(kind = WEB, subjectName = "Example Series", alliance = "别的线路"))
        testScope().runCurrent()
        val continuation = FakeContinuation(LineageResolution.Found(media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE)))

        assertFalse(select(repository, continuation, session))
        assertEquals(0, continuation.resolves)
    }

    @Test
    fun `a lineage source still searching after the wait is not searched again`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineageOnDrive) }
        val (_, session, _) = configureFetchSession {
            object {
                val drive by web()
            }
        }
        // 网盘源一直在整轮搜, 线索又不是能直接快取的: 等满之后交给自动选源, 不另起一遍同样的查询
        testScope().runCurrent()
        val continuation = FakeContinuation(LineageResolution.Found(media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE)))

        assertFalse(select(repository, continuation, session))
        assertEquals(0, continuation.resolves)
    }

    @Test
    fun `the lineage episode another source answers after the lineage step handed over is selected before auto select`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineageOnDrive) }
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
                val other by web()
            }
        }
        testScope().runCurrent()
        val selection = PlaybackLineageSelection(repository, FakeContinuation())
        val episode = preferenceApi.mediaSelectorContext.value.episodeInfo!!
        // 线索记的那个站一直在查: 等满之后交给自动选源
        assertFalse(selection.select(SUBJECT_ID, episode, session, selector))
        val follow = testScope().backgroundScope.launch { selection.followUntilSelected(SUBJECT_ID, episode, session, selector) }
        testScope().runCurrent()
        // 别的站随后交回了线索上的这一集 (同一个字幕组同规格常被几个站收录)
        sources.other.complete(
            media(kind = WEB, subjectName = "Example Series", alliance = "别的版本"),
            media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE),
        )
        testScope().runCurrent()
        assertEquals(ON_LINEAGE, selector.selected.value?.properties?.alliance)
        assertTrue(follow.isCompleted)
    }

    @Test
    fun `following the lineage stops once something else is selected`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineageOnDrive) }
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
                val other by web()
            }
        }
        sources.other.complete(media(kind = WEB, subjectName = "Example Series", alliance = "别的版本"))
        testScope().runCurrent()
        val selection = PlaybackLineageSelection(repository, FakeContinuation())
        val episode = preferenceApi.mediaSelectorContext.value.episodeInfo!!
        val follow = testScope().backgroundScope.launch { selection.followUntilSelected(SUBJECT_ID, episode, session, selector) }
        testScope().runCurrent()
        // 自动选源先选定了
        val chosen = selector.filteredCandidatesMedia.first().single()
        selector.selectAutomatically(chosen, expectedSelection = null)
        testScope().runCurrent()
        assertTrue(follow.isCompleted)
        sources.drive.complete(media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE))
        testScope().runCurrent()
        assertEquals(chosen, selector.selected.value)
    }

    @Test
    fun `a lineage resource from a source still searching is selected without waiting for it to finish`() = runFetchMediaSelectorTestSuite {
        DevSwitches.lineageWorkingResults.set("1")
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineageOnDrive) }
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
            }
        }
        // 开完第一页先交出这一页, 还在开别的页
        sources.drive.emitEarly(media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE))
        testScope().runCurrent()
        val continuation = FakeContinuation()
        val start = testScope().currentTime

        assertTrue(select(repository, continuation, session))
        assertEquals(ON_LINEAGE, selector.selected.value?.properties?.alliance)
        assertTrue(testScope().currentTime - start < 1_000)
        assertEquals(0, continuation.resolves)
    }

    @Test
    fun `a lineage source still searching has to finish when the switch is off`() = runFetchMediaSelectorTestSuite {
        DevSwitches.lineageWorkingResults.set("0")
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineageOnDrive) }
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
            }
        }
        sources.drive.emitEarly(media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE))
        testScope().runCurrent()

        assertFalse(select(repository, FakeContinuation(), session))
        assertNull(selector.selected.value)
    }

    @Test
    fun `a lineage without this episode is kept - a gone one is forgotten`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineage) }
        val (_, session, sources) = configureFetchSession {
            object {
                val other by web()
            }
        }
        sources.other.complete(media(kind = WEB, subjectName = "Example Series", alliance = "线路"))
        testScope().runCurrent()

        // 只是没有这一集 (新的一集还没更新): 交给自动选源, 线索留着
        assertFalse(select(repository, FakeContinuation(LineageResolution.NotFound), session))
        assertNull(selector.selected.value)
        assertEquals(lineage, repository.lineageOf(SUBJECT_ID))

        // 线索彻底失效: 忘掉
        assertFalse(select(repository, FakeContinuation(LineageResolution.Gone), session))
        assertNull(repository.lineageOf(SUBJECT_ID))
    }

    /** 本机记的线索 (与别处给的 [lineage] 不同) */
    private val ownLineage = DriveShareLineage("drive-share", "testdrive", DriveShareLocation("s2", "", "番", "d2", emptyList()))

    @Test
    fun `a handed-over lineage is followed without replacing the own lineage`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, ownLineage) }
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web { tier = 3 }
            }
        }
        sources.drive.complete(
            media(kind = WEB, subjectName = "Example Series", alliance = "别的版本"),
            media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE),
        )
        testScope().runCurrent()
        val episode = preferenceApi.mediaSelectorContext.value.episodeInfo!!
        val selection = PlaybackLineageSelection(repository, FakeContinuation())

        assertTrue(selection.selectAlong(lineage, SUBJECT_ID, episode, session, selector))
        assertEquals(ON_LINEAGE, selector.selected.value?.properties?.alliance)
        assertEquals(ownLineage, repository.lineageOf(SUBJECT_ID))
        // 已经选上了: 不再跟
        assertFalse(selection.selectAlong(lineage, SUBJECT_ID, episode, session, selector))
    }

    @Test
    fun `a handed-over lineage that is gone leaves the own lineage and remembered source alone`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, ownLineage) }
        val (_, session, sources) = configureFetchSession {
            object {
                val other by web()
            }
        }
        sources.other.complete(media(kind = WEB, subjectName = "Example Series", alliance = "线路"))
        testScope().runCurrent()
        val remembered = mutableMapOf(SUBJECT_ID to lineage.mediaSourceId)
        val forgetter = RememberedSourceForgetter { subjectId, mediaSourceId ->
            if (remembered[subjectId] == mediaSourceId) remembered.remove(subjectId)
        }
        val episode = preferenceApi.mediaSelectorContext.value.episodeInfo!!

        assertFalse(PlaybackLineageSelection(repository, FakeContinuation(LineageResolution.Gone), forgetter).selectAlong(lineage, SUBJECT_ID, episode, session, selector))
        assertNull(selector.selected.value)
        assertEquals(ownLineage, repository.lineageOf(SUBJECT_ID))
        assertEquals(lineage.mediaSourceId, remembered[SUBJECT_ID])
    }

    @Test
    fun `a gone lineage takes the remembered source on the same source along`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineage) }
        val (_, session, sources) = configureFetchSession {
            object {
                val other by web()
            }
        }
        sources.other.complete(media(kind = WEB, subjectName = "Example Series", alliance = "线路"))
        testScope().runCurrent()
        val remembered = mutableMapOf(SUBJECT_ID to lineage.mediaSourceId)
        val forgetter = RememberedSourceForgetter { subjectId, mediaSourceId ->
            if (remembered[subjectId] == mediaSourceId) remembered.remove(subjectId)
        }
        val episode = preferenceApi.mediaSelectorContext.value.episodeInfo!!

        // 只是没有这一集: 线索与记住的源都留着
        assertFalse(PlaybackLineageSelection(repository, FakeContinuation(LineageResolution.NotFound), forgetter).select(SUBJECT_ID, episode, session, selector))
        assertEquals(lineage.mediaSourceId, remembered[SUBJECT_ID])

        // 线索失效: 记住的源就是线索所在的源, 一起忘掉
        assertFalse(PlaybackLineageSelection(repository, FakeContinuation(LineageResolution.Gone), forgetter).select(SUBJECT_ID, episode, session, selector))
        assertNull(repository.lineageOf(SUBJECT_ID))
        assertNull(remembered[SUBJECT_ID])
    }

    @Test
    fun `a gone lineage leaves a remembered source on another source alone`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineage) }
        val (_, session, sources) = configureFetchSession {
            object {
                val other by web()
            }
        }
        sources.other.complete(media(kind = WEB, subjectName = "Example Series", alliance = "线路"))
        testScope().runCurrent()
        val remembered = mutableMapOf(SUBJECT_ID to "other")
        val forgetter = RememberedSourceForgetter { subjectId, mediaSourceId ->
            if (remembered[subjectId] == mediaSourceId) remembered.remove(subjectId)
        }

        assertFalse(
            PlaybackLineageSelection(repository, FakeContinuation(LineageResolution.Gone), forgetter)
                .select(SUBJECT_ID, preferenceApi.mediaSelectorContext.value.episodeInfo!!, session, selector),
        )
        assertNull(repository.lineageOf(SUBJECT_ID))
        assertEquals("other", remembered[SUBJECT_ID])
    }

    @Test
    fun `no lineage - nothing is selected and nothing is resolved`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository()
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
            }
        }
        sources.drive.complete(media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE))
        testScope().runCurrent()
        val continuation = FakeContinuation()

        assertFalse(select(repository, continuation, session))
        assertNull(selector.selected.value)
        assertEquals(0, continuation.resolves)
    }

    @Test
    fun `without an own lineage the borrowed one is followed and not recorded`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository()
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web { tier = 3 }
            }
        }
        sources.drive.complete(
            media(kind = WEB, subjectName = "Example Series", alliance = "别的版本"),
            media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE),
        )
        testScope().runCurrent()
        val episode = preferenceApi.mediaSelectorContext.value.episodeInfo!!
        val selection = PlaybackLineageSelection(repository, FakeContinuation(), borrowed = { if (it == SUBJECT_ID) lineage else null })

        assertTrue(selection.select(SUBJECT_ID, episode, session, selector))
        assertEquals(ON_LINEAGE, selector.selected.value?.properties?.alliance)
        assertNull(repository.lineageOf(SUBJECT_ID), "借来的不记进线索表")
    }

    // 验收 B5
    @Test
    fun `an own lineage wins and the borrowed one is not asked`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, ownLineage) }
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
            }
        }
        sources.drive.complete(media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE))
        testScope().runCurrent()
        val episode = preferenceApi.mediaSelectorContext.value.episodeInfo!!
        var asked = 0
        val selection = PlaybackLineageSelection(repository, FakeContinuation(), borrowed = { asked++; lineage })

        assertTrue(selection.select(SUBJECT_ID, episode, session, selector))
        assertEquals(0, asked)
    }

    @Test
    fun `a borrowed lineage that is gone forgets nothing`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository()
        val (_, session, sources) = configureFetchSession {
            object {
                val other by web()
            }
        }
        sources.other.complete(media(kind = WEB, subjectName = "Example Series", alliance = "线路"))
        testScope().runCurrent()
        val remembered = mutableMapOf(SUBJECT_ID to lineage.mediaSourceId)
        val forgetter = RememberedSourceForgetter { subjectId, mediaSourceId ->
            if (remembered[subjectId] == mediaSourceId) remembered.remove(subjectId)
        }
        val episode = preferenceApi.mediaSelectorContext.value.episodeInfo!!

        assertFalse(PlaybackLineageSelection(repository, FakeContinuation(LineageResolution.Gone), forgetter, borrowed = { lineage }).select(SUBJECT_ID, episode, session, selector))
        assertNull(selector.selected.value)
        assertNull(repository.lineageOf(SUBJECT_ID))
        assertEquals(lineage.mediaSourceId, remembered[SUBJECT_ID], "借来的失效了不忘记住的源")
    }

    /** 借来 [lineageOnDrive] (本机什么都没记) 时选源: 线索所在的 drive 与别的站 other 都还在查 */
    private fun borrowedSelection(continuation: EpisodeContinuation = FakeContinuation()) =
        PlaybackLineageSelection(createTestLineageRepository(), continuation, borrowed = { lineageOnDrive })

    @Test
    fun `a borrowed source slower than the usual wait is still taken`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
                val other by web { tier = 0 }
            }
        }
        sources.other.complete(media(kind = WEB, subjectName = "Example Series", alliance = "别的版本"))
        testScope().runCurrent()
        val episode = preferenceApi.mediaSelectorContext.value.episodeInfo!!
        // 直接去取这回取不成 (应用刚启动时网络慢), 会话里那个源 20 秒才查完
        val selection = borrowedSelection(FakeContinuation(quick = true, hang = true))
        testScope().backgroundScope.launch {
            delay(20_000)
            sources.drive.complete(media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE))
        }

        assertTrue(selection.select(SUBJECT_ID, episode, session, selector))
        assertEquals(ON_LINEAGE, selector.selected.value?.properties?.alliance)
    }

    @Test
    fun `a borrowed source that finishes without the episode is given up at once`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
                val other by web()
            }
        }
        testScope().runCurrent()
        val episode = preferenceApi.mediaSelectorContext.value.episodeInfo!!
        val start = testScope().currentTime
        testScope().backgroundScope.launch {
            delay(15_000)
            sources.drive.complete(media(kind = WEB, subjectName = "Example Series", alliance = "别的版本"))
        }

        assertFalse(borrowedSelection().select(SUBJECT_ID, episode, session, selector))
        assertNull(selector.selected.value)
        assertTrue(testScope().currentTime - start < 16_000)
    }

    @Test
    fun `a borrowed source that never finishes is given up after the longer wait and still followed`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
                val other by web()
            }
        }
        testScope().runCurrent()
        val episode = preferenceApi.mediaSelectorContext.value.episodeInfo!!
        val selection = borrowedSelection()
        val start = testScope().currentTime

        assertFalse(selection.select(SUBJECT_ID, episode, session, selector))
        assertEquals(30_000, testScope().currentTime - start)

        // 交给自动选源以后接着看: 它选定以前那个源查完了, 有就用
        val follow = testScope().backgroundScope.launch { selection.followUntilSelected(SUBJECT_ID, episode, session, selector) }
        testScope().runCurrent()
        assertNull(selector.selected.value)
        sources.drive.complete(media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE))
        testScope().runCurrent()
        assertEquals(ON_LINEAGE, selector.selected.value?.properties?.alliance)
        assertTrue(follow.isCompleted)
    }

    @Test
    fun `while waiting for a borrowed source the episode from another site counts`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
                val other by web()
            }
        }
        testScope().runCurrent()
        val episode = preferenceApi.mediaSelectorContext.value.episodeInfo!!
        val start = testScope().currentTime
        testScope().backgroundScope.launch {
            delay(15_000)
            sources.other.complete(media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE))
        }

        assertTrue(borrowedSelection().select(SUBJECT_ID, episode, session, selector))
        assertTrue(testScope().currentTime - start < 16_000)
    }

    @Test
    fun `while waiting for a borrowed source its early results count`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
            }
        }
        testScope().runCurrent()
        val episode = preferenceApi.mediaSelectorContext.value.episodeInfo!!
        val start = testScope().currentTime
        testScope().backgroundScope.launch {
            delay(15_000)
            sources.drive.emitEarly(media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE))
        }

        assertTrue(borrowedSelection().select(SUBJECT_ID, episode, session, selector))
        assertTrue(testScope().currentTime - start < 16_000)
    }

    @Test
    fun `choosing by hand ends the wait for a borrowed source`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val (_, session, sources) = configureFetchSession {
            object {
                val drive by web()
                val other by web()
            }
        }
        val byHand = media(kind = WEB, subjectName = "Example Series", alliance = "别的版本")
        sources.other.complete(byHand)
        testScope().runCurrent()
        val episode = preferenceApi.mediaSelectorContext.value.episodeInfo!!
        val chosen = selector.filteredCandidatesMedia.first().single()
        val start = testScope().currentTime
        testScope().backgroundScope.launch {
            delay(12_000)
            selector.select(chosen)
        }

        assertFalse(borrowedSelection().select(SUBJECT_ID, episode, session, selector))
        assertEquals(chosen, selector.selected.value)
        assertTrue(testScope().currentTime - start < 13_000)
    }

    @Test
    fun `a playback error switches to another resource on the lineage first`() = runFetchMediaSelectorTestSuite {
        initWeb()
        val repository = createTestLineageRepository().apply { setLineage(SUBJECT_ID, lineage) }
        val (_, session, sources) = configureFetchSession {
            object {
                val best by web { tier = 0 }
                val drive by web { tier = 3 }
            }
        }
        val failing = media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE)
        val alternative = media(kind = WEB, subjectName = "Example Series", alliance = ON_LINEAGE)
        sources.best.complete(media(kind = WEB, subjectName = "Example Series", alliance = "线路"))
        sources.drive.complete(failing, alternative)
        testScope().runCurrent()
        val selection = PlaybackLineageSelection(repository, FakeContinuation())
        val playing = assertNotNull(selector.filteredCandidatesMedia.first().firstOrNull { it.mediaId == failing.mediaId })
        selector.select(playing)

        assertTrue(selection.switchOnError(SUBJECT_ID, session, selector, setOf(playing.mediaId), playing))
        assertEquals(alternative.mediaId, selector.selected.value?.mediaId)
        // 线索上没有别的了: 交给原来的换源
        val now = assertNotNull(selector.selected.value)
        assertFalse(selection.switchOnError(SUBJECT_ID, session, selector, setOf(playing.mediaId, now.mediaId), now))
        assertEquals(now, selector.selected.value)
    }

    context(scope: TestScope)
    private fun testScope(): TestScope = scope

    private companion object {
        const val SUBJECT_ID = 400602
        const val ON_LINEAGE = "线索"
    }
}
