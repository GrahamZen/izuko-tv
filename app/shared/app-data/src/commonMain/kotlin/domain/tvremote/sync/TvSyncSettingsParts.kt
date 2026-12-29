/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.models.preference.VideoScaffoldConfig
import me.him188.ani.app.data.repository.user.SettingsRepository

/** 播放习惯: 跳过片头片尾、自动播下一集、倍速、标记看过、去广告。屏幕、手势、音量、播放器布局这些各设备各用各的 */
internal class TvSyncPlaybackPart(settings: SettingsRepository) : TvSyncPart {
    override val item get() = TvSyncItem.PLAYBACK

    private val fields = TvSyncFields(
        settings.videoScaffoldConfig,
        VideoScaffoldConfig.serializer(),
        VideoScaffoldConfig.Default,
        TV_SYNC_PLAYBACK_FIELDS,
    )

    override val changes: Flow<Unit> get() = fields.changes
    override suspend fun read(): Map<String, TvSyncLocal> = fields.read()
    override suspend fun write(entries: Map<String, TvSyncEntry>) = fields.write(entries)
}

/** 选源偏好: 字幕组、必含与排除的词、字幕语言、来源类型的先后与自动选的几个开关。分辨率跟着屏幕, 搜索并发、缓存时长跟着设备, 都各用各的 */
internal class TvSyncMediaPreferencePart(settings: SettingsRepository) : TvSyncPart {
    override val item get() = TvSyncItem.MEDIA_PREFERENCE

    private val preference = TvSyncFields(
        settings.defaultMediaPreference,
        MediaPreference.serializer(),
        MediaPreference.PlatformDefault,
        mapOf(
            "alliance" to listOf("alliance", "alliancePatterns"),
            "excludedAlliance" to listOf("excludedAlliancePatterns"),
            "requiredTitle" to listOf("requiredTitlePatterns"),
            "excludedTitle" to listOf("excludedTitlePatterns"),
            "subtitleLanguage" to listOf("subtitleLanguageId", "fallbackSubtitleLanguageIds"),
            "withoutSubtitle" to listOf("showWithoutSubtitle"),
        ),
    )

    private val selector = TvSyncFields(
        settings.mediaSelectorSettings,
        MediaSelectorSettings.serializer(),
        MediaSelectorSettings.Default,
        TV_SYNC_SELECTOR_FIELDS,
    )

    override val changes: Flow<Unit> get() = merge(preference.changes, selector.changes)
    override suspend fun read(): Map<String, TvSyncLocal> = preference.read() + selector.read()
    override suspend fun write(entries: Map<String, TvSyncEntry>) {
        preference.write(entries)
        selector.write(entries)
    }
}

/** 播放器设置里归「播放习惯」的字段, 照条目分组; 设置备份也照它分 */
internal val TV_SYNC_PLAYBACK_FIELDS: Map<String, List<String>> = mapOf(
    "autoPlayNext" to listOf("autoPlayNext"),
    "skipOpEd" to listOf("autoSkipOpEd", "skipOpEdMode"),
    "opEdSkipDuration" to listOf("opEdSkipDuration"),
    "upNextTip" to listOf("upNextTipLeadSeconds"),
    "autoMarkDone" to listOf("autoMarkDone"),
    "switchOnError" to listOf("autoSwitchMediaOnPlayerError"),
    "hlsAdFilter" to listOf("enableHlsAdFiltering", "hlsAdFilteringMode"),
    "playbackSpeed" to listOf("rememberPlaybackSpeed", "playbackSpeed"),
    "fastForwardSpeed" to listOf("fastForwardSpeed"),
)

/** 选源设置里归「选源偏好」的字段, 同 [TV_SYNC_PLAYBACK_FIELDS] */
internal val TV_SYNC_SELECTOR_FIELDS: Map<String, List<String>> = mapOf(
    "kindOrder" to listOf("kindOrder", "preferKind"),
    "preferSeasons" to listOf("preferSeasons"),
    "lastSelected" to listOf("autoEnableLastSelected"),
    "rememberSelection" to listOf("rememberManualSelection"),
    "fastSelect" to listOf("fastSelectWebKind", "fastSelectWebLowTierToleranceDuration"),
    "singleEpisode" to listOf("hideSingleEpisodeForCompleted"),
    "showDisabled" to listOf("showDisabled"),
)
