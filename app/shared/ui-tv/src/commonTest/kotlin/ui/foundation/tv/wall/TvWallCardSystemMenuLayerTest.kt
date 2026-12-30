/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.wall

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.emptyFlow
import me.him188.ani.app.platform.PhoneCardMenuSource
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TvWallCardSystemMenuLayerTest {
    private val page = TvWallCardSystemMenu.newKey()
    private val dialog = TvWallCardSystemMenu.newKey()

    @AfterTest
    fun cleanUp() {
        TvWallCardSystemMenu.remove(page)
        TvWallCardSystemMenu.remove(dialog)
    }

    @Test
    fun `a long press only finds the cards of its own layer`() {
        put(page, layer = null, Rect(0f, 0f, 100f, 100f))
        put(dialog, layer = DIALOG, Rect(50f, 50f, 200f, 200f))
        val onPage = source(layer = null)
        val onDialog = source(layer = DIALOG)
        assertTrue(onPage.hasCardAt(10.0, 10.0))
        assertFalse(onDialog.hasCardAt(10.0, 10.0))
        assertTrue(onDialog.hasCardAt(150.0, 150.0))
        assertFalse(onPage.hasCardAt(150.0, 150.0))
    }


    @Test
    fun `a row is long pressed anywhere except on its more button`() {
        val preview = CardPreview(CardPreviewTarget.Subject(1), "", "", null)
        // 一行: 封面在左边, 长按认整行; 右边一颗「⋯」登记成菜单按钮
        TvWallCardSystemMenu.put(
            page,
            TvWallCardSystemMenu.Entry(preview, { Rect(0f, 0f, 40f, 40f) }, 0f, mutableStateOf(true), null, { true }, hitArea = { Rect(0f, 0f, 300f, 60f) }) {},
        )
        TvWallCardSystemMenu.put(
            dialog,
            TvWallCardSystemMenu.Entry(preview, { Rect(250f, 10f, 290f, 50f) }, 0f, mutableStateOf(true), null, { true }, menuButton = true) {},
        )
        val onPage = source(layer = null)
        assertTrue(onPage.hasCardAt(20.0, 20.0))
        assertTrue(onPage.hasCardAt(150.0, 30.0))
        assertFalse(onPage.hasCardAt(270.0, 30.0))
        assertFalse(onPage.hasCardAt(150.0, 100.0))
    }
    private fun put(key: String, layer: Any?, cover: Rect) {
        val preview = CardPreview(CardPreviewTarget.Subject(1), "", "", null)
        TvWallCardSystemMenu.put(key, TvWallCardSystemMenu.Entry(preview, { cover }, 0f, mutableStateOf(true), layer, { true }) {})
    }

    private fun source(layer: Any?): PhoneCardMenuSource = TvWallCardSystemMenu.source(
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
        layer = layer,
    )

    private companion object {
        private const val DIALOG = "dialog"
    }
}
