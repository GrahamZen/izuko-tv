/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

// 确认框 (TvNativeConfirmPanelView) 里按键往哪走: 纯函数 (视图拿结果去给焦点), 宿主测试直接测.

/** 确认框里能聚焦的地方: 第 [Check.index] 个勾选 / 第 [Button.index] 颗按钮 */
internal sealed interface TvNativeConfirmSpot {
    data class Check(val index: Int) : TvNativeConfirmSpot

    data class Button(val index: Int) : TvNativeConfirmSpot
}

/** 确认框里能聚焦的有哪些: [checks] 个勾选 (竖着一个一行, 在按钮上面); [buttons] 颗按钮 (排一行, 要做的那件事在最右) */
internal data class TvNativeConfirmShape(
    val checks: Int,
    val buttons: Int,
)

/**
 * 确认框里焦点在 [from] 时按 [direction] 去哪; null = 不动. [held] = 按住的连发 (不是新按下).
 * - 勾选竖着一个一行: 上下在勾选之间走, 第一个按上不动, 最后一个按下到最右那颗按钮 (要做的那件事, 同选项框最后一行按下到主按钮); 左右不动.
 * - 按钮排一行: 左右在按钮之间走, 到头不动; 按上到最后一个勾选 (有的话), 按下不动.
 * 勾选与按钮之间要新按下: 按住时停在那一块的边上 (按住下走到最后一个勾选停住, 不冲到按钮上); 一块里面按住照样走.
 */
internal fun tvNativeConfirmMove(
    shape: TvNativeConfirmShape,
    from: TvNativeConfirmSpot,
    direction: TvNativeDirection,
    held: Boolean,
): TvNativeConfirmSpot? = when (from) {
    is TvNativeConfirmSpot.Check -> when (direction) {
        TvNativeDirection.UP -> TvNativeConfirmSpot.Check(from.index - 1).takeIf { from.index > 0 }
        TvNativeDirection.DOWN ->
            if (from.index + 1 < shape.checks) TvNativeConfirmSpot.Check(from.index + 1)
            else TvNativeConfirmSpot.Button(shape.buttons - 1).takeIf { shape.buttons > 0 && !held }

        else -> null
    }

    is TvNativeConfirmSpot.Button -> when (direction) {
        TvNativeDirection.LEFT -> TvNativeConfirmSpot.Button(from.index - 1).takeIf { from.index > 0 }
        TvNativeDirection.RIGHT -> TvNativeConfirmSpot.Button(from.index + 1).takeIf { from.index + 1 < shape.buttons }
        TvNativeDirection.UP -> TvNativeConfirmSpot.Check(shape.checks - 1).takeIf { shape.checks > 0 && !held }
        else -> null
    }
}
