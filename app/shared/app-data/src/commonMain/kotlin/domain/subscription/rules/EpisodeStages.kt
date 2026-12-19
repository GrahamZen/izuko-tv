/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.subscription.schedule.EpisodeStage

/**
 * 算一集的阶段 (J7) 用的事实.
 *
 * @property aired 播出了
 * @property trouble 断更或下不成还没解决 (R6.7)
 * @property downloading 这一集订阅的请求在下或在排队 (换资源时也是)
 * @property held 要下 (J2), 被整机的事挡着还没交给下载那边
 * @property downloaded 本机有下好的一份 (盘没接上的也算)
 * @property delivered 记录是交付 (R6.3)
 * @property downloadsRead 下载那边读出来了
 * @property skipped 记录是跳过 (R6.2)
 * @property wanted J2 要下
 * @property available 用的那一路上有了 (R6.6)
 * @property hasVersion 这部有版本 (R4)
 */
internal data class StageFacts(
    val aired: Boolean,
    val trouble: Boolean = false,
    val downloading: Boolean = false,
    val held: Boolean = false,
    val downloaded: Boolean = false,
    val delivered: Boolean = false,
    val downloadsRead: Boolean = true,
    val skipped: Boolean = false,
    val wanted: Boolean = false,
    val available: Boolean = false,
    val hasVersion: Boolean = false,
)

/** 产品设计 §10 J7: 照事实 [facts] 现算这一集的阶段, 从上往下第一条成立的 */
internal fun stageOf(facts: StageFacts): EpisodeStage = with(facts) {
    when {
        !aired -> EpisodeStage.NOT_AIRED // J7.1
        trouble -> EpisodeStage.PROBLEM // J7.2
        downloading -> EpisodeStage.DOWNLOADING // J7.3
        held -> EpisodeStage.HELD // J7.4
        // 下载那边还没读出来时, 交付了的也写已下载 (不判已删除, 底线 1)
        downloaded || delivered && !downloadsRead -> EpisodeStage.DOWNLOADED // J7.5
        delivered -> EpisodeStage.DELETED // J7.6
        skipped -> EpisodeStage.SKIPPED // J7.7
        !wanted && available -> EpisodeStage.AVAILABLE // J7.8
        hasVersion -> EpisodeStage.WAITING // J7.9
        else -> EpisodeStage.NO_VERSION // J7.10
    }
}
