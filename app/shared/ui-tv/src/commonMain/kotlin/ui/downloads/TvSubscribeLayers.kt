/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

/** 订阅流程此刻开着的那一层 (见 [TvSubscribeDialogs]); 按相等认是不是同一层 */
internal sealed interface TvSubscribeLayer {
    /** 订阅弹窗 (一部一层, 同系列另一部的叠上来是新的一层) */
    data class Request(val id: Long) : TvSubscribeLayer

    /** 点了「订阅」还在读的转圈 */
    data class Loading(val subjectId: Int) : TvSubscribeLayer

    /** [parent] 那一层开的简介: 上下键换一部还是这一层 (同一个窗口, 焦点留在原来那一颗上) */
    data class Intro(val parent: Long) : TvSubscribeLayer

    /** 取消订阅的确认 */
    data class Unsubscribe(val subjectId: Int) : TvSubscribeLayer
}

/**
 * 简介里按了「查看详情」时收起来的那一串 (见 [TvSubscribeFlow.openWorkDetails]): 那一刻开着的订阅弹窗 [requestIds] (前面几次已经收起来的不算) 与开着的简介 [intro].
 * 在详情页上不画; 退回进详情页之前那一页时放回去 (简介还开着, 焦点与弹窗上改了的照旧). 详情页上新开的弹窗、转圈、取消订阅的确认不在里面, 照常画.
 */
internal data class TvSubscribePark(val requestIds: Set<Long>, val intro: TvSeriesIntroRequest?)

/** 此刻要收起来的一份: 开着的订阅弹窗 [requestIds] 里还没收起来 (不在 [parks] 里) 的那几层, 连同开着的简介 [intro] */
internal fun tvSubscribeParkOf(parks: List<TvSubscribePark>, requestIds: List<Long>, intro: TvSeriesIntroRequest?): TvSubscribePark =
    TvSubscribePark(requestIds.filterTo(LinkedHashSet()) { id -> parks.none { id in it.requestIds } }, intro)

/**
 * 此刻画哪一层: 订阅弹窗 [requestIds] (最后一个在最上面) 里没收起来 (不在 [parks] 里) 的最上面那一层; 取消订阅的确认 [unsubscribing]、
 * 点了「订阅」还在读的转圈 [loading] 开着时换掉它; 简介 (开它的是 [introParent] 那一层) 只换掉开它的那一层. 都没有为 null.
 */
internal fun tvSubscribeLayerOf(
    requestIds: List<Long>,
    parks: List<TvSubscribePark>,
    introParent: Long?,
    unsubscribing: Int?,
    loading: Int?,
): TvSubscribeLayer? {
    val top = requestIds.lastOrNull { id -> parks.none { id in it.requestIds } }
    val intro = introParent?.takeIf { it == top && unsubscribing == null && loading == null }
    return when {
        unsubscribing != null -> TvSubscribeLayer.Unsubscribe(unsubscribing)
        loading != null -> TvSubscribeLayer.Loading(loading)
        intro != null -> TvSubscribeLayer.Intro(intro)
        top != null -> TvSubscribeLayer.Request(top)
        else -> null
    }
}
