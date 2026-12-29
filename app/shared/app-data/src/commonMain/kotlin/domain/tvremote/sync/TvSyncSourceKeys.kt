/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote.sync

import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.him188.ani.app.data.repository.media.MediaSourceInstanceRepository
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionRepository
import me.him188.ani.app.domain.mediasource.clouddrive.LocalFolderDrive
import me.him188.ani.app.domain.mediasource.instance.MediaSourceSave
import me.him188.ani.app.domain.mediasource.subscription.MediaSourceSubscription

/**
 * 两边都认得出的数据源的键。数据源的编号 (`instanceId` / `mediaSourceId`) 是各设备装的时候随机生成的, 同一个订阅的同一个源两边不一样:
 * - 订阅带来的: [FROM_SUBSCRIPTION] + 订阅地址、类型、它在订阅里的编号 (没有编号的用名字);
 * - 自己加的与自带的: [OWN] + 类型、网盘的编号 / 服务器地址 / 名字。
 *
 * @param localFolders 本地文件夹也算在内。它指着这台设备上的目录, 设备之间同步时不带; 设置备份带 (导入时看目录在不在)
 */
internal class TvSyncSourceKeys(
    saves: List<MediaSourceSave>,
    subscriptions: List<MediaSourceSubscription>,
    private val localFolders: Boolean = false,
) {
    private val urls = subscriptions.associate { it.subscriptionId to it.url }

    /** 键 → 数据源, 照这台设备上的先后 */
    val saves: Map<String, MediaSourceSave> = LinkedHashMap<String, MediaSourceSave>().apply {
        for (save in saves) {
            val key = keyOf(save) ?: continue
            // 同一个地方的同名源: 照先后各算各的
            var unique = key
            var index = 2
            while (unique in this) unique = "$key#${index++}"
            put(unique, save)
        }
    }

    private val keys: Map<String, String> = this.saves.entries.associate { (key, save) -> save.mediaSourceId to key }

    private fun keyOf(save: MediaSourceSave): String? {
        val arguments = save.config.serializedArguments as? JsonObject
        val subscriptionId = save.config.subscriptionId
        if (subscriptionId != null) {
            val url = urls[subscriptionId] ?: return null
            return FROM_SUBSCRIPTION + url + "|" + save.factoryId.value + "|" + (save.config.idInSubscription ?: arguments?.text("name").orEmpty())
        }
        val protocol = arguments?.get("protocol") as? JsonObject
        if (!localFolders && localFolderOf(arguments) != null) return null
        val identity = protocol?.text("id")
            ?: arguments?.text("drive")?.let { drive -> drive + "/" + arguments.text("name").orEmpty() }
            ?: save.config.arguments["baseUrl"]?.trimEnd('/')
            ?: arguments?.text("name")
            ?: save.mediaSourceId
        return OWN + save.factoryId.value + "|" + identity
    }

    /**
     * [value] 里出现的数据源编号换成两边都认得出的键 (随机生成的那些; 自带的数据源编号本来就一样)。
     * 编号也可能是某个字段的开头 (资源的编号以数据源的编号开头), 所以整份里找。
     */
    fun portable(value: JsonElement): JsonElement = value.mapText { text ->
        keys.entries.firstOrNull { (id, _) -> id.length >= RANDOM_ID_LENGTH && id in text }
            ?.let { (id, key) -> text.replace(id, MARK + key + MARK) }
            ?: text
    }

    /** [portable] 的反面; 里面有这台设备上没有的数据源时为 null */
    fun local(value: JsonElement): JsonElement? {
        var missing = false
        val result = value.mapText { text ->
            val start = text.indexOf(MARK)
            val end = text.indexOf(MARK, start + 1)
            if (start < 0 || end < 0) return@mapText text
            val save = saves[text.substring(start + 1, end)]
            if (save == null) {
                missing = true
                text
            } else {
                text.substring(0, start) + save.mediaSourceId + text.substring(end + 1)
            }
        }
        return result.takeIf { !missing }
    }

    private fun JsonElement.mapText(transform: (String) -> String): JsonElement = when (this) {
        is JsonNull -> this
        is JsonPrimitive -> if (isString) JsonPrimitive(transform(content)) else this
        is JsonArray -> JsonArray(map { it.mapText(transform) })
        is JsonObject -> JsonObject(mapValues { it.value.mapText(transform) })
    }

    companion object {
        const val FROM_SUBSCRIPTION = "src:"
        const val OWN = "own:"
        private const val MARK = '\u0001'
        private const val RANDOM_ID_LENGTH = 36

        suspend fun read(
            instances: MediaSourceInstanceRepository,
            subscriptions: MediaSourceSubscriptionRepository,
            localFolders: Boolean = false,
        ): TvSyncSourceKeys = TvSyncSourceKeys(instances.flow.first(), subscriptions.flow.first(), localFolders)

        /** 配置 [arguments] 是本地文件夹的时, 它的协议 (`CloudDriveProtocol`) */
        fun localFolderOf(arguments: JsonObject?): JsonObject? =
            (arguments?.get("protocol") as? JsonObject)?.takeIf { it.text("type") == LocalFolderDrive.TYPE }
    }
}

internal fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
