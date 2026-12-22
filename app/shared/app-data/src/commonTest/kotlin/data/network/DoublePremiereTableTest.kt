/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.network

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DoublePremiereTableTest {
    @Test
    fun `reads subject ids below the header`() {
        val table = "# premiere v1: notes\nbgm_id\tfirst_air\n101\t2026-12-27\r\n102\t2027-01-04\nbroken\n\n"
        assertEquals(setOf(101, 102), DoublePremiereTableRepository.parse(table))
    }

    @Test
    fun `a table without rows is empty between seasons`() {
        assertEquals(emptySet(), DoublePremiereTableRepository.parse("# premiere v1\nbgm_id\tfirst_air\n"))
    }

    @Test
    fun `an error page is not a table`() {
        assertNull(DoublePremiereTableRepository.parse("<html><body>404</body></html>"))
        assertNull(DoublePremiereTableRepository.parse(""))
    }
}
