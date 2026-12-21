/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.navigation.SubjectDetailPlaceholder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TouchPhoneTopMenuTest {
    @Test
    fun `download selection requires an active selection handler`() {
        assertFalse(downloadSelectionButton(false).enabled)
        assertTrue(downloadSelectionButton(true).enabled)
    }

    @Test
    fun `back menu looks up only missing subject titles`() {
        assertNull(NavRoutes.SubjectDetail(1, SubjectDetailPlaceholder(1, nameCN = "Chinese")).backMenuNameLookupId())
        assertNull(NavRoutes.SubjectDetail(2, SubjectDetailPlaceholder(2, name = "Original")).backMenuNameLookupId())
        assertEquals(3, NavRoutes.SubjectDetail(3, SubjectDetailPlaceholder(3, name = " ")).backMenuNameLookupId())
        assertEquals(1, NavRoutes.SubjectDetail(1).backMenuNameLookupId())
        assertEquals(4, NavRoutes.EpisodeDetail(4, 10).backMenuNameLookupId())
        assertNull(NavRoutes.Main(MainScreenPage.Exploration).backMenuNameLookupId())
    }
}
