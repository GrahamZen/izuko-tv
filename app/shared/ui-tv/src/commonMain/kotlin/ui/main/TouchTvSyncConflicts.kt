/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */


package me.him188.ani.app.ui.main

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import me.him188.ani.app.domain.tvremote.sync.TvSyncConflict

/** 两边不一样的那一处, 一边的内容怎么写 (「与电视同步」那一页的卡片); 写不成一句话的为 null, 那时只写名字 */
internal sealed interface TvSyncValueText {
    data class Switch(val on: Boolean) : TvSyncValueText

    /** 空 = 没有设置 */
    data class Plain(val text: String) : TvSyncValueText
}

/** 这台与电视各是什么 (几个词之间夹 [separator]); 有一边写不出来, 或写出来一样 (不一样的是另外的字段) 时为 null */
internal fun tvSyncConflictValues(conflict: TvSyncConflict, separator: String): Pair<TvSyncValueText, TvSyncValueText>? {
    val texts = if (conflict.key == "order") {
        orderPreview(conflict)
    } else {
        val here = valueOf(conflict.key, conflict.phone, separator) ?: return null
        here to (valueOf(conflict.key, conflict.tv, separator) ?: return null)
    }
    return texts?.takeIf { it.first != it.second }
}

internal fun tvSyncConflictDetail(conflict: TvSyncConflict): String = nameOf(conflict.key, conflict.names)

/** 有名字的 (数据源) 写名字; 别的写键里 `<种类>:<内容>` 的内容, 数据源的 `<类型>|<哪一个>` 只写后一半, 没有后一半的写类型 */
private fun nameOf(key: String, names: Map<String, String>): String =
    names[key] ?: key.substringAfter(':').let { rest -> rest.substringAfterLast('|').ifBlank { rest.substringBeforeLast('|').substringAfterLast('|') } }

private fun valueOf(key: String, value: JsonElement, separator: String): TvSyncValueText? {
    val fields = value as? JsonObject ?: return null
    return when (val field = fields[MAIN_FIELDS[key]] ?: fields.values.singleOrNull()) {
        null -> null
        is JsonNull -> TvSyncValueText.Plain("")
        is JsonArray -> field.map { (it as? JsonPrimitive)?.contentOrNull ?: return null }.takeIf { key in FREE_TEXTS }?.let { TvSyncValueText.Plain(it.joinToString(separator)) }
        is JsonPrimitive -> when {
            // 存的是「显示没有字幕的」, 设置里的名字是「隐藏无字幕资源」
            field.booleanOrNull != null -> TvSyncValueText.Switch((field.booleanOrNull == true) != (key == "withoutSubtitle"))
            field.isString -> null // 选项的代号、时长的写法, 不是给人看的
            else -> TvSyncValueText.Plain(field.content)
        }

        is JsonObject -> null
    }
}

/** 从先后开始不一样的那个起, 两边各写几个数据源 (只算两边都有的) */
private fun orderPreview(conflict: TvSyncConflict): Pair<TvSyncValueText, TvSyncValueText>? {
    fun keys(value: JsonElement) = (value as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    val here = keys(conflict.phone)
    val there = keys(conflict.tv)
    val both = here.toSet() intersect there.toSet()
    val mine = here.filter { it in both }
    val theirs = there.filter { it in both }
    val from = mine.indices.firstOrNull { mine[it] != theirs[it] } ?: return null
    fun preview(list: List<String>): TvSyncValueText {
        val shown = list.drop(from).take(ORDER_PREVIEW).joinToString(" → ") { nameOf(it, conflict.names) }
        return TvSyncValueText.Plain(if (list.size > from + ORDER_PREVIEW) "$shown…" else shown)
    }
    return preview(mine) to preview(theirs)
}

private const val ORDER_PREVIEW = 3

/** 一组里有几个字段的, 写哪一个 */
private val MAIN_FIELDS = mapOf(
    "alliance" to "alliancePatterns",
    "skipOpEd" to "autoSkipOpEd",
    "playbackSpeed" to "playbackSpeed",
)

/** 内容是用户自己写的词 */
private val FREE_TEXTS = setOf("alliance", "excludedAlliance", "requiredTitle", "excludedTitle")
