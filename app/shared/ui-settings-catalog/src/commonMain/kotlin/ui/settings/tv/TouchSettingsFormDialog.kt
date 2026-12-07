/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.AniPanelCloseButton
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_media_source_save_button
import me.him188.ani.app.ui.lang.settings_mediasource_cancel
import me.him188.ani.app.ui.lang.tv_settings_form_password_kept
import org.jetbrains.compose.resources.stringResource

/**
 * 触屏设置页上填一张表单 ([TvSettingItem.Form], 见 [TvSettingsForm]): 标题与说明同那一行, 各输入框, 输入框下面的状态 (如订阅拉到多少),
 * 底下是表单的按钮 (测试连接、立即更新) 与取消 / 保存. 存成了弹一句提示并关掉; 格式不对时提示写在按钮上面, 不关.
 * 有输入框, 点外面不关 (同弹幕服务器那个弹窗); 一打开不落进输入框, 免得平板上键盘直接弹出来.
 */
@Composable
internal fun TouchSettingsFormDialog(item: TvSettingItem.Form, description: String?, onDismissRequest: () -> Unit) {
    val form = item.form
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    var data by remember(form) { mutableStateOf<TvFormData?>(null) }
    val inputs = remember(form) { mutableStateMapOf<String, String>() }
    var status by remember(form) { mutableStateOf<TvText?>(null) }
    var result by remember(form) { mutableStateOf<TvFormResult?>(null) }
    var busy by remember(form) { mutableStateOf(false) }

    LaunchedEffect(form) {
        val loaded = form.load()
        inputs.putAll(loaded.values)
        data = loaded
        status = form.status?.invoke()
    }

    AniCenteredPanelDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(rememberTvText(item.title), Modifier.weight(1f))
                AniPanelCloseButton(onDismissRequest, Modifier.padding(start = 12.dp))
            }
        },
        heightFraction = null,
        maxWidth = TOUCH_SETTINGS_FORM_MAX_WIDTH,
        dismissOnClickOutside = false,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            description?.takeIf { it.isNotEmpty() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val loaded = data
            for (field in form.fields) {
                TouchSettingsFormField(
                    field,
                    value = inputs[field.id].orEmpty(),
                    onValueChange = { inputs[field.id] = it },
                    secretSet = loaded != null && field.id in loaded.secretsSet,
                    enabled = loaded != null && !busy,
                )
            }
            status?.let {
                Text(rememberTvText(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            result?.let { r -> TouchSettingsFormResult(r) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (action in form.actions) {
                    TextButton(
                        onClick = {
                            busy = true
                            scope.launch {
                                result = action.run()
                                status = form.status?.invoke()
                                busy = false
                            }
                        },
                        enabled = loaded != null && !busy,
                    ) {
                        Text(stringResource(action.label))
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onDismissRequest) { Text(stringResource(Lang.settings_mediasource_cancel)) }
                Button(
                    onClick = {
                        busy = true
                        scope.launch {
                            val saved = form.save(inputs.toMap())
                            busy = false
                            if (saved.ok) {
                                saved.message?.let { toaster.toast(resolveTvText(it)) }
                                onDismissRequest()
                            } else {
                                result = saved
                            }
                        }
                    },
                    enabled = loaded != null && !busy,
                    modifier = Modifier.testTag(TOUCH_SETTINGS_FORM_SAVE_TAG),
                ) {
                    Text(stringResource(Lang.settings_media_source_save_button))
                }
            }
        }
    }
}

@Composable
private fun TouchSettingsFormField(
    field: TvFormField,
    value: String,
    onValueChange: (String) -> Unit,
    secretSet: Boolean,
    enabled: Boolean,
) {
    val label = field.label?.let { rememberTvText(it) }
    val placeholder = when (field) {
        is TvFormField.Password -> if (secretSet) stringResource(Lang.tv_settings_form_password_kept) else null
        else -> field.placeholder?.let { rememberTvText(it) }
    }
    val url = field is TvFormField.Text && field.url
    OutlinedTextField(
        value,
        onValueChange,
        Modifier.fillMaxWidth().testTag(touchSettingsFormFieldTag(field.id)),
        enabled = enabled,
        label = label?.let { { Text(it) } },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = field !is TvFormField.Lines,
        minLines = if (field is TvFormField.Lines) 4 else 1,
        maxLines = if (field is TvFormField.Lines) 12 else 1,
        visualTransformation = if (field is TvFormField.Password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = when {
            field is TvFormField.Password -> KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
            // 网址键盘: 拼音输入法会把英文与句点转成中文
            url -> KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false)
            field is TvFormField.Lines -> KeyboardOptions(autoCorrectEnabled = false)
            else -> KeyboardOptions.Default
        },
    )
}

/**
 * 存不成的原因, 或按钮的结果. 明细 (测试连接的各项服务) 画法同设置页里那一组: 行首标志, 行尾成了写耗时打勾、失败画红叉.
 */
@Composable
private fun TouchSettingsFormResult(result: TvFormResult) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        result.message?.let {
            Text(
                rememberTvText(it),
                style = MaterialTheme.typography.bodyMedium,
                color = if (result.ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            )
        }
        for (detail in result.details) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                detail.icon?.let { TouchSettingsIcon(it) }
                Text(rememberTvText(detail.name), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                if (detail.ok) {
                    Text(
                        rememberTvText(detail.value),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TouchSettingsStatusIcon(if (detail.ok) TvRowStatus.Ok else TvRowStatus.Failed)
            }
        }
    }
}

/** 表单里输入框的测试标签 (按 [TvFormField.id]). */
internal fun touchSettingsFormFieldTag(fieldId: String) = "touch-settings-form-field-$fieldId"

internal const val TOUCH_SETTINGS_FORM_SAVE_TAG = "touch-settings-form-save"

private val TOUCH_SETTINGS_FORM_MAX_WIDTH = 640.dp
