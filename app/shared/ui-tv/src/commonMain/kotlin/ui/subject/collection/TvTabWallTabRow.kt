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
import me.him188.ani.app.ui.foundation.tv.nativeview.TvGridPageExtension
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGlassTab

/**
 * [TvTabWallPage] 顶上的那一排签: 安卓上是挂在原生网格页上的玻璃标签栏 (TvNativeTabBarExtension), 签与网格之间的焦点都在原生里走
 * (首行按上回签、签上按下进网格). 页面只经这个接口用它, 按平台选实现只在 [rememberTvTabWallTabRow] 一处.
 */
internal interface TvTabWallTabRow {
    /** 挂到网格页上的部分 (给 TvNativeGridPageHost 的 extensions). */
    val wallExtensions: List<TvGridPageExtension>

    /** 签的字与小字 (数量)、选着第 [selected] 个. */
    fun setTabs(tabs: List<TvNativeGlassTab>, selected: Int)

    /** 焦点给第 [index] 个签 (签还没排出来时记下, 排好再给). */
    fun focusTab(index: Int): Boolean

    /** 签那一排在窗口里的位置: 页面在 Compose 里留一块同高的空, 报它的窗口坐标. */
    fun setAnchor(windowX: Int, windowY: Int)

    /** 长按签有用 (去排序窗口). */
    var longClickable: Boolean

    /** hero 态里跟着卡片墙一起淡没 (订阅页); 否则只在点开进详情页时跟着淡. */
    var hideInHero: Boolean

    /** 签上的按键交给页面 (见 [TvTabWallTabRowCallbacks]). */
    var callbacks: TvTabWallTabRowCallbacks?

    /** 页面留给签的那块空里画的东西 ([alpha] = 此刻的不透明度, 跟着卡片墙淡); 签画在网格页上的 (安卓原生) 什么都不画. */
    @Composable
    fun Content(alpha: () -> Float) {}
}

/** 签上的按键: 左右移到第几个 ([onMoved]), 确定 ([onClick]), 长按 ([onLongClick]), 下键 ([onDown]), 第一个签按左 ([onExitLeft]), 焦点到了哪个签 ([onFocusChanged], -1 = 不在签上). */
internal interface TvTabWallTabRowCallbacks {
    fun onMoved(index: Int)
    fun onClick(index: Int)
    fun onLongClick(index: Int)
    fun onDown()
    fun onExitLeft()
    fun onFocusChanged(index: Int)
}

/** [TvTabWallPage] 的签 (见 [TvTabWallTabRow]). */
@Composable
internal expect fun rememberTvTabWallTabRow(): TvTabWallTabRow
