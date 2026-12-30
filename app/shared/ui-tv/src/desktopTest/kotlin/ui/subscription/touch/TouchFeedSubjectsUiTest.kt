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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.emptyFlow
import me.him188.ani.app.platform.PhoneCardMenuSource
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.foundation.tv.wall.TvWallCardSystemMenu
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 订阅动态顶上那一排头像 ([TouchFeedSubjectsSection] / [TouchFeedSubjectRow]) */
class TouchFeedSubjectsUiTest {
    private val subjects = listOf(
        TouchFeedSubject(1, "Alpha", "", nsfw = false, latestAiredMillis = 2L, unwatched = 2),
        TouchFeedSubject(2, "Beta", "", nsfw = false, latestAiredMillis = 1L, unwatched = 0),
    )

    @Test
    fun `tapping an avatar opens that subject and the link opens all subscriptions`() = runAniComposeUiTest {
        var opened: Int? = null
        var all = 0
        setContent {
            ProvideCompositionLocalsForPreview {
                TouchFeedSubjectsSection(subjects, onOpen = { opened = it }, onOpenSubject = {}, onOpenAll = { all++ }, Modifier.width(360.dp))
            }
        }
        onNodeWithText("Beta").performClick()
        assertEquals(2, opened)
        onNodeWithText("All Subscriptions").performClick()
        assertEquals(1, all)
    }

    @Test
    fun `with the system menu the avatar circle takes the long press and a tap still opens the panel`() = runAniComposeUiTest {
        TvWallCardSystemMenu.enabled = true
        try {
            var opened: Int? = null
            setContent {
                ProvideCompositionLocalsForPreview {
                    TouchFeedSubjectRow(subjects, selected = null, onSelect = { opened = it }, onOpenSubject = {}, Modifier.width(360.dp))
                }
            }
            val bounds = onNodeWithText("Beta").getBoundsInRoot()
            val x = with(density) { ((bounds.left + bounds.right) / 2).toPx() }
            // 圆头像在番名上面: 取这一格顶上往下一点
            val y = with(density) { (bounds.top + 20.dp).toPx() }
            // 轻点 (系统没来问要不要出菜单) 当场打开面板
            onNodeWithText("Beta").performClick()
            assertEquals(2, opened)
            val source = menuSource()
            // 按在圆头像上认, 按在下面的番名上不认 (预览从圆头像抬起)
            assertTrue(source.hasCardAt(x.toDouble(), y.toDouble()))
            val nameY = with(density) { (bounds.bottom - 4.dp).toPx() }
            assertFalse(source.hasCardAt(x.toDouble(), nameY.toDouble()))
        } finally {
            TvWallCardSystemMenu.enabled = false
        }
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

    @Test
    fun `only subjects with unwatched episodes carry the dot`() = runAniComposeUiTest {
        setContent {
            ProvideCompositionLocalsForPreview {
                TouchFeedSubjectRow(subjects, selected = null, onSelect = {}, onOpenSubject = {}, Modifier.width(360.dp))
            }
        }
        onNodeWithContentDescription("2 unwatched").assertExists()
        onNodeWithContentDescription("0 unwatched").assertDoesNotExist()
    }

    @Test
    fun `the subject shown in the panel is selected in the row`() = runAniComposeUiTest {
        setContent {
            ProvideCompositionLocalsForPreview {
                TouchFeedSubjectRow(subjects, selected = 2, onSelect = {}, onOpenSubject = {}, Modifier.width(360.dp), notch = Color.White)
            }
        }
        onNodeWithText("Beta").assertIsSelected()
        onNodeWithText("Alpha").assertIsNotSelected()
    }
}
