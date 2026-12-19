/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeButtonSpec
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeControl
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeLanding
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionItem
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanelContent
import me.him188.ani.app.ui.foundation.tv.nativeview.tvNativeOptionFirstEntry
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_option_help
import me.him188.ani.app.ui.lang.tv_subscribe_set_option_info
import org.jetbrains.compose.resources.stringResource

/*
 * 订阅弹窗 (见 [TvSubscribeDialogContent]) 与默认设置窗口共用的选项弹窗 ([TvSubscribeSettingsDialog], 内容是原生的选项框).
 * 版本偏好所有作品共用一份 ([TvSubscribeVersionPrefsDialog]).
 */

/**
 * 选项弹窗 (订阅弹窗、订阅设置、新作通知的「编辑」): 外框是面板弹窗 (宽 [maxWidth], 最高占屏高的 [TV_SUBSCRIBE_SETTINGS_MAX_HEIGHT]), 内容是原生的选项框
 * ([TvNativeOptionPanel]; 这里取字、拼好数据交过去, 按了哪一颗由 id 认回来):
 * - 标题 [title] 与一行 [subtitle], 标题右边「说明」: 点开 / 收起下面的对比卡 (聚焦那一行各档的意思, 照最高的那一行留高; 默认收着, 弹窗只有选项那么高;
 *   按用户档记着, 见 [TvOptionHelpStore]); [help] 为 false 时没有「说明」也没有对比卡 (订阅弹窗: 各行的意思写在行下的小字与底部那句里);
 * - 一项一行 [rows]; 对比卡下、分隔线上 [below] (订阅弹窗的「按预设快捷订阅」, 不跟着滚); 分隔线下左边 [summary] (这样会做什么), 右边主按钮
 *   [confirmLabel] ([onConfirm]; [confirmEnabled] 为 false 时照样能聚焦, 按了不做事). 放不下时只有几行滚, 对比卡、[below] 与主按钮总在.
 * - 行里与 [below] 里的控件按了报 [onControlClick] (按 id), 能长按的长按报 [onControlLongClick]; 焦点挪到哪一颗报 [onControlFocused] (照焦点换行下小字用).
 * - 落点: 一打开落第一行选中的那颗 ([focusConfirm] 时落主按钮, 按一下就办); 给了 [landing] (控件的 id) 时落在它上面 (从版本列表回来落回版本那一颗),
 *   它这回不在时落第一行; [refocusKey] 变了时 (同一个窗口换了内容) 照一打开时再落一次.
 * - 按键见 tvNativeOptionMove: 一排里左右到头不动; 上下按行走落那一行选中的那颗; 第一行按上到「说明」, 「说明」按下回第一行; 最后一行按下到 [below]
 *   的第一颗 (没有到主按钮); 主按钮按上落 [below] 的第一颗 (没有落最后一行). 按返回 [onDismiss].
 */
@Composable
internal fun TvSubscribeSettingsDialog(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    summary: String?,
    confirmLabel: String,
    onConfirm: () -> Unit,
    rows: List<TvNativeOptionItem>,
    onControlClick: (id: String) -> Unit,
    confirmEnabled: Boolean = true,
    maxWidth: Dp = TV_SUBSCRIBE_DIALOG_WIDE,
    focusConfirm: Boolean = false,
    landing: String? = null,
    refocusKey: Any? = Unit,
    below: List<TvNativeControl> = emptyList(),
    onControlLongClick: (id: String) -> Unit = {},
    help: Boolean = true,
    onControlFocused: (id: String?) -> Unit = {},
) {
    val helpStored by TvOptionHelpStore.shown.collectAsState()
    val helpShown = help && helpStored
    val helpLabel = stringResource(Lang.tv_subscribe_option_help)
    val infoFormat = stringResource(Lang.tv_subscribe_set_option_info, "%1\$s", "%2\$s")
    val first = tvNativeOptionFirstEntry(rows)
    val content = TvNativeOptionPanelContent(
        header = TvNativeDialogHeader(
            title, subtitle,
            trailing = if (help) listOf(TvNativeChip(TV_OPTION_DIALOG_HELP, helpLabel, selected = helpShown)) else emptyList(),
        ),
        rows = rows,
        details = helpShown,
        infoFormat = infoFormat,
        below = below,
        summary = summary,
        buttons = listOf(TvNativeButtonSpec(TV_OPTION_DIALOG_CONFIRM, confirmLabel, actionEnabled = confirmEnabled)),
        landing = TvNativeLanding(
            target = landing ?: TV_OPTION_DIALOG_CONFIRM.takeIf { focusConfirm },
            fallback = listOfNotNull(first),
            token = refocusKey ?: Unit,
        ),
    )
    val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            when (id) {
                TV_OPTION_DIALOG_HELP -> TvOptionHelpStore.set(!helpShown)
                TV_OPTION_DIALOG_CONFIRM -> onConfirm()
                else -> onControlClick(id)
            }
        }

        override fun onLongClick(id: String) = onControlLongClick(id)

        override fun onFocused(id: String?) = onControlFocused(id)
    }
    AniCenteredPanelDialog(
        onDismissRequest = onDismiss,
        // 标题行在原生内容里 (右边的「说明」同各行一起走焦点)
        title = null,
        heightFraction = TV_SUBSCRIBE_SETTINGS_MAX_HEIGHT,
        maxWidth = maxWidth,
    ) {
        TvNativeOptionPanel(content, listener)
    }
}

/** 选项弹窗标题右边「说明」与主按钮的 id (各行控件的 id 不用这两个) */
private const val TV_OPTION_DIALOG_HELP = "option-help"
internal const val TV_OPTION_DIALOG_CONFIRM = "option-confirm"

/** 选项弹窗最高占屏高多少 (上下各留一点边) */
private const val TV_SUBSCRIBE_SETTINGS_MAX_HEIGHT = 0.96f
