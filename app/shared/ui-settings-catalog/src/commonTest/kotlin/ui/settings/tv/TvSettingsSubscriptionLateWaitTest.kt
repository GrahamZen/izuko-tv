/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.him188.ani.app.data.models.preference.LowRamDevice
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.LateWaits
import me.him188.ani.app.domain.subscription.SUBSCRIPTION_LATE_WAIT_HOURS
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

/** 设置「订阅」里的「断更等待时间」(TvSettingsEntriesSubscribeLateWait.kt): 一行点进去三类各一行、几档、行尾写哪档、出厂与存着的值不在几档里时. */
class TvSettingsSubscriptionLateWaitTest {
    @BeforeTest
    fun startKoinBeforeTest() {
        startKoin { modules(module { single { LowRamDevice(false) } }) }
    }

    @AfterTest
    fun stopKoinAfterTest() = stopKoin()

    /** 文案解析成 key; 分单复数的写成「key:数量」 */
    private val resolver get() = TvTextResolver(plural = { res, quantity -> "${res.key}:$quantity" }) { it.key }

    private fun rows(waits: LateWaits, style: SubscribeStyle = SubscribeStyle.TRACKED, path: List<String> = emptyList()) = buildTvSettingsPage(
        TvSettingsCatalogEntries,
        TvSettingsValues(mapOf(subscribeStyleKey to style, subscribeLateWaitKey to waits)),
        TvSettingsNav("SUBSCRIPTION", path),
        resolver,
    ).right.rows

    private fun row(waits: LateWaits) = rows(waits).single { it.title == LATE_WAIT }

    private fun inside(waits: LateWaits) = rows(waits, path = listOf(row(waits).id))

    @Test
    fun `the row says each category with whole days written as days`() {
        assertEquals("$BT $DAYS:1、$DRIVE $DAYS:1、$WEB $HOURS:6", row(LateWaits()).value)
        assertEquals("$BT $PACE、$DRIVE $HOURS:12、$WEB $DAYS:7", row(LateWaits(bt = null, drive = 12, web = 168)).value)
    }

    @Test
    fun `inside are bt - drive and online each with its choice`() {
        val inner = inside(LateWaits(bt = 48, drive = 24, web = null))
        assertEquals(listOf(BT, DRIVE, WEB), inner.map { it.title })
        assertEquals(listOf("$DAYS:2", "$DAYS:1", PACE), inner.map { it.value })
    }

    @Test
    fun `the options are the hours of the domain and then the past pace`() {
        assertEquals(listOf(6, 12, 24, 48, 72, 168), SUBSCRIPTION_LATE_WAIT_HOURS)
        val waits = LateWaits()
        val bt = inside(waits).single { it.title == BT }
        val options = rows(waits, path = listOf(row(waits).id, bt.id)).map { it.title }
        assertEquals(listOf("$HOURS:6", "$HOURS:12", "$DAYS:1", "$DAYS:2", "$DAYS:3", "$DAYS:7", PACE), options)
    }

    @Test
    fun `a stored value outside the options shows the default of that category`() {
        assertEquals(SubscribeLateWait(24), subscribeLateWaitSelected(SourceCategory.BT, 5))
        assertEquals(SubscribeLateWait(6), subscribeLateWaitSelected(SourceCategory.WEB, 5))
        assertEquals(SubscribeLateWait(null), subscribeLateWaitSelected(SourceCategory.DRIVE, null))
    }

    @Test
    fun `the row is not listed with airing alerts`() {
        assertTrue(rows(LateWaits(), style = SubscribeStyle.AIRED).none { it.title == LATE_WAIT })
    }

    private companion object {
        const val LATE_WAIT = "settings_subscribe_late_wait"
        const val PACE = "settings_subscribe_late_wait_pace"
        const val HOURS = "settings_subscribe_late_wait_hours"
        const val DAYS = "settings_subscribe_late_wait_days"
        const val BT = "tv_source_kind_bt"
        const val DRIVE = "tv_source_group_drive"
        const val WEB = "tv_source_kind_web"
    }
}
