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

/** 深色模式没选过时: 平板模式跟随系统, 电视 (与换成电视模式的平板) 是深色; 选过的照选的 */
class DarkModeDefaultTest {
    /** 同存设置的写法: 与默认相同的不写进去 */
    private val json = Json { ignoreUnknownKeys = true }

    @AfterTest
    fun restore() = TabletMode.install(false)

    private fun read(saved: String) = json.decodeFromString(ThemeSettings.serializer(), saved).darkMode

    @Test
    fun `tablet mode follows the system and tv mode is dark`() {
        TabletMode.install(true)
        assertEquals(DarkMode.AUTO, ThemeSettings().darkMode)
        assertEquals(DarkMode.AUTO, read("{}"))
        TabletMode.install(false)
        assertEquals(DarkMode.DARK, ThemeSettings().darkMode)
        assertEquals(DarkMode.DARK, read("{}"))
    }

    @Test
    fun `an explicit choice is saved and read back in both modes`() {
        for (tablet in listOf(true, false)) {
            TabletMode.install(tablet)
            for (choice in DarkMode.entries) {
                assertEquals(choice, read(json.encodeToString(ThemeSettings.serializer(), ThemeSettings(darkMode = choice))))
            }
        }
    }
}
