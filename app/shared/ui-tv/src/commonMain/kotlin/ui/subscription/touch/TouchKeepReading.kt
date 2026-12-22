/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * 一部订着的作品的数据一直读下去: 读出来之前是 null; 读的途中出错 (断网、Bangumi 出错) 时留着上次读到的 (没读到过就还是 null),
 * 隔 [retryAfter] 再读, 其间动态刷新完一轮 ([refreshed] 变了) 就当场再读. 出错一次交给 [onFailure] 记一次.
 *
 * 订阅页的状态从应用起来一直有人收着 (见 TouchSubscriptionReminderHost), 一部读失败后不重读的话, 它要等应用重开才回得来.
 */
internal fun <T : Any> Flow<T>.keepReading(
    refreshed: Flow<Int>,
    retryAfter: Duration = 3.minutes,
    onFailure: (Throwable) -> Unit,
): Flow<T?> = map<T, T?> { it }
    .retryWhen { e, _ ->
        onFailure(e)
        withTimeoutOrNull(retryAfter) { refreshed.drop(1).first() }
        true
    }
    .onStart { emit(null) }
