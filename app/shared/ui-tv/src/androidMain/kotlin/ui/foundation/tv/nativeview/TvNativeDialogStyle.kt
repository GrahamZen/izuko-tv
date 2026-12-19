/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.TV_REDUCED_MARQUEE_ITERATIONS
import me.him188.ani.app.ui.foundation.widgets.ANI_SCROLL_FADE
import me.him188.ani.app.ui.foundation.widgets.CENTERED_PANEL_TITLE_GAP
import me.him188.ani.app.ui.foundation.widgets.aniPanelTitleStyle

/**
 * 原生弹窗内容 (列表框 [TvNativeListPanelView] 等) 的尺寸 (px)、字与配色 (ARGB), 由 [rememberTvNativeDialogStyle] 按主题、界面缩放与触屏算好;
 * 数值同订阅弹窗的 Compose 画法 (两边画出来一个样子). 面板共用的配色与触屏在 [panel], 胶囊 [chip]、列表的行 [row]、签 [tabs] 各有一份.
 * - 标题行: 大字 [title]、底下小字 [subtitle] (前面的转圈 [subtitleSpinnerPx]、颜色 [spinnerColor])、右边那一排的淡字 [note]
 *   (最宽 [noteMaxWidthPx]); 左右两块隔 [headerGapPx], 右边那一排离右缘 [trailingInsetPx]、排里隔 [controlGapPx]; 标题行与内容隔 [titleGapPx].
 * - 内容: 左右上下内边距 [listPaddingHPx] / [listPaddingVPx], 各块之间 [blockGapPx], 字块 (说明、签、提醒) 再缩进 [textInsetPx];
 *   提醒色的几行 [alert]; 列表行距 [listGapPx], 滚不完的那头渐隐 [fadePx]; 勾选网格的列表框另有一份 [pick].
 * - 控件排里的字 ([TvNativeNote]): 淡字 [note]、正文色 [plainNote]、同胶囊一样高的 [chipNote] (上下 [chipNotePaddingVPx], 字前转圈
 *   [chipNoteSpinnerPx], 隔 [chipNoteSpinnerGapPx]); 勾选 [check]; 动作按钮 [button]; 选项框 [option]; 确认框 [confirm]; 标题下面的翻页圆点 [dots].
 */
@Immutable
internal data class TvNativeDialogStyle(
    val panel: TvNativePanelStyle,
    val chip: TvNativeChipStyle,
    val row: TvNativeChoiceRowStyle,
    val tabs: TvNativeGlassTabStyle,
    val check: TvNativeCheckStyle,
    val button: TvNativeButtonGroupStyle,
    val option: TvNativeOptionStyle,
    val confirm: TvNativeConfirmStyle,
    val title: TvNativeTextStyle,
    val subtitle: TvNativeTextStyle,
    val note: TvNativeTextStyle,
    val plainNote: TvNativeTextStyle,
    val chipNote: TvNativeTextStyle,
    val chipNotePaddingVPx: Int,
    val chipNoteSpinnerPx: Int,
    val chipNoteSpinnerGapPx: Int,
    val alert: TvNativeTextStyle,
    val spinnerColor: Int,
    val subtitleSpinnerPx: Int,
    val spinnerStrokePx: Float,
    val subtitleGapPx: Int,
    val spinnerGapPx: Int,
    val headerGapPx: Int,
    val trailingInsetPx: Int,
    val controlGapPx: Int,
    val noteMaxWidthPx: Int,
    val titleGapPx: Int,
    val listPaddingHPx: Int,
    val listPaddingVPx: Int,
    val blockGapPx: Int,
    val textInsetPx: Int,
    val listGapPx: Int,
    val fadePx: Int,
    val pick: TvNativePickStyle,
    val dots: TvNativePagerDotsStyle,
)

/**
 * 一颗胶囊的样子 (见 [TvNativeChipView]): 字 [label] (没选中的字重), 选中时字重 [selectedWeight]; 先后的小圆 [badge] (直径 [badgePx]).
 * 左右留白 [paddingHPx], 字前有勾 / 小圆 / 转圈时左边收成 [markedStartPx]; 上下 [paddingVPx]; 勾与字隔 [gapPx], 勾 [markPx] 见方.
 * 配色: 平时字 [fg]、选项的淡底 [bg]、描边 [outline] ([outlinePx] 宽); 选中 [selectedBg] / [selectedFg]; 聚焦 [focusBg] / [focusFg] ([touch] 时不画聚焦);
 * 小圆 [badgeBg] / [badgeFg]; 触屏按下罩 [pressedOverlay]. 走马灯 [marqueeRepeat] 遍 (0 = 不滚, -1 = 一直滚).
 */
