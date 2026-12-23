/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

/**
 * E17 跨集复核: 用的那一路 ([versionKey]) 交回来一份整部的列表 (照位置取的整部, 不是搜索、不是位置失效重搜的、查完了的; 调用方判),
 * 在 [fetchedAt] 查回来. 别的集查到过的那一条 (R6.6) 比这一次旧、本机没有那一条的那一份、这一轮没有自己的回答 ([answered]) 的,
 * 照这份列表认那一集 ([outcomeOf]): 列表里没有了 (那一条撤了) 当成这一路查了说没有, 交给判的那一段照 E17 清掉. 认不出来的、
 * 还在的不算 (局部的结果、超时、分页都到不了这里).
 */
internal inline fun withdrawnHits(
    views: Collection<EpisodeView>,
    versionKey: String,
    fetchedAt: Long,
    answered: Set<Int>,
    outcomeOf: (EpisodeView) -> LookOutcome?,
): Map<Int, LookOutcome.NotFound> {
    val withdrawn = HashMap<Int, LookOutcome.NotFound>()
    for (view in views) {
        if (view.episodeId in answered) continue
        val stale = view.found ?: continue
        // 这一路别的站查到的 (J4.1) 不在这份列表里, 不照它认
        if (stale.lineageKey != versionKey || stale.sourceId != null || fetchedAt <= stale.atMillis) continue
        if (view.ownCopy?.mediaId == stale.mediaId) continue
        val outcome = outcomeOf(view) as? LookOutcome.NotFound ?: continue
        withdrawn[view.episodeId] = outcome
    }
    return withdrawn
}
