/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.lan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import me.him188.ani.app.ui.foundation.dialogs.PlatformDialogProperties
import me.him188.ani.app.ui.foundation.widgets.windowSizeCap
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_danmaku_cancel
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_camera_allow
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_camera_denied
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_not_console
import org.jetbrains.compose.resources.stringResource

/**
 * 扫电视上 Web 控制台的码的全屏弹窗 (设置里扫码导入、手机连电视共用): 黑底铺满相机预览 (设备能扫码时, 见 [isQrCodeScannerSupported];
 * 没给相机权限时正中写说明与「允许」), 左上角关闭 (旁边写 [title]), 下面一张半透明的说明卡 ([card], 宽至多 480dp, 输入法弹出时让开)。
 * 认到码交给 [onScanned]; 认不认、认到后做什么由调用方定 (不是控制台的码时提示几秒见 [rememberNotConsoleHint])。
 */
@Composable
fun ConsoleQrScanDialog(
    onDismiss: () -> Unit,
    onScanned: (text: String) -> Unit,
    title: String? = null,
    card: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = PlatformDialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, usePlatformInsets = false),
    ) {
        Surface(Modifier.windowSizeCap().fillMaxSize(), color = Color.Black, contentColor = Color.White) {
            Box(Modifier.fillMaxSize()) {
                if (isQrCodeScannerSupported) {
                    QrCodeScanner(
                        onScanned = onScanned,
                        permissionDeniedContent = { requestPermission ->
                            Column(
                                Modifier.align(Alignment.Center).padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                Text(stringResource(Lang.settings_storage_backup_scan_camera_denied), textAlign = TextAlign.Center)
                                FilledTonalButton(onClick = requestPermission) {
                                    Text(stringResource(Lang.settings_storage_backup_scan_camera_allow))
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
                    Row(Modifier.align(Alignment.TopStart).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(Lang.settings_danmaku_cancel))
                        }
                        if (title != null) Text(title, style = MaterialTheme.typography.titleMedium)
                    }
                    Surface(
                        Modifier.align(Alignment.BottomCenter).padding(16.dp).widthIn(max = 480.dp).fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Black.copy(alpha = 0.6f),
                        contentColor = Color.White,
                    ) {
                        Column(
                            Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            content = card,
                        )
                    }
                }
            }
        }
    }
}

/** 认到的不是控制台的码 (或输入的不是控制台的地址): [show] 之后说明卡上提示 [NOT_CONSOLE_HINT_MILLIS] 毫秒, 自己收起 (见 [NotConsoleHintText]) */
@Stable
class NotConsoleHint {
    var visible by mutableStateOf(false)
        private set

    fun show() {
        visible = true
    }

    internal fun hide() {
        visible = false
    }
}

@Composable
fun rememberNotConsoleHint(): NotConsoleHint {
    val hint = remember { NotConsoleHint() }
    LaunchedEffect(hint.visible) {
        if (hint.visible) {
            delay(NOT_CONSOLE_HINT_MILLIS)
            hint.hide()
        }
    }
    return hint
}

/** 说明卡上那行「不是控制台的码」(提示着时才有) */
@Composable
fun NotConsoleHintText(hint: NotConsoleHint) {
    if (!hint.visible) return
    Text(
        stringResource(Lang.settings_storage_backup_scan_not_console),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.errorContainer,
    )
}

private const val NOT_CONSOLE_HINT_MILLIS = 3000L
