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
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_guide_add_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_done_subtitle
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_reminders_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_add
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_done
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_start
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
    // 验收 A259
    @Test
    fun `the guide opens on airing alerts in the basic subscription`() {
        assertEquals(TvSubscribeGuideRoute.AIRED, tvSubscribeGuideRouteOf(SubscriptionSettings()))
        assertEquals(TvSubscribeGuideRoute.AIRED, tvSubscribeGuideRouteOf(SubscriptionSettings(advanced = false, defaults = SubscribeDefaults(airing = DownloadMode.AUTO))))
    }

    @Test
    fun `the tracked subscription opens on stream only unless a kind of show downloads by default`() {
        assertEquals(TvSubscribeGuideRoute.ONLINE, tvSubscribeGuideRouteOf(SubscriptionSettings(advanced = true)))
        assertEquals(TvSubscribeGuideRoute.DOWNLOAD, tvSubscribeGuideRouteOf(SubscriptionSettings(advanced = true, defaults = SubscribeDefaults(airing = DownloadMode.AUTO))))
        assertEquals(TvSubscribeGuideRoute.DOWNLOAD, tvSubscribeGuideRouteOf(SubscriptionSettings(advanced = true, defaults = SubscribeDefaults(finished = DownloadMode.AUTO))))
    }

    @Test
    fun `the first page offers airing alerts and the two ways to track a release`() {
        // 订阅一直开着: 没有「不使用订阅」那张卡; 后两张是跟踪版本
        assertEquals(listOf(TvSubscribeGuideRoute.AIRED, TvSubscribeGuideRoute.ONLINE, TvSubscribeGuideRoute.DOWNLOAD), TvSubscribeGuideRoute.entries)
        assertEquals(listOf(false, true, true), TvSubscribeGuideRoute.entries.map { it.advanced })
    }

    @Test
    fun `airing alerts walk four steps with their own names`() {
        val route = TvSubscribeGuideRoute.AIRED
        assertEquals(listOf(TvSubscribeGuideStep.START, TvSubscribeGuideStep.ADD, TvSubscribeGuideStep.UPDATES, TvSubscribeGuideStep.DONE), route.steps)
        assertEquals(TvSubscribeGuideStep.UPDATES, route.next(TvSubscribeGuideStep.ADD))
        assertEquals(TvSubscribeGuideStep.ADD, route.previous(TvSubscribeGuideStep.UPDATES))
        assertNull(route.next(TvSubscribeGuideStep.DONE))
        assertEquals(
            listOf(Lang.tv_subscribe_guide_step_start, Lang.tv_subscribe_guide_add_title, Lang.tv_subscribe_guide_aired_reminders_title, Lang.tv_subscribe_guide_step_done),
            route.steps.map { it.labelOn(route) },
        )
        assertEquals(Lang.tv_subscribe_guide_step_add, TvSubscribeGuideStep.ADD.labelOn(TvSubscribeGuideRoute.ONLINE))
        assertEquals(Lang.tv_subscribe_guide_aired_done_subtitle, tvSubscribeGuideHeader(TvSubscribeGuideStep.DONE, route).second)
    }

    @Test
    fun `leaving the guide opened from the empty page says nothing`() {
        // 订阅页空页上的「开始使用」还在原处, 再点就是引导: 跳过后不用提示去哪再设置; 引导自己出现的几次 (首次引导之后、本版新功能之后、
        // 第一次打开订阅页、设置里改成「跟踪版本」) 才提示
        assertEquals(
            listOf(TvSubscribeOnboardingEntry.FIRST_RUN, TvSubscribeOnboardingEntry.WHATS_NEW, TvSubscribeOnboardingEntry.VISIT, TvSubscribeOnboardingEntry.ADVANCED),
            TvSubscribeOnboardingEntry.entries.filter { it.remindsLater },
        )
    }

    @Test
    fun `the tracked steps go one by one and only the middle three depend on the route`() {
        val route = TvSubscribeGuideRoute.ONLINE
        assertEquals(TvSubscribeGuideStep.entries, route.steps)
        assertEquals(TvSubscribeGuideStep.ADD, route.next(TvSubscribeGuideStep.START))
        assertNull(route.next(TvSubscribeGuideStep.DONE))
        assertNull(route.previous(TvSubscribeGuideStep.START))
        assertEquals(TvSubscribeGuideStep.UNSUBSCRIBE, route.previous(TvSubscribeGuideStep.DONE))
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
