/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.SubscribeDefaults
import me.him188.ani.app.domain.subscription.SubscriptionBindings
import me.him188.ani.app.ui.settings.tv.subscribeLateWaitDefault
import me.him188.ani.datasources.api.topic.UnifiedCollectionType.DOING
import me.him188.ani.datasources.api.topic.UnifiedCollectionType.DONE
import me.him188.ani.datasources.api.topic.UnifiedCollectionType.DROPPED
import me.him188.ani.datasources.api.topic.UnifiedCollectionType.NOT_COLLECTED
import me.him188.ani.datasources.api.topic.UnifiedCollectionType.ON_HOLD
import me.him188.ani.datasources.api.topic.UnifiedCollectionType.WISH
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 订阅引导里不画界面的几处判法 (产品设计 §15「引导」) */
class TvSubscribeOnboardingTest {
    @Test
    fun `the guide opens on stream only unless a kind of show downloads by default`() {
        assertEquals(TvSubscribeGuideRoute.ONLINE, tvSubscribeGuideRouteOf(SubscribeDefaults()))
        assertEquals(TvSubscribeGuideRoute.DOWNLOAD, tvSubscribeGuideRouteOf(SubscribeDefaults(airing = DownloadMode.AUTO)))
        assertEquals(TvSubscribeGuideRoute.DOWNLOAD, tvSubscribeGuideRouteOf(SubscribeDefaults(finished = DownloadMode.AUTO)))
    }

    @Test
    fun `only the guide after whats new offers not using subscriptions`() {
        // 在订阅页上出现的是冲着订阅来的: 关掉以后人还停在侧边栏没有了的那一页
        assertEquals(TvSubscribeGuideRoute.entries, tvSubscribeGuideRoutes(TvSubscribeOnboardingEntry.WHATS_NEW))
        val withoutOff = listOf(TvSubscribeGuideRoute.ONLINE, TvSubscribeGuideRoute.DOWNLOAD)
        assertEquals(withoutOff, tvSubscribeGuideRoutes(TvSubscribeOnboardingEntry.VISIT))
        assertEquals(withoutOff, tvSubscribeGuideRoutes(TvSubscribeOnboardingEntry.PAGE))
    }

    @Test
    fun `leaving the guide opened from the empty page says nothing`() {
        // 订阅页空页上的「开始使用」还在原处, 再点就是引导: 跳过后不用提示去哪再设置; 引导自己出现的两次 (本版新功能之后、第一次打开订阅页) 才提示
        assertEquals(
            listOf(TvSubscribeOnboardingEntry.WHATS_NEW, TvSubscribeOnboardingEntry.VISIT),
            TvSubscribeOnboardingEntry.entries.filter { it.remindsLater },
        )
    }

    @Test
    fun `the steps go one by one and only the middle three depend on the route`() {
        assertEquals(TvSubscribeGuideStep.ADD, TvSubscribeGuideStep.START.next())
        assertNull(TvSubscribeGuideStep.DONE.next())
        assertNull(TvSubscribeGuideStep.START.previous())
        assertEquals(TvSubscribeGuideStep.UNSUBSCRIBE, TvSubscribeGuideStep.DONE.previous())
        val differ = TvSubscribeGuideStep.entries.filter {
            tvSubscribeGuideHeader(it, TvSubscribeGuideRoute.ONLINE) != tvSubscribeGuideHeader(it, TvSubscribeGuideRoute.DOWNLOAD)
        }
        assertEquals(listOf(TvSubscribeGuideStep.VERSIONS, TvSubscribeGuideStep.UPDATES, TvSubscribeGuideStep.ISSUES), differ)
    }

    @Test
    fun `a status checked on one binding list is not offered on the other`() {
        val bindings = SubscriptionBindings()
            .withChecked(DOING, subscribe = true, checked = true, now = 1)
            .withChecked(DONE, subscribe = false, checked = true, now = 1)
        assertEquals(listOf(WISH, DOING, ON_HOLD, DROPPED), tvGuideBindableTypes(bindings, subscribe = true, local = false))
        assertEquals(listOf(WISH, DONE, ON_HOLD, DROPPED), tvGuideBindableTypes(bindings, subscribe = false, local = false))
        // 本地档提示取消订阅那张多一个「取消收藏」
        assertEquals(listOf(WISH, DONE, ON_HOLD, DROPPED, NOT_COLLECTED), tvGuideBindableTypes(bindings, subscribe = false, local = true))
        assertEquals(setOf(DOING), tvGuideBound(bindings, subscribe = true))
    }

    @Test
    fun `the late wait keeps the pace choice and shows the factory wait for values it does not list`() {
        assertNull(tvGuideLateWaitSelected(SourceCategory.BT, null), "按以往的更新速度")
        assertEquals(24, tvGuideLateWaitSelected(SourceCategory.BT, 24))
        assertEquals(subscribeLateWaitDefault(SourceCategory.WEB), tvGuideLateWaitSelected(SourceCategory.WEB, 5))
    }

    @Test
    fun `callout numbers in the guide copy are highlighted`() {
        val text = tvGuideCalloutText("看到 ② 新集通知时，按 ③")
        assertEquals("看到 ② 新集通知时，按 ③", text.text)
        assertEquals(listOf(3 to 4, 13 to 14), text.spanStyles.map { it.start to it.end })
    }
}
