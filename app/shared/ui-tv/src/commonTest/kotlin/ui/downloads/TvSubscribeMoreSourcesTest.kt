/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.data.models.preference.LowRamDevice
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_media_resolution
import me.him188.ani.app.ui.lang.settings_media_subtitle_language
import me.him188.ani.app.ui.lang.tv_settings_source_kind_order
import me.him188.ani.app.ui.settings.tv.TvSettingItem
import me.him188.ani.app.ui.settings.tv.TvSettingsCatalogEntries
import me.him188.ani.app.ui.settings.tv.TvText
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 版本偏好弹窗的「更多选源偏好 ›」开的那一类设置里有选源偏好: 类别先后 (弹窗里改的那一份)、分辨率、字幕语言都在那一页.
 */
class TvSubscribeMoreSourcesTest {
    // 设置清单建的时候有几项照 Koin 里的定 (有没有片库、内存小不小): 起一个只有它们要的
    @BeforeTest
    fun startKoinForCatalog() {
        startKoin { modules(module { single { LowRamDevice(false) } }) }
    }

    @AfterTest
    fun stopKoinAfterTest() = stopKoin()

    @Test
    fun `more source preferences opens the settings category holding the kind order resolutions and subtitle languages`() {
        val category = TvSettingsCatalogEntries.single { it.tab == TV_SUBSCRIBE_MORE_SOURCES_TAB }
        val titles = category.items.orEmpty().filterIsInstance<TvSettingItem.Sorter>().map { it.title }
        for (wanted in listOf(Lang.tv_settings_source_kind_order, Lang.settings_media_resolution, Lang.settings_media_subtitle_language)) {
            assertTrue(TvText.Res(wanted) in titles, "「${category.tab}」里该有 ${wanted.key} 那一行: $titles")
        }
    }
}
