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
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.LateWaits

/** Web 控制台「设置 → 订阅」里的「断更等待时间」: 网页交来的一类与时长怎么认、各类选中哪一档 (RemoteSubscribeSettings.kt). */
class RemoteSubscribeLateWaitTest {
    @Test
    fun `an option is stored as its hours and an empty value as the past pace`() {
        assertEquals(SourceCategory.BT to 48, remoteLateWaitOf("BT", "48").getOrThrow())
        assertEquals(SourceCategory.DRIVE to 168, remoteLateWaitOf("drive", " 168 ").getOrThrow())
        assertEquals(SourceCategory.WEB to null, remoteLateWaitOf("WEB", "").getOrThrow())
    }

    @Test
    fun `values outside the options and unknown kinds are refused`() {
        assertTrue(remoteLateWaitOf("BT", "5").isFailure)
        assertTrue(remoteLateWaitOf("BT", "one day").isFailure)
        assertTrue(remoteLateWaitOf("BT", null).isFailure)
        assertTrue(remoteLateWaitOf("LOCAL", "24").isFailure)
        assertTrue(remoteLateWaitOf(null, "24").isFailure)
    }

    @Test
    fun `a stored value outside the options shows the default of that kind`() {
        val stored = LateWaits(bt = 5, drive = null, web = 12)
        // 领域层照出厂的判, 网页也选中那一类出厂那档
        assertEquals(24, remoteLateWaitShown(SourceCategory.BT, stored))
        assertEquals(null, remoteLateWaitShown(SourceCategory.DRIVE, stored))
        assertEquals(12, remoteLateWaitShown(SourceCategory.WEB, stored))
        assertEquals(6, remoteLateWaitShown(SourceCategory.WEB, LateWaits(web = 5)))
    }
}
