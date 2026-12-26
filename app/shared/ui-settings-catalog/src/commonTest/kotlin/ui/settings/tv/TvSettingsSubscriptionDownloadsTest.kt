/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import me.him188.ani.app.data.models.preference.LowRamDevice
import me.him188.ani.app.data.models.preference.TvPlayNextAction
import me.him188.ani.app.domain.subscription.SubscribeConfirms
import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.NoDownloadNotice
import me.him188.ani.app.domain.subscription.SubscribeDefaults
import me.him188.ani.app.domain.subscription.SubscriptionBindings
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 设置「订阅」里下载的那几项: 两类作品的默认设置只有下载, 「操作前确认」里取消订阅与删除下载都在.
 */
class TvSettingsSubscriptionDownloadsTest {
    @BeforeTest
    fun startKoinBeforeTest() {
        startKoin { modules(module { single { LowRamDevice(false) } }) }
    }

    @AfterTest
    fun stopKoinAfterTest() = stopKoin()

    /** 订阅的各份值都读到了: 连载中的自动下载, 已完结的不下载, 「删除下载」的确认关着 */
    private fun values(): Map<TvSettingKey<*>, Any> = mapOf(
        subscribeStyleKey to SubscribeStyle.TRACKED,
        onlyAiredKey to false,
        subscribeDefaultsKey to SubscribeDefaults(
            airing = DownloadMode.AUTO,
            finished = DownloadMode.OFF,
        ),
        subscribeConfirmsKey to SubscribeConfirms(delete = false),
        subscriptionBindingsKey to SubscriptionBindings(),
        subscribePlayNextKey to TvPlayNextAction.Doing,
        // 电视: 没有触摸屏 (有触摸屏时不列「主屏操作」)
        TvSettingKeys.touchscreen to false,
    )

    private fun page(path: List<String> = emptyList()) =
        buildTvSettingsPage(TvSettingsCatalogEntries, TvSettingsValues(values()), TvSettingsNav("SUBSCRIPTION", path), TvTextResolver { it.key })

    private fun rows(path: List<String> = emptyList()) = page(path).right.rows

    /** 聚焦 [title] 那一行时说明栏写的 (在 [path] 那一层) */
    private fun descriptionOf(title: String, path: List<String> = emptyList()): String? {
        val content = page(path)
        return content.info[content.right.rows.single { it.title == title }.id]?.body
    }

    private fun inside(title: String) = rows(listOf(rows().single { it.title == title }.id))

    @Test
    fun `the defaults pick one of two`() {
        assertEquals(
            listOf("settings_subscribe_style", UNFINISHED, FINISHED, "settings_subscribe_bind_subscribe", "settings_subscribe_bind_unsubscribe", PLAY_NEXT, CONFIRM),
            rows().map { it.title },
        )
        assertEquals("settings_subscribe_mode_auto", rows().single { it.title == UNFINISHED }.value)
        assertEquals("settings_subscribe_mode_off", rows().single { it.title == FINISHED }.value)
        assertEquals(listOf("settings_subscribe_mode_off", "settings_subscribe_mode_auto"), inside(UNFINISHED).map { it.title })
        assertEquals(listOf("settings_subscribe_mode_off", "settings_subscribe_mode_auto"), inside(FINISHED).map { it.title })
    }

    @Test
    fun `each default says what it leads to`() {
        assertEquals("settings_subscribe_unfinished_description", descriptionOf(UNFINISHED))
        assertEquals("settings_subscribe_finished_description", descriptionOf(FINISHED))
        assertEquals("settings_subscribe_mode_auto_desc", descriptionOf("settings_subscribe_mode_auto", listOf(rows().single { it.title == UNFINISHED }.id)))
        assertEquals("settings_subscribe_mode_off_desc", descriptionOf("settings_subscribe_mode_off", listOf(rows().single { it.title == FINISHED }.id)))
    }

    @Test
    fun `every kind of confirmation is listed with its description`() {
        assertEquals("settings_subscribe_confirm_unsubscribe", rows().single { it.title == CONFIRM }.value)
        assertEquals(
            listOf("settings_subscribe_confirm_unsubscribe", "settings_subscribe_confirm_delete", "settings_subscribe_confirm_restore"),
            inside(CONFIRM).map { it.title },
        )
        assertEquals("settings_subscribe_confirm_desc", descriptionOf(CONFIRM))
        assertEquals("settings_subscribe_confirm_unsubscribe_desc", descriptionOf("settings_subscribe_confirm_unsubscribe", listOf(rows().single { it.title == CONFIRM }.id)))
    }

    @Test
    fun `the notice for shows not downloaded is found or aired with what each leads to`() {
        val values = TvSettingsValues(values() + (subscribeNoDownloadNoticeKey to NoDownloadNotice.AIRED))
        fun pageAt(path: List<String>) = buildTvSettingsPage(TvSettingsCatalogEntries, values, TvSettingsNav("SUBSCRIPTION", path), TvTextResolver { it.key })
        val top = pageAt(emptyList())
        val row = top.right.rows.single { it.title == NO_DOWNLOAD }
        assertEquals("settings_subscribe_no_download_notice_aired", row.value)
        assertEquals("settings_subscribe_no_download_notice_description", top.info[row.id]?.body)
        val inside = pageAt(listOf(row.id))
        assertEquals(listOf("settings_subscribe_no_download_notice_found", "settings_subscribe_no_download_notice_aired"), inside.right.rows.map { it.title })
        assertEquals(
            "settings_subscribe_no_download_notice_aired_desc",
            inside.info[inside.right.rows.single { it.title == "settings_subscribe_no_download_notice_aired" }.id]?.body,
        )
    }

    private companion object {
        const val UNFINISHED = "settings_subscribe_unfinished"
        const val FINISHED = "settings_subscribe_finished"
        const val PLAY_NEXT = "settings_theme_tv_play_next_action"
        const val CONFIRM = "settings_subscribe_confirm"
        const val NO_DOWNLOAD = "settings_subscribe_no_download_notice"
    }
}
