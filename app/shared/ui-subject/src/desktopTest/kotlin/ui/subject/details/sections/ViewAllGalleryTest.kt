/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.sections

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.AniUiBehavior
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.TvFocusRing
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.subject.person.PeopleRowItem
import me.him188.ani.app.ui.subject.person.PosterRowItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 「查看全部」弹窗的外壳 ([ViewAllPanelDialog]) 与 Compose 版人物画廊 ([ComposeViewAllGalleries], 没有原生实现的平台用).
 */
class ViewAllGalleryTest {
    @Test
    fun `panel header shows title count and subtitle`() = runAniComposeUiTest {
        setContent {
            ProvideCompositionLocalsForPreview {
                ViewAllPanelDialog("Characters", onDismissRequest = {}, count = 34, subtitle = "Some show") {}
            }
        }
        onNodeWithText("Characters").assertExists()
        onNodeWithText("34").assertExists()
        onNodeWithText("Some show").assertExists()
        // 关闭钮只在触屏上有
        onNodeWithTag(VIEW_ALL_CLOSE_BUTTON_TAG).assertDoesNotExist()
    }

    @Test
    fun `touch input shows a close button that dismisses`() = runAniComposeUiTest {
        var dismissed = false
        setContent {
            ProvideCompositionLocalsForPreview {
                CompositionLocalProvider(LocalTvTouchInputEnabled provides true) {
                    ViewAllPanelDialog("Staff", onDismissRequest = { dismissed = true }) {}
                }
            }
        }
        onNodeWithTag(VIEW_ALL_CLOSE_BUTTON_TAG).performClick()
        runOnIdle { assertTrue(dismissed) }
    }

    @Test
    fun `compose people gallery shows the badge and reports clicks`() = runAniComposeUiTest {
        var clicked = -1
        setContent {
            ProvideCompositionLocalsForPreview {
                Column {
                    ComposeViewAllGalleries.PeopleGallery(
                        items = listOf(
                            PeopleRowItem(null, "Alice", "CV Bob", badge = "Lead"),
                            PeopleRowItem(null, "Carol", ""),
                        ),
                        onClick = { clicked = it },
                        onLongPress = null,
                        onBind = {},
                        initialFocus = Modifier,
                        modifier = Modifier,
                    )
                }
            }
        }
        onNodeWithText("Lead").assertExists()
        onNodeWithText("CV Bob").assertExists()
        onNodeWithText("Carol").performClick()
        runOnIdle { assertEquals(1, clicked) }
    }

    @Test
    fun `tablet poster gallery lifts the tapped poster instead of drawing a ring`() = runAniComposeUiTest {
        var clicked = -1
        setContent { PosterGallery(touch = true, onClick = { clicked = it }) }
        val before = onNodeWithText("Show A", useUnmergedTree = true).getBoundsInRoot()
        // 平板上点一下: 先把焦点拿过来 (海报抬起、番名往下让开), 再照常点击
        onNodeWithText("Show A").performClick()
        runOnIdle { assertEquals(0, clicked) }
        val after = onNodeWithText("Show A", useUnmergedTree = true).getBoundsInRoot()
        assertTrue(after.top > before.top, "title should move down below the lifted poster: $before -> $after")
        // 没聚焦的那张不动
        onNodeWithText("Show B").assertExists()
    }

    @Test
    fun `poster titles keep the ring inset only when the ring is drawn`() = runAniComposeUiTest {
        var touch by mutableStateOf(false)
        setContent { PosterGallery(touch = touch, onClick = {}) }
        val tvLeft = onNodeWithText("Show A", useUnmergedTree = true).getBoundsInRoot().left
        touch = true
        waitForIdle()
        val tabletLeft = onNodeWithText("Show A", useUnmergedTree = true).getBoundsInRoot().left
        // 遥控器上字避让描边 (TvFocusRing.TextInset), 平板上不画描边, 字贴着海报左边
        assertEquals(TvFocusRing.TextInset.value, (tvLeft - tabletLeft).value, 0.5f)
    }

    @Composable
    private fun PosterGallery(touch: Boolean, onClick: (Int) -> Unit) {
        ProvideCompositionLocalsForPreview {
            CompositionLocalProvider(
                LocalAniUiBehavior provides AniUiBehavior(focusDrivenNavigation = true),
                LocalTvTouchInputEnabled provides touch,
            ) {
                Column(Modifier.width(900.dp)) {
                    ComposeViewAllGalleries.PosterGallery(
                        items = listOf(PosterRowItem(null, "Show A", "Script"), PosterRowItem(null, "Show B", "Music")),
                        onClick = onClick,
                        onBind = {},
                        initialFocus = Modifier,
                        modifier = Modifier,
                    )
                }
            }
        }
    }
}
