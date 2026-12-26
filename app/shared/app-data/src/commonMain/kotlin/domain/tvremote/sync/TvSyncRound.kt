/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote.sync

import me.him188.ani.app.domain.tvremote.TvSyncIdentity
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis

/**
 * 手机与一台电视对过一轮观看数据以外的内容。
 *
 * @property others 勾选了但在电视或手机上归另一个用户、没同步的
 * @property declined 勾选了但那台设备 (手机或平板) 上没勾选、没同步的
 * @property marker 读的时候电视的 [TvSyncItemsResponse.changedAt]
 * @property conflicts 要用户选用哪边的
 * @property took 手机上写了几条
 * @property changed 手机上的因此变了: 配对的别的电视也要有
 */
class TvSyncRound(
    val marker: Long,
    val others: Set<TvSyncItem> = emptySet(),
    val declined: Set<TvSyncItem> = emptySet(),
    val conflicts: List<TvSyncConflict> = emptyList(),
    val took: Int = 0,
    val changed: Boolean = false,
)

/**
 * 手机这一头对一轮: 读电视的, 与手机的合并 ([mergeTvSync]), 要改的各写各的, 再把两边取齐的 [TvSyncAccount] 记上。
 *
 * @param notMine 这几项在手机上归另一个用户 (见 [TvSyncItems.claim]), 不同步
 * @param decided 用户对问过的那几条选了哪边
 * @param held 这几处正等着用户选用哪边的 (与另一台电视的): 先不对, 不然就替用户定了
 * @param ask 发给电视, 没成为 null (这一轮也就没成, 返回 null, 下次重来)
 */
suspend fun TvSyncItems.syncWith(
    identity: TvSyncIdentity,
    notMine: Set<TvSyncItem> = emptySet(),
    decided: Map<TvSyncItem, Map<String, TvSyncSide>> = emptyMap(),
    held: Map<TvSyncItem, Set<String>> = emptyMap(),
    now: () -> Long = { currentTimeMillis() },
    ask: suspend (TvSyncItemsRequest) -> TvSyncItemsResponse?,
): TvSyncRound? {
    val own = account.value
    val read = ask(TvSyncItemsRequest(identity, own, items = chosen.value?.map { it.code })) ?: return null
    if (!read.ok) return null
    val theirs = read.account
    val declined = TvSyncItem.ofCodes(read.declined)
    // 两边都没开启过: 没有要同步的
    val account = joined(own, theirs) ?: return TvSyncRound(read.changedAt, declined = declined)
    val here = choice(account)
    val older = when {
        own == null || theirs == null || own.since == theirs.since -> null
        own.since < theirs.since -> TvSyncSide.PHONE
        else -> TvSyncSide.TV
    }
    val foreignHere = foreign()
    val theirItems = read.items.filterKeys { code -> here.any { it.code == code && it !in notMine } }
    val mine = export(theirItems.keys)
    val merged = theirItems.mapNotNull { (code, onTv) ->
        val part = TvSyncItem.ofCodes(listOf(code)).firstOrNull()?.let(::partOf) ?: return@mapNotNull null
        val foreign = when {
            (code in foreignHere) == (code in read.foreign) -> null
            code in foreignHere -> TvSyncSide.PHONE
            else -> TvSyncSide.TV
        }
        val waiting = held[part.item].orEmpty()
        part to mergeTvSync(part, mine[code].orEmpty() - waiting, onTv - waiting, decided[part.item].orEmpty(), older, foreign, now())
    }.toMap()
    val codes = merged.keys.map { it.item.code }
    val took = apply(merged.entries.associate { (part, result) -> part.item.code to result.toPhone })
    val toTv = merged.entries.filter { it.value.toTv.isNotEmpty() }.associate { (part, result) -> part.item.code to result.toTv }
    if (toTv.isNotEmpty() || theirs != account || read.foreign.any { it in codes }) {
        ask(TvSyncItemsRequest(identity, account, write = toTv, merged = codes)) ?: return null
    }
    settle(account, codes)
    logger.info { "TV sync of ${codes.joinToString()}: phone took $took, sent ${toTv.values.sumOf { it.size }}, ${merged.values.sumOf { it.conflicts.size }} to ask" }
    return TvSyncRound(
        marker = read.changedAt,
        others = here intersect (notMine + TvSyncItem.ofCodes(read.others)),
        declined = declined,
        conflicts = merged.entries.filter { it.value.conflicts.isNotEmpty() }.flatMap { (part, result) ->
            val names = part.names()
            result.conflicts.map { it.copy(names = names) }
        },
        took = took,
        changed = account != own || merged.values.any { it.toPhone.isNotEmpty() },
    )
}

/**
 * 电视这一头答一次 [request]; 手机的用户与电视此刻的用户 [identity] 对得上才调。
 *
 * @param picksHere 这台自己也勾选同步哪几项 (手机、平板): 两边都勾选了的才同步; 电视上没有勾选的地方, 手机要哪几项就同步哪几项
 */
suspend fun TvSyncItems.answer(identity: TvSyncIdentity, request: TvSyncItemsRequest, picksHere: Boolean = false): TvSyncItemsResponse {
    // 取在读之前: 读的这一会儿又变了的话手机下次看到新的标记再来
    val changedAt = changedAt.value
    val others = claim(identity)?.map { it.code }?.toSet() ?: return TvSyncItemsResponse(ok = false, reason = "claim-failed", changedAt = changedAt)
    val joined = joined(account.value, request.account)
    val here = if (picksHere) choice(joined) else null
    fun declined(codes: Collection<String>): Set<String> = if (here == null) emptySet() else (TvSyncItem.ofCodes(codes) - here).mapTo(HashSet()) { it.code }
    request.write?.let { write ->
        apply(write - others - declined(write.keys))
        request.account?.let { settle(it, request.merged - others - declined(request.merged)) }
        return TvSyncItemsResponse(ok = true, account = account.value, changedAt = changedAt)
    }
    val asked = request.items ?: joined?.chosen ?: TvSyncItem.watching.map { it.code }
    val declined = declined(asked)
    return TvSyncItemsResponse(
        ok = true,
        account = account.value,
        items = export(asked - others - declined),
        foreign = foreign().toList(),
        others = asked.filter { it in others },
        declined = declined.toList(),
        changedAt = changedAt,
    )
}

private val logger = logger("TvSyncRound")
