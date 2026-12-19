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
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.domain.media.selector.SourceCategory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours

/** J1.3 选源设置里挑版本真正用到的几项变了才算偏好变了 (照存着的结果重挑), 别的不算 */
class VersionPreferenceChangesTest {
    // 验收 A173
    @Test
    fun `A173 J1_3 every setting the selection reads counts as a change and the others do not`() = runTest {
        val playback = MutableStateFlow(MediaSelectorSettings.Default)
        val download = MutableStateFlow(VersionPreferenceSet(MediaPreference.PlatformDefault, MediaSelectorSettings.Default))
        val changes = ArrayList<VersionPreferenceKind>()
        backgroundScope.launch { versionPreferenceChanges(playback, MutableStateFlow(MediaPreference.PlatformDefault), download).collect { changes += it } }
        runCurrent()
        // 完结作品优先整季、类别先后: 选版本照它们挑
        playback.value = playback.value.copy(preferSeasons = !playback.value.preferSeasons)
        runCurrent()
        playback.value = playback.value.copy(kindOrder = listOf(SourceCategory.WEB, SourceCategory.BT))
        runCurrent()
        assertEquals(List(2) { VersionPreferenceKind.PLAYBACK }, changes)
        // 下载那套同样
        download.value = download.value.copy(settings = download.value.settings.copy(preferSeasons = !download.value.settings.preferSeasons))
        runCurrent()
        assertEquals(VersionPreferenceKind.DOWNLOAD, changes.last())
        // 挑版本不看的: 隐藏完结作品的单集 (只管播放, 订阅不看)、界面显示、搜索缓存多久, 都不算
        val before = changes.size
        playback.value = playback.value.copy(hideSingleEpisodeForCompleted = !playback.value.hideSingleEpisodeForCompleted)
        runCurrent()
        download.value = download.value.copy(settings = download.value.settings.copy(hideSingleEpisodeForCompleted = !download.value.settings.hideSingleEpisodeForCompleted))
        runCurrent()
        playback.value = playback.value.copy(showDisabled = !playback.value.showDisabled, webSearchCacheTtl = 12.hours)
        download.value = download.value.copy(settings = download.value.settings.copy(showDisabled = !download.value.settings.showDisabled))
        runCurrent()
        assertEquals(before, changes.size)
    }
}
