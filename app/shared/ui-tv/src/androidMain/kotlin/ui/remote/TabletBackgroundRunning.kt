/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.him188.ani.app.domain.settings.SettingAdjustment
import me.him188.ani.app.domain.settings.SettingAdjustmentChoice
import me.him188.ani.app.domain.settings.SettingAdjustments
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.platform.isPhoneDevice
import me.him188.ani.app.ui.foundation.lan.TvBackgroundRunningSwitch
import me.him188.ani.app.ui.foundation.lan.TvRemoteSettingsBridge
import me.him188.ani.app.ui.foundation.tv.TvInterfaceModeGate
import me.him188.ani.app.ui.notice.TvSystemNotices
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.concurrent.Volatile

private val logger = logger<TvBackgroundRunningSwitch>()
private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

@Volatile
private var attached = false

/**
 * 平板模式的「后台运行」= 网页设置的「后台保持连接」([TvRemoteControl.keepAliveOnExit] 与它的常驻服务): 开着时退出应用进程留着,
 * 系统通知照常发、手机照常连得上; 关着时退到后台一两分钟就被系统冻结. 进程起来时调一次 (经 [TvRemoteControl.ensureStarted]).
 *
 * - 登记设置「界面」里的「后台运行」开关 ([TvRemoteSettingsBridge.backgroundRunning]). 电视模式不登记: 电视上在网页设置里开, 设置里不列.
 * - 「系统通知」从关变开 (首次打开时允许了通知权限, 或在设置里打开) 而后台运行关着: 问一次要不要打开 (经 [SettingAdjustments], 用户选了才开).
 *   选了打开时系统还限制着应用在后台运行 ([isBackgroundRestricted]), 打开系统里这个应用的设置页让用户放开.
 *   手机上不问: 手机的订阅只提醒播出, 走系统闹钟, 进程没了照样响.
 */
internal fun attachTabletBackgroundRunning(context: Context) {
    if (attached) return
    attached = true
    val app = context.applicationContext
    if (!TvInterfaceModeGate.isTabletMode(app)) return
    TvRemoteSettingsBridge.backgroundRunning = TvBackgroundRunningSwitch(
        enabled = TvRemoteControl.keepAlive,
        set = { on -> TvRemoteControl.setKeepAlive(on) },
        restricted = { isBackgroundRestricted(app) },
        openSystemSettings = { openAppSystemSettings(app) },
    )
    if (isPhoneDevice()) return
    scope.launch {
        var previous: Boolean? = null
        TvSystemNotices.enabled.collect { on ->
            if (previous == false && on && !TvRemoteControl.keepAliveOnExit()) askKeepRunning(app)
            previous = on
        }
    }
}

private fun askKeepRunning(app: Context) {
    val adjustments = runCatching { GlobalKoin.get<SettingAdjustments>() }.getOrNull() ?: return
    adjustments.ask(
        SettingAdjustment.KeepRunningInBackground(restricted = isBackgroundRestricted(app)),
        listOf(
            SettingAdjustmentChoice(SettingAdjustment.KeepRunningInBackground.KEEP) {
                withContext(Dispatchers.Main) {
                    TvRemoteControl.setKeepAlive(true)
                    if (isBackgroundRestricted(app)) openAppSystemSettings(app)
                }
            },
        ),
        // 弹之前已经开了 (网页设置里开的)、或系统通知又关了, 就不问了
        stillNeeded = { !TvRemoteControl.keepAliveOnExit() && TvSystemNotices.enabled.first() },
    )
}

/** 系统里这个应用的设置页 (电池用量、后台限制在里面). */
private fun openAppSystemSettings(app: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.packageName))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { app.startActivity(intent) }
        .onFailure { logger.info { "Failed to open app settings: $it" } }
}
