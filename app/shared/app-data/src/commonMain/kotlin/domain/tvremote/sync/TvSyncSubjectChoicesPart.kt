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
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.serialization.json.JsonElement
import me.him188.ani.app.data.repository.media.ManualBrowseMemories
import me.him188.ani.app.data.repository.media.ManualBrowseMemory
import me.him188.ani.app.data.repository.media.MediaSourceInstanceRepository
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionRepository
import me.him188.ani.app.domain.media.continuation.SubjectSourceTable
import me.him188.ani.app.domain.tvremote.TvSyncJson

/**
 * 每部番记住的选择: 改过的搜索名、选过的版本、音轨与字幕、手动找到的那一页、顺着看的那个资源。
 * 里面写着的数据源换成两边认得出的键 (见 [TvSyncSourceKeys]); 对方没有那个数据源时那一条不写。
 */
internal class TvSyncSubjectChoicesPart(
    /** 每部番的选源偏好、搜索名、音轨字幕, 键同 EpisodePreferencesRepository 与 SubjectTrackChoiceRepository */
    private val preferences: DataStore<Preferences>,
    private val manual: DataStore<ManualBrowseMemories>,
    private val lineages: SubjectSourceTable,
    private val instances: MediaSourceInstanceRepository,
    private val subscriptions: MediaSourceSubscriptionRepository,
) : TvSyncPart {
    override val item get() = TvSyncItem.SUBJECT_CHOICES

    override val changes: Flow<Unit>
        get() = merge(preferences.data.map { }, manual.data.map { }, lineages.changes)

    override fun unsettledOf(key: String): TvSyncUnsettled = TvSyncUnsettled.TV

    override suspend fun read(): Map<String, TvSyncLocal> = buildMap {
        val keys = TvSyncSourceKeys.read(instances, subscriptions)
        for ((key, value) in preferences.data.first().asMap()) {
            val portable = portableKeyOf(key.name) ?: continue
            val json = parsed(value as? String ?: continue) ?: continue
            put(portable, TvSyncLocal(keys.portable(json)))
        }
        for ((subjectId, memory) in manual.data.first().bySubjectId) {
            put(MANUAL + subjectId, TvSyncLocal(keys.portable(TvSyncJson.encodeToJsonElement(ManualBrowseMemory.serializer(), memory))))
        }
        for ((subjectId, row) in lineages.state().rows) {
            val json = row.played?.let(::parsed) ?: continue
            put(PLAYED + subjectId, TvSyncLocal(keys.portable(json), at = row.lastPlayedMillis))
        }
    }

    override suspend fun write(entries: Map<String, TvSyncEntry>) {
        val keys = TvSyncSourceKeys.read(instances, subscriptions)
        // 键 → 写成什么 (null = 删); 这台设备上没有那个数据源的跳过
        fun resolved(prefix: String): Map<Int, JsonElement?> = buildMap {
            for ((id, entry) in entries.under(prefix)) {
                val subjectId = id.toIntOrNull() ?: continue
                put(subjectId, if (entry.gone) null else keys.local(entry.value) ?: continue)
            }
        }

        val stored = STORED.flatMap { (portable, name) -> resolved(portable).map { (subjectId, value) -> name + subjectId to value } }
        if (stored.isNotEmpty()) preferences.edit { store ->
            for ((name, value) in stored) {
                val key = stringPreferencesKey(name)
                if (value == null) store.remove(key) else store[key] = value.toString()
            }
        }
        val memories = resolved(MANUAL).mapValues { (_, value) ->
            value?.let { TvSyncJson.decodeFromJsonElement(ManualBrowseMemory.serializer(), it) }
        }
        if (memories.isNotEmpty()) manual.updateData { current ->
            current.copy(
                bySubjectId = current.bySubjectId - memories.keys + memories.mapNotNull { (id, memory) -> memory?.let { id to it } },
            )
        }
        for ((subjectId, value) in resolved(PLAYED)) {
            val at = entries.getValue(PLAYED + subjectId).at
            lineages.updateRow(subjectId) { it.copy(played = value?.toString(), lastPlayedMillis = maxOf(it.lastPlayedMillis, at)) }
        }
    }

    /** 存的键 → 同步用的键; 不同步的 (别的前缀) 为 null */
    private fun portableKeyOf(name: String): String? = STORED.firstNotNullOfOrNull { (portable, prefix) ->
        name.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)?.toIntOrNull()?.let { portable + it }
    }

    private fun parsed(text: String): JsonElement? = runCatching { TvSyncJson.parseToJsonElement(text) }.getOrNull()

    private companion object {
        const val MANUAL = "manual:"
        const val PLAYED = "played:"

        /** 同步用的键的前缀 → 存在 [preferences] 里的键的前缀 (选源偏好的键就是条目编号) */
        val STORED = listOf("keywords:" to "search_keywords:", "tracks:" to "track_choice:", "preference:" to "")
    }
}
