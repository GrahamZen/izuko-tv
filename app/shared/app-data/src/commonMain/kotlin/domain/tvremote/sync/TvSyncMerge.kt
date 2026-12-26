/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote.sync

import kotlinx.serialization.json.JsonElement
import me.him188.ani.app.domain.tvremote.sync.TvSyncEntry.Companion.NEVER_SYNCED
import me.him188.ani.app.domain.tvremote.sync.TvSyncEntry.Companion.SETTLED

enum class TvSyncSide { PHONE, TV }

/**
 * 两边都有、都改过又不一样, 不知道哪边后改的一条: 要用户说用哪边的。
 *
 * @property names 写给用户看时, 键叫什么 ([TvSyncPart.names])
 */
data class TvSyncConflict(
    val item: TvSyncItem,
    val key: String,
    val phone: JsonElement,
    val tv: JsonElement,
    val names: Map<String, String> = emptyMap(),
)

/** 一项合并的结果: 手机上要写的、电视上要写的、要问用户的 */
class TvSyncMerged(
    val toPhone: Map<String, TvSyncWrite>,
    val toTv: Map<String, TvSyncWrite>,
    val conflicts: List<TvSyncConflict>,
)

/**
 * 合并一项 (在手机上做, 电视照结果写)。每一条:
 * - 只有一边有过: 另一边补上;
 * - 一边删了、一边还有: 晚的那一边算 (照 [TvSyncPart.removalOf]);
 * - 两边一样: 记成对过;
 * - 两边不一样: 还是默认的那边照改过的; 知道先后的照后改的 —— 刚加入同步的设备上那些不知道什么时候改的都算早, 所以照账号里的;
 *   两边都刚加入 (这个账号第一次开启) 时不知道先后, 照 [TvSyncPart.unsettledOf]。
 *
 * @param decided 用户对问过的那几条选了哪边
 * @param older 两边各自开启过、这是头一次碰上: 哪边开启得早 ([TvSyncAccount.since]), 都没再改过的照它的; 同一份为 null
 * @param foreign 哪一边此刻的内容是别的账号留下的: 不合并, 整项换成另一边的
 * @param now 手机的钟, 用户选的那一份从这时算起
 */
