/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.wall

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground

/**
 * Compose 画的、接得住拖起来的海报卡的地方 (长按海报卡拖动, 见 [TvWallCardSystemMenu]): 在上面松手 = 在后台播这一部
 * (PhoneCardMenuSource.dropOnAccessory)。iPad 的侧边栏、Compose 画的常驻条 (iPad 窄窗口里的手机布局、iOS 26 以前的 iPhone) 都用它:
 * 各处调 [rememberCardDropTarget] 登记自己那一块, 卡片悬在上面时拿到提示语自己画。
 * 平台那边 (iOS 挂在整个 Compose 视图上的那一个接收器, 见 ContentView.swift 的 ComposeCardDropTarget) 每挪一下按位置来问 ([dropPointAt]),
 * 悬着的时候报回来 ([hover]); iOS 26 起 iPhone 系统画的常驻条是原生的, 不经这里。坐标都是窗口里的像素。
 */
internal object CardDropTargets {
    /**
     * 登记着的一块: 接得住的范围 [area] (由这块在窗口里的框 [bounds] 与此刻悬没悬着 [hovering] 算, 见 [rememberCardDropTarget]),
     * 松手后卡片缩到哪 ([anchorOf]), 所在页在不在前台 [foreground]。
     */
    internal class Zone(var foreground: State<Boolean>) {
        var bounds: Rect = Rect.Zero
        var hovering: Boolean = false
        var areaOf: (bounds: Rect, hovering: Boolean) -> Rect = { bounds, _ -> bounds }
        var anchorOf: (area: Rect, finger: Offset) -> Offset = { area, _ -> area.center }
        val area: Rect get() = areaOf(bounds, hovering)
    }

    private val zones = mutableListOf<Zone>()

    fun add(zone: Zone) {
        zones += zone
    }

    fun remove(zone: Zone) {
        zones -= zone
    }

    /** [point] 落在哪块前台的落点上: 后登记的盖在先登记的上面。被盖住的页上的还在组合里、框停在原处, 不认。 */
    private fun zoneAt(point: Offset): Zone? = zones.lastOrNull { it.foreground.value && it.area.contains(point) }

    /** 卡片在 [point] 松手的话缩到哪 (那一块的 [Zone.anchorOf]); 不在任何落点上 null */
    fun dropPointAt(point: Offset): Offset? = zoneAt(point)?.let { it.anchorOf(it.area, point) }

    /** 拖着卡片悬在某一块上: 那块上写的提示 [hint] (「松手在后台播放「番名」」), 手指在窗口里的位置 [finger] */
    class Hover(val hint: String, val finger: Offset)

    /** 此刻悬着的那一下; 没有为 null (离开了、松手了或作罢了) */
    var hover: Hover? by mutableStateOf(null)
}

/** 一块落点: 量位置并登记的 [modifier] (挂在这一块上), 卡片此刻悬在这块上时的提示 [hint] (不在为 null)。 */
internal class CardDropTarget(val modifier: Modifier, val hint: String?)

/**
 * 把挂着 [CardDropTarget.modifier] 的那一块登记成落点 (见 [CardDropTargets]), 离开组合时撤掉。
 * [area]: 接得住的范围, 默认就是这一块的框; 可以按悬没悬着放大 (悬上去之后范围大一点, 手指在边上不会来回进出)。
 * [anchor]: 松手后卡片缩到哪, 默认这块的正中。
 */
@Composable
internal fun rememberCardDropTarget(
    area: (bounds: Rect, hovering: Boolean) -> Rect = { bounds, _ -> bounds },
    anchor: (area: Rect, finger: Offset) -> Offset = { area, _ -> area.center },
): CardDropTarget {
    val foreground = LocalPageIsForeground.current
    val zone = remember { CardDropTargets.Zone(foreground) }
    DisposableEffect(zone) {
        CardDropTargets.add(zone)
        onDispose { CardDropTargets.remove(zone) }
    }
    val currentArea by rememberUpdatedState(area)
    val currentAnchor by rememberUpdatedState(anchor)
    val hover = CardDropTargets.hover
    val hovering = hover != null && foreground.value && zone.area.contains(hover.finger)
    SideEffect {
        zone.foreground = foreground
        zone.hovering = hovering
        zone.areaOf = { bounds, hovering -> currentArea(bounds, hovering) }
        zone.anchorOf = { area, finger -> currentAnchor(area, finger) }
    }
    val modifier = remember(zone) { Modifier.onGloballyPositioned { zone.bounds = it.boundsInWindow() } }
    return CardDropTarget(modifier, hover?.hint?.takeIf { hovering })
}
