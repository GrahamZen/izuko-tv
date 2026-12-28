/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.wall

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.emptyFlow
import me.him188.ani.app.platform.PhoneCardMenuSource
import me.him188.ani.app.ui.foundation.PlacedInWindow
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.foundation.rememberPlacedInWindow
import me.him188.ani.app.ui.foundation.trackPlacement
import me.him188.ani.app.ui.foundation.tv.tvGlassBackground
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.subject.collection.TvCollectionGlassTab
import me.him188.ani.app.ui.subject.collection.TvCollectionGlassTabBar
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 系统的长按菜单认哪张卡: 点按落到谁身上就认谁, 盖在上面的东西不用登记 (见 PlacedInWindow.receivesTouchAt) */
@OptIn(ExperimentalTestApi::class)
class CardMenuTouchUiTest {
    @BeforeTest
    fun setUp() {
        TvWallCardSystemMenu.enabled = true
    }

    @AfterTest
    fun cleanUp() {
        TvWallCardSystemMenu.enabled = false
    }

    @Test
    fun `a card with nothing over it takes the long press`() = overCard({}) {
        assertTrue(hasCard(300.dp, 300.dp))
        assertFalse(hasCard(590.dp, 590.dp))
    }

    @Test
    fun `anything clickable over the card takes the long press instead`() = overCard(
        { Box(Modifier.offset(100.dp, 100.dp).size(200.dp, 60.dp).combinedClickable(onLongClick = {}, onClick = {})) },
    ) {
        assertFalse(hasCard(200.dp, 130.dp))
        assertNull(menuSource().cardAt(200.0 * density.density, 130.0 * density.density))
        assertTrue(hasCard(200.dp, 200.dp))
    }

    @Test
    fun `a floating window with its own gestures takes the long press`() = overCard(
        { Box(Modifier.offset(100.dp, 100.dp).size(200.dp).pointerInput(Unit) { detectTapGestures {} }) },
    ) {
        assertFalse(hasCard(200.dp, 200.dp))
        assertTrue(hasCard(400.dp, 200.dp))
    }

    @Test
    fun `a surface takes the long press between its buttons too`() = overCard(
        { Surface(Modifier.offset(100.dp, 100.dp).size(200.dp)) { Box(Modifier.size(40.dp).clickable {}) } },
    ) {
        assertFalse(hasCard(120.dp, 120.dp))
        assertFalse(hasCard(250.dp, 250.dp))
    }

    @Test
    fun `glass takes the long press between its buttons too`() = overCard(
        { Box(Modifier.offset(100.dp, 100.dp).size(200.dp, 60.dp).tvGlassBackground(CircleShape)) },
    ) {
        assertFalse(hasCard(200.dp, 130.dp))
        assertTrue(hasCard(200.dp, 200.dp))
    }

    @Test
    fun `a layer that only draws lets the long press through like a tap`() = overCard(
        { Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.1f))) },
    ) {
        assertTrue(hasCard(300.dp, 300.dp))
    }

    @Test
    fun `long pressing a tab does not lift the card scrolled under the tab bar`() = overCard(
        {
            TvCollectionGlassTabBar(Modifier.padding(40.dp).height(40.dp)) {
                TvCollectionGlassTab("Watching", selected = true, focused = false)
                TvCollectionGlassTab("Done", selected = false, focused = false)
            }
        },
    ) {
        assertFalse(hasCard(80.dp, 60.dp))
        assertTrue(hasCard(80.dp, 200.dp))
    }

    @Test
    fun `the carousel under the card list takes the long press but a button over it does not`() = runAniComposeUiTest {
        setContent {
            ProvideCompositionLocalsForPreview {
                val list = rememberPlacedInWindow()
                val carousel = rememberPlacedInWindow()
                Box(Modifier.size(600.dp).pointerInput(Unit) { detectTapGestures {} }) {
                    Box(Modifier.size(600.dp, 300.dp).trackPlacement(carousel))
                    Entry(1, cover = carousel, touchArea = list)
                    LazyColumn(Modifier.fillMaxSize().trackPlacement(list)) {
                        item { Box(Modifier.size(600.dp, 300.dp)) }
                        item { Card(2, Modifier.size(200.dp)) }
                    }
                    Box(Modifier.offset(20.dp, 240.dp).size(120.dp, 40.dp).clickable {})
                }
            }
        }
        waitForIdle()
        assertTrue(hasCard(300.dp, 100.dp))
        assertFalse(hasCard(80.dp, 260.dp))
        assertTrue(hasCard(100.dp, 400.dp))
        assertFalse(hasCard(400.dp, 400.dp))
    }

    private fun overCard(above: @Composable BoxScope.() -> Unit, check: ComposeUiTest.() -> Unit) = runAniComposeUiTest {
        setContent {
            ProvideCompositionLocalsForPreview {
                Box(Modifier.size(600.dp)) {
                    Card(1, Modifier.size(580.dp))
                    above()
                }
            }
        }
        waitForIdle()
        check()
    }

    /** 同卡片实际的样子: 点按在外层, 登记的是里面的图 */
    @Composable
    private fun Card(subjectId: Int, modifier: Modifier) {
        val image = rememberPlacedInWindow()
        Entry(subjectId, cover = image, touchArea = image)
        Box(modifier.clickable {}) { Box(Modifier.fillMaxSize().trackPlacement(image)) }
    }

    @Composable
    private fun Entry(subjectId: Int, cover: PlacedInWindow, touchArea: PlacedInWindow) {
        TvWallCardSystemMenuEntry(
            CardPreview(CardPreviewTarget.Subject(subjectId), "", "", null), { cover.bounds }, cornerPx = 0f, onClick = {}, touchArea = touchArea,
        )
    }

    private fun ComposeUiTest.hasCard(x: Dp, y: Dp): Boolean =
        with(density) { menuSource().hasCardAt(x.toPx().toDouble(), y.toPx().toDouble()) }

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
}
