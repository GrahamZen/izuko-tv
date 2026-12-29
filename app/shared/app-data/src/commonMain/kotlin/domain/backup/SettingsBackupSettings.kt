/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.backup

import kotlinx.coroutines.flow.first
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import me.him188.ani.app.data.models.danmaku.DanmakuConfigSerializer
import me.him188.ani.app.data.models.danmaku.DanmakuFilterConfig
import me.him188.ani.app.data.models.preference.AnalyticsSettings
import me.him188.ani.app.data.models.preference.AnitorrentConfig
import me.him188.ani.app.data.models.preference.BangumiEndpointSettings
import me.him188.ani.app.data.models.preference.DanmakuSettings
import me.him188.ani.app.data.models.preference.DebugSettings
import me.him188.ani.app.data.models.preference.EndpointSelection
import me.him188.ani.app.data.models.preference.MediaCacheSettings
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.models.preference.OneshotActionConfig
import me.him188.ani.app.data.models.preference.PlayerKernelConfig
import me.him188.ani.app.data.models.preference.ProfileSettings
import me.him188.ani.app.data.models.preference.ProxySettings
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.data.models.preference.TorrentPeerConfig
import me.him188.ani.app.data.models.preference.UISettings
import me.him188.ani.app.data.models.preference.UpdateSettings
import me.him188.ani.app.data.models.preference.VideoResolverSettings
import me.him188.ani.app.data.models.preference.VideoScaffoldConfig
import me.him188.ani.app.data.repository.user.Settings
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.backup.SettingsBackupItem.DANMAKU
import me.him188.ani.app.domain.backup.SettingsBackupItem.MEDIA_PREFERENCE
import me.him188.ani.app.domain.backup.SettingsBackupItem.MEDIA_SOURCES
import me.him188.ani.app.domain.backup.SettingsBackupItem.PLAYBACK
import me.him188.ani.app.domain.backup.SettingsBackupItem.SETTINGS
import me.him188.ani.app.domain.tvremote.sync.TV_SYNC_PLAYBACK_FIELDS
import me.him188.ani.app.domain.tvremote.sync.TV_SYNC_SELECTOR_FIELDS

/**
 * 备份里照存盘的样子整份读写的设置。一份设置里的字段可能分属几项 (如播放器设置里的倍速归「播放习惯」, 别的归「应用设置」):
 * 导出时只写勾选的那几项的字段, 导入时没勾选的那几项的字段留着这台设备的。
 *
 * 与默认值相同的字段不写进文件; 读的时候没写的字段就是默认值。
 */
internal class SettingsBackupSettings(settings: SettingsRepository) {
    private val all: List<Entry<*>> = listOf(
        Entry("danmakuEnabled", settings.danmakuEnabled, Boolean.serializer()),
        Entry("danmakuConfig", settings.danmakuConfig, DanmakuConfigSerializer),
        Entry("danmakuFilterConfig", settings.danmakuFilterConfig, DanmakuFilterConfig.serializer(), DANMAKU),
        Entry("danmakuSettings", settings.danmakuSettings, DanmakuSettings.serializer(), others = mapOf(DANMAKU to setOf("disabledServices"))),
        Entry(
            "mediaSelectorSettings", settings.mediaSelectorSettings, MediaSelectorSettings.serializer(),
            // 「订阅更新时恢复顺序」在数据源那一项里 (见 TvSyncMediaSourcesPart)
            others = mapOf(MEDIA_PREFERENCE to TV_SYNC_SELECTOR_FIELDS.names(), MEDIA_SOURCES to setOf("restoreSubscriptionOrder")),
        ),
        Entry("defaultMediaPreference", settings.defaultMediaPreference, MediaPreference.serializer(), MEDIA_PREFERENCE),
        Entry("profileSettings", settings.profileSettings, ProfileSettings.serializer()),
        Entry("proxySettings", settings.proxySettings, ProxySettings.serializer()),
        Entry("bangumiEndpointSettings", settings.bangumiEndpointSettings, BangumiEndpointSettings.serializer()),
        Entry("tmdbImagesDisabled", settings.tmdbImagesDisabled, Boolean.serializer()),
        Entry("tmdbImageEndpoint", settings.tmdbImageEndpoint, EndpointSelection.serializer()),
        Entry("mediaCacheSettings", settings.mediaCacheSettings, MediaCacheSettings.serializer()),
        Entry("uiSettings", settings.uiSettings, UISettings.serializer()),
        Entry("themeSettings", settings.themeSettings, ThemeSettings.serializer()),
        Entry("updateSettings", settings.updateSettings, UpdateSettings.serializer()),
        Entry(
            "videoScaffoldConfig", settings.videoScaffoldConfig, VideoScaffoldConfig.serializer(),
            others = mapOf(PLAYBACK to TV_SYNC_PLAYBACK_FIELDS.names()),
        ),
        Entry("playerKernelConfig", settings.playerKernelConfig, PlayerKernelConfig.serializer()),
        Entry("videoResolverSettings", settings.videoResolverSettings, VideoResolverSettings.serializer()),
        Entry("anitorrentConfig", settings.anitorrentConfig, AnitorrentConfig.serializer()),
        Entry("torrentPeerConfig", settings.torrentPeerConfig, TorrentPeerConfig.serializer()),
        Entry("oneshotActionConfig", settings.oneshotActionConfig, OneshotActionConfig.serializer()),
        Entry("analyticsSettings", settings.analyticsSettings, AnalyticsSettings.serializer()),
        Entry("debugSettings", settings.debugSettings, DebugSettings.serializer()),
    )