@Immutable
internal data class TvNativeChipStyle(
    val label: TvNativeTextStyle,
    val selectedWeight: Int,
    val badge: TvNativeTextStyle,
    val paddingHPx: Int,
    val markedStartPx: Int,
    val paddingVPx: Int,
    val gapPx: Int,
    val markPx: Int,
    val badgePx: Int,
    val cornerPx: Float,
    val outlinePx: Float,
    val fg: Int,
    val bg: Int,
    val outline: Int,
    val selectedBg: Int,
    val selectedFg: Int,
    val focusBg: Int,
    val focusFg: Int,
    val badgeBg: Int,
    val badgeFg: Int,
    val pressedOverlay: Int,
    val marqueeRepeat: Int,
    val touch: Boolean,
)

/**
 * 列表框一行的样子 (见 [TvNativeChoiceRowView]): 名字 [label]、小字 [detail]、标签 [tag]; 节标题 [section]、一句话 [note].
 * 行至少 [minHeightPx] 高, 左右 [paddingHPx] 上下 [paddingVPx], 字与标签隔 [gapPx], 圆角 [cornerPx]; 节标题左缩 [sectionStartPx]、
 * 上 [sectionTopPx] 下 [sectionBottomPx]; 一句话左右 [notePaddingHPx] 上下 [notePaddingVPx]; 一行几颗胶囊的左边一栏 [labelColumnPx] 宽.
 * 配色: 字 [fg], 小字与标签再淡到 [mutedAlpha]; 压淡的行没聚焦时字到 [dimAlpha]; 浅底 [highlightBg]; 聚焦 [focusBg] / [focusFg] ([touch] 时不画);
 * 触屏按下罩 [pressedOverlay]. 单行排法 ([TvNativeListItem.Choice.aside]) 的名字聚焦时放不下就走马灯 [marqueeRepeat] 遍 (0 = 不滚, -1 = 一直滚).
 */
@Immutable
internal data class TvNativeChoiceRowStyle(
    val label: TvNativeTextStyle,
    val detail: TvNativeTextStyle,
    val tag: TvNativeTextStyle,
    val section: TvNativeTextStyle,
    val note: TvNativeTextStyle,
    val minHeightPx: Int,
    val paddingHPx: Int,
    val paddingVPx: Int,
    val gapPx: Int,
    val cornerPx: Float,
    val sectionStartPx: Int,
    val sectionTopPx: Int,
    val sectionBottomPx: Int,
    val notePaddingHPx: Int,
    val notePaddingVPx: Int,
    val labelColumnPx: Int,
    val fg: Int,
    val mutedAlpha: Float,
    val dimAlpha: Float,
    val highlightBg: Int,
    val focusBg: Int,
    val focusFg: Int,
    val pressedOverlay: Int,
    val marqueeRepeat: Int,
    val touch: Boolean,
)

