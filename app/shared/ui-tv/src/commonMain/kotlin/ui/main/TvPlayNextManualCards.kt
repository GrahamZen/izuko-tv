/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import me.him188.ani.app.data.models.preference.TvPlayNextAction

/**
 * 系统主屏「接下来播放」里, 「主屏操作」是订阅时用户手动加进来、订上了的卡 (登记: 用户档 -> (行 id -> 条目)). 这种卡不是我们写的,
 * 不在 [TvPlayNextRecord.rows] 里; 登记以后对账时同我们写的卡一样认移除 (见 [detectPlayNextChangesWithManual]):
 * 移除它照「主屏操作」取消订阅 (订阅设计 §14: 没下完的停下, 下好的保留).
 * 认出添加时当场登记 ([adding]) 再去订, 办完只拿掉没订成的 ([settled]). 我们重写这一行时自己删掉的手动卡 (这部进了要写的卡、换成按集画的那张;
 * 这一行是别人写的时连手动卡一起删) 当场从登记里拿掉 ([without]), 不算用户移除; 订阅随后才办完也不登记回去, 这部的卡归我们写的那张.
 */
data class TvPlayNextManualCards(val byProfile: Map<Int, Map<Long, Int>> = emptyMap()) {
    /** [profileId] 登记的手动卡: 行 id -> 条目 */
    fun of(profileId: Int): Map<Long, Int> = byProfile[profileId].orEmpty()

    /** [profileId] 加了这几张手动卡 ([rows]: 行 id -> 条目), 认出来时先登记, 再去订 */
    fun adding(profileId: Int, rows: Map<Long, Int>): TvPlayNextManualCards =
        if (rows.isEmpty()) this else copy(byProfile = byProfile + (profileId to of(profileId) + rows))

    /**
     * 这几张手动卡办完了: 没订成 ([subscribed] = false: 下次再认时重新登记) 或改的是在看的拿掉; 订上了 (或本来订着) 的留着.
     * 不往登记里加: 办的时候我们重写把卡删掉了 (见 [without]) 的, 不登记回去.
     */
    fun settled(rowIds: Collection<Long>, subscribed: Boolean): TvPlayNextManualCards = if (subscribed) this else without(rowIds)

    /** [profileId] 对完账以后还登记着的 */
    fun replacing(profileId: Int, rows: Map<Long, Int>): TvPlayNextManualCards =
        copy(byProfile = if (rows.isEmpty()) byProfile - profileId else byProfile + (profileId to rows))

    /** 我们自己删掉的几行, 谁登记的都拿掉 */
    fun without(rowIds: Collection<Long>): TvPlayNextManualCards {
        if (rowIds.isEmpty()) return this
        val removed = rowIds.toSet()
        return copy(byProfile = byProfile.mapValues { (_, rows) -> rows - removed }.filterValues { it.isNotEmpty() })
    }
}

/**
 * 对账结果 ([detectPlayNextChanges] 的), 连当前用户登记的手动卡一起认.
 * @property removedManual [changes] 的移除里是登记的手动卡的那几部 (照 [tvPlayNextManualRemoval] 办, 不照我们写的卡)
 * @property remainingRows 我们写的行, 认过的移除去掉后的记录; null = 不用改
 * @property remainingManual 当前用户登记的手动卡, 认过的移除去掉后的; null = 不用改
 */
class TvPlayNextManualDetection(
    val changes: TvPlayNextChanges,
    val removedManual: Set<Int>,
    val remainingRows: Map<Long, Int>?,
    val remainingManual: Map<Long, Int>?,
    val externalReset: Boolean,
)

/**
 * 用户移除了登记的手动卡 [subjectId] 要做什么: 这会儿 [action] 是订阅时取消订阅这一部 (订阅设计 §14); 在看时什么都不做
 * (不因为系统主屏读得不准误改收藏). 同时有我们写的这一部的卡被移除的, 照 [tvPlayNextRemoval].
 */
fun tvPlayNextManualRemoval(subjectId: Int, action: TvPlayNextAction): TvPlayNextRemoval? =
    if (action == TvPlayNextAction.Subscribe) TvPlayNextRemoval.Unsubscribe(subjectId) else null

/**
 * 同 [detectPlayNextChanges], 当前用户登记过的手动卡 [manual] (见 [TvPlayNextManualCards]) 并进记着的行一起认: 不见了 = 用户移除,
 * 两张以上一下子全没了算外部重置, 读不出这一行时不认, 这一行是别人写的时不认. 认过的手动卡 ([ignoreAdded]) 不再算一次添加;
 * 登记了还没认过的 (登记以后没办完进程就没了) 再算一次.
 *
 * 移除按作品认: 同一部还有卡在这一行里的 (应用把手动卡换成了按集画的那张, 或另有一张) 不算移除, 不在了的那行只从记录与登记里拿掉.
 * 所以移除与添加不会是同一部.
 */
fun detectPlayNextChangesWithManual(
    record: TvPlayNextRecord,
    manual: Map<Long, Int>,
    currentProfileId: Int,
    existing: List<TvPlayNextRow>?,
    ignoreAdded: (rowId: Long) -> Boolean = { false },
): TvPlayNextManualDetection {
    val detection = detectPlayNextChanges(record.copy(rows = record.rows + manual), currentProfileId, existing, ignoreAdded)
    val remaining = detection.remainingRows
    val shown = existing.orEmpty().mapNotNullTo(HashSet()) { it.subjectId }
    val removedRows = if (detection.externalReset) emptyMap() else {
        (record.rows + manual).filter { (rowId, subjectId) -> remaining != null && rowId !in remaining && subjectId !in shown }
    }
    // 只是手动卡被移除的那几部 (我们写的这一部的卡也被移除的照我们写的卡办)
    val removedManual = removedRows.filterKeys { it in manual }.values.toSet() - removedRows.filterKeys { it !in manual }.values.toSet()
    return TvPlayNextManualDetection(
        TvPlayNextChanges(removedRows.values.toSet(), detection.changes.added, detection.changes.foreign),
        removedManual = removedManual,
        remainingRows = remaining?.filterKeys { it !in manual }?.takeIf { it != record.rows },
        remainingManual = remaining?.filterKeys { it in manual }?.takeIf { it != manual },
        externalReset = detection.externalReset,
    )
}
