/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */


package me.him188.ani.app.ui.foundation.tv.wall

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

class TvWallLoadingCardsTest {
    @Test
    fun `loading cards appear only after the delay and leave with loading`() = runAniComposeUiTest {
        var loading by mutableStateOf(true)
        var count = -1
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalTvTouchInputEnabled provides true) {
                count = rememberWallLoadingCards(key = 0, loading = loading).size
            }
        }
        mainClock.advanceTimeBy(150)
        assertEquals(0, count)
        mainClock.advanceTimeBy(300)
        assertEquals(30, count)
        loading = false
        mainClock.advanceTimeBy(100)
        assertEquals(0, count)
    }

    @Test
    fun `no loading cards on tv`() = runAniComposeUiTest {
        var count = -1
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalTvTouchInputEnabled provides false) {
                count = rememberWallLoadingCards(key = 0, loading = true).size
            }
        }
        mainClock.advanceTimeBy(1000)
        assertEquals(0, count)
    }
}
