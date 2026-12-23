/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.view.VersionDraft
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/** 版本列表一打开先画手上的、一次打开只收一条 (TvSubscribeVersionsState.kt) 与这一部照哪一套 ([tvSubscribePrefsTabIn]) */
class TvSubscribeVersionsStateTest {
    private val playback = SelectionPreferences(MediaPreference.Empty, MediaPreference.Empty, MediaSelectorSettings.Default)
    private val download = playback.copy(default = MediaPreference.Empty.copy(fallbackSubtitleLanguageIds = listOf("CHS")))
    private val listed = TvSubscribeVersions(listing = false, listedAtMillis = 1)

    // ---- 一打开画的

    @Test
    fun `the list opens with the rows at hand`() {
        assertSame(listed, tvSubscribeVersionsStart(listed))
    }

    @Test
    fun `the list reads only when nothing is at hand`() {
        assertSame(TV_SUBSCRIBE_VERSIONS_READING, tvSubscribeVersionsStart(null))
    }

    @Test
    fun `the counts under the preferences stay unwritten while nothing is read`() {
        assertNull(tvSubscribePrefsCountsOf(TV_SUBSCRIBE_VERSIONS_READING))
        // 在列、这一回还一个都没有: 是真的 0 个
        assertEquals(0 to 0, tvSubscribePrefsCountsOf(TvSubscribeVersions(listing = true)))
    }

    // ---- 收的那一条

    @Test
    fun `a saved choice lists by the record without waiting for another preference set`() = runTest {
        val drafts = mutableListOf<VersionDraft?>()
        val preferences = flow<SelectionPreferences> { error("not read for a saved choice") }
        val shown = tvSubscribeVersionsFlow(TvVersionCurrent(VersionChoice.Auto, testPicked()), preferences) { draft ->
            drafts += draft
            flowOf(listed)
        }.toList()
        assertEquals(listOf(listed), shown)
        assertEquals(listOf<VersionDraft?>(null), drafts)
    }

    @Test
    fun `an unsaved choice lists with the given set as soon as it is read and once per content`() = runTest {
        val drafts = mutableListOf<VersionDraft?>()
        val preferences = MutableStateFlow(download)
        val current = TvVersionCurrent(VersionChoice.Auto, testPicked(), draft = true)
        val shown = mutableListOf<TvSubscribeVersions>()
        val job = launch {
            tvSubscribeVersionsFlow(current, preferences) { draft ->
                drafts += draft
                flowOf(listed.copy(listedAtMillis = drafts.size.toLong()))
            }.take(2).toList(shown)
        }
        runCurrent()
        assertEquals(listOf(download), drafts.map { it?.preferences })
        // 内容一样的不再开一条
        preferences.value = download.copy()
        runCurrent()
        assertEquals(1, drafts.size)
        // 弹窗里改了那一套: 照新的再列一份
        preferences.value = playback
        runCurrent()
        assertEquals(listOf(download, playback), drafts.map { it?.preferences })
        assertEquals(listOf(1L, 2L), shown.map { it.listedAtMillis })
        job.cancel()
    }

    // ---- 照哪一套

    @Test
    fun `a downloading subscription uses the download set`() {
        val subscriptions = mapOf(1 to testSubscription(subjectId = 1, downloading = true))
        assertEquals(TvSubscribePrefsTab.DOWNLOAD, tvSubscribePrefsTabIn(subscriptions, 1))
    }

    @Test
    fun `a subscription without downloads and a work not subscribed use the playback set`() {
        val subscriptions = mapOf(1 to testSubscription(subjectId = 1, downloading = false))
        assertEquals(TvSubscribePrefsTab.PLAYBACK, tvSubscribePrefsTabIn(subscriptions, 1))
        assertEquals(TvSubscribePrefsTab.PLAYBACK, tvSubscribePrefsTabIn(subscriptions, 2))
    }
}
