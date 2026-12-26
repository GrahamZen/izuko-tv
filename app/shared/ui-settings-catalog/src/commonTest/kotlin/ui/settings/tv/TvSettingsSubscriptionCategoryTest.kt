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
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.data.models.preference.TvPlayNextAction
import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.LateAction
import me.him188.ani.app.domain.subscription.LateWaits
import me.him188.ani.app.domain.subscription.SubscribeConfirms
import me.him188.ani.app.domain.subscription.SubscribeDefaults
import me.him188.ani.app.domain.subscription.SubscriptionBindings
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

/** 设置左栏的「订阅」一类 (真实清单, 产品设计「设置」): 什么时候列出、有哪几项、各项的行尾与里面的选项. */
class TvSettingsSubscriptionCategoryTest {
    // 清单建起来时「完整搜索」那一项按设备内存小不小定默认档, 内存小不小由 Koin 给
    @BeforeTest
    fun startKoinBeforeTest() {
        startKoin { modules(module { single { LowRamDevice(false) } }) }
    }

    @AfterTest
    fun stopKoinAfterTest() = stopKoin()

    private val categoryRow = TvSettingsRowIds.category("SUBSCRIPTION")

    private fun page(values: TvSettingsValues, categoryId: String = "SUBSCRIPTION") =
        buildTvSettingsPage(TvSettingsCatalogEntries, values, TvSettingsNav(categoryId = categoryId), TvTextResolver { "x" })

    /** 订阅的各份值都读到了 (行标题与行尾都解析成文案的 key, 按 key 认行) */
    private fun values(
        defaults: SubscribeDefaults = SubscribeDefaults(),
        confirms: SubscribeConfirms = SubscribeConfirms(),
        bindings: SubscriptionBindings = SubscriptionBindings(),
        theme: ThemeSettings = ThemeSettings.Default,
        playNext: TvPlayNextAction = TvPlayNextAction.Doing,
        style: SubscribeStyle = SubscribeStyle.TRACKED,
        btStall: SubscribeBtStall = SubscribeBtStall(2),
        lateWait: LateWaits = LateWaits(),
        lateAction: LateAction = LateAction.REPLACE,
    ): Map<TvSettingKey<*>, Any> = mapOf(
        subscribeStyleKey to style,
        onlyAiredKey to false,
        subscribeDefaultsKey to defaults,
        subscribeConfirmsKey to confirms,
        subscriptionBindingsKey to bindings,
        TvSettingKeys.theme to theme,
        subscribePlayNextKey to playNext,
        // 电视: 没有触摸屏 (有触摸屏时不列「主屏操作」)
        TvSettingKeys.touchscreen to false,
        subscribeBtStallKey to btStall,
        subscribeLateWaitKey to lateWait,
        subscribeLateActionKey to lateAction,
    )

    private fun keyRows(values: Map<TvSettingKey<*>, Any>, path: List<String> = emptyList()) =
        buildTvSettingsPage(TvSettingsCatalogEntries, TvSettingsValues(values), TvSettingsNav("SUBSCRIPTION", path), TvTextResolver { it.key }).right.rows

    @Test
    fun `subscription settings have their own category`() {
        val content = page(TvSettingsValues(values()))
        assertEquals(categoryRow, content.railKey)
        assertTrue(content.right.rows.count { it.focusable } > 1)
    }

    @Test
    fun `without the subscription config the category is not listed`() {
        assertTrue(page(TvSettingsValues(emptyMap())).rail.none { it.id == categoryRow })
    }

    @Test
    fun `the category lists the items of the design in order`() {
        assertEquals(
            listOf(
                STYLE, UNFINISHED, FINISHED,
                "settings_subscribe_bind_subscribe", "settings_subscribe_bind_unsubscribe",
                PLAY_NEXT, CONFIRM, LATE_WAIT, LATE_ACTION, BT_STALL,
            ),
            keyRows(values()).map { it.title },
        )
        // 读出来之前不列
        val unread = keyRows(mapOf(subscribeStyleKey to SubscribeStyle.TRACKED))
        assertTrue(unread.none { it.title == UNFINISHED || it.title == FINISHED || it.title == CONFIRM || it.title == PLAY_NEXT || it.title == BT_STALL || it.title == LATE_WAIT || it.title == LATE_ACTION })
    }

