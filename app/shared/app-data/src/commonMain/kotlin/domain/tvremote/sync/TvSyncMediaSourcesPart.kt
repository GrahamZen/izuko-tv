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
import kotlinx.coroutines.flow.merge
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.repository.media.MediaSourceInstanceRepository
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.mediasource.instance.MediaSourceSave
import me.him188.ani.app.domain.mediasource.subscription.MediaSourceSubscription
import me.him188.ani.app.domain.tvremote.TvSyncJson
import me.him188.ani.datasources.api.source.FactoryId
import me.him188.ani.datasources.api.source.MediaSourceConfig
import me.him188.ani.utils.platform.Uuid

/**
 * 数据源: 订阅 (按地址认)、自己加的数据源连同配置、各个数据源开没开、先后。订阅带来的数据源由各设备自己照订阅更新, 只同步开关与先后。
 * 数据源怎么两边认出是同一个见 [TvSyncSourceKeys]。本地文件夹不同步, 只有设置备份 ([readWhole]) 带它。同样整机一份的弹幕服务器 ([danmakuServers]) 与自己添加的分享 ([shares]) 也在这一项里。
 */
internal class TvSyncMediaSourcesPart(
    private val instances: MediaSourceInstanceRepository,
    private val subscriptions: MediaSourceSubscriptionRepository,
    private val danmakuServers: TvSyncDanmakuServers,
    private val shares: TvSyncAddedShares,
    settings: SettingsRepository,
    /** 加了订阅: 去更新它 (取它的数据源), 不等 */
    private val onSubscriptionAdded: () -> Unit,
    /** 各数据源 (按实例编号) 在界面上叫什么 */
    private val sourceNames: suspend () -> Map<String, String>,
) : TvSyncPart {
    override val item get() = TvSyncItem.MEDIA_SOURCES

    private val fields = TvSyncFields(
        settings.mediaSelectorSettings,
        MediaSelectorSettings.serializer(),
        MediaSelectorSettings.Default,
        mapOf(RESTORE_ORDER to listOf("restoreSubscriptionOrder")),
    )

    override val changes: Flow<Unit> get() = merge(instances.flow.map { }, subscriptions.flow.map { }, fields.changes, danmakuServers.changes, shares.changes)

    /** 订阅带来的数据源跟着订阅出现、消失, 不是用户删的; 先后一直有 */
    override fun removalOf(key: String): TvSyncRemoval =
        if (key.startsWith(TvSyncSourceKeys.FROM_SUBSCRIPTION)) TvSyncRemoval.IGNORE else TvSyncRemoval.DELETE

    /** 只差名字、开关的同一条不值得问 */
    override fun unsettledOf(key: String): TvSyncUnsettled = if (BY_TV.any { key.startsWith(it) }) TvSyncUnsettled.TV else TvSyncUnsettled.ASK

    override suspend fun names(): Map<String, String> {
        val names = sourceNames()
        return buildMap {
            for ((key, save) in TvSyncSourceKeys.read(instances, subscriptions, localFolders = true).saves) names[save.instanceId]?.let { put(key, it) }
        }
    }

    /** 先后只比两边都有的那些 */
    override fun same(key: String, a: JsonElement, b: JsonElement): Boolean {
        if (key != ORDER) return a == b
        val first = a.keyList()
        val second = b.keyList()
        val both = first.toSet() intersect second.toSet()
        return first.filter { it in both } == second.filter { it in both }
    }

    /** 先后存整份: 要认出是「换了先后」还是「多了少了几个」 */
    override fun printOf(key: String, value: JsonElement): String = if (key == ORDER) value.toString() else super.printOf(key, value)

    override fun changedSince(key: String, print: String, value: JsonElement): Boolean =
        if (key == ORDER) {
            !same(key, runCatching { TvSyncJson.parseToJsonElement(print) }.getOrDefault(JsonArray(emptyList())), value)
        } else {
            super.changedSince(key, print, value)
        }

    override suspend fun read(): Map<String, TvSyncLocal> = read(TvSyncSourceKeys.read(instances, subscriptions).saves)

    private suspend fun read(sources: Map<String, MediaSourceSave>): Map<String, TvSyncLocal> = buildMap {
        putAll(fields.read())
        for (subscription in subscriptions.flow.first()) {
            put(SUBSCRIPTION + subscription.url, TvSyncLocal(encode(SubscriptionState.serializer(), SubscriptionState(subscription.enabled))))
        }
        for ((key, save) in sources) {
            val config = save.config
            val fromSubscription = config.subscriptionId != null
            val state = if (fromSubscription) {
                SourceState(save.isEnabled)
            } else {
                SourceState(save.isEnabled, config.arguments, config.serializedArguments, config.tags)
            }
            put(
                key,
                TvSyncLocal(
                    encode(SourceState.serializer(), state),
                    // 开着的、没有配置的: 装好就是这样
                    isDefault = state == SourceState(enabled = true),
                    extra = if (fromSubscription) null else JsonPrimitive(save.mediaSourceId),
                ),
            )
        }
        put(ORDER, TvSyncLocal(JsonArray(sources.keys.map(::JsonPrimitive))))
        putAll(danmakuServers.read())
        putAll(shares.read())
    }

    override suspend fun readWhole(): Map<String, TvSyncLocal> {
        val saves = TvSyncSourceKeys.read(instances, subscriptions, localFolders = true).saves
        return read(saves).mapValues { (key, local) ->
            val save = saves[key]?.takeIf { it.config.subscriptionId != null } ?: return@mapValues local
            TvSyncLocal(local.value, local.isDefault, local.at, extra = encode(MediaSourceSave.serializer(), save))
        }
    }

    override suspend fun write(entries: Map<String, TvSyncEntry>) {
        fields.write(entries)
        val subscriptionAdded = writeSubscriptions(entries.under(SUBSCRIPTION))
        writeSources(entries)
        entries[ORDER]?.value?.let { order ->
            val sources = TvSyncSourceKeys.read(instances, subscriptions, localFolders = true).saves
            instances.partiallyReorder(order.keyList().mapNotNull { sources[it]?.instanceId })
        }
        danmakuServers.write(entries)
        shares.write(entries)
        // 数据源写好了再更新: 更新要拿订阅里的与这台上已有的对
        if (subscriptionAdded) onSubscriptionAdded()
    }

    /** 返回有没有加了新的订阅 */
    private suspend fun writeSubscriptions(entries: Map<String, TvSyncEntry>): Boolean {
        var added = false
        for ((url, entry) in entries) {
            val existing = subscriptions.flow.first().firstOrNull { it.url == url }
            if (entry.gone) {
                existing ?: continue
                // 仓库的 remove 不管它带来的数据源, 先删那些 (同设置页删订阅)
                instances.removeAll(instances.flow.first().filter { it.config.subscriptionId == existing.subscriptionId }.map { it.instanceId })
                subscriptions.remove(existing)
                continue
            }
            val enabled = TvSyncJson.decodeFromJsonElement(SubscriptionState.serializer(), entry.value).enabled
            if (existing != null) {
                subscriptions.update(existing.subscriptionId) { it.copy(enabled = enabled) }
            } else {
                subscriptions.add(MediaSourceSubscription(subscriptionId = Uuid.randomString(), url = url, enabled = enabled))
                added = true
            }
        }
        return added
    }

    private suspend fun writeSources(entries: Map<String, TvSyncEntry>) {
        val sources = TvSyncSourceKeys.read(instances, subscriptions, localFolders = true).saves
        for ((key, entry) in entries) {
            val own = key.startsWith(TvSyncSourceKeys.OWN)
            if (!own && !key.startsWith(TvSyncSourceKeys.FROM_SUBSCRIPTION)) continue
            val existing = sources[key]
            if (entry.gone) {
                if (own && existing != null) instances.remove(existing.instanceId)
                continue
            }
            val state = TvSyncJson.decodeFromJsonElement(SourceState.serializer(), entry.value)
            when {
                existing != null -> instances.updateSave(existing.instanceId) {
                    copy(
                        isEnabled = state.enabled,
                        config = if (own) config.copy(arguments = state.arguments, serializedArguments = state.serializedArguments, tags = state.tags) else config,
                    )
                }

                own -> add(key, state, mediaSourceId = entry.extra?.jsonPrimitive?.content)
                // 订阅带来的、这台上还没有: 带着配置 (见 readWhole) 就先加上, 没带的等订阅更新出来, 下次同步再写
                else -> entry.extra?.let { addFromSubscription(key, state, TvSyncJson.decodeFromJsonElement(MediaSourceSave.serializer(), it)) }
            }
        }
    }

    /** 编号同 [add]; 之后订阅更新时照它在订阅里的编号 (或名字) 认出来, 接着更新它 */
    private suspend fun addFromSubscription(key: String, state: SourceState, save: MediaSourceSave) {
        val subscription = subscriptions.flow.first().firstOrNull { key.startsWith(TvSyncSourceKeys.FROM_SUBSCRIPTION + it.url + "|") } ?: return
        val instanceId = Uuid.randomString()
        instances.add(
            save.copy(
                instanceId = instanceId,
                mediaSourceId = freeMediaSourceId(save.mediaSourceId) ?: instanceId,
                isEnabled = state.enabled,
                config = save.config.copy(subscriptionId = subscription.subscriptionId),
            ),
        )
    }

    /** 自带的那几种数据源编号就是类型的名字; 别的照那边的 (随机生成的, 不会撞), 这台上已经有了就要另起一个 (null) */
    private suspend fun freeMediaSourceId(id: String?): String? = id?.takeIf { instances.flow.first().none { save -> save.mediaSourceId == id } }

    private suspend fun add(key: String, state: SourceState, mediaSourceId: String?) {
        val factoryId = key.removePrefix(TvSyncSourceKeys.OWN).substringBefore('|')
        val instanceId = Uuid.randomString()
        instances.add(
            MediaSourceSave(
                instanceId = instanceId,
                mediaSourceId = freeMediaSourceId(mediaSourceId) ?: instanceId,
                factoryId = FactoryId(factoryId),
                isEnabled = state.enabled,
                config = MediaSourceConfig(arguments = state.arguments, serializedArguments = state.serializedArguments, tags = state.tags),
            ),
        )
    }

    private fun <T> encode(serializer: KSerializer<T>, value: T): JsonElement = TvSyncJson.encodeToJsonElement(serializer, value)

    private fun JsonElement.keyList(): List<String> = (this as? JsonArray).orEmpty().map { it.jsonPrimitive.content }

    @Serializable
    private data class SubscriptionState(val enabled: Boolean = true)

    @Serializable
    private data class SourceState(
        val enabled: Boolean = true,
        val arguments: Map<String, String?> = emptyMap(),
        val serializedArguments: JsonElement? = null,
        /** 导入时带的标签 (如「含广告」, 去广告照它判断) */
        val tags: List<String> = emptyList(),
    )

    companion object {
        const val SUBSCRIPTION = "sub:"
        const val ORDER = "order"

        /** 「订阅更新时恢复订阅里的顺序」 */
        const val RESTORE_ORDER = "restoreOrder"

        private val BY_TV = listOf(
            SUBSCRIPTION, TvSyncSourceKeys.FROM_SUBSCRIPTION, TvSyncDanmakuServers.SERVER, TvSyncDanmakuServers.SERVER_OFF, TvSyncAddedShares.SHARE,
        )
    }
}
