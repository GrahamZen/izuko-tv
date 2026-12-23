/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

// 原生弹窗内容里按键往哪走、落点落到哪: 纯函数 (视图拿结果去给焦点), 宿主测试直接测.

/** 方向键 */
internal enum class TvNativeDirection { UP, DOWN, LEFT, RIGHT }

/** 列表框里的四块: 标题行右边那一排控件、签上面的几行、签、列表 */
internal enum class TvNativeListZone { HEADER, PINNED, TABS, LIST }

/** 按一下方向键焦点去哪 (下标都是那一块里能聚焦的第几个) */
internal sealed interface TvNativeListMove {
    /** 列表里第 [index] 项 (一行几颗胶囊: 从列表里来的落横着离原来最近的那颗, 从别处来的落选中着的那颗) */
    data class Item(val index: Int) : TvNativeListMove

    /** 列表里第 [index] 项 (一行几颗胶囊) 的第 [cell] 颗 */
    data class Cell(val index: Int, val cell: Int) : TvNativeListMove
    data class Pinned(val index: Int) : TvNativeListMove
    data class Tab(val index: Int) : TvNativeListMove
    data class Control(val index: Int) : TvNativeListMove
    data object Stay : TvNativeListMove
}

/**
 * 一行一项的列表框 ([TvNativeListNav.CHOOSE], 版本列表) 里, 焦点在 [zone] 的第 [index] 个 (列表里一行几颗胶囊时是那一行的第 [cell] 颗,
 * 那一行共 [cells] 颗) 时按 [direction] 去哪. [held] = 按住的连发 (不是新按下); [items] = 列表里能聚焦的项有几个 (节标题、一句话不算),
 * [pinned] = 签上面有几行, [tabs] = 签有几个 (0 = 没有签), [selectedTab] = 选着的签, [controls] = 标题行右边能聚焦的控件有几个.
 * - 列表: 上下只在能聚焦的项里走, 到头停住 (到一行几颗胶囊的落横着最近的那颗); 按住的连发只在列表里走. 第一项新按上到选着的签,
 *   没有签时到签上面的最后一行, 再没有到标题行的第一颗控件. 一行几颗胶囊里左右在胶囊间走; 到了头 (一行一项的就是本身) 左右 (新按下)
 *   到选着的签左右相邻的那个签 (停一下列表就换成它, 见 [TvNativeSelectOnFocus]); 到头、没有签时不动.
 * - 签上面的几行: 上下在几行里走; 第一行新按上到标题行的第一颗控件, 最后一行新按下到选着的签 (没有签到列表第一项); 左右不动.
 * - 签: 左右在签里走、到头不动 (按住也走); 新按下回列表第一项, 新按上到签上面的最后一行 (没有到标题行的第一颗控件).
 * - 标题行: 左右在几颗控件里走、到头不动; 新按下到签上面的第一行, 没有到选着的签, 再没有到列表第一项; 按上不动.
 * 跨块的 (列表 ↔ 签 ↔ 签上面 ↔ 标题行) 都要新按下: 按住时停在那一块的边上.
 */
