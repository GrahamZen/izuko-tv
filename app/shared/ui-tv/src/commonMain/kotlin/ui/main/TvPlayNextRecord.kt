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
import me.him188.ani.app.domain.profile.UserProfile

/**
 * 系统主屏「接下来播放」这一行的对账记录 (见 app/android 的 TvPlayNextSync): 上次写进去的行, 与写它的用户.
 *
 * 这一行整台电视只有一份, 放的是最后一个退到后台的用户的「继续观看」(见 TvHomeChannels). 用户在主屏上移除 / 添加卡片,
 * 算在写这一行的那个人头上; 别人的进程来对账时 (应用不在时动了主屏, 下次打开的是另一个人) 不认, 免得改到别人的收藏与订阅.
 *
 * @property writerProfileId 写这一行的用户; null = 记录里没有 (记下写的人之前的版本写的, 那时按 1 号算)
 * @property rows 写进去的行 id -> 条目
 */
data class TvPlayNextRecord(
    val writerProfileId: Int?,
    val rows: Map<Long, Int>,
)

/**
 * 这一行里现在的一张卡.
 * @property manuallyAdded 用户在频道卡片上「添加到接下来播放」时系统复制进来的 (类型 WATCHLIST, 我们自己不写这种)
 * @property subjectId 对应的条目; 认不出为 null
 */
data class TvPlayNextRow(
    val id: Long,
    val manuallyAdded: Boolean,
    val subjectId: Int?,
)

/**
 * 认出来的用户操作.
 * @property removed 用户移除的我们写的卡对应的条目 (照「主屏操作」标成搁置或取消订阅, 见 [tvPlayNextRemoval])
 * @property added 用户手动加进来的卡, 行 id -> 条目 (照「主屏操作」标成在看或订阅)
 * @property foreign 这一行是别的用户写的: 什么都不认, 重写时把别人手动加的卡也删掉 (留着的话之后会算成这个人加的)
 */
class TvPlayNextChanges(
    val removed: Set<Int>,
    val added: Map<Long, Int>,
    val foreign: Boolean = false,
) {
    val isEmpty: Boolean get() = removed.isEmpty() && added.isEmpty()
}

/**
 * @property remainingRows 认过的移除去掉后的记录 (只认一次); null = 记录不用改
 * @property externalReset 记着的行 (两张以上) 一下子全没了, 当成系统那边清了表, 不算用户移除
 */
class TvPlayNextDetection(
    val changes: TvPlayNextChanges,
    val remainingRows: Map<Long, Int>?,
    val externalReset: Boolean,
)

/**
 * 对照记录与这一行现在的卡, 认出用户的操作.
 *
 * 记着的行不见了 = 用户移除; 主屏上只能一张张删, 两张以上一下子全没了不算 (见 [TvPlayNextDetection.externalReset]).
 * 记录是别的用户写的时什么都不认 ([TvPlayNextChanges.foreign]). 这一轮读不出这一行 ([existing] 为 null) 时什么都不认、记录不动, 下次读得出再对.
 *
 * @param existing 这一行现在的卡; null = 读不出 (系统查询没给结果), 不是读到空表
 * @param ignoreAdded 已经认过 / 正在处理的手动卡, 不再算一遍
 */
fun detectPlayNextChanges(
    record: TvPlayNextRecord,
    currentProfileId: Int,
    existing: List<TvPlayNextRow>?,
    ignoreAdded: (rowId: Long) -> Boolean = { false },
): TvPlayNextDetection {
    if (existing == null) {
        return TvPlayNextDetection(TvPlayNextChanges(emptySet(), emptyMap()), remainingRows = null, externalReset = false)
    }
    val writer = record.writerProfileId ?: UserProfile.PRIMARY_ID
    if (writer != currentProfileId) {
        return TvPlayNextDetection(TvPlayNextChanges(emptySet(), emptyMap(), foreign = true), remainingRows = null, externalReset = false)
    }
    val ids = existing.mapTo(HashSet()) { it.id }
    var removed = record.rows.filterKeys { it !in ids }
    val remaining = if (removed.isEmpty()) null else record.rows - removed.keys
    val externalReset = record.rows.size >= 2 && removed.size == record.rows.size
    if (externalReset) removed = emptyMap()
    val added = existing
        .filter { it.manuallyAdded && !ignoreAdded(it.id) }
        .mapNotNull { row -> row.subjectId?.let { row.id to it } }
        .toMap()
    return TvPlayNextDetection(TvPlayNextChanges(removed.values.toSet(), added), remaining, externalReset)
}

/**
 * 这会儿主屏上的操作改什么: 设置「主屏操作」[setting]; 「订阅」关着 ([subscriptionsOn] = false) 时改收藏.
 * 在用户做这个操作时取, 改了设置只影响之后的操作.
 */
fun tvPlayNextAction(setting: TvPlayNextAction, subscriptionsOn: Boolean): TvPlayNextAction =
    if (subscriptionsOn) setting else TvPlayNextAction.Doing

/** 用户在主屏「继续观看」里移除了一张卡要做什么 (见 [tvPlayNextRemoval]) */
sealed interface TvPlayNextRemoval {
    /** 改收藏: 把这部标成搁置 (只改在看的) */
    data class Hold(val subjectId: Int) : TvPlayNextRemoval

    /** 改订阅: 取消订阅卡上这一部 (下载留着, 同系列别的不动; 没订的不动) */
    data class Unsubscribe(val subjectId: Int) : TvPlayNextRemoval
}

/**
 * 用户移除了 [subjectId] 那张卡, 照这会儿的 [action] (见 [tvPlayNextAction]). 取消订阅只动卡上这一部 (订阅的对象是一部作品):
 * 接上的下一季那张卡移除了, 看完的上一季照样订阅着; 卡挡到换了一集再写回去 (见 [tvPlayNextStillDismissed]).
 */
fun tvPlayNextRemoval(subjectId: Int, action: TvPlayNextAction): TvPlayNextRemoval =
    when (action) {
        TvPlayNextAction.Doing -> TvPlayNextRemoval.Hold(subjectId)
        TvPlayNextAction.Subscribe -> TvPlayNextRemoval.Unsubscribe(subjectId)
    }

/**
 * 用户移除过的卡哪些还不写回去. 移除改的不一定让这部离开这一行 (这一行放在看、「主屏操作」是订阅时, 取消了订阅它还在看; 改收藏没写成),
 * 不挡着的话下次重写它又出现. 挡到这张卡换了一集 (新的一集播出、看了一集) 或这部不在这一行里了为止: 用户移除的, 等有了新的一集再放回来.
 *
 * @param dismissed 移除过的: 条目 -> 移除时卡上那一集 (分集 id; 0 = 进详情页的卡)
 * @param cards 这一轮要写的卡: 条目 -> 卡上那一集 (同上)
 * @return 还挡着的; 其余的忘掉
 */
fun tvPlayNextStillDismissed(dismissed: Map<Int, Int>, cards: Map<Int, Int>): Map<Int, Int> =
    dismissed.filter { (subjectId, episode) -> cards[subjectId] == episode }