    @Test
    fun `airing alerts list only the rows that apply to them`() {
        // 产品设计 4a B0.8: 「播出提醒」时默认下载、新集通知时间、断更等待、当前版本断更时、BT 停滞不列; 收藏联动照列 (导入收藏要电视版的列表, 这里没有)
        val rows = keyRows(values(style = SubscribeStyle.AIRED))
        assertEquals(listOf(STYLE, "settings_subscribe_bind_subscribe", "settings_subscribe_bind_unsubscribe", PLAY_NEXT, CONFIRM), rows.map { it.title })
        assertEquals("settings_subscribe_style_aired", rows.single { it.title == STYLE }.value)
        assertEquals("settings_subscribe_style_tracked", keyRows(values()).single { it.title == STYLE }.value)
        // 订阅方式读出来之前这一类不列
        assertTrue(page(TvSettingsValues(values() - subscribeStyleKey)).rail.none { it.id == categoryRow })
    }

    @Test
    fun `the subscription mode offers airing alerts and tracking a release`() {
        val values = values(style = SubscribeStyle.AIRED)
        val row = keyRows(values).single { it.title == STYLE }
        assertEquals(listOf("settings_subscribe_style_aired", "settings_subscribe_style_tracked"), keyRows(values, listOf(row.id)).map { it.title })
    }

    @Test
    fun `phones and iPad do not list the subscription mode`() {
        // 产品设计 4a B0.1: 这些设备只有「播出提醒」, 选了「跟踪版本」也用不了
        val rows = keyRows(values(style = SubscribeStyle.AIRED) + (onlyAiredKey to true))
        assertEquals(listOf("settings_subscribe_bind_subscribe", "settings_subscribe_bind_unsubscribe", PLAY_NEXT, CONFIRM), rows.map { it.title })
        // 平板与电视照列
        assertTrue(keyRows(values()).any { it.title == STYLE })
    }

    @Test
    fun `each kind of show says its default download`() {
        val rows = keyRows(values())
        // 出厂: 两类都不下载
        assertEquals("settings_subscribe_mode_off", rows.single { it.title == UNFINISHED }.value)
        assertEquals("settings_subscribe_mode_off", rows.single { it.title == FINISHED }.value)
        val changed = keyRows(values(SubscribeDefaults(airing = DownloadMode.AUTO, finished = DownloadMode.OFF)))
        assertEquals("settings_subscribe_mode_auto", changed.single { it.title == UNFINISHED }.value)
        assertEquals("settings_subscribe_mode_off", changed.single { it.title == FINISHED }.value)
    }

    @Test
    fun `each kind offers no download and automatic download`() {
        fun options(finished: Boolean): List<String> {
            val values = values()
            val row = keyRows(values).single { it.title == if (finished) FINISHED else UNFINISHED }
            return keyRows(values, listOf(row.id)).map { it.title }
        }
        assertEquals(listOf("settings_subscribe_mode_off", "settings_subscribe_mode_auto"), options(finished = false))
        assertEquals(listOf("settings_subscribe_mode_off", "settings_subscribe_mode_auto"), options(finished = true))
    }

    @Test
    fun `a late episode of a show downloading is replaced or only told`() {
        val values = values(lateAction = LateAction.NOTIFY)
        val row = keyRows(values).single { it.title == LATE_ACTION }
        assertEquals("settings_subscribe_late_action_notify", row.value)
        assertEquals("settings_subscribe_late_action_replace", keyRows(values()).single { it.title == LATE_ACTION }.value)
        assertEquals(
            listOf("settings_subscribe_late_action_replace", "settings_subscribe_late_action_notify"),
            keyRows(values, listOf(row.id)).map { it.title },
        )
    }

    @Test
    fun `the home screen action reads the profile setting`() {
        val row = keyRows(values(playNext = TvPlayNextAction.Subscribe)).single { it.title == PLAY_NEXT }
        assertEquals("settings_theme_tv_play_next_action_subscribe", row.value)
    }

    @Test
    fun `a device with a touchscreen has no home screen action`() {
        // 平板装了 TV 包: 没有电视主屏的「继续观看」
        assertTrue(keyRows(values() + (TvSettingKeys.touchscreen to true)).none { it.title == PLAY_NEXT })
        assertTrue(keyRows(values() + (TvSettingKeys.touchscreen to false)).any { it.title == PLAY_NEXT })
    }

