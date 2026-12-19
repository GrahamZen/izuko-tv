/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_CHECK_FOCUS_PAD
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_CHECK_FOCUS_RADIUS
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeButtonSpec
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeConfirmPanel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeConfirmPanelContent
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeLanding
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.aniFocusContainerColor
import me.him188.ani.app.ui.foundation.widgets.aniFocusContentColor
import me.him188.ani.app.ui.foundation.widgets.checkedSemantics
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_cancel
import org.jetbrains.compose.resources.stringResource

/*
 * 做之前的汇总确认 (下载弹窗里删掉或重新下载下好的集, 见 TvSubscribeDownloadsDialog; 订阅详情里删除一集, 见 TvSubscribeDeleteEpisodeDialog;
 * 引导里关闭订阅功能, 见 TvSubscribeOnboarding): 写清会怎样, 按一下就办, 另一颗「取消」. 取消订阅的确认 (TvSubscribeUnsubscribe.kt) 多了勾选,
 * 自己拼内容, 排法同这里.
 */

/**
 * 汇总确认: 外框是面板弹窗 (窄的那档宽), 内容是原生的确认框 ([TvNativeConfirmPanel]): 标题 [title] (靠左)、一句说明 [body] (空的不写)、
 * 说明下面错误色的一句 [warning] (会删掉什么; 空的不写), 底下一排靠右的
 * 「取消」([onCancel]) 与主操作 [confirmLabel] ([onConfirm]; [danger] 时错误色). 一打开焦点落「取消」(删不回来、关掉整个功能这类, 按一下确定不会就做了);
 * 左右在两颗之间走, 到头不动. 按返回同「取消」.
 */
@Composable
internal fun TvSubscribeSummaryConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    danger: Boolean = false,
    cancelLabel: String? = null,
    warning: String = "",
) {
    val content = TvNativeConfirmPanelContent(
        header = TvNativeDialogHeader(title),
        lines = if (body.isEmpty()) emptyList() else body.split('\n'),
        warnings = listOfNotNull(warning.ifEmpty { null }),
        buttons = listOf(
            TvNativeButtonSpec(TV_SUMMARY_CONFIRM_CANCEL, cancelLabel ?: stringResource(Lang.tv_subscribe_cancel)),
            TvNativeButtonSpec(TV_SUMMARY_CONFIRM_OK, confirmLabel, danger = danger),
        ),
        landing = TvNativeLanding(TV_SUMMARY_CONFIRM_CANCEL, token = Unit),
    )
    val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            when (id) {
                TV_SUMMARY_CONFIRM_CANCEL -> onCancel()
                TV_SUMMARY_CONFIRM_OK -> onConfirm()
            }
        }
    }
    AniCenteredPanelDialog(
        onDismissRequest = onCancel,
        // 标题行在原生内容里
        title = null,
        heightFraction = null,
        maxWidth = TV_SUBSCRIBE_SUMMARY_CONFIRM_WIDTH,
        // 盖在别的面板上时照自己的大小 (规矩见 AniPanelStack.kt)
        confirm = true,
    ) {
        TvNativeConfirmPanel(content, listener)
    }
}

/** 汇总确认两颗按钮的 id */
private const val TV_SUMMARY_CONFIRM_CANCEL = "summary-cancel"
private const val TV_SUMMARY_CONFIRM_OK = "summary-ok"

/**
 * 一行勾选 (同系列简介里的「按预设快捷订阅」): 整行按确定都能勾, 聚焦时勾选框外紧贴一圈聚焦底色 (框和勾反色), 字照常.
 * [enabled] 为 false 时整行变淡, 勾不了也上不了焦点.
 */
@Composable
internal fun TvSubscribeCheckRow(label: String, checked: Boolean, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .alpha(if (enabled) 1f else TV_SUBSCRIBE_CHECK_DISABLED_ALPHA)
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = enabled, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .checkedSemantics(checked),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val container = aniFocusContainerColor()
        val content = aniFocusContentColor()
        Box(
            Modifier
                .background(if (focused) container else Color.Transparent, RoundedCornerShape(TV_SUBSCRIBE_CHECK_RADIUS))
                .padding(TV_SUBSCRIBE_CHECK_PAD),
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                colors = if (focused) CheckboxDefaults.colors(checkedColor = content, uncheckedColor = content, checkmarkColor = container) else CheckboxDefaults.colors(),
            )
        }
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** 勾不了的勾选行有多淡 (同 Material 停用的控件) */
private const val TV_SUBSCRIBE_CHECK_DISABLED_ALPHA = 0.38f

/** 勾选框聚焦底色比框 (Material 的框 20dp, 四周自带 2dp) 多出的那圈, 与同心的圆角 */
private val TV_SUBSCRIBE_CHECK_PAD = TV_NATIVE_CHECK_FOCUS_PAD
private val TV_SUBSCRIBE_CHECK_RADIUS = TV_NATIVE_CHECK_FOCUS_RADIUS

/** 汇总确认多宽: 窄的那档 */
private val TV_SUBSCRIBE_SUMMARY_CONFIRM_WIDTH = TV_SUBSCRIBE_DIALOG_NARROW
