/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.models.preference

import kotlinx.serialization.json.Json
import me.him188.ani.app.platform.TabletMode
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 「海报上按确定」没选过时: 平板模式直接进详情页, 电视 (与换成电视模式的平板) 先看简介; 选过的照选的 */
class TvPosterConfirmDefaultTest {
    /** 同存设置的写法: 与默认相同的不写进去 */
    private val json = Json { ignoreUnknownKeys = true }

    @AfterTest
    fun restore() = TabletMode.install(false)

    private fun read(saved: String) = json.decodeFromString(ThemeSettings.serializer(), saved).tvPosterConfirm

    @Test
    fun `tablet mode opens the details page and tv mode shows the intro first`() {
        TabletMode.install(true)
        assertEquals(TvPosterConfirmAction.Details, ThemeSettings().tvPosterConfirm)
        assertEquals(TvPosterConfirmAction.Details, read("{}"))
        TabletMode.install(false)
        assertEquals(TvPosterConfirmAction.Hero, ThemeSettings().tvPosterConfirm)
        assertEquals(TvPosterConfirmAction.Hero, read("{}"))
    }

    @Test
    fun `an explicit choice on a tablet is saved and read back`() {
        TabletMode.install(true)
        for (choice in TvPosterConfirmAction.entries) {
            val saved = json.encodeToString(ThemeSettings.serializer(), ThemeSettings(tvPosterConfirm = choice))
            assertEquals(choice, read(saved))
        }
    }
}
