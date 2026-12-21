/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.person

import me.him188.ani.app.data.models.subject.CharacterInfo
import kotlin.test.Test
import kotlin.test.assertEquals

class PeopleCardPreviewTest {
    @Test
    fun `the original name is left out when it is the shown name`() {
        val translated = CharacterInfo(1, "Original", "Translated", emptyList(), "https://m", "https://l").cardPreview("Show")
        assertEquals(
            PeopleCardPreview.People(PeoplePreviewTarget.Character(1), "Translated", "Original", "Show", "https://m", "https://l"),
            translated,
        )
        val untranslated = CharacterInfo(2, "Same", "", emptyList(), "", "https://l").cardPreview(null)
        assertEquals(
            PeopleCardPreview.People(PeoplePreviewTarget.Character(2), "Same", "", "", "https://l", "https://l"),
            untranslated,
        )
    }
}
