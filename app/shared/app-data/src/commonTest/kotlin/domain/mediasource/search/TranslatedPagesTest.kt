/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.search

import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaFetchNameHints
import me.him188.ani.datasources.api.source.MediaFetchRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 只有原名的一部在只给中文译名的站点上的页 ([TranslatedPages]): 先开一页, 按页面标题再认.
 * 例子是 Bangumi 90783 (只有日文名), 站点的搜索结果叫「椎葉小姐的另一面。」, 条目页标题带原名.
 */
class TranslatedPagesTest {
    private fun request(names: List<String>, otherNames: List<String> = emptyList()) = MediaFetchRequest(
        subjectId = "90783",
        episodeId = "1",
        subjectNames = names,
        episodeSort = EpisodeSort(1),
        episodeName = "",
        nameHints = MediaFetchNameHints(ownNames = names, otherWorkNames = otherNames),
    )

    private val shiiba = SubjectSearchPlan.of(request(listOf("椎葉さんのウラの顔 with イモートリップ")))
    private val pageTitle = "椎葉さんのウラの顔。 with イモートリップ [原作：柚木N’] [中文字幕] - H動漫/裏番/線上看 - 站名"

    @Test
    fun `chinese titles have han characters and no kana`() {
        assertTrue(TranslatedPages.isChineseTitle("椎葉小姐的另一面。"))
        assertFalse(TranslatedPages.isChineseTitle("椎葉さんのウラの顔"))
        assertFalse(TranslatedPages.isChineseTitle("Cream Pie Extra Whip"))
    }

    @Test
    fun `a subject without a chinese name opens the first chinese page to check its title`() {
        val pages = listOf("椎葉小姐的另一面。", "另一部作品")
        assertEquals(emptyList(), shiiba.pagesToOpen(pages, preferShorterName = true) { it })
        assertEquals(listOf("椎葉小姐的另一面。"), shiiba.pagesToOpen(pages, preferShorterName = true, openTranslated = true) { it })
    }

    @Test
    fun `pages that already name the subject come first and the translated page last`() {
        val pages = listOf("椎葉小姐的另一面。", "椎葉さんのウラの顔 with イモートリップ")
        assertEquals(
            listOf("椎葉さんのウラの顔 with イモートリップ", "椎葉小姐的另一面。"),
            shiiba.pagesToOpen(pages, preferShorterName = true, openTranslated = true) { it },
        )
    }

    @Test
    fun `a subject with a chinese name opens no translated page`() {
        val spyFamily = SubjectSearchPlan.of(request(listOf("间谍过家家", "SPY×FAMILY")))
        assertEquals(emptyList(), spyFamily.pagesToOpen(listOf("间谍家家酒"), preferShorterName = true, openTranslated = true) { it })
    }

    @Test
    fun `japanese page names are judged by name as before`() {
        assertEquals(emptyList(), shiiba.pagesToOpen(listOf("椎葉さんの別の話"), preferShorterName = true, openTranslated = true) { it })
    }

    @Test
    fun `a page named after another work of the series stays closed`() {
        val plan = SubjectSearchPlan.of(request(listOf("椎葉さんのウラの顔 with イモートリップ"), otherNames = listOf("椎叶小姐 第二季")))
        assertEquals(emptyList(), plan.pagesToOpen(listOf("椎叶小姐 第二季"), preferShorterName = true, openTranslated = true) { it })
    }

    @Test
    fun `a page whose title names the subject is used under the name of the subject`() {
        assertEquals(
            "椎葉さんのウラの顔 with イモートリップ",
            shiiba.nameAfterPageTitles("椎葉小姐的另一面。", "https://example.com/1", listOf(pageTitle)),
        )
    }

    @Test
    fun `a page whose title names something else is not used`() {
        assertNull(shiiba.nameAfterPageTitles("椎葉小姐的另一面。", "https://example.com/1", listOf("另一部作品 - 站名")))
        assertNull(shiiba.nameAfterPageTitles("椎葉小姐的另一面。", "https://example.com/never-opened"))
    }

    @Test
    fun `the remembered title of a page is used when the page comes from memory`() {
        TranslatedPages.remember("https://example.com/remembered", listOf(pageTitle))
        assertEquals("椎葉さんのウラの顔 with イモートリップ", shiiba.nameAfterPageTitles("椎葉小姐的另一面。", "https://example.com/remembered"))
    }

    @Test
    fun `pages opened by their name keep their name`() {
        assertEquals(
            "椎葉さんのウラの顔 with イモートリップ",
            shiiba.nameAfterPageTitles("椎葉さんのウラの顔 with イモートリップ", "https://example.com/2", emptyList()),
        )
    }

    @Test
    fun `titles are read from the head of the html`() {
        val html = """
            <!DOCTYPE html><html><head><meta charset="utf-8"><title>A &amp; B - 站名</title>
            <meta property="og:title" content="A &amp; B"></head><body><div>正文</div></body></html>
        """.trimIndent()
        assertEquals(listOf("A & B - 站名", "A & B"), TranslatedPages.titlesOfHtml(html))
        assertEquals(emptyList(), TranslatedPages.titlesOfHtml("""{"title":"json"}"""))
    }
}
