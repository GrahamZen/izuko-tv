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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * 同步的一项 ([item]) 怎么从这台设备上读出一条一条的内容、怎么写回去。两边用同一套实现, 键与内容两边认得出是同一条
 * (不用各设备自己随机生成的编号)。读写都在 [TvSyncItems] 的锁里, 一次一个。
 */
interface TvSyncPart {
    val item: TvSyncItem

    /** 内容可能变了 (多报不要紧, 读出来比过才算) */
    val changes: Flow<Unit>

    suspend fun read(): Map<String, TvSyncLocal>

    /** 同 [read], 连别的设备会自己取来的也带上 (在 [TvSyncLocal.extra] 里): 设置备份里只有文件, 导入时当场就要齐 */
    suspend fun readWhole(): Map<String, TvSyncLocal> = read()

    /** 写 [entries] (删掉的 [TvSyncEntry.gone]); 这台设备上此刻写不了的 (如那个数据源还没有) 跳过, 下次同步再来 */
    suspend fun write(entries: Map<String, TvSyncEntry>)

    /** 键给用户看时叫什么; 没有的键照键本身写 */
    suspend fun names(): Map<String, String> = emptyMap()

    /** 一边没有了那一条, 另一边怎么办 */
    fun removalOf(key: String): TvSyncRemoval = TvSyncRemoval.DELETE

    /** 两边都有、内容不一样, 又都不知道什么时候改的 (这个账号第一次开启同步) 时怎么办 */
    fun unsettledOf(key: String): TvSyncUnsettled = TvSyncUnsettled.ASK

    /** 两边的内容算不算一样 */
    fun same(key: String, a: JsonElement, b: JsonElement): Boolean = a == b

    /** 记进账本、之后拿来比「这边改过没有」的那一份 */
    fun printOf(key: String, value: JsonElement): String = value.canonical().fingerprint()

    /** 照上次记的 [print], 内容 [value] 算不算在这边改过 */
    fun changedSince(key: String, print: String, value: JsonElement): Boolean = printOf(key, value) != print
}

/** 这台设备上的一条; [at] = 数据自己记着的修改时刻 (没有时照发现它变了的时刻), 别的同 [TvSyncEntry] */
class TvSyncLocal(
    val value: JsonElement,
    val isDefault: Boolean = false,
    val at: Long? = null,
    val extra: JsonElement? = null,
)

enum class TvSyncRemoval {
    /** 另一边也删 */
    DELETE,

    /** 另一边照留 */
    KEEP,

    /** 不当成删 (那一条是跟着别的内容出现、消失的), 也不记 */
    IGNORE,
}

enum class TvSyncUnsettled {
    /** 问用户用哪边的 */
    ASK,

    /** 照电视的 */
    TV,

    /** 各用各的 */
    LEAVE,
}

/** 与字段先后无关的写法: 两边的字段先后可能不同 */
internal fun JsonElement.canonical(): String = when (this) {
    is JsonObject -> entries.sortedBy { it.key }.joinToString(",", "{", "}") { (key, value) -> "$key:${value.canonical()}" }
    is JsonArray -> joinToString(",", "[", "]") { it.canonical() }
    else -> toString()
}

/** 64 位 FNV-1a: 账本只要认出「变没变」, 存整份内容会有几百 KB */
internal fun String.fingerprint(): String {
    var hash = -3750763034362895579L // 14695981039346656037 按有符号写
    for (char in this) {
        hash = (hash xor char.code.toLong()) * 1099511628211L
    }
    return hash.toULong().toString(16)
}
