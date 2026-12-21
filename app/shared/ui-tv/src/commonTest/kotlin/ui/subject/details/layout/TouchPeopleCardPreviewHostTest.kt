/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import me.him188.ani.app.ui.foundation.tv.wall.CardPreviewTarget
import me.him188.ani.app.ui.subject.person.PeopleCardPreview
import me.him188.ani.app.ui.subject.person.PeoplePreviewTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TouchPeopleCardPreviewHostTest {
    @Test
    fun `a subject card previews its cover unless the cover is obscured`() {
        val shown = PeopleCardPreview.Subject(7, "Title", "Director", "https://img/7.jpg", obscured = false).toCardPreview()
        assertEquals(CardPreviewTarget.Subject(7), shown.target)
        assertEquals("https://img/7.jpg", shown.imageUrl)
        val hidden = PeopleCardPreview.Subject(8, "Title", "", "https://img/8.jpg", obscured = true).toCardPreview()
        assertNull(hidden.imageUrl)
        assertTrue(hidden.obscured)
    }

    @Test
    fun `a character card starts with the card image and swaps to the original later`() {
        val preview = PeopleCardPreview.People(
            PeoplePreviewTarget.Character(3), "Name", "Original", "Show", "https://img/m.jpg", "https://img/l.jpg",
        ).toCardPreview()
        assertEquals("https://img/m.jpg", preview.imageUrl)
        assertEquals(CardPreviewTarget.People(PeoplePreviewTarget.Character(3), "Original", "https://img/l.jpg"), preview.target)
    }
}
