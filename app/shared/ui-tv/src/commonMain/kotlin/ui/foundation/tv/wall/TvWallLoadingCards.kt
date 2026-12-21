/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.wall

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCard

/**
 * 触屏上海报墙第一批卡片还没到时画的占位卡 (灰块, 点不动): 本地的列表平常一两帧就读出来, 等过 [LOADING_CARDS_DELAY_MILLIS] 还没有才画,
 * 免得每次进页闪一下. [key] 换了 (换标签) 重新等. 电视上不画 (返回空).
 */
@Composable
internal fun rememberWallLoadingCards(key: Any?, loading: Boolean): List<TvNativeCard?> {
    if (!LocalTvTouchInputEnabled.current) return emptyList()
    var due by remember(key, loading) { mutableStateOf(false) }
    LaunchedEffect(key, loading) {
        if (loading) {
            delay(LOADING_CARDS_DELAY_MILLIS)
            due = true
        }
    }
    return if (loading && due) LOADING_CARDS else emptyList()
}

private val LOADING_CARDS: List<TvNativeCard?> = List(30) { null }

private const val LOADING_CARDS_DELAY_MILLIS = 250L
