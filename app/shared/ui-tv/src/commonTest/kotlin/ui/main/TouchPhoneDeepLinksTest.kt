/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TouchPhoneDeepLinksTest {
    @Test
    fun `quick action links are recognized`() {
        assertEquals(TouchPhoneDeepLink.Search, TouchPhoneDeepLinks.parse("ani://shortcut/search"))
        assertEquals(TouchPhoneDeepLink.ContinueWatching, TouchPhoneDeepLinks.parse("ani://shortcut/continue"))
        assertNull(TouchPhoneDeepLinks.parse("ani://shortcut/unknown"))
    }

    @Test
    fun `bangumi subject links from any of its domains open the subject`() {
        assertEquals(TouchPhoneDeepLink.Subject(400602), TouchPhoneDeepLinks.parse("https://bgm.tv/subject/400602"))
        assertEquals(TouchPhoneDeepLink.Subject(400602), TouchPhoneDeepLinks.parse("https://bangumi.tv/subject/400602/"))
        assertEquals(TouchPhoneDeepLink.Subject(12), TouchPhoneDeepLinks.parse("http://chii.in/subject/12?from=share"))
        assertEquals(TouchPhoneDeepLink.Subject(12), TouchPhoneDeepLinks.parse("https://www.bgm.tv/subject/12#comments"))
        assertEquals(TouchPhoneDeepLink.Subject(7), TouchPhoneDeepLinks.parse("ani://subject/7"))
    }

    @Test
    fun `other links are left alone`() {
        assertNull(TouchPhoneDeepLinks.parse("https://bgm.tv/ep/123"))
        assertNull(TouchPhoneDeepLinks.parse("https://example.com/subject/12"))
        assertNull(TouchPhoneDeepLinks.parse("ani://qr-login?requestId=1"))
        assertNull(TouchPhoneDeepLinks.parse("https://bgm.tv/subject/abc"))
    }
}
