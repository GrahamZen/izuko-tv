/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.subject

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.onEach

/**
 * 库里的一行 (这条流; 没有为 null) 一变就给出去, 同时按最新的那一行 [refresh] (看要不要去取, 要就取). 两件事各走各的: [refresh] 可能要十几二十秒,
 * 这段时间里那一行的变化照样往外给. 同一时刻只有一个 [refresh], 它跑着时来的几次变化只留最新的一次, 跑完接着看; 它抛的异常从这条流抛出.
 */
internal fun <T : Any> Flow<T?>.emittingWhileRefreshing(refresh: suspend (T?) -> Unit): Flow<T> = channelFlow {
    this@emittingWhileRefreshing.onEach { row -> if (row != null) send(row) }
        .conflate()
        .collect { refresh(it) }
}
