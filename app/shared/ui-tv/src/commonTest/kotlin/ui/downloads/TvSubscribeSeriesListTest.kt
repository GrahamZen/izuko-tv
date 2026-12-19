/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.SeriesWorkFormat
import me.him188.ani.datasources.api.PackedDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** 同系列作品的一行小字 ([tvSeriesEntryFactsOf]): 订阅弹窗「同系列作品」那一排下面、长按开的简介里写. */
class TvSubscribeSeriesListTest {
    private fun entry(id: Int, format: SeriesWorkFormat, date: PackedDate = PackedDate(2022, 4, 9), episodes: Int? = 12) =
        TvSeriesEntry(id, "作品 $id", format, AiringState.FINISHED, date, episodes)

    private fun facts(entry: TvSeriesEntry, state: String?) =
        tvSeriesEntryFactsOf(entry, entry.format.name, { "$it 集" }, state)

    @Test
    fun `a row says format year episodes and state`() {
        assertEquals("TV · 2022 · 12 集 · 已完结", facts(entry(1, SeriesWorkFormat.TV), "已完结"))
    }

    @Test
    fun `without a state the state is left out`() {
        assertEquals("TV · 2022 · 12 集", facts(entry(1, SeriesWorkFormat.TV), null))
    }

    @Test
    fun `movies and single episodes have no episode count`() {
        assertEquals("MOVIE · 2023", facts(entry(1, SeriesWorkFormat.MOVIE, PackedDate(2023, 12, 22), episodes = 1), null))
        assertEquals("OTHER · 2022", facts(entry(2, SeriesWorkFormat.OTHER, episodes = 1), null))
    }

    @Test
    fun `an unknown date and episode count are left out`() {
        assertEquals("TV · 未开播", facts(entry(1, SeriesWorkFormat.TV, PackedDate.Invalid, episodes = null), "未开播"))
    }
}
