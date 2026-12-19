/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.domain.media.selection.selectionKey

/**
 * 两套版本偏好哪一套变了: 播放的那一份 (main 的选源偏好 [playbackPreference] 与选源设置 [playbackSettings]) 与下载那套 ([download]: 改了、恢复默认,
 * 或没改过时跟着的播放的那套变了). 选源设置只比挑版本读到的那几项 ([selectionKey]: 类别先后、完结作品优先整季), 别的变了不算.
 * 协调器照它让此刻用那一套、还没有版本或「已查到版本」里还没看过的自动的作品照存着的结果重挑 (J1.3).
 */
internal fun versionPreferenceChanges(
    playbackSettings: Flow<MediaSelectorSettings>,
    playbackPreference: Flow<MediaPreference>,
    download: Flow<VersionPreferenceSet>,
): Flow<VersionPreferenceKind> = merge(
    merge(
        playbackSettings.map { it.selectionKey() }.distinctUntilChanged().drop(1).map { },
        playbackPreference.distinctUntilChanged().drop(1).map { },
    ).map { VersionPreferenceKind.PLAYBACK },
    download
        .map { it.preference to it.settings.selectionKey() }
        .distinctUntilChanged().drop(1)
        .map { VersionPreferenceKind.DOWNLOAD },
)
