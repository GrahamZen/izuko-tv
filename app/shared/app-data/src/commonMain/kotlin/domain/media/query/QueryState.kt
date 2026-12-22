/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import me.him188.ani.datasources.api.Media
import kotlin.time.Duration

/** 一个查询 (按 [QueryKey]) 此刻的状态 */
sealed interface QueryState {
    /** 这一次到头了 (查完、查不成、在冷却没发、要过验证码), 再提交才会变 */
    val isSettled: Boolean
        get() = this is Done || this is Failed || this is Cooling || this == NeedsCaptcha || this is NotAllowed

    /** 没人提交过, 也没有存着的结果 */
    data object Idle : QueryState

    /** 提交了, 在看存着的结果、等挡或额度 (还没进这个站的队); 上一次的结果不再算这一次的 */
    data object Submitted : QueryState

    /** 排在这个站的第 [position] 个 (从 1 起) */
    data class Queued(val position: Int) : QueryState

    /** 在查, [results] 是已经交出的 (边查边出) */
    data class Running(val results: List<Media>) : QueryState

    /**
     * 查完了. [fetchedAt] 是真发请求的那一刻 (照存着的答时也是当初查的时刻); [sent] = 这次是真发了请求, 不是照存着的答的.
     */
    data class Done(val result: QueryResult, val fetchedAt: Long, val sent: Boolean) : QueryState

    /** 这次查不成 (不存, 下次照常查) */
    data class Failed(val reason: String, val kind: FailureKind) : QueryState

    /** 站点在冷却, 到 [untilMillis] 前不发请求 (见 SiteCooling) */
    data class Cooling(val untilMillis: Long) : QueryState

    /** 站点回了验证码: 不当冷却、不自动重试, 用户在界面上过了以后照常查 */
    data object NeedsCaptcha : QueryState

    /** 这次查不了, 也不会自己变 (数据源标了不让后台查询, 而这次不是用户按的): 不等 */
    data class NotAllowed(val reason: String) : QueryState

    /** 被挡着, 挡一放开当场接着查 */
    data class Held(val hold: QueryHold) : QueryState
}

/** 查完的结果 */
sealed interface QueryResult {
    /**
     * 源交出的资源. [episodesDigest] 是照哪份分集列表查的; [relocated] = 记住的位置失效了, 这些是当场照搜索名重搜的.
     */
    data class Found(val media: List<Media>, val episodesDigest: String, val relocated: Boolean = false) : QueryResult

    /**
     * 全站最新列表这次多出来的标题 [newTitles] (第一次拉是全部; 没变时为空). [coverage] 是这份列表覆盖多长时间, 认不出为 null.
     * [titles] 是此刻列表上的全部条目 (没变时照上一次的): 后来才开始等的集要在已经见过的标题里也找一遍
     */
    data class Feed(val newTitles: List<FeedTitle>, val coverage: Duration?, val titles: List<FeedTitle> = emptyList()) : QueryResult
}

/** 全站列表里的一条: 标题与发布时刻 (认不出为 null) */
data class FeedTitle(val title: String, val publishedMillis: Long?)

/** 查不成的类别 */
enum class FailureKind {
    /** 连不上 (超时、站挂了、5xx): 不进冷却; 几分钟以内不是用户按的不再发, 照这一次答 (见 [QueryCenter]) */
    Unreachable,

    /** 别的错 (解析不了、源出错) */
    Error,
}

/** 挡着的原因 */
sealed interface QueryHold {
    /** 没网: 全停 */
    data object Offline : QueryHold

    /** 内存低: 停 [Urgency.Bulk] */
    data object LowMemory : QueryHold

    /** 播放页在眼前: 停 [Urgency.Bulk] */
    data object Playing : QueryHold

    /** 网盘 [driveId] 登录过期: 查这个网盘的都挡着, 登录好了当场接着 */
    data class DriveLogin(val driveId: String) : QueryHold

    /** 这个站这一小时的额度用完了, [untilMillis] 能再查 */
    data class Budget(val untilMillis: Long) : QueryHold
}