internal fun tvNativeChooseMove(
    zone: TvNativeListZone,
    index: Int,
    direction: TvNativeDirection,
    held: Boolean,
    items: Int,
    tabs: Int,
    selectedTab: Int,
    controls: Int,
    pinned: Int = 0,
    cell: Int = 0,
    cells: Int = 1,
): TvNativeListMove {
    val selected = if (tabs > 0) selectedTab.coerceIn(0, tabs - 1) else -1
    val headerEntry = if (controls > 0) TvNativeListMove.Control(0) else TvNativeListMove.Stay
    val aboveTabs = if (pinned > 0) TvNativeListMove.Pinned(pinned - 1) else headerEntry

    /** 从标题行往下落哪 */
    fun downFromTop(): TvNativeListMove = when {
        pinned > 0 -> TvNativeListMove.Pinned(0)
        tabs > 0 -> TvNativeListMove.Tab(selected)
        items > 0 -> TvNativeListMove.Item(0)
        else -> TvNativeListMove.Stay
    }
    return when (zone) {
        TvNativeListZone.LIST -> when (direction) {
            TvNativeDirection.UP -> when {
                index > 0 -> TvNativeListMove.Item(index - 1)
                index < 0 || held -> TvNativeListMove.Stay
                tabs > 0 -> TvNativeListMove.Tab(selected)
                else -> aboveTabs
            }

            TvNativeDirection.DOWN -> if (index in 0 until items - 1) TvNativeListMove.Item(index + 1) else TvNativeListMove.Stay
            TvNativeDirection.LEFT, TvNativeDirection.RIGHT -> {
                val step = if (direction == TvNativeDirection.LEFT) -1 else 1
                val nextCell = cell + step
                val next = selected + step
                when {
                    index >= 0 && nextCell in 0 until cells -> TvNativeListMove.Cell(index, nextCell)
                    held || tabs <= 0 || next !in 0 until tabs -> TvNativeListMove.Stay
                    else -> TvNativeListMove.Tab(next)
                }
            }
        }

        TvNativeListZone.PINNED -> when (direction) {
            TvNativeDirection.UP -> when {
                index > 0 -> TvNativeListMove.Pinned(index - 1)
                held -> TvNativeListMove.Stay
                else -> headerEntry
            }

            TvNativeDirection.DOWN -> when {
                index in 0 until pinned - 1 -> TvNativeListMove.Pinned(index + 1)
                held -> TvNativeListMove.Stay
                tabs > 0 -> TvNativeListMove.Tab(selected)
                items > 0 -> TvNativeListMove.Item(0)
                else -> TvNativeListMove.Stay
            }

            TvNativeDirection.LEFT, TvNativeDirection.RIGHT -> TvNativeListMove.Stay
        }

        TvNativeListZone.TABS -> when (direction) {
            TvNativeDirection.LEFT -> if (index > 0) TvNativeListMove.Tab(index - 1) else TvNativeListMove.Stay
            TvNativeDirection.RIGHT -> if (index in 0 until tabs - 1) TvNativeListMove.Tab(index + 1) else TvNativeListMove.Stay
            TvNativeDirection.UP -> if (!held) aboveTabs else TvNativeListMove.Stay
            TvNativeDirection.DOWN -> if (!held && items > 0) TvNativeListMove.Item(0) else TvNativeListMove.Stay
        }

        TvNativeListZone.HEADER -> when (direction) {
            TvNativeDirection.LEFT -> if (index > 0) TvNativeListMove.Control(index - 1) else TvNativeListMove.Stay
            TvNativeDirection.RIGHT -> if (index in 0 until controls - 1) TvNativeListMove.Control(index + 1) else TvNativeListMove.Stay
            TvNativeDirection.UP -> TvNativeListMove.Stay
            TvNativeDirection.DOWN -> if (held) TvNativeListMove.Stay else downFromTop()
        }
    }
}

/** 落点此刻落到哪 ([id], 没有能落的为 null), 落完还要不要挂着等要落的那一项来 ([waiting]) */
internal data class TvNativeLandingPick(val id: String?, val waiting: Boolean)

/**
 * 落点此刻落到哪: 要落的 [target] (宿主给的那一项; 没给时是列表里第一个能聚焦的, 列表还空着为 null) 有就落它、不再等; 没有时落 [fallback] 里
 * 第一个有的, 挂着等它来. [present] 判一个 id 现在有没有 (列表里有这一项、有这个签、有这颗控件).
 */
internal fun tvNativeLandingPick(target: String?, fallback: List<String>, present: (String) -> Boolean): TvNativeLandingPick {
    if (target != null && present(target)) return TvNativeLandingPick(target, waiting = false)
    return TvNativeLandingPick(fallback.firstOrNull(present), waiting = true)
}
