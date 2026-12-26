/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Web 控制台「设置 → 订阅」改一项 ([remoteUpdateSubscriptionSettings]): 设成原来那个值算成功、不写;
 * 改了的交给领域层, 领域层说没改成 (写不进) 才算失败.
 */
class RemoteSubscribeSettingsWriteTest {
    private val current = SubscriptionSettings(btStallHours = 2)

    @Test
    fun `setting the value it already has succeeds without writing`() = runTest {
        var writes = 0
        val ok = remoteUpdateSubscriptionSettings(current, { it.copy(btStallHours = 2) }) { writes++; false }
        assertTrue(ok)
        assertEquals(0, writes)
        // 断更等待时间里的一类设成原来那一档也一样
        val sameWait = remoteUpdateSubscriptionSettings(current, { it.copy(lateWait = it.lateWait.with(SourceCategory.BT, current.lateWait.of(SourceCategory.BT))) }) { writes++; false }
        assertTrue(sameWait)
        assertEquals(0, writes)
    }

    @Test
    fun `a changed value is written and fails only when the write does not take`() = runTest {
        var written: SubscriptionSettings? = null
        assertTrue(remoteUpdateSubscriptionSettings(current, { it.copy(btStallHours = 6) }) { transform -> written = transform(current); true })
        assertEquals(6, written?.btStallHours)
        assertFalse(remoteUpdateSubscriptionSettings(current, { it.copy(btStallHours = 6) }) { false })
    }
}
