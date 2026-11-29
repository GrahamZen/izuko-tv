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
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.datasources.api.source.MediaSourceKind
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 设置里「数据源类型的先后」那一项: 读出生效的先后, 勾选与挪顺序写进 kindOrder, 都不勾为不限 */
class TvSettingsKindOrderTest {
    // 建设置目录时要 Koin (片库支不支持、内存小不小由它给)
    @BeforeTest
    fun startKoinBeforeTest() {
        startKoin { modules(module { single { LowRamDevice(false) } }) }
    }

    @AfterTest
    fun stopKoinAfterTest() = stopKoin()

    private val sorter: TvSettingItem.Sorter
        get() {
            fun walk(items: List<TvSettingItem>): List<TvSettingItem> = items.flatMap { if (it is TvSettingItem.Group) walk(it.items) else listOf(it) }
            return TvSettingsCatalogEntries.flatMap { walk(it.items.orEmpty()) }
                .filterIsInstance<TvSettingItem.Sorter>()
                .single { TvSourceSettingKeys.selector in it.keys }
        }

    private fun values(settings: MediaSelectorSettings) = TvSettingsValues(mapOf(TvSourceSettingKeys.selector to settings))

    @Suppress("UNCHECKED_CAST")
    private fun List<TvSettingsEdit>.applyTo(settings: MediaSelectorSettings): MediaSelectorSettings =
        (single() as TvSettingsEdit.Update<MediaSelectorSettings>).transform(settings)

    @Test
    fun `the current order is listed with every category`() {
        assertEquals(
            listOf("WEB" to true, "BT" to true, "DRIVE" to true),
            sorter.options(values(MediaSelectorSettings.Default)),
        )
        // 已发布版本存的「BT 优先」
        val legacy = MediaSelectorSettings.Default.copy(kindOrder = null, legacyPreferKind = MediaSourceKind.BitTorrent)
        assertEquals(listOf("BT" to true, "WEB" to true, "DRIVE" to true), sorter.options(values(legacy)))
        // 不限: 都不勾
        val none = MediaSelectorSettings.Default.withKindOrder(emptyList())
        assertEquals(listOf("WEB" to false, "BT" to false, "DRIVE" to false), sorter.options(values(none)))
    }

    @Test
    fun `unchecking and reordering write the order`() {
        val start = MediaSelectorSettings.Default
        val withoutWeb = sorter.toggleEdits(values(start), "WEB").applyTo(start)
        assertEquals(listOf(SourceCategory.BT, SourceCategory.DRIVE), withoutWeb.kindOrder)

        val driveFirst = sorter.reorderEdits(values(start), listOf("DRIVE", "BT", "WEB")).applyTo(start)
        assertEquals(listOf(SourceCategory.DRIVE, SourceCategory.BT, SourceCategory.WEB), driveFirst.kindOrder)

        val legacy = start.copy(kindOrder = null, legacyPreferKind = MediaSourceKind.BitTorrent)
        val changed = sorter.toggleEdits(values(legacy), "DRIVE").applyTo(legacy)
        assertEquals(listOf(SourceCategory.BT, SourceCategory.WEB), changed.kindOrder)
        assertEquals(null, changed.legacyPreferKind)
    }

    @Test
    fun `unchecking every category means no order`() {
        var settings = MediaSelectorSettings.Default.withKindOrder(listOf(SourceCategory.BT))
        settings = sorter.toggleEdits(values(settings), "BT").applyTo(settings)
        assertEquals(emptyList(), settings.kindOrder)
        assertEquals(null, settings.preferKind)
    }
}
