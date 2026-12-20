/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.wall

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.emptyFlow
import me.him188.ani.app.platform.PhoneCardMenuSource
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.subject.collection.TvCollectionGlassTab
import me.him188.ani.app.ui.subject.collection.TvCollectionGlassTabBar
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 海报卡从顶栏底下滚过时, 长按顶栏不抬起底下的卡 (见 [cardMenuOccluder]) */
@OptIn(ExperimentalTestApi::class)
class CardMenuOccluderUiTest {
    private val card = TvWallCardSystemMenu.newKey()

    @AfterTest
    fun cleanUp() {
        TvWallCardSystemMenu.remove(card)
        TvWallCardSystemMenu.enabled = false
    }

    @Test
    fun `long pressing a tab does not lift the card scrolled under the tab bar`() = runAniComposeUiTest {
        TvWallCardSystemMenu.enabled = true
        TvWallCardSystemMenu.put(
            card,
            TvWallCardSystemMenu.Entry(
                CardPreview(CardPreviewTarget.Subject(1), "", "", null), { Rect(0f, 0f, 2000f, 2000f) }, 0f, mutableStateOf(true), null,
            ) {},
        )
        setContent {
            ProvideCompositionLocalsForPreview {
                Box(Modifier.size(600.dp)) {
                    TvCollectionGlassTabBar(Modifier.padding(40.dp).height(40.dp)) {
                        TvCollectionGlassTab("Watching", selected = true, focused = false)
                        TvCollectionGlassTab("Done", selected = false, focused = false)
                    }
                }
            }
        }
        waitForIdle()
        val source = menuSource()
        val tab = onNodeWithText("Done").getBoundsInRoot()
        val onTab = with(density) { Offset(((tab.left + tab.right) / 2).toPx(), ((tab.top + tab.bottom) / 2).toPx()) }
        val below = with(density) { Offset(onTab.x, (tab.bottom + 100.dp).toPx()) }
        assertFalse(source.hasCardAt(onTab.x.toDouble(), onTab.y.toDouble()))
        assertTrue(source.hasCardAt(below.x.toDouble(), below.y.toDouble()))
    }

    private fun menuSource(): PhoneCardMenuSource = TvWallCardSystemMenu.source(
        density = 1f,
        labels = { error("not asked here") },
        scope = CoroutineScope(EmptyCoroutineContext),
        subject = { null },
        collectionType = { emptyFlow() },
        canRemove = { false },
        setCollectionType = { _, _ -> },
        play = { _, _ -> false },
        download = {},
        peopleSummary = { null },
        layer = null,
    )
}
