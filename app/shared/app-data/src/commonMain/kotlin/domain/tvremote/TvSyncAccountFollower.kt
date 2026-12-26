/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.tvremote.sync.TvSyncItems
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * 这台设备同步过之后换了 Bangumi 账号: 登录时就把上一个账号的内容收起来, 换上这个账号的 ([TvSyncStore.claim]、[TvSyncItems.claim]), 手机与电视两边都有。
 * 不等到下次同步: 等的那一会儿新账号记下的会被当成上一个账号的。没同步过的设备什么都不做。
 */
class TvSyncAccountFollower(
    store: () -> TvSyncStore,
    items: () -> TvSyncItems,
    scope: CoroutineScope,
    /** 不跟启动抢 */
    startDelay: Duration = 5.seconds,
) {
    init {
        scope.launch {
            delay(startDelay)
            store().accountIds.filterNotNull().collect {
                val identity = store().identity() ?: return@collect
                store().claim(identity, begin = false)
                items().claim(identity, begin = false)
            }
        }
    }
}
