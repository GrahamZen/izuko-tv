/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.query.QueryState
import me.him188.ani.app.domain.subscription.facts.QuerySource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days

/*
 * 本机的源 (本机缓存、设备上的文件夹, [QuerySource.local]) 照样查 (看本机已经有的), 但它们总答得上来, 不说明外面的源通不通:
 * 「一个源都没答上来」(J3.3: 30 分钟后再来) 与「最近 1 小时别的源答上来过」(J4.2 / J4.3) 都只数外面的源.
 */

/** 到头了的查询里答上来的源 [answered] 有几个是外面的 (本机的不算) */
internal fun answeredOutside(answered: Collection<String>, sources: List<QuerySource>): Int {
    val local = sources.filterTo(HashSet()) { it.local }.mapTo(HashSet()) { it.id }
    return answered.count { it !in local }
}

/** J4.2 看「最近 1 小时别的源答上来过」时不算的源: 用的那一路所在的源 [routeSourceId] 与本机的 */
internal fun notOthers(routeSourceId: String?, sources: List<QuerySource>): Set<String> =
    sources.filter { it.local }.mapTo(HashSet()) { it.id }.apply { routeSourceId?.let(::add) }

/** J3a 一个外站连着没答上来这么久以上就是长期不通: 不算进「外站都答了」(选版本、所有来源里另找), 恢复了再算回来; 顺着这一路看 (J4.2) 不受影响 */
internal val LONG_DOWN_AFTER: Duration = 1.days

/** 本机的那几个源 (本机缓存、设备上的文件夹): 整机连不上 (E11) 只看外面的源答没答上来 */
internal fun localSourceIds(sources: List<QuerySource>): Set<String> = sources.filter { it.local }.mapTo(HashSet()) { it.id }

/**
 * J3a 「外站都答了」不等的源 (选版本、所有来源里另找): 本机的, 长期不通的站 ([longDown], 见 [LONG_DOWN_AFTER]), 没登录的网盘 ([QuerySource.signedOut])
 */
internal fun notAwaited(sources: List<QuerySource>, longDown: Set<String>): Set<String> =
    sources.filter { it.local || it.signedOut }.mapTo(HashSet()) { it.id }.apply { addAll(longDown) }

/** J3a 一次查询的结果 (各处只认这一种, 不各自判「答没答上来」) */
internal enum class QueryVerdict {
    /** 外站答了, 有要的 */
    FOUND,

    /** 外站都答了, 没有 */
    NOT_FOUND,

    /** 外站问了没答上来 (打不开、超时、出错、要验证码; 到时限还在查的也算) */
    FAILED,

    /** 这一回没问外站: 源停用、删除、站点冷却着、额度用完、整机挡着 */
    NOT_ASKED,

    /** 问之前就缺东西: 分集读不出、要查的那一集不知道、选源器还没准备好 */
    NOT_READY,
    ;

    /** 外站答上来了 (有或没有) */
    val answered: Boolean get() = this == FOUND || this == NOT_FOUND
}

/**
 * J3a 几个源一起问的合起来: [states] 是各源此刻的状态 (还在查的照「失败」算), [found] 看一个外站答的里有没有要的.
 * 本机的源 ([QuerySource.local]) 与长期不通的站 ([longDown], 见 [LONG_DOWN_AFTER]) 不算: 只有它们答了照外站是哪种算.
 * 有一个外站「有」就是有; 外站都答了「没有」才是没有; 其余照没完成的那种算 (失败 > 没去问). 一个外站都没有的是没去问.
 */
internal fun verdictOf(
    states: List<Pair<QuerySource, QueryState>>,
    found: (QueryState.Done) -> Boolean,
    longDown: Set<String> = emptySet(),
): QueryVerdict {
    val outside = states.filterNot { it.first.local || it.first.id in longDown }.map { it.second }
    if (outside.any { it is QueryState.Done && found(it) }) return QueryVerdict.FOUND
    if (outside.isNotEmpty() && outside.all { it is QueryState.Done }) return QueryVerdict.NOT_FOUND
    return if (outside.any { it.failedToAnswer }) QueryVerdict.FAILED else QueryVerdict.NOT_ASKED
}

/** 问了没答上来: 查不成、要过验证码, 或还在排队、在查 (到时限还没答) */
private val QueryState.failedToAnswer: Boolean
    get() = this is QueryState.Failed || this == QueryState.NeedsCaptcha || this == QueryState.Submitted || this is QueryState.Queued || this is QueryState.Running
