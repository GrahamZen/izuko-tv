/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation

import java.util.Locale
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.tv_notice_detail_more_episodes
import me.him188.ani.app.ui.lang.tv_subscribe_airing_completed
import me.him188.ani.app.ui.lang.tv_subscribe_late_episode
import me.him188.ani.app.ui.lang.tv_subscribe_late_episode_hours
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_card_found
import org.jetbrains.compose.resources.getPluralString
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 分单复数的文案 ([getPluralStringOffMain]): 同资源库的 [getPluralString]; 订阅里带数量的英文数量为 1 写单数, 别的写复数.
 */
class PluralStringsOffMainTest {
    private var saved: Locale = Locale.getDefault()

    @BeforeTest
    fun english() {
        saved = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun restore() {
        Locale.setDefault(saved)
    }

    @Test
    fun `a template read without arguments comes back as is like getPluralString`() = runTest {
        val resource = Res.plurals.tv_subscribe_new_works_card_found
        assertEquals(getPluralString(resource, 2), getPluralStringOffMain(resource, 2))
        assertEquals("%1\$d new works found", getPluralStringOffMain(resource, 2))
    }

    @Test
    fun `english subscription counts are singular for one and plural for more`() = runTest {
        // 订阅详情: 版本那一行、放送那一行
        assertEquals("Update delayed · episode 08 not released for 1 day", getPluralStringOffMain(Res.plurals.tv_subscribe_late_episode, 1, "08", 1))
        assertEquals("Update delayed · episode 08 not released for 2 days", getPluralStringOffMain(Res.plurals.tv_subscribe_late_episode, 2, "08", 2))
        assertEquals("Update delayed · episode 08 not released for 1 hour", getPluralStringOffMain(Res.plurals.tv_subscribe_late_episode_hours, 1, "08", 1))
        assertEquals("Finished · 1 ep", getPluralStringOffMain(Res.plurals.tv_subscribe_airing_completed, 1, 1))
        assertEquals("Finished · 12 eps", getPluralStringOffMain(Res.plurals.tv_subscribe_airing_completed, 12, 12))
        // 订阅页的卡
        assertEquals("1 new work found", getPluralStringOffMain(Res.plurals.tv_subscribe_new_works_card_found, 1, 1))
        assertEquals("2 new works found", getPluralStringOffMain(Res.plurals.tv_subscribe_new_works_card_found, 2, 2))
        // 通知右栏
        assertEquals("1 more episode is listed in the subscription details.", getPluralStringOffMain(Res.plurals.tv_notice_detail_more_episodes, 1, 1))
        assertEquals("3 more episodes are listed in the subscription details.", getPluralStringOffMain(Res.plurals.tv_notice_detail_more_episodes, 3, 3))
    }
}