fun mergeTvSync(
    part: TvSyncPart,
    phone: Map<String, TvSyncEntry>,
    tv: Map<String, TvSyncEntry>,
    decided: Map<String, TvSyncSide> = emptyMap(),
    older: TvSyncSide? = null,
    foreign: TvSyncSide? = null,
    now: Long,
): TvSyncMerged {
    when (foreign) {
        TvSyncSide.PHONE -> return takeOver(part, from = tv, to = phone).let { (onTv, onPhone) -> TvSyncMerged(onPhone, onTv, emptyList()) }
        TvSyncSide.TV -> return takeOver(part, from = phone, to = tv).let { (onPhone, onTv) -> TvSyncMerged(onPhone, onTv, emptyList()) }
        null -> {}
    }
    val toPhone = LinkedHashMap<String, TvSyncWrite>()
    val toTv = LinkedHashMap<String, TvSyncWrite>()
    val conflicts = mutableListOf<TvSyncConflict>()

    fun write(side: TvSyncSide, key: String, entry: TvSyncEntry, at: Long) {
        val seenAt = (if (side == TvSyncSide.PHONE) phone else tv)[key]?.at ?: NEVER_SYNCED
        val target = if (side == TvSyncSide.PHONE) toPhone else toTv
        target[key] = TvSyncWrite(entry.copy(at = at, untouched = false), seenAt)
    }

    /** 两边都成 [winner] 的那一份, 时刻也一样 */
    fun settle(key: String, winner: TvSyncSide, at: Long) {
        val mine = phone[key]
        val theirs = tv[key]
        val entry = (if (winner == TvSyncSide.PHONE) mine else theirs) ?: return
        if (winner == TvSyncSide.TV || mine?.at != at) write(TvSyncSide.PHONE, key, entry, at)
        if (winner == TvSyncSide.PHONE || theirs?.at != at) write(TvSyncSide.TV, key, entry, at)
    }

    for (key in phone.keys + tv.keys) {
        val mine = phone[key]
        val theirs = tv[key]
        if (mine == null || theirs == null) {
            val only = mine ?: theirs ?: continue
            // 只在一边删过的、跟着别的内容出现而且还是默认的, 另一边不用知道
            if (only.gone || (only.untouched && part.removalOf(key) == TvSyncRemoval.IGNORE)) continue
            settle(key, if (mine != null) TvSyncSide.PHONE else TvSyncSide.TV, maxOf(only.at, SETTLED))
            continue
        }
        if (mine.gone && theirs.gone) continue
        if (mine.gone || theirs.gone) {
            val (goneSide, goneAt) = if (mine.gone) TvSyncSide.PHONE to mine.at else TvSyncSide.TV to theirs.at
            val presentSide = if (mine.gone) TvSyncSide.TV else TvSyncSide.PHONE
            val presentAt = if (mine.gone) theirs.at else mine.at
            when {
                presentAt >= goneAt -> settle(key, presentSide, presentAt)
                part.removalOf(key) != TvSyncRemoval.DELETE -> {}
                else -> settle(key, goneSide, goneAt)
            }
            continue
        }
        val latest = if (mine.at > theirs.at) TvSyncSide.PHONE else TvSyncSide.TV
        val latestAt = maxOf(mine.at, theirs.at, SETTLED)
        if (part.same(key, mine.value, theirs.value)) {
            if (mine.at == NEVER_SYNCED) write(TvSyncSide.PHONE, key, mine, latestAt)
            if (theirs.at == NEVER_SYNCED) write(TvSyncSide.TV, key, theirs, latestAt)
            continue
        }
        val choice = decided[key]
        when {
            choice != null -> settle(key, choice, maxOf(now, latestAt + 1))
            mine.untouched && theirs.untouched -> {} // 两边的版本不同, 默认也不同: 各用各的默认
            mine.untouched -> settle(key, TvSyncSide.TV, latestAt)
            theirs.untouched -> settle(key, TvSyncSide.PHONE, latestAt)
            mine.at != theirs.at -> settle(key, latest, latestAt)
            mine.at != NEVER_SYNCED -> if (older != null) settle(key, older, latestAt)
            else -> when (part.unsettledOf(key)) {
                TvSyncUnsettled.ASK -> conflicts += TvSyncConflict(part.item, key, mine.value, theirs.value)
                TvSyncUnsettled.TV -> settle(key, TvSyncSide.TV, latestAt)
                TvSyncUnsettled.LEAVE -> {}
            }
        }
    }
    return TvSyncMerged(toPhone, toTv, conflicts)
}

/** [to] 那一边整项换成 [from] 的: [from] 没有的都拿掉。返回 [from] 那边要记的 (第一次对过的) 与 [to] 那边要写的 */
private fun takeOver(
    part: TvSyncPart,
    from: Map<String, TvSyncEntry>,
    to: Map<String, TvSyncEntry>,
): Pair<Map<String, TvSyncWrite>, Map<String, TvSyncWrite>> {
    val settled = LinkedHashMap<String, TvSyncWrite>()
    val written = LinkedHashMap<String, TvSyncWrite>()
    for ((key, entry) in from) {
        val next = entry.copy(at = maxOf(entry.at, SETTLED), untouched = false)
        if (next.at != entry.at) settled[key] = TvSyncWrite(next, entry.at)
        written[key] = TvSyncWrite(next, to[key]?.at ?: NEVER_SYNCED)
    }
    for ((key, entry) in to) {
        if (key in from || entry.gone || part.removalOf(key) == TvSyncRemoval.IGNORE) continue
        written[key] = TvSyncWrite(TvSyncEntry(at = SETTLED), entry.at, forget = true)
    }
    return settled to written
}
