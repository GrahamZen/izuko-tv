/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.subscription.SubscriptionSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 电视与安卓平板上的基础订阅 (产品设计 4a): 哪份设置算基础订阅、单集详情留哪些操作. */
class TvSubscribeBasicTest {
    @Test
    fun `basic subscription follows the advanced switch and waits for the settings`() {
        // 设置还没读出来: 不算基础 (只晚藏一下)
        assertFalse(null.basicSubscription())
        // 新装: 基础
        assertTrue(SubscriptionSettings().basicSubscription())
        // 升级上来、看过引导第 1 页的: 高级
        assertFalse(SubscriptionSettings(introduced = true).basicSubscription())
        assertFalse(SubscriptionSettings(onboarded = true).basicSubscription())
        // 切过一次以后照选的
        assertTrue(SubscriptionSettings(onboarded = true, advanced = false).basicSubscription())
        assertFalse(SubscriptionSettings(advanced = true).basicSubscription())
    }

    @Test
    fun `basic subscription keeps only deleting a local copy of an episode`() {
        val all = listOf(TvEpisodeDownloadAction.REPLACE, TvEpisodeDownloadAction.CANCEL, TvEpisodeDownloadAction.DOWNLOAD, TvEpisodeDownloadAction.DELETE)
        assertEquals(listOf(TvEpisodeDownloadAction.DELETE), tvSubscribeBasicEpisodeActions(all, basic = true))
        assertEquals(emptyList(), tvSubscribeBasicEpisodeActions(listOf(TvEpisodeDownloadAction.REPLACE, TvEpisodeDownloadAction.DOWNLOAD), basic = true))
        assertEquals(all, tvSubscribeBasicEpisodeActions(all, basic = false))
    }
}