    @Test
    fun `the collection lists keep each other exclusive and both offer watched`() {
        val bindings = SubscriptionBindings(subscribeOn = mapOf(UnifiedCollectionType.DOING to 1L), unsubscribeOn = mapOf(UnifiedCollectionType.DONE to 1L))
        val values = values(bindings = bindings)
        val rows = keyRows(values)
        assertEquals("subject_collection_doing", rows.single { it.title == "settings_subscribe_bind_subscribe" }.value)
        assertEquals("subject_collection_done", rows.single { it.title == "settings_subscribe_bind_unsubscribe" }.value)
        fun inside(title: String) = keyRows(values, listOf(rows.single { it.title == title }.id)).map { it.title }
        // 一边勾上的另一边不列
        assertTrue("subject_collection_done" !in inside("settings_subscribe_bind_subscribe"))
        assertTrue("subject_collection_doing" !in inside("settings_subscribe_bind_unsubscribe"))
        // 两边都没勾的「看过」两边都列
        val empty = values(bindings = SubscriptionBindings())
        val emptyRows = keyRows(empty)
        for (title in listOf("settings_subscribe_bind_subscribe", "settings_subscribe_bind_unsubscribe")) {
            assertTrue("subject_collection_done" in keyRows(empty, listOf(emptyRows.single { it.title == title }.id)).map { it.title }, title)
        }
    }

    @Test
    fun `only the unsubscribe list of a local profile offers removing from the collection`() {
        val uncollected = UnifiedCollectionType.NOT_COLLECTED
        assertTrue(uncollected in subscribeBindableTypes(local = true, subscribe = false))
        assertTrue(uncollected !in subscribeBindableTypes(local = true, subscribe = true))
        assertTrue(uncollected !in subscribeBindableTypes(local = false, subscribe = false))
        // 两张别的状态一样
        assertEquals(subscribeBindableTypes(local = true, subscribe = true), subscribeBindableTypes(local = true, subscribe = false) - uncollected)
        // 以前存下的提示订阅清单里记着「取消收藏」: 不算勾着, 那一行写未选择
        val stale = values(bindings = SubscriptionBindings(subscribeOn = mapOf(uncollected to 1L)))
        assertEquals("settings_subscribe_bind_none", keyRows(stale).single { it.title == "settings_subscribe_bind_subscribe" }.value)
    }

    private fun confirmRow(confirms: SubscribeConfirms) = keyRows(values(confirms = confirms)).single { it.title == CONFIRM }

    @Test
    fun `the confirm row says which kinds still ask`() {
        assertEquals("settings_subscribe_confirm_all", confirmRow(SubscribeConfirms.All).value)
        assertEquals("settings_subscribe_confirm_none", confirmRow(SubscribeConfirms.None).value)
        assertEquals("settings_subscribe_confirm_unsubscribe", confirmRow(SubscribeConfirms(delete = false)).value)
        assertEquals("settings_subscribe_confirm_delete", confirmRow(SubscribeConfirms(unsubscribe = false)).value)
    }

    @Test
    fun `the confirm row opens one switch per kind and a row that turns them all on`() {
        val confirms = SubscribeConfirms(delete = false)
        val row = confirmRow(confirms)
        assertTrue(row.chevron)
        val inside = keyRows(values(confirms = confirms), listOf(row.id))
        assertEquals(
            listOf("settings_subscribe_confirm_unsubscribe", "settings_subscribe_confirm_delete", "settings_subscribe_confirm_restore"),
            inside.map { it.title },
        )
        // 几个开关照存着的, 最后一行是动作
        assertEquals(listOf(true, false, null), inside.map { it.toggle })
    }

    @Test
    fun `the play next action is not listed under the theme`() {
        val theme = buildTvSettingsPage(
            TvSettingsCatalogEntries, TvSettingsValues(values()), TvSettingsNav(categoryId = "THEME"), TvTextResolver { it.key },
        ).right.rows
        assertTrue(theme.none { it.title == PLAY_NEXT })
    }

    private companion object {
        const val STYLE = "settings_subscribe_style"
        const val UNFINISHED = "settings_subscribe_unfinished"
        const val FINISHED = "settings_subscribe_finished"
        const val PLAY_NEXT = "settings_theme_tv_play_next_action"
        const val CONFIRM = "settings_subscribe_confirm"
        const val BT_STALL = "settings_subscribe_bt_stall"
        const val LATE_WAIT = "settings_subscribe_late_wait"
        const val LATE_ACTION = "settings_subscribe_late_action"
    }
}
