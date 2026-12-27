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
import me.him188.ani.app.domain.subscription.LateWaitFrom
import me.him188.ani.app.domain.subscription.LateWaits
import me.him188.ani.app.domain.subscription.SUBSCRIPTION_LATE_WAIT_HOURS
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

/** 设置「订阅」里的「断更等待时间」(TvSettingsEntriesSubscribeLateWait.kt): 一行点进去计时起点与三类各一行、几档、行尾与说明写什么、存着的值不在几档里时. */
class TvSettingsSubscriptionLateWaitTest {
    @BeforeTest
    fun startKoinBeforeTest() {
        startKoin { modules(module { single { LowRamDevice(false) } }) }
    }

    @AfterTest
    fun stopKoinAfterTest() = stopKoin()

    /** 文案解析成 key; 分单复数的写成「key:数量」 */
    private val resolver
        get() = TvTextResolver(plural = { res, quantity -> "${res.key}:$quantity" }) { it.key }

    private fun page(waits: LateWaits, style: SubscribeStyle = SubscribeStyle.TRACKED, path: List<String> = emptyList()) = buildTvSettingsPage(
        TvSettingsCatalogEntries,
        TvSettingsValues(mapOf(subscribeStyleKey to style, subscribeLateWaitKey to waits)),
        TvSettingsNav("SUBSCRIPTION", path),
        resolver,
    )

    private fun rows(waits: LateWaits, style: SubscribeStyle = SubscribeStyle.TRACKED, path: List<String> = emptyList()) = page(waits, style, path).right.rows

    private fun row(waits: LateWaits) = rows(waits).single { it.title == LATE_WAIT }

    private fun inside(waits: LateWaits) = rows(waits, path = listOf(row(waits).id))

    @Test
    fun `the row says only where the wait starts and its description lists each category`() {
        fun description(waits: LateWaits) = page(waits).info.getValue(row(waits).id).body
        assertEquals(AFTER_USUAL, row(LateWaits()).value)
        assertEquals("$DESCRIPTION\n$BT $DAYS:1\n$DRIVE $DAYS:1\n$WEB $HOURS:6", description(LateWaits()))
        val aired = LateWaits(btHours = 72, driveHours = 12, webHours = 168, from = LateWaitFrom.AIRED)
        assertEquals(AFTER_AIRED, row(aired).value)
        assertEquals("$DESCRIPTION\n$BT $DAYS:3\n$DRIVE $HOURS:12\n$WEB $DAYS:7", description(aired))
    }

    @Test
    fun `inside are the start and then bt - drive and online each with its choice`() {
        val inner = inside(LateWaits(btHours = 48, driveHours = 24, webHours = 12, from = LateWaitFrom.USUAL))
        assertEquals(listOf(FROM, BT, DRIVE, WEB), inner.map { it.title })
        assertEquals(listOf(USUAL, "$DAYS:2", "$DAYS:1", "$HOURS:12"), inner.map { it.value })
    }

    @Test
    fun `the options are the two starts and the hours of the domain`() {
        assertEquals(listOf(6, 12, 24, 48, 72, 168), SUBSCRIPTION_LATE_WAIT_HOURS)
        val waits = LateWaits()
        fun options(title: String) = rows(waits, path = listOf(row(waits).id, inside(waits).single { it.title == title }.id)).map { it.title }
        assertEquals(listOf(USUAL, AIRED), options(FROM))
        assertEquals(listOf("$HOURS:6", "$HOURS:12", "$DAYS:1", "$DAYS:2", "$DAYS:3", "$DAYS:7"), options(BT))
    }

    @Test
    fun `a stored value outside the options shows the default of that category`() {
        assertEquals(listOf("$DAYS:1", "$HOURS:6"), inside(LateWaits(btHours = 5, webHours = 5)).filter { it.title == BT || it.title == WEB }.map { it.value })
    }

    @Test
    fun `the row is not listed with airing alerts`() {
        assertTrue(rows(LateWaits(), style = SubscribeStyle.AIRED).none { it.title == LATE_WAIT })
    }

    private companion object {
        const val LATE_WAIT = "settings_subscribe_late_wait"
        const val FROM = "settings_subscribe_late_wait_from"
        const val USUAL = "settings_subscribe_late_wait_from_usual"
        const val AIRED = "settings_subscribe_late_wait_from_aired"
        const val AFTER_USUAL = "settings_subscribe_late_wait_after_usual"
        const val AFTER_AIRED = "settings_subscribe_late_wait_after_aired"
        const val DESCRIPTION = "settings_subscribe_late_wait_description"
        const val HOURS = "settings_subscribe_late_wait_hours"
        const val DAYS = "settings_subscribe_late_wait_days"
        const val BT = "tv_source_kind_bt"
        const val DRIVE = "tv_source_group_drive"
        const val WEB = "tv_source_kind_web"
    }
}
