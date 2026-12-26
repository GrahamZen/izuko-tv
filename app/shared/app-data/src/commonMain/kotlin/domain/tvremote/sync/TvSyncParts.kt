/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import me.him188.ani.app.data.repository.media.ManualBrowseMemories
import me.him188.ani.app.data.repository.media.MediaSourceInstanceRepository
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionRepository
import me.him188.ani.app.data.repository.player.DanmakuRegexFilterRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.danmaku.server.DanmakuServerStore
import me.him188.ani.app.domain.media.continuation.SubjectSourceTable

/** 观看数据以外能同步的各项 ([TvSyncItem]), 加一项就在这里加一个 */
fun tvSyncParts(
    settings: SettingsRepository,
    danmakuRules: DanmakuRegexFilterRepository,
    danmakuServers: DanmakuServerStore,
    instances: MediaSourceInstanceRepository,
    subscriptions: MediaSourceSubscriptionRepository,
    subjectPreferences: DataStore<Preferences>,
    manualBrowseMemories: DataStore<ManualBrowseMemories>,
    lineages: SubjectSourceTable,
    onSubscriptionAdded: () -> Unit,
    sourceNames: suspend () -> Map<String, String>,
    ensureShareSource: suspend (driveId: String) -> Unit,
): List<TvSyncPart> = listOf(
    TvSyncDanmakuPart(settings, danmakuRules),
    TvSyncMediaSourcesPart(
        instances, subscriptions, TvSyncDanmakuServers(danmakuServers), TvSyncAddedShares(settings.cloudDriveAddedShares, ensureShareSource),
        settings, onSubscriptionAdded, sourceNames,
    ),
    TvSyncMediaPreferencePart(settings),
    TvSyncSubjectChoicesPart(subjectPreferences, manualBrowseMemories, lineages, instances, subscriptions),
    TvSyncPlaybackPart(settings),
    TvSyncDriveAccountsPart(settings),
)
