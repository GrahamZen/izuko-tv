/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.collection

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import me.him188.ani.app.ui.foundation.tv.nativeview.TvGridPageExtension
import me.him188.ani.app.ui.foundation.tv.nativeview.useComposeWalls
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGlassTab
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGlassTabStyle
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTabBarExtension
import me.him188.ani.app.ui.foundation.tv.nativeview.rememberTvNativeGlassTabStyle

/** 签的安卓实现 (见 [TvTabWallTabRow]): 原生玻璃标签栏挂在原生网格页上 ([TvNativeTabBarExtension]); 样子跟着主题, 推签时一起给. */
@Composable
internal actual fun rememberTvTabWallTabRow(): TvTabWallTabRow {
    // 手机走 Compose 海报墙 (见 useComposeWalls): 墙上没有原生扩展, 签画成 Compose
    if (useComposeWalls) return rememberComposeTvTabWallTabRow()
    val context = LocalContext.current
    val style = rememberTvNativeGlassTabStyle()
    val row = remember { TvNativeTabWallTabRow(TvNativeTabBarExtension(context, style), style) }
    SideEffect { row.style = style }
    return row
}

private class TvNativeTabWallTabRow(
    private val bar: TvNativeTabBarExtension,
    var style: TvNativeGlassTabStyle,
) : TvTabWallTabRow {
    override val wallExtensions: List<TvGridPageExtension> = listOf(bar)

    override fun setTabs(tabs: List<TvNativeGlassTab>, selected: Int) = bar.setTabs(tabs, selected, style)

    override fun focusTab(index: Int): Boolean = bar.focusTab(index)

    override fun setAnchor(windowX: Int, windowY: Int) = bar.setAnchor(windowX, windowY)

    override var longClickable: Boolean
        get() = bar.longClickable
        set(value) {
            bar.longClickable = value
        }

    override var hideInHero: Boolean = false
        set(value) {
            field = value
            bar.alphaOf = { wall -> 1f - if (value) wall.heroAbove else wall.chromeFade }
        }

    override var callbacks: TvTabWallTabRowCallbacks? = null
        set(value) {
            field = value
            bar.callbacks = value?.let { cb ->
                object : TvNativeTabBarExtension.Callbacks {
                    override fun onMoved(index: Int) = cb.onMoved(index)
                    override fun onClick(index: Int) = cb.onClick(index)
                    override fun onLongClick(index: Int) = cb.onLongClick(index)
                    override fun onDown() = cb.onDown()
                    override fun onExitLeft() = cb.onExitLeft()
                    override fun onFocusChanged(index: Int) = cb.onFocusChanged(index)
                }
            }
        }
}