    val names: Set<String> = all.mapTo(LinkedHashSet()) { it.name }

    /** 此刻的全部设置: 名字 → 内容 */
    suspend fun read(): Map<String, JsonElement> = all.associate { it.name to it.read() }

    /** [values] 里归 [items] 的那些 */
    fun only(values: Map<String, JsonElement>, items: Set<SettingsBackupItem>): Map<String, JsonElement> = buildMap {
        for (entry in all) values[entry.name]?.let { entry.only(it, items) }?.let { put(entry.name, it) }
    }

    /** @throws IllegalArgumentException [values] 里有读不懂的 */
    fun check(values: Map<String, JsonElement>) {
        for (entry in all) values[entry.name]?.let(entry::check)
    }

    /** 写 [values] 里归 [items] 的那些, 别的字段不动 */
    suspend fun write(values: Map<String, JsonElement>, items: Set<SettingsBackupItem>) {
        for (entry in all) values[entry.name]?.let { entry.write(it, items) }
    }

    /**
     * 一份设置。
     *
     * @property owner 归哪一项
     * @property others 其中归别的项的字段
     */
    private class Entry<T>(
        val name: String,
        private val settings: Settings<T>,
        private val serializer: KSerializer<T>,
        private val owner: SettingsBackupItem = SETTINGS,
        private val others: Map<SettingsBackupItem, Set<String>> = emptyMap(),
    ) {
        private val items = others.keys + owner

        private fun ownerOf(field: String): SettingsBackupItem = others.entries.firstOrNull { field in it.value }?.key ?: owner

        suspend fun read(): JsonElement = compact.encodeToJsonElement(serializer, settings.flow.first())

        fun only(value: JsonElement, chosen: Set<SettingsBackupItem>): JsonElement? = when {
            value is JsonNull || items.none { it in chosen } -> null
            value is JsonObject -> JsonObject(value.filterKeys { ownerOf(it) in chosen })
            else -> value
        }

        fun check(value: JsonElement) {
            if (value !is JsonNull) compact.decodeFromJsonElement(serializer, value)
        }

        suspend fun write(value: JsonElement, chosen: Set<SettingsBackupItem>) {
            if (value is JsonNull || items.none { it in chosen }) return
            val theirs = compact.decodeFromJsonElement(serializer, value)
            if (items.all { it in chosen }) return settings.set(theirs)
            settings.update {
                val mine = full.encodeToJsonElement(serializer, this) as JsonObject
                val incoming = full.encodeToJsonElement(serializer, theirs) as JsonObject
                full.decodeFromJsonElement(
                    serializer,
                    JsonObject(mine.filterKeys { ownerOf(it) !in chosen } + incoming.filterKeys { ownerOf(it) in chosen }),
                )
            }
        }
    }

    private companion object {
        fun Map<String, List<String>>.names(): Set<String> = values.flatMapTo(HashSet()) { it }

        val compact = Json {
            ignoreUnknownKeys = true
            allowSpecialFloatingPointValues = true
        }
        val full = Json(compact) { encodeDefaults = true }
    }
}
