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
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.him188.ani.app.data.models.preference.LowRamDevice
import me.him188.ani.app.domain.subscription.SUBSCRIPTION_BT_STALL_HOURS
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.settings_subscribe_bt_stall_hours
import me.him188.ani.app.ui.lang.settings_subscribe_bt_stall_never
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

/** 设置「订阅」里的「BT 下载停滞时限」(TvSettingsEntriesSubscribeBtStall.kt): 几档、行尾写哪档、存着的值不在几档里时. */
class TvSettingsSubscriptionBtStallTest {
    @BeforeTest
    fun startKoinBeforeTest() {
        startKoin { modules(module { single { LowRamDevice(false) } }) }
    }

    @AfterTest
    fun stopKoinAfterTest() = stopKoin()

    /** 文案解析成 key; 分单复数的写成「key:数量」 */
    private val resolver get() = TvTextResolver(plural = { res, quantity -> "${res.key}:$quantity" }) { it.key }

    private fun rows(stall: SubscribeBtStall, style: SubscribeStyle = SubscribeStyle.TRACKED, path: List<String> = emptyList()) = buildTvSettingsPage(
        TvSettingsCatalogEntries,
        TvSettingsValues(mapOf(subscribeStyleKey to style, subscribeBtStallKey to stall)),
        TvSettingsNav("SUBSCRIPTION", path),
        resolver,
    ).right.rows

    private fun row(stall: SubscribeBtStall) = rows(stall).single { it.title == "settings_subscribe_bt_stall" }

    @Test
    fun `the row says the hours in use or never`() {
        assertEquals("settings_subscribe_bt_stall_hours:2", row(SubscribeBtStall(2)).value)
        assertEquals("settings_subscribe_bt_stall_hours:24", row(SubscribeBtStall(24)).value)
        assertEquals("settings_subscribe_bt_stall_never", row(SubscribeBtStall(null)).value)
    }

    @Test
    fun `the options are the hours of the domain and then never`() {
        val stall = SubscribeBtStall(2)
        val options = rows(stall, path = listOf(row(stall).id)).map { it.title }
        assertEquals(SUBSCRIPTION_BT_STALL_HOURS.map { "settings_subscribe_bt_stall_hours:$it" } + "settings_subscribe_bt_stall_never", options)
        assertEquals(listOf(1, 2, 6, 12, 24, null), subscribeBtStallOptions.map { it.hours })
    }

    @Test
    fun `a stored value outside the options shows the default`() {
        // 领域层照默认判, 设置页也选中默认那档
        assertEquals(SubscribeBtStall(2), subscribeBtStallSelected(SubscribeBtStall(3)))
        assertEquals("settings_subscribe_bt_stall_hours:2", row(SubscribeBtStall(3)).value)
        assertEquals(SubscribeBtStall(null), subscribeBtStallSelected(SubscribeBtStall(null)))
    }

    @Test
    fun `the labels are plural hours and never`() {
        assertEquals(TvText.Plural(Res.plurals.settings_subscribe_bt_stall_hours, 1, listOf(1)), subscribeBtStallLabel(SubscribeBtStall(1)))
        assertEquals(TvText.Res(Lang.settings_subscribe_bt_stall_never), subscribeBtStallLabel(SubscribeBtStall(null)))
    }

    @Test
    fun `the row is not listed with airing alerts`() {
        assertTrue(rows(SubscribeBtStall(2), style = SubscribeStyle.AIRED).none { it.title == "settings_subscribe_bt_stall" })
    }
}

/** [TvTextResolver] 换分单复数的字: 照数量取模板、填参数; 没读过的记下来. */
class TvTextResolverPluralTest {
    @Test
    fun `a plural text takes the template of its quantity`() {
        val resolver = TvTextResolver(plural = { _, quantity -> if (quantity == 1) "%1\$d hour" else "%1\$d hours" }) { null }
        assertEquals("1 hour", resolver.resolve(tvPluralText(Res.plurals.settings_subscribe_bt_stall_hours, 1, 1)))
        assertEquals("6 hours", resolver.resolve(tvPluralText(Res.plurals.settings_subscribe_bt_stall_hours, 6, 6)))
        assertTrue(resolver.missingPlurals.isEmpty())
    }

    @Test
    fun `a plural template not read yet is recorded`() {
        val resolver = TvTextResolver { it.key }
        assertEquals("", resolver.resolve(tvPluralText(Res.plurals.settings_subscribe_bt_stall_hours, 6, 6)))
        assertEquals(setOf(Res.plurals.settings_subscribe_bt_stall_hours to 6), resolver.missingPlurals)
        assertNull(resolver.missing.firstOrNull())
    }
}
