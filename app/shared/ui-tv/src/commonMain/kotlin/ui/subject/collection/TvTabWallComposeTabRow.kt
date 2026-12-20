/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.collection

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.nativeview.TvGridPageExtension
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGlassTab
import me.him188.ani.app.ui.main.rememberTouchPhoneTabRowFollow
import me.him188.ani.app.ui.main.touchPhoneTabFollow
import me.him188.ani.app.ui.main.touchPhoneTabRowScroll

/** [TvTabWallPage] 的签画成 Compose (见 [ComposeTvTabWallTabRow]); 没有原生网格页的地方用 (iOS、电脑版、走 Compose 海报墙的安卓手机). */
@Composable
internal fun rememberComposeTvTabWallTabRow(): TvTabWallTabRow = remember { ComposeTvTabWallTabRow() }

/**
 * Compose 画的签 (玻璃标签栏 [TvCollectionGlassTabBar], 手机上是一颗颗胶囊): 画在页面留的那块空里 ([Content]), 不挂到网格页上 ([wallExtensions] 空).
 * 按键同原生那一排: 左右换签 (聚焦即选中, 交给 [TvTabWallTabRowCallbacks.onMoved]), 第一个签按左出页面, 下键进网格; 触屏上点签就是选中.
 */
internal class ComposeTvTabWallTabRow : TvTabWallTabRow {
    override val wallExtensions: List<TvGridPageExtension> get() = emptyList()

    private var tabs by mutableStateOf<List<TvNativeGlassTab>>(emptyList())
    private var selected by mutableIntStateOf(-1)
    private val requesters = ArrayList<FocusRequester>()

    /** [focusTab] 时签还没排出来: 排出来再给 */
    private var pendingFocus = -1

    override fun setTabs(tabs: List<TvNativeGlassTab>, selected: Int) {
        this.tabs = tabs
        this.selected = selected
    }

    override fun focusTab(index: Int): Boolean {
        val requester = requesters.getOrNull(index)
        if (requester == null) {
            pendingFocus = index
            return true
        }
        return runCatching { requester.requestFocus() }.isSuccess
    }

    override fun setAnchor(windowX: Int, windowY: Int) {}

    override var longClickable: Boolean = false
    override var hideInHero: Boolean = false
    override var callbacks: TvTabWallTabRowCallbacks? = null

    @Composable
    override fun Content(alpha: () -> Float) {
        val touch = LocalTvTouchInputEnabled.current
        val follow = rememberTouchPhoneTabRowFollow()
        val shown = tabs
        while (requesters.size < shown.size) requesters += FocusRequester()
        TvCollectionGlassTabBar(
            // 手机上放不下时左右拖 (标签不挤), 选中的标签换了滚到正中
            Modifier.touchPhoneTabRowScroll(TV_COLLECTION_START_PAD, follow)
                .graphicsLayer { this.alpha = alpha() },
        ) {
            shown.forEachIndexed { index, tab ->
                key(tab.id) {
                    var focused by remember { mutableStateOf(false) }
                    val requester = requesters[index]
                    TvCollectionGlassTab(
                        label = tab.label,
                        selected = index == selected,
                        // 触屏上不画聚焦的样子, 只画选中 (同 TvRailWallTab)
                        focused = focused && !touch,
                        detail = tab.detail,
                        dot = tab.fresh,
                        modifier = Modifier
                            .focusRequester(requester)
                            .onFocusChanged { state ->
                                val was = focused
                                focused = state.isFocused
                                if (state.isFocused) {
                                    callbacks?.onFocusChanged(index)
                                    // 聚焦即选中 (按方向键换过来的)
                                    if (index != selected && !touch) callbacks?.onMoved(index)
                                } else if (was) {
                                    callbacks?.onFocusChanged(-1)
                                }
                            }
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (event.key) {
                                    Key.DirectionDown -> {
                                        callbacks?.onDown()
                                        true
                                    }

                                    Key.DirectionLeft -> if (index == 0) {
                                        callbacks?.onExitLeft()
                                        true
                                    } else {
                                        false
                                    }

                                    // 最后一个签按右不出这一排
                                    Key.DirectionRight -> index == shown.lastIndex
                                    else -> false
                                }
                            }
                            .touchPhoneTabFollow(follow) { index == selected }
                            .combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onLongClick = if (longClickable) ({ callbacks?.onLongClick(index) }) else null,
                                onClick = { callbacks?.onClick(index) },
                            ),
                    )
                }
            }
        }
        if (pendingFocus in shown.indices) {
            val index = pendingFocus
            pendingFocus = -1
            LaunchedEffect(index) { runCatching { requesters[index].requestFocus() } }
        }
    }
}