/** 原生弹窗内容的样子 (见 [TvNativeDialogStyle]). 要在弹窗面板里取 (面板里的配色与触屏). */
@Composable
internal fun rememberTvNativeDialogStyle(): TvNativeDialogStyle {
    val density = LocalDensity.current
    val typography = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    val panel = rememberTvNativePanelStyle()
    val panelTitle = aniPanelTitleStyle
    val tabs = rememberTvNativePickTabStyle()
    val visualEffects = LocalThemeSettings.current.visualEffects
    val marquee = visualEffects.marquee
    // 勾选网格一项的走马灯照视觉效果的档位 (同 Compose 的 tvAmbientMarquee): 完整档一直滚, 均衡档滚几遍, 流畅档不滚
    val pickMarquee = when {
        !visualEffects.marquee -> 0
        visualEffects.ambient -> -1
        else -> TV_REDUCED_MARQUEE_ITERATIONS
    }
    return remember(density, typography, colors, panel, panelTitle, tabs, marquee, pickMarquee) {
        with(density) {
            val onSurface = colors.onSurface
            val muted = onSurface.copy(alpha = TV_NATIVE_DIALOG_MUTED_ALPHA)
            TvNativeDialogStyle(
                panel = panel,
                chip = TvNativeChipStyle(
                    label = typography.labelLarge.copy(fontWeight = FontWeight.Normal).toTvNativeTextStyle(density, onSurface),
                    selectedWeight = FontWeight.SemiBold.weight,
                    badge = typography.labelSmall.copy(fontWeight = FontWeight.Bold).toTvNativeTextStyle(density, colors.onPrimary),
                    paddingHPx = TV_NATIVE_CHIP_PADDING.roundToPx(),
                    markedStartPx = TV_NATIVE_CHIP_MARKED_START.roundToPx(),
                    paddingVPx = 6.dp.roundToPx(),
                    gapPx = 6.dp.roundToPx(),
                    markPx = TV_NATIVE_CHIP_MARK_SIZE.roundToPx(),
                    badgePx = TV_NATIVE_CHIP_BADGE_SIZE.roundToPx(),
                    cornerPx = TV_NATIVE_CHIP_RADIUS.toPx(),
                    outlinePx = 1.dp.toPx(),
                    fg = panel.onSurface,
                    bg = onSurface.copy(alpha = TV_NATIVE_CHIP_IDLE_ALPHA).toArgb(),
                    outline = onSurface.copy(alpha = TV_NATIVE_CHIP_OUTLINE_ALPHA).toArgb(),
                    selectedBg = panel.selectedBg,
                    selectedFg = panel.selectedFg,
                    focusBg = panel.focusBg,
                    focusFg = panel.focusFg,
                    badgeBg = panel.primary,
                    badgeFg = colors.onPrimary.toArgb(),
                    pressedOverlay = panel.pressedOverlay,
                    // 同 Compose 版的 tvAmbientMarquee(iterations = Int.MAX_VALUE): 开着跑马灯就一直滚
                    marqueeRepeat = if (marquee) -1 else 0,
                    touch = panel.touch,
                ),
                row = TvNativeChoiceRowStyle(
                    label = typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold).toTvNativeTextStyle(density, onSurface),
                    detail = typography.bodySmall.toTvNativeTextStyle(density, onSurface),
                    tag = typography.labelMedium.toTvNativeTextStyle(density, onSurface),
                    section = typography.labelLarge.toTvNativeTextStyle(density, muted),
                    note = typography.bodyMedium.toTvNativeTextStyle(density, muted),
                    minHeightPx = TV_NATIVE_CHOICE_ROW_MIN_HEIGHT.roundToPx(),
                    paddingHPx = 12.dp.roundToPx(),
                    paddingVPx = 6.dp.roundToPx(),
                    gapPx = 12.dp.roundToPx(),
                    cornerPx = TV_NATIVE_CHIP_RADIUS.toPx(),
                    sectionStartPx = 12.dp.roundToPx(),
                    sectionTopPx = 10.dp.roundToPx(),
                    sectionBottomPx = 2.dp.roundToPx(),
                    notePaddingHPx = 12.dp.roundToPx(),
                    notePaddingVPx = 8.dp.roundToPx(),
                    labelColumnPx = TV_NATIVE_CHIP_ROW_LABEL_COLUMN.roundToPx(),
                    fg = panel.onSurface,
                    mutedAlpha = TV_NATIVE_DIALOG_MUTED_ALPHA,
                    dimAlpha = TV_NATIVE_CHOICE_DIM_ALPHA,
                    highlightBg = onSurface.copy(alpha = TV_NATIVE_CHOICE_HIGHLIGHT_ALPHA).toArgb(),
                    focusBg = panel.focusBg,
                    focusFg = panel.focusFg,
                    pressedOverlay = panel.pressedOverlay,
                    marqueeRepeat = if (marquee) -1 else 0,
                    touch = panel.touch,
                ),
                tabs = tabs,
                check = TvNativeCheckStyle(
                    label = typography.bodyMedium.toTvNativeTextStyle(density, onSurface),
                    gapPx = 6.dp.roundToPx(),
                    boxPx = TV_NATIVE_CHECK_BOX_SIZE.roundToPx(),
                    boxInsetPx = 2.dp.roundToPx(),
                    strokePx = 2.dp.toPx(),
                    boxCornerPx = 2.dp.toPx(),
                    checked = panel.primary,
                    unchecked = panel.onSurfaceVariant,
                    checkmark = panel.onPrimary,
                    focusPadPx = TV_NATIVE_CHECK_FOCUS_PAD.roundToPx(),
                    focusCornerPx = TV_NATIVE_CHECK_FOCUS_RADIUS.toPx(),
                    focusBg = panel.focusBg,
                    focusFg = panel.focusFg,
                    pressedOverlay = panel.pressedOverlay,
                    touch = panel.touch,
                ),
                button = TvNativeButtonGroupStyle(
                    // 同 AniFocusActionButton: 全圆角, 字上下 10、左右 24, 没聚焦时玻璃底加一圈细描边
                    button = TvNativeButtonStyle(
                        label = typography.labelLarge.toTvNativeTextStyle(density, onSurface),
                        heightPx = TV_NATIVE_BUTTON_HEIGHT.roundToPx(),
                        cornerPx = (TV_NATIVE_BUTTON_HEIGHT / 2).toPx(),
                        paddingCenterPx = TV_NATIVE_BUTTON_PADDING_H.roundToPx(),
                        paddingStartPx = TV_NATIVE_BUTTON_PADDING_H.roundToPx(),
                        paddingVPx = 10.dp.roundToPx(),
                        bg = panel.buttonBg,
                        fg = panel.onSurface,
                        focusBg = panel.focusBg,
                        focusFg = panel.focusFg,
                        pressedOverlay = panel.pressedOverlay,
                        touch = panel.touch,
                        edge = panel.buttonEdge,
                        edgePx = panel.buttonEdgePx,
                        danger = panel.error,
                        dangerFocusFg = panel.onError,
                        spinnerPx = 18.dp.roundToPx(),
                        spinnerStrokePx = 2.dp.toPx(),
                        focusFollowsTouch = true,
                    ),
                    gapPx = TV_NATIVE_BUTTON_GAP.roundToPx(),
                    fadePx = ANI_SCROLL_FADE.roundToPx(),
                ),
                option = TvNativeOptionStyle(
                    paddingHPx = TV_NATIVE_DIALOG_PADDING_H.roundToPx(),
                    paddingVPx = TV_NATIVE_DIALOG_PADDING_V.roundToPx(),
                    cardGapPx = 8.dp.roundToPx(),
                    sideGapPx = 10.dp.roundToPx(),
                    rowGapPx = TV_NATIVE_OPTION_ROW_GAP.roundToPx(),
                    rowLabel = typography.bodyMedium.toTvNativeTextStyle(density, onSurface),
                    rowLabelWidthPx = TV_NATIVE_OPTION_ROW_LABEL_WIDTH.roundToPx(),
                    rowLabelGapPx = 8.dp.roundToPx(),
                    controlGapPx = 8.dp.roundToPx(),
                    caption = typography.bodySmall.toTvNativeTextStyle(density, muted),
                    captionGapPx = 2.dp.roundToPx(),
                    groupTitle = typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                        .toTvNativeTextStyle(density, onSurface.copy(alpha = TV_NATIVE_OPTION_GROUP_TITLE_ALPHA)),
                    groupTitleTopPx = 4.dp.roundToPx(),
                    belowGapPx = 16.dp.roundToPx(),
                    dividerColor = onSurface.copy(alpha = TV_NATIVE_DIVIDER_ALPHA).toArgb(),
                    dividerPx = 1.dp.roundToPx().coerceAtLeast(1),
                    summary = typography.bodyMedium.toTvNativeTextStyle(density, muted),
                    summarySpinnerPx = 14.dp.roundToPx(),
                    summarySpinnerGapPx = 8.dp.roundToPx(),
                    footerGapPx = 16.dp.roundToPx(),
                    info = TvNativeOptionInfoStyle(
                        text = typography.bodyMedium.toTvNativeTextStyle(density, onSurface),
                        content = panel.onSurface,
                        mutedAlpha = TV_NATIVE_DIALOG_MUTED_ALPHA,
                        faintAlpha = TV_NATIVE_OPTION_FAINT_ALPHA,
                        nameWeight = FontWeight.SemiBold.weight,
                        cardBg = colors.secondaryContainer.copy(alpha = TV_NATIVE_OPTION_CARD_ALPHA).toArgb(),
                        cardCornerPx = 12.dp.toPx(),
                        cardPaddingPx = 6.dp.roundToPx(),
                        lineMinHeightPx = 28.dp.roundToPx(),
                        minLines = 3,
                        lineTextPaddingVPx = 4.dp.roundToPx(),
                        lineStartPx = 6.dp.roundToPx(),
                        lineEndPx = 12.dp.roundToPx(),
                        lineCornerPx = 8.dp.toPx(),
                        focusLineBg = panel.selectedBg,
                        barColor = panel.focusBg,
                        barWidthPx = 3.dp.roundToPx(),
                        barHeightPx = 16.dp.roundToPx(),
                        barGapPx = 10.dp.roundToPx(),
                        checkColor = panel.primary,
                        checkPx = 16.dp.roundToPx(),
                        checkGapPx = 6.dp.roundToPx(),
                        sideTitle = typography.titleSmall.copy(fontWeight = FontWeight.SemiBold).toTvNativeTextStyle(density, onSurface),
                        sideText = typography.bodyMedium.toTvNativeTextStyle(density, muted),
                        sideGapPx = 6.dp.roundToPx(),
                    ),
                    sideWidthPx = 220.dp.roundToPx(),
                    sideColumnGapPx = 24.dp.roundToPx(),
                    fadePx = ANI_SCROLL_FADE.roundToPx(),
                ),
                confirm = TvNativeConfirmStyle(
                    line = typography.bodyMedium.toTvNativeTextStyle(density, muted),
                    paddingHPx = TV_NATIVE_DIALOG_PADDING_H.roundToPx(),
                    paddingBottomPx = TV_NATIVE_DIALOG_PADDING_V.roundToPx(),
                    // 同选项框: 标题与内容之间, 再加内容的上内边距
                    titleGapPx = (CENTERED_PANEL_TITLE_GAP + TV_NATIVE_DIALOG_PADDING_V).roundToPx(),
                    gapPx = 16.dp.roundToPx(),
                    checksTopPx = 4.dp.roundToPx(),
                    checkGapPx = 12.dp.roundToPx(),
                ),
                title = panelTitle.toTvNativeTextStyle(density, onSurface),
                subtitle = typography.bodyMedium.toTvNativeTextStyle(density, muted),
                note = typography.bodyMedium.toTvNativeTextStyle(density, muted),
                plainNote = typography.bodyMedium.toTvNativeTextStyle(density, onSurface),
                chipNote = typography.labelLarge.toTvNativeTextStyle(density, muted),
                chipNotePaddingVPx = 6.dp.roundToPx(),
                chipNoteSpinnerPx = 16.dp.roundToPx(),
                chipNoteSpinnerGapPx = 6.dp.roundToPx(),
                alert = typography.bodyMedium.toTvNativeTextStyle(density, colors.error),
                spinnerColor = panel.primary,
                subtitleSpinnerPx = 14.dp.roundToPx(),
                spinnerStrokePx = 2.dp.toPx(),
                subtitleGapPx = 4.dp.roundToPx(),
                spinnerGapPx = 8.dp.roundToPx(),
                headerGapPx = 16.dp.roundToPx(),
                trailingInsetPx = TV_NATIVE_DIALOG_TRAILING_INSET.roundToPx(),
                controlGapPx = 12.dp.roundToPx(),
                noteMaxWidthPx = TV_NATIVE_DIALOG_NOTE_MAX_WIDTH.roundToPx(),
                titleGapPx = CENTERED_PANEL_TITLE_GAP.roundToPx(),
                listPaddingHPx = TV_NATIVE_DIALOG_LIST_PADDING.roundToPx(),
                listPaddingVPx = TV_NATIVE_DIALOG_LIST_PADDING.roundToPx(),
                blockGapPx = 8.dp.roundToPx(),
                textInsetPx = 12.dp.roundToPx(),
                listGapPx = 4.dp.roundToPx(),
                fadePx = ANI_SCROLL_FADE.roundToPx(),
                pick = tvNativePickStyle(density, typography, colors, panel, pickMarquee),
                dots = tvNativePagerDotsStyle(density, panel),
            )
        }
    }
}

/** 弹窗动作按钮的高 (labelLarge 一行加上下各 10, 同 AniFocusActionButton). */
private val TV_NATIVE_BUTTON_HEIGHT = 40.dp

/** 勾选框多大 (同 Material 的 Checkbox). */
private val TV_NATIVE_CHECK_BOX_SIZE = 20.dp

/** 选项的小字组标题多淡. */
private const val TV_NATIVE_OPTION_GROUP_TITLE_ALPHA = 0.6f

/** 对比卡里压淡的那几档多淡. */
private const val TV_NATIVE_OPTION_FAINT_ALPHA = 0.5f

/** 对比卡的底: 浅浅一层 secondaryContainer, 聚焦那档铺满色的. */
private const val TV_NATIVE_OPTION_CARD_ALPHA = 0.45f
