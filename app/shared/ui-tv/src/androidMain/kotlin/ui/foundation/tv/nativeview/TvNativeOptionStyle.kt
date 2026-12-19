/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.dp

/**
 * 选项框 ([TvNativeOptionPanelView]) 的尺寸 (px)、字与配色 (ARGB), 在 [rememberTvNativeDialogStyle] 里随弹窗的样子一起算好.
 * - 内容: 左右上下内边距 [paddingHPx] / [paddingVPx]; 各块之间 (说明区在下面时 [cardGapPx], 在右边时 [sideGapPx]); 行距 [rowGapPx].
 * - 一行: 左边写这一项 [rowLabel] (宽 [rowLabelWidthPx], 至多两行), 隔 [rowLabelGapPx] 接一排控件 (控件之间 [controlGapPx]);
 *   控件那一排下面的一行淡字 [caption] (隔 [captionGapPx]); 组的小字标题 [groupTitle] (不是第一项的往下错开 [groupTitleTopPx]).
 * - 各行下面那一排 (如「按预设快捷订阅」) 控件之间 [belowGapPx]; 分隔线 [dividerColor] ([dividerPx] 粗);
 *   底部左边一句 [summary] (前面可转圈 [summarySpinnerPx], 隔 [summarySpinnerGapPx]), 与右边按钮隔 [footerGapPx].
 * - 说明区 [info]; 在右边时那一栏宽 [sideWidthPx], 与各行隔 [sideColumnGapPx]. 行区滚不完的那头渐隐 [fadePx].
 */
@Immutable
internal data class TvNativeOptionStyle(
    val paddingHPx: Int,
    val paddingVPx: Int,
    val cardGapPx: Int,
    val sideGapPx: Int,
    val rowGapPx: Int,
    val rowLabel: TvNativeTextStyle,
    val rowLabelWidthPx: Int,
    val rowLabelGapPx: Int,
    val controlGapPx: Int,
    val caption: TvNativeTextStyle,
    val captionGapPx: Int,
    val groupTitle: TvNativeTextStyle,
    val groupTitleTopPx: Int,
    val belowGapPx: Int,
    val dividerColor: Int,
    val dividerPx: Int,
    val summary: TvNativeTextStyle,
    val summarySpinnerPx: Int,
    val summarySpinnerGapPx: Int,
    val footerGapPx: Int,
    val info: TvNativeOptionInfoStyle,
    val sideWidthPx: Int,
    val sideColumnGapPx: Int,
    val fadePx: Int,
)

/**
 * 选项框的说明区 ([TvNativeOptionInfoView]) 的样子.
 * - 对比卡: 底 [cardBg] (圆角 [cardCornerPx], 内边距 [cardPaddingPx]); 一档一行 [text], 行至少 [lineMinHeightPx] 高 (至少留 [minLines] 行高),
 *   字上下 [lineTextPaddingVPx], 左 [lineStartPx] 右 [lineEndPx], 圆角 [lineCornerPx]; 聚焦那档铺 [focusLineBg]、左边一道竖条 [barColor]
 *   ([barWidthPx] × [barHeightPx], 与勾隔 [barGapPx]); 选中那档名字前打勾 [checkColor] ([checkPx] 见方, 与字隔 [checkGapPx]).
 *   字: 正文色 [content], 选中那档的名字 [checkColor]; 说明压到 [mutedAlpha], 别的档压到 [faintAlpha]; 选中、聚焦那档的名字字重 [nameWeight].
 * - 右边一栏: 这一项的名字 [sideTitle]、意思 [sideText], 隔 [sideGapPx].
 */
@Immutable
internal data class TvNativeOptionInfoStyle(
    val text: TvNativeTextStyle,
    val content: Int,
    val mutedAlpha: Float,
    val faintAlpha: Float,
    val nameWeight: Int,
    val cardBg: Int,
    val cardCornerPx: Float,
    val cardPaddingPx: Int,
    val lineMinHeightPx: Int,
    val minLines: Int,
    val lineTextPaddingVPx: Int,
    val lineStartPx: Int,
    val lineEndPx: Int,
    val lineCornerPx: Float,
    val focusLineBg: Int,
    val barColor: Int,
    val barWidthPx: Int,
    val barHeightPx: Int,
    val barGapPx: Int,
    val checkColor: Int,
    val checkPx: Int,
    val checkGapPx: Int,
    val sideTitle: TvNativeTextStyle,
    val sideText: TvNativeTextStyle,
    val sideGapPx: Int,
)

/**
 * 一个勾选 ([TvNativeCheckView]) 的样子: 字 [label], 与框隔 [gapPx]. 框 [boxPx] 见方 (四周留 [boxInsetPx]), 描边 [strokePx]、圆角 [boxCornerPx]:
 * 没勾时描 [unchecked], 勾着铺 [checked]、勾是 [checkmark]. 聚焦时框外紧贴一圈 [focusBg] ([focusPadPx], 圆角 [focusCornerPx]), 框与勾换成
 * [focusFg] / [focusBg] ([touch] 时不画聚焦); 触屏按下罩 [pressedOverlay].
 */
@Immutable
internal data class TvNativeCheckStyle(
    val label: TvNativeTextStyle,
    val gapPx: Int,
    val boxPx: Int,
    val boxInsetPx: Int,
    val strokePx: Float,
    val boxCornerPx: Float,
    val checked: Int,
    val unchecked: Int,
    val checkmark: Int,
    val focusPadPx: Int,
    val focusCornerPx: Float,
    val focusBg: Int,
    val focusFg: Int,
    val pressedOverlay: Int,
    val touch: Boolean,
)
