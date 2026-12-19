/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 勾选网格的列表框 ([TvNativeListPanelView], [TvNativeListNav.PICK]) 的尺寸 (px) 与样子, 在 [rememberTvNativeDialogStyle] 里随弹窗的样子一起算好;
 * 数值同订阅弹窗 Compose 画法的勾选弹窗.
 * - 网格一项三种样子 [regular] / [dense] / [twoLines] (见 [item]); 列距 [columnGapPx]、行距 [rowGapPx] (紧凑的 [denseColumnGapPx] / [denseRowGapPx]).
 * - 内容左右上下内边距 [paddingHPx] / [paddingVPx]; 签与它下面的分隔线隔 [tabsDividerGapPx]; 分隔线 [dividerColor] ([dividerPx] 粗).
 * - 上方那几排控件之间 [controlGapPx] (几样不同的东西并排的 [wideGapPx]); 底部左边一句 [summary], 与右边按钮隔 [footerGapPx].
 */
@Immutable
internal data class TvNativePickStyle(
    val regular: TvNativeCheckItemStyle,
    val dense: TvNativeCheckItemStyle,
    val twoLines: TvNativeCheckItemStyle,
    val columnGapPx: Int,
    val rowGapPx: Int,
    val denseColumnGapPx: Int,
    val denseRowGapPx: Int,
    val paddingHPx: Int,
    val paddingVPx: Int,
    val tabsDividerGapPx: Int,
    val dividerColor: Int,
    val dividerPx: Int,
    val controlGapPx: Int,
    val wideGapPx: Int,
    val summary: TvNativeTextStyle,
    val footerGapPx: Int,
) {
    fun item(look: TvNativeCheckItemLook): TvNativeCheckItemStyle = when (look) {
        TvNativeCheckItemLook.REGULAR -> regular
        TvNativeCheckItemLook.DENSE -> dense
        TvNativeCheckItemLook.TWO_LINES -> twoLines
    }

    fun columnGap(look: TvNativeCheckItemLook): Int = if (look == TvNativeCheckItemLook.DENSE) denseColumnGapPx else columnGapPx

    fun rowGap(look: TvNativeCheckItemLook): Int = if (look == TvNativeCheckItemLook.DENSE) denseRowGapPx else rowGapPx
}

/**
 * 当前主题下的 [TvNativePickStyle]: 面板的配色与触屏 [panel], 走马灯 [marqueeRepeat] 遍 (照视觉效果的档位).
 * 一项: 一般的 titleMedium、46 高; 紧凑的 titleSmall、32 高 (选项上百的); 两行的 titleSmall 加一行 bodySmall、56 高.
 */
internal fun tvNativePickStyle(
    density: Density,
    typography: Typography,
    colors: ColorScheme,
    panel: TvNativePanelStyle,
    marqueeRepeat: Int,
): TvNativePickStyle = with(density) {
    val onSurface = colors.onSurface
    fun item(
        line: TextStyle,
        detailAlpha: Float,
        height: Dp,
        paddingH: Dp,
        gap: Dp,
        textGap: Dp,
        box: Dp,
        boxCorner: Dp,
        mark: Dp,
    ) = TvNativeCheckItemStyle(
        line = line.toTvNativeTextStyle(density, onSurface),
        labelWeight = FontWeight.Medium.weight,
        detailAlpha = detailAlpha,
        second = typography.bodySmall.toTvNativeTextStyle(density, onSurface),
        heightPx = height.roundToPx(),
        paddingHPx = paddingH.roundToPx(),
        gapPx = gap.roundToPx(),
        textGapPx = textGap.roundToPx(),
        lineGapPx = 2.dp.roundToPx(),
        cornerPx = TV_NATIVE_CHECK_ITEM_RADIUS.toPx(),
        borderPx = 2.dp.toPx(),
        bg = onSurface.copy(alpha = TV_NATIVE_CHECK_ITEM_IDLE_ALPHA).toArgb(),
        focusBg = colors.primary.copy(alpha = TV_NATIVE_CHECK_ITEM_FOCUS_ALPHA).toArgb(),
        focusBorder = panel.primary,
        boxPx = box.roundToPx(),
        boxCornerPx = boxCorner.toPx(),
        boxStrokePx = 2.dp.toPx(),
        markPx = mark.roundToPx(),
        checked = panel.primary,
        checkmark = panel.onPrimary,
        unchecked = onSurface.copy(alpha = TV_NATIVE_CHECK_ITEM_BOX_ALPHA).toArgb(),
        lockedAlpha = TV_NATIVE_CHECK_ITEM_LOCKED_ALPHA,
        pressedOverlay = panel.pressedOverlay,
        marqueeRepeat = marqueeRepeat,
        touch = panel.touch,
    )
    TvNativePickStyle(
        regular = item(typography.titleMedium, TV_NATIVE_DIALOG_MUTED_ALPHA, TV_NATIVE_CHECK_ITEM_HEIGHT, 16.dp, 14.dp, 14.dp, 22.dp, 5.dp, 18.dp),
        dense = item(typography.titleSmall, TV_NATIVE_DIALOG_MUTED_ALPHA, TV_NATIVE_CHECK_ITEM_HEIGHT_DENSE, 12.dp, 10.dp, 10.dp, 18.dp, 4.dp, 14.dp),
        // 两行的: 第一行名字后面那段 (集标题) 照正文色, 第二行自己带颜色
        twoLines = item(typography.titleSmall, 1f, TV_NATIVE_CHECK_ITEM_HEIGHT_TWO_LINES, 16.dp, 14.dp, 10.dp, 22.dp, 5.dp, 18.dp),
        columnGapPx = 14.dp.roundToPx(),
        rowGapPx = 10.dp.roundToPx(),
        denseColumnGapPx = 10.dp.roundToPx(),
        denseRowGapPx = 6.dp.roundToPx(),
        paddingHPx = TV_NATIVE_DIALOG_PADDING_H.roundToPx(),
        paddingVPx = TV_NATIVE_DIALOG_PADDING_V.roundToPx(),
        tabsDividerGapPx = 4.dp.roundToPx(),
        dividerColor = onSurface.copy(alpha = TV_NATIVE_DIVIDER_ALPHA).toArgb(),
        dividerPx = 1.dp.roundToPx().coerceAtLeast(1),
        controlGapPx = 8.dp.roundToPx(),
        wideGapPx = 16.dp.roundToPx(),
        summary = typography.bodyMedium.toTvNativeTextStyle(density, onSurface.copy(alpha = TV_NATIVE_DIALOG_MUTED_ALPHA)),
        footerGapPx = 16.dp.roundToPx(),
    )
}

/** 勾选网格一项的圆角. */
private val TV_NATIVE_CHECK_ITEM_RADIUS = 8.dp

/** 勾选网格一项平时的淡底、聚焦时的浅主色底多深. */
private const val TV_NATIVE_CHECK_ITEM_IDLE_ALPHA = 0.06f
private const val TV_NATIVE_CHECK_ITEM_FOCUS_ALPHA = 0.10f

/** 勾选网格一项没勾的勾选框描边多深. */
private const val TV_NATIVE_CHECK_ITEM_BOX_ALPHA = 0.5f

/** 改不了的那一项 (已经订了的) 勾选框与字的不透明度. */
internal const val TV_NATIVE_CHECK_ITEM_LOCKED_ALPHA = 0.45f
