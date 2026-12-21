/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ios

import me.him188.ani.app.ui.main.TvUpNextTarget
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IosQuickActionsTest {
    @Test
    fun `shortcut picks up a late episode number without observing position updates`() {
        val first = TvUpNextTarget(2, 11, "Series", episodeSort = "", positionMillis = 0L, durationMillis = 0L)
        val numbered = first.copy(episodeSort = "3")
        assertFalse(sameQuickActionEpisode(first, numbered))
        assertFalse(sameQuickActionEpisode(numbered, numbered.copy(episodeSort = "4")))
        assertTrue(sameQuickActionEpisode(numbered, numbered.copy(positionMillis = 12000)))
        assertFalse(sameQuickActionEpisode(numbered, null))
    }
}
