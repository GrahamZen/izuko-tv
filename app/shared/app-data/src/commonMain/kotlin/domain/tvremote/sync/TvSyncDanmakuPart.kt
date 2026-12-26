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
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import me.him188.ani.app.data.models.danmaku.DanmakuFilterConfig
import me.him188.ani.app.data.models.danmaku.DanmakuRegexFilter
import me.him188.ani.app.data.repository.player.DanmakuRegexFilterRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.tvremote.TvSyncJson
import me.him188.ani.utils.platform.Uuid

/** 弹幕屏蔽词 (按正则认) 与总开关、停用的弹幕来源。字号、透明度、显示区域这些样式各设备各用各的。 */
internal class TvSyncDanmakuPart(
    private val settings: SettingsRepository,
    private val rules: DanmakuRegexFilterRepository,
) : TvSyncPart {
    override val item get() = TvSyncItem.DANMAKU

    private val filter = TvSyncFields(
        settings.danmakuFilterConfig,
        DanmakuFilterConfig.serializer(),
        DanmakuFilterConfig.Default,
        mapOf("filter" to listOf("enableRegexFilter")),
    )

    override val changes: Flow<Unit>
        get() = merge(filter.changes, rules.flow.map { }, settings.danmakuSettings.flow.map { })

    /** 只差名字、开关的同一条屏蔽词不值得问 */
    override fun unsettledOf(key: String): TvSyncUnsettled = if (key == "filter") TvSyncUnsettled.ASK else TvSyncUnsettled.TV

    override suspend fun read(): Map<String, TvSyncLocal> = buildMap {
        putAll(filter.read())
        for (rule in rules.flow.first()) {
            getOrPut(RULE + rule.regex) { TvSyncLocal(TvSyncJson.encodeToJsonElement(Rule.serializer(), Rule(rule.name, rule.enabled))) }
        }
        for (service in settings.danmakuSettings.flow.first().disabledServices) put(SERVICE_OFF + service, OFF)
    }

    override suspend fun write(entries: Map<String, TvSyncEntry>) {
        filter.write(entries)
        val ruleEntries = entries.under(RULE)
        if (ruleEntries.isNotEmpty()) {
            rules.replaceAll(merged(rules.flow.first(), ruleEntries))
        }
        val serviceOff = entries.under(SERVICE_OFF)
        if (serviceOff.isNotEmpty()) {
            settings.danmakuSettings.update { copy(disabledServices = disabledServices.toggled(serviceOff)) }
        }
    }

    private fun merged(current: List<DanmakuRegexFilter>, entries: Map<String, TvSyncEntry>): List<DanmakuRegexFilter> {
        val changed = entries.mapValues { (_, entry) -> if (entry.gone) null else TvSyncJson.decodeFromJsonElement(Rule.serializer(), entry.value) }
        val kept = current.mapNotNull { rule ->
            if (rule.regex !in changed) return@mapNotNull rule
            changed[rule.regex]?.let { rule.copy(name = it.name, enabled = it.enabled) }
        }
        val known = kept.mapTo(HashSet()) { it.regex }
        return kept + changed.mapNotNull { (regex, rule) ->
            rule?.takeIf { regex !in known }?.let { DanmakuRegexFilter(id = Uuid.randomString(), name = it.name, regex = regex, enabled = it.enabled) }
        }
    }

    /** 一条屏蔽词里正则以外的 */
    @Serializable
    private data class Rule(val name: String = "", val enabled: Boolean = true)

    private companion object {
        const val RULE = "rule:"
        const val SERVICE_OFF = "serviceOff:"
        val OFF = TvSyncLocal(JsonPrimitive(true))
    }
}

/** 键以 [prefix] 开头的那几条, 键去掉它 */
internal fun Map<String, TvSyncEntry>.under(prefix: String): Map<String, TvSyncEntry> =
    entries.filter { it.key.startsWith(prefix) }.associate { it.key.removePrefix(prefix) to it.value }

/** 「有这一条就是在集合里」的那种 */
internal fun Set<String>.toggled(entries: Map<String, TvSyncEntry>): Set<String> =
    this - entries.filterValues { it.gone }.keys + entries.filterValues { !it.gone }.keys
