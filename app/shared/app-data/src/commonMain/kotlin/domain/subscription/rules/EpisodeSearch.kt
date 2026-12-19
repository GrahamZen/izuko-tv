/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.query.Urgency
import me.him188.ani.app.domain.subscription.EpisodeSearch
import me.him188.ani.app.domain.subscription.EpisodeState

/**
 * O5a 已有成片又要另一份，只有沿当前版本取到的同一发布可以直接交付。
 * 跨版本补找时跳过已有的各份及其同种子发布。它们仍可播放，也不计入失效记录。
 */
internal fun RuleInput.excludingFinishedAlternatives(view: EpisodeView, excluded: DeadMedia): DeadMedia {
    if (view.record.state != EpisodeState.REPLACE || view.finishedCopy == null) return excluded
    val held = downloads.filter { it.subjectId == subjectId && it.episodeId == view.episodeId && it.finished && it.presence != Presence.GONE }
    return excluded.copy(ids = excluded.ids + held.map { it.mediaId }, hashes = excluded.hashes + held.mapNotNull { it.torrentHash })
}

/*
 * 在所有来源里只为一集找一条 (产品设计 R6.8、J3.2): 替你挑 (J2.4: 要下的集用的那一路上没有)、另找 (J5.1 自动下载的断更、J6.2 下不成而这一路上没别的了、
 * J6.5 替你挑的那条又下不成). 同播放的「自动选择」: 先用的那一路、再全部来源, 不要失效的与同一个种子的. 找到了 R6.4 记替你挑的 (E6), 照它下这一集;
 * 之后的集照旧用原来那一路. 节奏只有 J3.2 这一套: 当时一次, 之后照那一集的播出时刻 (不知道的照开始找的那一刻) 1 小时、3 小时、6 小时、1 天、2 天各一次,
 * 再往后每天一次;
 * 源都没答上来的 30 分钟后再来 (J3.3).
 */

/** [view] 那一集此刻要不要在所有来源里找: 记着要找 (R6.8, 此刻用的那一路这一次选定以后开始找的)、还没有此刻还用的 R6.4 那一条、还要下 (J2)、没交付没跳过 */
internal fun searching(view: EpisodeView): Boolean {
    val record = view.record
    if (view.search == null || view.userPicked != null || view.appPicked != null || !view.wanted) return false
    return record.state != EpisodeState.DELIVERED && record.state != EpisodeState.SKIP
}

/** J3.2 找完没找到以后再找的点里晚于 [afterMillis] 的第一个: 这一集播出 ([airMillis]) 后 1 小时、3 小时、6 小时、1 天、2 天, 再往后每天一次 */
internal fun searchPointAfter(airMillis: Long, afterMillis: Long): Long {
    RuleTimes.MISS_RECHECKS.map { airMillis + it.inWholeMilliseconds }.firstOrNull { it > afterMillis }?.let { return it }
    val last = airMillis + RuleTimes.MISS_RECHECKS.last().inWholeMilliseconds
    val day = RuleTimes.SEARCH_DAILY.inWholeMilliseconds
    return last + ((afterMillis - last) / day + 1) * day
}

/**
 * J3.2 再找的点里不晚于 [nowMillis] 的最后一个 (此刻所在的那一段的起点): 这一集播出 ([airMillis]) 后 1 小时、3 小时、6 小时、1 天、2 天, 再往后每天一次;
 * 还没到第一个点的照播出那一刻
 */
internal fun searchPointAtOrBefore(airMillis: Long, nowMillis: Long): Long {
    val points = RuleTimes.MISS_RECHECKS.map { airMillis + it.inWholeMilliseconds }
    if (nowMillis < points.first()) return minOf(airMillis, nowMillis)
    val last = points.last()
    if (nowMillis < last) return points.last { it <= nowMillis }
    val day = RuleTimes.SEARCH_DAILY.inWholeMilliseconds
    return last + (nowMillis - last) / day * day
}

