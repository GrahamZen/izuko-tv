/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android.tv

import android.content.SharedPreferences
import me.him188.ani.app.ui.main.TvPlayNextManualCards

/**
 * 「主屏操作」是订阅时手动加进来、订上了的卡的登记 ([TvPlayNextManualCards]), 落盘在 [TvPlayNextSync] 那份偏好里:
 * 认出添加时先 [add] 再去订, 办完 [settle]; 对账时 [read] + [keep], 我们重写这一行自己删掉手动卡时 [forget].
 */
internal class TvPlayNextManualRegistry(private val prefs: SharedPreferences) {
    @Synchronized
    fun read(): TvPlayNextManualCards {
        val entries = prefs.getStringSet(KEY, null).orEmpty().mapNotNull { entry ->
            val parts = entry.split(':')
            if (parts.size != 3) return@mapNotNull null
            val profileId = parts[0].toIntOrNull() ?: return@mapNotNull null
            val rowId = parts[1].toLongOrNull() ?: return@mapNotNull null
            val subjectId = parts[2].toIntOrNull() ?: return@mapNotNull null
            Triple(profileId, rowId, subjectId)
        }
        return TvPlayNextManualCards(entries.groupBy({ it.first }, { it.second to it.third }).mapValues { (_, rows) -> rows.toMap() })
    }

    /** [profileId] 加了这几张手动卡 (行 id -> 条目): 先登记, 再去订 */
    @Synchronized
    fun add(profileId: Int, rows: Map<Long, Int>) {
        if (rows.isNotEmpty()) save(read().adding(profileId, rows))
    }

    /** 手动卡 [rowIds] 办完了 (见 [TvPlayNextManualCards.settled]): 没订成的拿掉, 已经删掉的不登记回去 */
    @Synchronized
    fun settle(rowIds: Collection<Long>, subscribed: Boolean) {
        val cards = read()
        val left = cards.settled(rowIds, subscribed)
        if (left != cards) save(left)
    }

    /** [profileId] 对完账以后还登记着的手动卡 */
    @Synchronized
    fun keep(profileId: Int, rows: Map<Long, Int>) = save(read().replacing(profileId, rows))

    /** 我们自己删掉了这几行 (重写时), 不再登记 */
    @Synchronized
    fun forget(rowIds: Collection<Long>) {
        val cards = read()
        val left = cards.without(rowIds)
        if (left != cards) save(left)
    }

    private fun save(cards: TvPlayNextManualCards) {
        val entries = cards.byProfile.flatMapTo(HashSet()) { (profileId, rows) -> rows.map { (rowId, subjectId) -> "$profileId:$rowId:$subjectId" } }
        prefs.edit().putStringSet(KEY, entries).commit()
    }

    private companion object {
        const val KEY = "watch_next_manual_rows"
    }
}
