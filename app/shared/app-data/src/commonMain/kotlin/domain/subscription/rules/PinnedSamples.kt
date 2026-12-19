/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.subscription.PickedVersion

/**
 * R8 / T10 指定的正是此刻用的那一路 ([inUse], 同一个键) 时, 带上它记着的最近几集晚多久 ([PickedVersion.recentLags]) 与平常晚多久:
 * 断更照同一份采样判 (J4.1), 不因指定了一次就退回这一类出厂的等待. 指定别的路的照指定时给的 (版本列表算的平常晚多久) 起步.
 * 采样空着是不知道, 有采样 (哪怕都是 0) 是真的不晚, 两样分开.
 */
internal fun PickedVersion.withSamplesOf(inUse: PickedVersion?): PickedVersion {
    if (inUse == null || inUse.key != key) return this
    return copy(
        recentLags = recentLags.ifEmpty { inUse.recentLags },
        lagMillis = lagMillis.takeIf { it != 0L } ?: inUse.lagMillis,
    )
}
