/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.debugconsole

import kotlin.test.Test
import kotlin.test.assertEquals

class DebugConsoleUiTest {
    private fun element(label: String, value: String? = null, button: Boolean = false, disabled: Boolean = false, onScreen: Boolean = true) =
        DebugUiElement(label, value, button, selected = false, disabled, 0, 0, 10, 10, onScreen, activate = { true }, scroll = { false })

    private fun match(elements: List<DebugUiElement>, text: String, exact: Boolean = false) = matchDebugUi(elements, text, exact).map { it.label }

    @Test
    fun `what can be tapped comes first and what is off screen or disabled is left out`() {
        val elements = listOf(
            element("Play later"), element("Play", button = true), element("Play all", button = true),
            element("Play off", onScreen = false), element("Play disabled", disabled = true), element("Switch", value = "Play"),
        )
        assertEquals(listOf("Play", "Play all", "Play later", "Switch"), match(elements, "Play"))
        assertEquals(listOf("Play", "Switch"), match(elements, "Play", exact = true))
        assertEquals(emptyList(), match(elements, "Pause"))
    }
}
