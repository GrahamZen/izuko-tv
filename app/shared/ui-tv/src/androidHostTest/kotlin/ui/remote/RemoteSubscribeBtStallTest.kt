/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Web 控制台「设置 → 订阅」里的「BT 下载停滞时限」: 网页交来的值怎么认、选中哪一档 (RemoteSubscribeSettings.kt). */
class RemoteSubscribeBtStallTest {
    @Test
    fun `an option is stored as its hours and an empty value as never`() {
        assertEquals(6, remoteBtStallHoursOf("6").getOrThrow())
        assertEquals(24, remoteBtStallHoursOf(" 24 ").getOrThrow())
        assertEquals(null, remoteBtStallHoursOf("").getOrThrow())
    }

    @Test
    fun `values outside the options are refused`() {
        assertTrue(remoteBtStallHoursOf("3").isFailure)
        assertTrue(remoteBtStallHoursOf("two").isFailure)
        assertTrue(remoteBtStallHoursOf(null).isFailure)
    }

    @Test
    fun `a stored value outside the options shows the default`() {
        assertEquals(12, remoteBtStallShown(12))
        assertEquals(null, remoteBtStallShown(null))
        // 领域层照默认判, 网页也选中默认那档
        assertEquals(2, remoteBtStallShown(3))
    }
}
