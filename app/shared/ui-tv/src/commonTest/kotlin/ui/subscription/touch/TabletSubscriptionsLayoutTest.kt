/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.ui.downloads.TvSubscribeFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 安卓平板的订阅页照「订阅方式」用哪一套 (产品设计 4a「安卓平板的播出提醒」) */
class TabletSubscriptionsLayoutTest {
    // 验收 A292
    @Test
    fun `A292 the subscriptions page follows the subscription mode`() {
        assertEquals(TabletSubscriptionsLayout.Feed, tabletSubscriptionsLayout(SubscriptionSettings(onboarded = true, advanced = false)))
        assertEquals(TabletSubscriptionsLayout.Wall, tabletSubscriptionsLayout(SubscriptionSettings(onboarded = true, advanced = true)))
        // 新装是「播出提醒」; 看过引导而没切过的照「跟踪版本」
        assertEquals(TabletSubscriptionsLayout.Feed, tabletSubscriptionsLayout(SubscriptionSettings()))
        assertEquals(TabletSubscriptionsLayout.Wall, tabletSubscriptionsLayout(SubscriptionSettings(introduced = true)))
    }

    // 验收 A296
    @Test
    fun `A296 neither page is drawn before the settings are read`() {
        assertNull(tabletSubscriptionsLayout(null))
    }

    @Test
    fun `a tablet always lists the subscriptions page in the side rail`() = runTest {
        assertTrue(TvSubscribeFlow(backgroundScope, tablet = true).shownInRail.value)
    }
}
