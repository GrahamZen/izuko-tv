/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import me.him188.ani.app.domain.media.query.QueryHold

/** 为什么要给这一部查版本 */
enum class SelectionKind {
    /** 新订阅的: 还没定下过版本 */
    NEW,

    /** 重查: 版本偏好变了而没存着清单, 或上次查完了也没有之后又播出了新的一集 */
    RELIST,
}

/**
 * 一部在查版本或排着查的作品.
 *
 * @property userAsked 用户按的 (订阅详情里要马上处理): 不排总量
 * @property sourcesChecked 正在查的那一部查完了几个源 (排着的为 0)
 * @property sourcesTotal 正在查的那一部一共要查几个源; 还不知道为 0
 * @property startedAtMillis 开始查的时刻; 排着的为 0
 * @property retryAtMillis 上次查不成 (要查的源都没答上来), 这一刻以后再来; 没有为 0
 */
data class SelectionItem(
    val subjectId: Int,
    val title: String,
    val kind: SelectionKind,
    val userAsked: Boolean = false,
    val sourcesChecked: Int = 0,
    val sourcesTotal: Int = 0,
    val startedAtMillis: Long = 0,
    val retryAtMillis: Long = 0,
)

/** 一类查版本的这一批: 从这一类有要查的起一共几部 ([total]), 查好了几部 ([done]); [done] 等于 [total] 时这一批查完了 */
data class SelectionBatch(val total: Int, val done: Int) {
    val finished: Boolean get() = total > 0 && done >= total
}

/**
 * 查版本 (选版本) 的进度, 给界面 (「正在为订阅查找版本」「排队查找版本 · 第 3/9」) 与通知 (这一类这一批查完了再弹) 看.
 *
 * @property current 正在查的 (至多一部)
 * @property queued 排着的, 按轮到的先后: 用户按的在前, 其余照排进来的先后, 上次查不成、还没到再来时刻的排在后面
 * @property nextStartAtMillis 排着的下一部最早几点能开始 (等总量放行); 现在就能开始、没有排着的为 null
 * @property pausedBy 选版本这会儿被什么挡着 (查询中心的挡: 播放中、内存低、没网); 没挡着为 null
 * @property batches 各类的这一批 (查完了的那一批留着, 直到这一类又有要查的)
 * @property atMillis 给出这一份的那一轮的时刻; 还没有过一轮为 0
 * @property looked 那一轮看过的作品 (读得出来、算过要不要选版本的; 不在 [current]、[queued] 里的就是此刻不用选)
 */
data class SelectionProgress(
    val current: List<SelectionItem> = emptyList(),
    val queued: List<SelectionItem> = emptyList(),
    val nextStartAtMillis: Long? = null,
    val pausedBy: QueryHold? = null,
    val batches: Map<SelectionKind, SelectionBatch> = emptyMap(),
    val atMillis: Long = 0,
    val looked: Set<Int> = emptySet(),
) {
    /** 选版本这会儿停着 */
    val paused: Boolean get() = pausedBy != null
}
