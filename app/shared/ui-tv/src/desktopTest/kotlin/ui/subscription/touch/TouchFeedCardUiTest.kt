/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.emptyFlow
import me.him188.ani.app.platform.PhoneCardMenuSource
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.foundation.tv.wall.CardPreviewTarget
import me.him188.ani.app.ui.foundation.tv.wall.TvWallCardSystemMenu
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TouchFeedCardUiTest {
    @Test
    fun `long summary folds and expands in place`() = runAniComposeUiTest {
        setContent { Card(item(summary = LONG_SUMMARY)) }
        onNodeWithText("Collapse").assertDoesNotExist()
        onNodeWithText("Expand").performClick()
        onNodeWithText("Expand").assertDoesNotExist()
        onNodeWithText("Collapse").performClick()
        onNodeWithText("Expand").assertExists()
    }

    @Test
    fun `short summary has no expand link`() = runAniComposeUiTest {
        setContent { Card(item(summary = "One line.")) }
        onNodeWithText("One line.").assertExists()
        onNodeWithText("Expand").assertDoesNotExist()
    }

    @Test
    fun `comments button opens the comments of that episode`() = runAniComposeUiTest {
        var opened = 0
        setContent { Card(item(summary = ""), onOpenComments = { opened++ }) }
        onNodeWithText("Comments").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `comments button shows how many there are`() = runAniComposeUiTest {
        var opened = 0
        setContent { Card(item(summary = "").copy(comments = 301), onOpenComments = { opened++ }) }
        onNodeWithText("Comments").assertDoesNotExist()
        onNodeWithText("301").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `more button asks for the actions sheet`() = runAniComposeUiTest {
        var asked = 0
        setContent { Card(item(summary = ""), onMore = { asked++ }) }
        onNodeWithContentDescription("More").performClick()
        assertEquals(1, asked)
    }

    @Test
    fun `tapping anywhere on the header strip opens the subject but the more button does not`() = runAniComposeUiTest {
        var opened = 0
        var asked = 0
        setContent { Card(item(summary = ""), onMore = { asked++ }, onOpenSubject = { opened++ }) }
        onNodeWithText("Show").performClick()
        assertEquals(1, opened)
        onNodeWithContentDescription("More").performClick()
        assertEquals(1, opened)
        assertEquals(1, asked)
    }

    @Test
    fun `with the system menu the whole header strip takes the long press except the more button`() = runAniComposeUiTest {
        TvWallCardSystemMenu.enabled = true
        try {
            setContent { Card(item(summary = "")) }
            val strip = onNodeWithText("Show").getBoundsInRoot()
            val more = onNodeWithContentDescription("More").getBoundsInRoot()
            val source = menuSource()
            fun has(x: Dp, y: Dp) = with(density) { source.hasCardAt(x.toPx().toDouble(), y.toPx().toDouble()) }
            val middle = (strip.top + strip.bottom) / 2
            // 番名那里、头部上边的空里都认; ⋯ 上不认 (那是菜单按钮)
            assertTrue(has((strip.left + strip.right) / 2, middle))
            assertTrue(has(strip.right - 80.dp, strip.top + 3.dp))
            assertFalse(has((more.left + more.right) / 2, (more.top + more.bottom) / 2))
        } finally {
            TvWallCardSystemMenu.enabled = false
        }
    }

    @Test
    fun `with the system menu the still takes the long press and a tap still plays`() = runAniComposeUiTest {
        TvWallCardSystemMenu.enabled = true
        try {
            var played = 0
            setContent { Card(item(summary = ""), onPlay = { played++ }) }
            val duration = onNodeWithText("24:00").getBoundsInRoot()
            val source = menuSource()
            with(density) { assertTrue(source.hasCardAt(180.dp.toPx().toDouble(), (duration.top - 60.dp).toPx().toDouble())) }
            // 剧照下面的标题上不认
            val title = onNodeWithText("Episode 3 · Name").getBoundsInRoot()
            with(density) { assertFalse(source.hasCardAt(180.dp.toPx().toDouble(), (title.top + 10.dp).toPx().toDouble())) }
            onNodeWithText("24:00", useUnmergedTree = true).performClick()
            assertEquals(1, played)
        } finally {
            TvWallCardSystemMenu.enabled = false
        }
    }

    @Test
    fun `the still preview uses a smaller image and the image actions the original`() {
        val still = "https://image.tmdb.org/t/p/original/a.jpg"
        val shown = feedStillPreview(item(summary = ""), "Episode 3", still, obscured = false)
        assertEquals("Show · Episode 3", shown.title)
        assertEquals("https://image.tmdb.org/t/p/w1280/a.jpg", shown.imageUrl)
        assertEquals(CardPreviewTarget.Episode(1, 10, still), shown.target)
        val hidden = feedStillPreview(item(summary = ""), "Episode 3", still, obscured = true)
        assertEquals(null, hidden.imageUrl)
        assertEquals(CardPreviewTarget.Episode(1, 10, null), hidden.target)
    }

    @Test
    fun `the episode title and the summary share one line pitch`() = runAniComposeUiTest {
        setContent { Card(item(summary = "One line.")) }
        val title = onNodeWithText("Episode 3 · Name").getBoundsInRoot()
        val summary = onNodeWithText("One line.").getBoundsInRoot()
        // 标题与正文的中线相距一个行距 (同 B 站动态的 28)
        val pitch = (summary.top + summary.bottom) / 2 - (title.top + title.bottom) / 2
        assertTrue(pitch in 27.dp..29.dp, "pitch $pitch")
    }

    private fun menuSource(): PhoneCardMenuSource = TvWallCardSystemMenu.source(
        density = 1f,
        labels = { error("not asked here") },
        scope = CoroutineScope(EmptyCoroutineContext),
        subject = { emptyFlow() },
        collectionType = { emptyFlow() },
        canRemove = { false },
        setCollectionType = { _, _ -> },
        play = { _, _ -> false },
        download = {},
        peopleSummary = { null },
        layer = null,
    )

    @Composable
    private fun Card(item: TouchFeedItem, onPlay: () -> Unit = {}, onOpenComments: () -> Unit = {}, onMore: () -> Unit = {}, onOpenSubject: () -> Unit = {}) {
        ProvideCompositionLocalsForPreview {
            TouchFeedCard(
                item = item,
                media = null,
                obscured = false,
                nowMillis = item.airedAtMillis + 3_600_000,
                onPlay = onPlay,
                onMarkWatched = {},
                onOpenComments = onOpenComments,
                onOpenIntro = {},
                onOpenSubject = onOpenSubject,
                onMore = onMore,
                modifier = Modifier.width(360.dp),
            )
        }
    }

    private fun item(summary: String) = TouchFeedItem(
        subjectId = 1,
        subjectTitle = "Show",
        cover = "",
        nsfw = false,
        episodeId = 10,
        sort = "3",
        episodeName = "Name",
        summary = summary,
        airedAtMillis = 1_800_000_000_000,
        final = false,
        durationSeconds = 1440,
    )

    private companion object {
        val LONG_SUMMARY = List(12) { "A long synopsis sentence that keeps going." }.joinToString(" ")
    }
}
