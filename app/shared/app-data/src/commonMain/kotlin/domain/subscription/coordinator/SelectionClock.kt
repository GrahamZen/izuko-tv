/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import me.him188.ani.app.domain.subscription.rules.SelectionQueue

/**
 * 选版本那 10 分钟 ([SelectionQueue.TIMEOUT], J3.3) 从哪一刻算: 没网时查询都没发出去, 那段不算 —— 没网时不到头, 网络回来以后从那一刻重新算满.
 * 协调器每一遍重算开头照此刻有没有网记一次 ([update]); 只在它的循环里用, 不存.
 */
internal class SelectionClock {
    private var offline = false

    /** 上一次从没网变成有网的时刻; 这个进程里没断过网为 0 */
    private var onlineAgainAt = 0L

    fun update(offline: Boolean, now: Long) {
        if (this.offline && !offline) onlineAgainAt = now
        this.offline = offline
    }

    /** 从 [startedAtMillis] 开始选的那一次到头的时刻; 此刻没网时没有, 为 null */
    fun deadlineOf(startedAtMillis: Long): Long? =
        if (offline) null else maxOf(startedAtMillis, onlineAgainAt) + SelectionQueue.TIMEOUT.inWholeMilliseconds

    /** 从 [startedAtMillis] 开始选的那一次在 [now] 到头了没有 */
    fun timedOut(startedAtMillis: Long, now: Long): Boolean = deadlineOf(startedAtMillis)?.let { now >= it } == true
}
