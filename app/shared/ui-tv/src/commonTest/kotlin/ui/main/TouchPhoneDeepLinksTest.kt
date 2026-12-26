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
    fun `character person and episode links are recognized`() {
        assertEquals(TouchPhoneDeepLink.Character(706), TouchPhoneDeepLinks.parse("https://bgm.tv/character/706"))
        assertEquals(TouchPhoneDeepLink.Person(5076), TouchPhoneDeepLinks.parse("https://bangumi.tv/person/5076/works"))
        assertEquals(TouchPhoneDeepLink.Episode(1227087), TouchPhoneDeepLinks.parse("https://chii.in/ep/1227087#post_1"))
    }

    @Test
    fun `the first bangumi link in dropped text is opened`() {
        fun dropped(text: String): TouchPhoneDeepLink? {
            TouchPhoneDeepLinks.openReceived(text)
            return TouchPhoneDeepLinks.pending.value.also { TouchPhoneDeepLinks.pending.value = null }
        }
        assertEquals(TouchPhoneDeepLink.Subject(400602), dropped("https://bgm.tv/subject/400602\nhttps://bgm.tv/subject/400602"))
        assertEquals(TouchPhoneDeepLink.Subject(12), dropped("推荐这部：https://bgm.tv/subject/12，很好看"))
        assertEquals(TouchPhoneDeepLink.Person(3), dropped("https://example.com/a https://bgm.tv/person/3 https://bgm.tv/ep/4"))
        assertEquals(TouchPhoneDeepLink.Unsupported, dropped("https://bgm.tv/group/topic/1"))
        assertEquals(TouchPhoneDeepLink.Unsupported, dropped(""))
    }

    @Test
    fun `links on a known mirror are recognized and other sites are not`() {
        val mirror = { url: String -> url.replace("bangumi.example", "bgm.tv") }
        assertEquals(TouchPhoneDeepLink.Subject(12), findBangumiLink("https://bangumi.example/subject/12", canonicalUrl = mirror))
        assertEquals(TouchPhoneDeepLink.Episode(3), findBangumiLink("看这集 https://www.bangumi.example/ep/3 吧", canonicalUrl = mirror))
        assertNull(findBangumiLink("https://movie.example.com/subject/12/", canonicalUrl = mirror))
        assertNull(findBangumiLink("https://bangumi.example/subject/12", canonicalUrl = { it }))
        assertEquals(
            TouchPhoneDeepLink.Subject(2),
            findBangumiLink("https://movie.example.com/subject/1 https://bgm.tv/subject/2", canonicalUrl = mirror),
        )
    }

    @Test
    fun `pasting a link opens it and typing does not`() {
        fun pasted(before: String, after: String) =
            openPastedLink(before, after).also { TouchPhoneDeepLinks.pending.value = null }
        assertEquals(true, pasted("", "https://bgm.tv/subject/12"))
        assertEquals(true, pasted("frieren", "frieren https://bgm.tv/ep/12"))
        assertEquals(false, pasted("https://bgm.tv/subject/", "https://bgm.tv/subject/1"))
        assertEquals(false, pasted("https://bgm.tv/subject/12", "https://bgm.tv/subject/12 abc"))
        assertEquals(false, pasted("", "frieren"))
    }

    @Test
    fun `other links are left alone`() {
        assertNull(TouchPhoneDeepLinks.parse("https://bgm.tv/blog/123"))
        assertNull(TouchPhoneDeepLinks.parse("https://bgm.tv/subject/12abc"))
        assertNull(TouchPhoneDeepLinks.parse("see https://bgm.tv/subject/12"))
        assertNull(TouchPhoneDeepLinks.parse("https://example.com/subject/12"))
        assertNull(TouchPhoneDeepLinks.parse("ani://qr-login?requestId=1"))
        assertNull(TouchPhoneDeepLinks.parse("https://bgm.tv/subject/abc"))
    }
}
