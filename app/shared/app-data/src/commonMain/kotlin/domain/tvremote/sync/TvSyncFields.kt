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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.him188.ani.app.data.repository.user.Settings
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn

/**
 * 设置 [settings] 里要同步的几组字段: [groups] 是 键 → 字段 (存盘的名字); 合起来才有意义的几个字段放一组, 一起比、一起换。
 * 别的字段两边各用各的, 不读也不写。
 */
internal class TvSyncFields<T>(
    private val settings: Settings<T>,
    private val serializer: KSerializer<T>,
    private val default: T,
    private val groups: Map<String, List<String>>,
) {
    val changes: Flow<Unit> get() = settings.flow.map { }

    suspend fun read(): Map<String, TvSyncLocal> {
        val current = json.encodeToJsonElement(serializer, settings.flow.first()).jsonObject
        val defaults = json.encodeToJsonElement(serializer, default).jsonObject
        return groups.mapValues { (_, fields) ->
            val value = current.only(fields)
            TvSyncLocal(value, isDefault = value == defaults.only(fields))
        }
    }

    /** 写 [entries] 里属于这份设置的几组; 认不出的取值 (对方的版本新) 那一组跳过 */
    suspend fun write(entries: Map<String, TvSyncEntry>) {
        for ((key, fields) in groups) {
            val value = entries[key]?.value as? JsonObject ?: continue
            settings.update {
                try {
                    val current = json.encodeToJsonElement(serializer, this).jsonObject
                    json.decodeFromJsonElement(serializer, JsonObject(current + value.only(fields)))
                } catch (e: IllegalArgumentException) {
                    logger.warn(e) { "TV sync: unreadable value for $key" }
                    this
                }
            }
        }
    }

    private fun JsonObject.only(fields: List<String>) = JsonObject(filterKeys { it in fields })

    private companion object {
        val logger = logger("TvSyncFields")
        val json = Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
            allowSpecialFloatingPointValues = true
        }
    }
}
