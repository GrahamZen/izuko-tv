/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.domain.media.selector.SourceCategory.BT
import me.him188.ani.app.domain.media.selector.SourceCategory.DRIVE
import me.him188.ani.app.domain.media.selector.SourceCategory.WEB
import me.him188.ani.app.domain.subscription.AiredFacts
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.SubscribeDefaults
import me.him188.ani.app.domain.subscription.DownloadChoice
import me.him188.ani.app.domain.subscription.SubscriptionAiring
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.TestDownloads
import me.him188.ani.app.domain.subscription.TestRecordFiles
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind.DOWNLOAD
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind.PLAYBACK
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 两套版本偏好: 播放那套是设置里的数据源偏好; 下载那套没改过时同播放、类别先后 BT 在前, 改过就是自己的, 恢复默认又跟着.
 * 一部订阅下载开着用下载那套、没开用播放那套, 还没确认的照这一类的默认设置; 两套都不叠这部作品播放时记下的.
 */
class SubscriptionVersionPreferencesTest {
    private val playback = MutableStateFlow(MediaPreference.PlatformDefault.copy(excludedTitlePatterns = listOf("先行")))
    private val playbackSettings = MutableStateFlow(MediaSelectorSettings.Default.withKindOrder(listOf(WEB, BT, DRIVE)))

    @Test
    fun `the download set follows the playback set with downloads first until it is edited`() {
        val follows = downloadPreferenceOf(null, playback.value, playbackSettings.value)
        assertEquals(listOf(BT, DRIVE, WEB), follows.settings.effectiveKindOrder)
        assertEquals(playback.value, follows.preference)
        assertFalse(follows.custom)
        // 改过的: 照存的, 播放的那套变了也不管
        val stored = DownloadVersionPreference(kindOrder = listOf(DRIVE), fallbackResolutions = listOf("2160P"), excludedTitlePatterns = listOf("原盘"))
        val edited = downloadPreferenceOf(stored, playback.value.copy(fallbackResolutions = listOf("720P")), playbackSettings.value)
        assertEquals(listOf(DRIVE), edited.settings.effectiveKindOrder)
        assertEquals(listOf("2160P"), edited.preference.fallbackResolutions)
        assertEquals(listOf("原盘"), edited.preference.excludedTitlePatterns)
        assertTrue(edited.custom)
    }

    @Test
    fun `T7 a subscription downloading uses the download set and one not downloading the playback set`() {
        assertEquals(DOWNLOAD, versionPreferenceKindOf(downloading = true))
        assertEquals(PLAYBACK, versionPreferenceKindOf(downloading = false))
    }

    /** 订阅记录的文件 */
    private val files = TestRecordFiles()

    private var airing = AiringState.AIRING

    /** 订阅记录的读法、命令与放送判法 */
    private inner class Records(scope: TestScope) {
        val store = files.store { 0L }
        val facts = SubscriptionAiring(local = { ids -> ids.associateWith { airing } }, series = { null }, clock = { 0L })
        val commands = SubscriptionCommands(store, facts, airedFacts = { AiredFacts(emptyList(), emptySet()) }, supervisor = TestDownloads(scope).supervisor)
        val reads = SubscriptionReads(store, clock = { 0L })

        fun preferences() = SubscriptionVersionPreferences({ reads }, { commands }, playback, playbackSettings)

        suspend fun airingDefault(mode: DownloadMode) = commands.updateSettings { it.copy(defaults = it.defaults.copy(airing = mode)) }
    }

    @Test
    fun `editing the download set keeps it and reset makes it follow again`() = runTest {
        val subscriptions = Records(this)
        val preferences = subscriptions.preferences()
        assertEquals(listOf(BT, DRIVE, WEB), preferences.download.first().settings.effectiveKindOrder)

        // 在弹窗里改了分辨率: 存下自己的值, 之后播放的那套变了不跟
        preferences.updateDownload(preference = { it.copy(fallbackResolutions = listOf("2160P")) })
        playback.value = playback.value.copy(fallbackResolutions = listOf("720P"))
        val edited = preferences.download.first()
        assertTrue(edited.custom)
        assertEquals(listOf("2160P"), edited.preference.fallbackResolutions)
        assertEquals(listOf(BT, DRIVE, WEB), edited.settings.effectiveKindOrder)
        assertEquals(listOf("先行"), edited.preference.excludedTitlePatterns)
        assertEquals(listOf("720P"), preferences.playback.first().preference.fallbackResolutions, "播放那套照设置里的")

        // 恢复默认: 又跟着播放的那套
        preferences.resetDownload()
        val reset = preferences.download.first()
        assertFalse(reset.custom)
        assertEquals(listOf(BT, DRIVE, WEB), reset.settings.effectiveKindOrder)
        assertEquals(listOf("720P"), reset.preference.fallbackResolutions)
    }

    @Test
    fun `a subscription picks with the set of whether it downloads and never with what was remembered while playing`() = runTest {
        val subscriptions = Records(this)
        val preferences = subscriptions.preferences()
        subscriptions.commands.subscribe(1, SubscriptionOrigin.User)
        // 出厂不下载: 播放那套
        assertEquals(PLAYBACK, preferences.kindOf(1))
        assertEquals(listOf(WEB, BT, DRIVE), preferences.selectionPreferencesFor(1).settings.effectiveKindOrder)
        // 默认设置只定订上那一刻 (O13): 改了以后订上的照下载那套, 订着的不变
        subscriptions.airingDefault(DownloadMode.AUTO)
        assertEquals(PLAYBACK, preferences.kindOf(1))
        subscriptions.commands.subscribe(2, SubscriptionOrigin.User)
        assertEquals(DOWNLOAD, preferences.kindOf(2))
        // 在下载管理里打开下载: 下载那套
        subscriptions.commands.setDownload(1, DownloadChoice.Auto(), SubscriptionOrigin.User)
        val download = preferences.selectionPreferencesFor(1)
        assertEquals(listOf(BT, DRIVE, WEB), download.settings.effectiveKindOrder)
        // 两套都只照整机的偏好
        assertEquals(MediaPreference.Empty, download.subject)
        assertEquals(playback.value, download.default)
    }
}
