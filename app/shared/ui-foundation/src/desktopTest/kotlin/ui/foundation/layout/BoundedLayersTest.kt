/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")
@file:OptIn(InternalComposeUiApi::class)

package me.him188.ani.app.ui.foundation.layout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.scene.ComposeSceneLayer
import androidx.compose.ui.scene.LocalComposeSceneContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

/**
 * iOS 上开着的一层还不知道自己多大时画了一帧, 里面的东西就按不限宽高去量, 能滚的直接抛异常, 整个应用退出.
 * 这里用 [ProvideUnsizedLayers] 让每一层都是那个样子, 看 [ProvideBoundedLayers] 接不接得住.
 */
class BoundedLayersTest {
    /** 前提: 不接的话同样的菜单打开就抛异常. 这条不成立, 下面几条也说明不了什么. */
    @Test
    fun `a menu in a layer without a size throws`() {
        assertFails {
            runAniComposeUiTest {
                setContent { ProvideUnsizedLayers { Menu {} } }
                waitForIdle()
            }
        }
    }

    @Test
    fun `a menu in a layer without a size stays within the window`() = runAniComposeUiTest {
        var size = IntSize.Zero
        var window = IntSize.Zero
        setContent {
            window = LocalWindowInfo.current.containerSize
            ProvideUnsizedLayers { ProvideBoundedLayers { Menu { size = it } } }
        }
        waitForIdle()
        assertWithin(window, size)
    }

    @Test
    fun `a list in a dialog without a size stays within the window`() = runAniComposeUiTest {
        var size = IntSize.Zero
        var window = IntSize.Zero
        setContent {
            window = LocalWindowInfo.current.containerSize
            ProvideUnsizedLayers {
                ProvideBoundedLayers {
                    Dialog({}, DialogProperties(usePlatformDefaultWidth = false)) {
                        LazyColumn(Modifier.fillMaxWidth().onSizeChanged { size = it }) {
                            items(100) { Box(Modifier.height(100.dp)) }
                        }
                    }
                }
            }
        }
        waitForIdle()
        assertWithin(window, size)
    }

    /** 每一层是单独的场景, 开新层的入口在里面重新给过一遍. */
    @Test
    fun `a menu opened from a dialog is bounded too`() = runAniComposeUiTest {
        var size = IntSize.Zero
        var window = IntSize.Zero
        setContent {
            window = LocalWindowInfo.current.containerSize
            ProvideUnsizedLayers { ProvideBoundedLayers { Dialog(onDismissRequest = {}, properties = DialogProperties()) { Menu { size = it } } } }
        }
        waitForIdle()
        assertWithin(window, size)
    }

    /** 页面乘过界面缩放 (iPad), 每一层自己的 density 没乘: 弹窗、弹窗里再开的菜单都按页面的排. */
    @Test
    fun `every layer uses the page density`() = runAniComposeUiTest {
        val page = Density(2.4f)
        var dialog: Density? = null
        var menu: Density? = null
        var expected: Density? = null
        setContent {
            CompositionLocalProvider(LocalPageWindow provides PageWindow(IntSize(750, 2048), page), LocalDensity provides page) {
                ProvideUnsizedLayers {
                    ProvideBoundedLayers {
                        expected = layerDensity()
                        Dialog(onDismissRequest = {}, properties = DialogProperties()) {
                            dialog = LocalDensity.current
                            DropdownMenu(expanded = true, onDismissRequest = {}) { menu = LocalDensity.current }
                        }
                    }
                }
            }
        }
        waitForIdle()
        assertEquals(page, dialog)
        assertEquals(page, menu)
        assertEquals(page, expected)
    }

