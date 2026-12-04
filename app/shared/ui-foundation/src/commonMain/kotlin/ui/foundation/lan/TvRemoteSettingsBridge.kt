/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.lan

// commonMain 里 @Volatile 必须显式 import: JVM/Android 编译时 kotlin.jvm.* 自动导入, 本地怎么编都过,
// 只有 CI 上 macOS 按 iOS 编 commonMain 元数据时才报 Unresolved reference 'Volatile'
import androidx.compose.material3.ListItemColors
import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.StateFlow
import kotlin.concurrent.Volatile

/**
 * TV「Web 控制台」给设置页用的动作. 设置页在 ui-settings, 够不到 ui-tv 里的 `TvRemoteControl`, 由它在启动时登记到这里;
 * 没登记 (手机 / 桌面包) 时设置页不显示对应项.
 */
object TvRemoteSettingsBridge {
    /** 重置地址: 换一个新 token, 已扫过的手机与书签全部作废 (见 `TvRemoteControl.resetAddress`). */
    @Volatile
    var resetAddress: (() -> Unit)? = null

    /** 设置 → 日志里的「性能诊断」一项 (见 ui-tv 的 `TvPerfDiagnosticsSettingsItem`); 参数是日志页列表项的配色. */
    @Volatile
    var perfDiagnosticsItem: (@Composable (ListItemColors) -> Unit)? = null

    /** 平板模式设置里的「后台运行」(同网页设置的「后台保持连接」); 电视模式不登记 (电视上在网页设置里开), 设置页就不列. */
    @Volatile
    var backgroundRunning: TvBackgroundRunningSwitch? = null
}

/**
 * 「后台运行」开关: [enabled] 开着没有 (网页设置里改了也跟着变); [set] 打开 / 关掉 (要在应用在前台时开, 常驻服务才起得来);
 * [restricted] 系统限制了应用在后台运行 (这时开了也会被停, 要用户在系统设置里放开); [openSystemSettings] 打开系统里这个应用的设置页.
 */
class TvBackgroundRunningSwitch(
    val enabled: StateFlow<Boolean>,
    val set: (Boolean) -> Unit,
    val restricted: () -> Boolean,
    val openSystemSettings: () -> Unit,
)
