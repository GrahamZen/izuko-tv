/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** iPad 订阅页的两栏 ([TouchSubscriptionsPadColumns]) */
class TouchSubscriptionsPadUiTest {
    private val alpha = TouchFeedSubject(1, "Alpha", "", nsfw = false, latestAiredMillis = 2L, unwatched = 2)
    private val beta = TouchFeedSubject(2, "Beta", "", nsfw = false, latestAiredMillis = 1L, unwatched = 0)
    private val gamma = TouchFeedSubject(3, "Gamma", "", nsfw = false, latestAiredMillis = null, unwatched = 0)

    private fun item(subjectId: Int, episodeId: Int, sort: String) = TouchFeedItem(
        subjectId, "Show $subjectId", "", nsfw = false, episodeId, sort, "Name", "", airedAtMillis = episodeId.toLong(), final = false, durationSeconds = null,
    )

    private fun line(subject: TouchFeedSubject, finished: Boolean) = TouchSubscriptionLine(
        subject.subjectId, subject.title, "", nsfw = false, next = null, finished = finished, mainCount = 12, watched = emptySet(), playEpisodeId = null,
    )

    private val full = TouchSubscriptionsState(
        subscribed = listOf(1, 2, 3),
        lines = listOf(line(alpha, finished = false), line(beta, finished = true), line(gamma, finished = false)),
        feed = listOf(item(1, 12, "2"), item(1, 11, "1")),
        subjects = listOf(alpha, beta, gamma),
        infos = emptyMap(),
    )

    @Composable
    private fun Page(state: TouchSubscriptionsState = full, onOpenSubject: (Int) -> Unit = {}, onOpenAll: () -> Unit = {}) {
        ProvideCompositionLocalsForPreview {
            Box(Modifier.size(900.dp, 700.dp)) {
                TouchSubscriptionsPadColumns(
                    state = state,
                    now = 100L,
                    notificationsOff = false,
                    columns = padFeedColumns(900.dp)!!,
                    card = { item, modifier -> Text("card ${item.episodeId}", modifier.height(120.dp)) },
                    onOpenSubject = onOpenSubject,
                    onOpenAll = onOpenAll,
                    contentBottom = 0.dp,
                )
            }
        }
    }

    @Test
    fun `the top row tells how many and opens all subscriptions`() = runAniComposeUiTest {
        var all = 0
        setContent { Page(onOpenAll = { all++ }) }
        onNodeWithText("Subscribed to 3, 2 airing").assertExists()
        onNodeWithText("All Subscriptions").performClick()
        assertEquals(1, all)
    }

    @Test
    fun `everything is selected first and the feed sits right of the subjects`() = runAniComposeUiTest {
        setContent { Page() }
        onNodeWithText("All Updates").assertIsSelected()
        val row = onNodeWithText("Alpha").getBoundsInRoot()
        val card = onNodeWithText("card 12").getBoundsInRoot()
        assertTrue(card.left >= row.right)
        onNodeWithText("card 11").assertExists()
    }

    @Test
    fun `choosing a subject keeps only its episodes and offers its page`() = runAniComposeUiTest {
        var opened: Int? = null
        setContent { Page(onOpenSubject = { opened = it }) }
        // 有卡片时点顶上那条番名进作品, 不另给按钮 (左栏那一行也写着番名, 顶上那条在右)
        onNodeWithText("Alpha").performClick()
        onNode(hasText("Go to Title")).assertDoesNotExist()
        onAllNodesWithText("Alpha").onLast().performClick()
        assertEquals(1, opened)
        onNodeWithText("Beta").performClick()
        onNodeWithText("card 12").assertDoesNotExist()
        onNodeWithText("You’ve watched every aired episode").assertExists()
        onNode(hasText("Go to Title") and hasClickAction()).performClick()
        assertEquals(2, opened)
        // 还没开播的不说「都看完了」
        onNodeWithText("Gamma").performClick()
        onNodeWithText("You’ve watched every aired episode").assertDoesNotExist()
        onNodeWithText("All Updates").performClick()
        onNodeWithText("card 12").assertExists()
    }

    @Test
    fun `unsubscribing the chosen subject goes back to everything`() = runAniComposeUiTest {
        var state by mutableStateOf(full)
        setContent { Page(state) }
        onNodeWithText("Beta").performClick()
        onNodeWithText("card 12").assertDoesNotExist()
        state = full.copy(subscribed = listOf(1, 3), subjects = listOf(alpha, gamma))
        waitForIdle()
        onNodeWithText("All Updates").assertIsSelected()
        onNodeWithText("card 12").assertExists()
    }
}