    /** 前提: 不接的话弹窗里是那一层自己的 density. */
    @Test
    fun `without the hook a layer keeps its own density`() = runAniComposeUiTest {
        var dialog: Density? = null
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(2.4f)) {
                ProvideUnsizedLayers { Dialog(onDismissRequest = {}, properties = DialogProperties()) { dialog = LocalDensity.current } }
            }
        }
        waitForIdle()
        assertEquals(LAYER_DENSITY, dialog)
    }

    /** 上限按页面窗口的像素算, 弹窗铺得满整个窗口. */
    @Test
    fun `the bound is the page window in pixels`() = runAniComposeUiTest {
        var size = IntSize.Zero
        setContent {
            CompositionLocalProvider(LocalPageWindow provides PageWindow(IntSize(750, 2048), Density(2.4f)), LocalDensity provides Density(2.4f)) {
                ProvideUnsizedLayers {
                    ProvideBoundedLayers {
                        Dialog({}, DialogProperties(usePlatformDefaultWidth = false, usePlatformInsets = false)) {
                            Box(Modifier.fillMaxSize().onSizeChanged { size = it })
                        }
                    }
                }
            }
        }
        waitForIdle()
        assertEquals(IntSize(750, 2048), size)
    }

    /** 有尺寸的层原样往里传: 页面窗口记的是别的大小也不改它的. */
    @Test
    fun `a layer that knows its size keeps it`() = runAniComposeUiTest {
        var size = IntSize.Zero
        var window = IntSize.Zero
        setContent {
            window = LocalWindowInfo.current.containerSize
            CompositionLocalProvider(LocalPageWindow provides PageWindow(IntSize(10, 10), Density(1f))) {
                ProvideBoundedLayers {
                    Dialog({}, DialogProperties(usePlatformDefaultWidth = false, usePlatformInsets = false)) {
                        Box(Modifier.fillMaxSize().onSizeChanged { size = it })
                    }
                }
            }
        }
        waitForIdle()
        assertEquals(window, size)
    }

    /** 比窗口高得多的菜单 */
    @Composable
    private fun Menu(onSize: (IntSize) -> Unit) {
        Box {
            DropdownMenu(expanded = true, onDismissRequest = {}, modifier = Modifier.onSizeChanged(onSize)) {
                repeat(100) { DropdownMenuItem({ Text("Item $it") }, onClick = {}) }
            }
        }
    }

    private fun assertWithin(window: IntSize, size: IntSize) {
        assertTrue(window.width > 0 && window.height > 0, "window size unknown: $window")
        assertTrue(size.width in 1..window.width && size.height in 1..window.height, "$size exceeds window $window")
    }
}

private val LAYER_DENSITY = Density(2f)

/** [content] 里开出来的每一层都按不限宽高去量自己的内容、用自己的 density ([LAYER_DENSITY]), 同 iOS 上还没排过版的那一层. */
@Composable
private fun ProvideUnsizedLayers(content: @Composable () -> Unit) {
    val context = checkNotNull(LocalComposeSceneContext.current)
    CompositionLocalProvider(
        LocalComposeSceneContext provides remember(context) { context as? UnsizedLayersContext ?: UnsizedLayersContext(context) },
        content = content,
    )
}

private class UnsizedLayersContext(private val delegate: ComposeSceneContext) : ComposeSceneContext by delegate {
    override fun createLayer(
        density: Density,
        layoutDirection: LayoutDirection,
        focusable: Boolean,
        consumePointerInputOutside: Boolean,
    ): ComposeSceneLayer {
        val layer = delegate.createLayer(density, layoutDirection, focusable, consumePointerInputOutside)
        return object : ComposeSceneLayer by layer {
            override fun setContent(parentCompositionContext: CompositionContext, content: @Composable () -> Unit) =
                layer.setContent(parentCompositionContext) {
                    ProvideUnsizedLayers {
                        Layout({ CompositionLocalProvider(LocalDensity provides LAYER_DENSITY, content = content) }) { measurables, _ ->
                            val placeables = measurables.map { it.measure(Constraints()) }
                            layout(placeables.maxOfOrNull { it.width } ?: 0, placeables.maxOfOrNull { it.height } ?: 0) {
                                placeables.forEach { it.place(0, 0) }
                            }
                        }
                    }
                }
        }
    }
}