/**
 * J3.2 第一次找 (刚要找、替你挑的下不成以后再挑) 认的「要晚于」: 开始找的那一刻 ([EpisodeSearch.sinceMillis], 存着的) 所在的那一段的起点
 * ([searchPointAtOrBefore]; 刚播出、还没到播出后 1 小时的照播出那一刻, 播出前取的不算); 不知道播出时刻的 (完结作品没写日期的集) 照开始找的那一刻往前一天.
 * 同一部作品这一段里已经取过的 (别的集取的、上一次挑的) 照存着的那一份接着挑, 不再发请求.
 * 只从存着的开始时刻推, **不读此刻**: 发查询、认答复、排下一次都照它, 每轮算出来一样 (照此刻算的话答复回来时已经对不上, 刚取回的结果被拒、下一轮又当新的去取)
 */
private fun firstSearchAfter(view: EpisodeView, search: EpisodeSearch): Long {
    val release = view.episode.releaseMillis
    if (release == 0L) return search.sinceMillis - RuleTimes.SEARCH_DAILY.inWholeMilliseconds
    return searchPointAtOrBefore(release, search.sinceMillis)
}

/** J3.2 再找的点从哪一刻起排: 这一集的实际首发 (有平台先上线的照平台上线那一刻); 不知道播出时刻的 (完结作品没写日期的集) 照开始找的那一刻 (亲手要的就是要它的那一刻) */
private fun searchAnchorOf(view: EpisodeView, search: EpisodeSearch): Long =
    view.episode.releaseMillis.takeIf { it != 0L } ?: search.sinceMillis

/**
 * [view] 那一集这会儿查所有来源的「要晚于」(J3.2): 第一次当场找, 认此刻所在的那一段里取过的 ([firstSearchAfter]); 源都没答上来的到了再来的时刻照那一刻 (J3.3);
 * 找完没找到的照这一集的播出时刻往后排 ([searchPointAfter]; 不知道播出时刻的照开始找的那一刻, 见 [searchAnchorOf]). 这会儿不找为 null.
 */
internal fun RuleInput.searchDueAt(view: EpisodeView, now: Long): Long? {
    if (!searching(view)) return null
    val search = view.search ?: return null
    if (search.retryAtMillis > 0) return search.retryAtMillis.takeIf { now >= it }
    if (search.lookedAtMillis == 0L) return firstSearchAfter(view, search)
    searchPointAfter(searchAnchorOf(view, search), search.lookedAtMillis).takeIf { it <= now }?.let { return it }
    // J3a 找完以后有网盘登录上了: 当场再找一次, 认上一次找的那一段里取过的 (别的站照存着的答, 只多问刚登录的网盘)
    return searchPointAtOrBefore(searchAnchorOf(view, search), search.lookedAtMillis).takeIf { driveSignedInAtMillis > search.lookedAtMillis }
}

/** [view] 那一集下一次查所有来源的时刻 (协调器醒); 没有为 null */
internal fun RuleInput.searchNextAt(view: EpisodeView, now: Long): Long? {
    if (!searching(view)) return null
    val search = view.search ?: return null
    if (search.retryAtMillis > 0) return search.retryAtMillis.takeIf { it > now }
    if (search.lookedAtMillis == 0L) return null
    return searchPointAfter(searchAnchorOf(view, search), maxOf(search.lookedAtMillis, now))
}

/** J3.2 查所有来源要的查询: 后台能查的各源都问 (照搜索名搜; 要起网页内核的也查, 查不起网页内核; 没登录的网盘不问), 同「自动选择」那样认 */
internal fun searchNeeds(input: RuleInput, view: EpisodeView, now: Long): List<Need> {
    val due = input.searchDueAt(view, now) ?: return emptyList()
    return input.sources.filter { it.searchable }.map { source ->
        Need(
            NeedKey.Search(input.subjectId, view.episodeId, source.id), source.id, NeedWhat.Search, view.episodeId, due, Urgency.Bulk,
            "episode ${view.episode.sort}: looking on all sources for this episode",
        )
    }
}
