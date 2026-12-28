/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android.tv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import me.him188.ani.app.ui.remote.TvBackgroundServices
import me.him188.ani.app.ui.remote.TvRemoteControl

/**
 * 订阅的唤醒闹钟 (ui-tv 的 `AndroidSubscriptionWakeup` 排的: 开着后台运行、订阅有下一次要查的时刻时排) 在清单里的接收器.
 *
 * 进程被系统收掉以后, 常驻服务 ([RemoteKeepAliveService], START_STICKY) 由系统排队重启; 排得久了 (一批被杀的多、收得密时间隔翻倍)
 * 应用在后台就算空闲, 系统会把排着的重启撤掉, 订阅、Web 控制台、BT 都停到用户下次打开界面. 闹钟不跟着进程走, 照样响:
 * 由这里把应用叫起来、补起常驻服务 ([TvBackgroundServices.startsKeepAliveOnWake]); 叫醒协调器的是随进程注册的那个接收器
 * (进程本来就在时两个都收到, 常驻服务已经在跑, 再起一次没有副作用). 闹钟只响一次, 下一次由进程起来时的保底与协调器排
 * (见 ui-tv 的 `SubscriptionWakeAlarm`). 强停时系统连闹钟一起撤, 不会被叫起.
 *
 * 开机也收: 重启会清掉闹钟, 常驻服务也不会自己回来, 开着后台运行的由这里补起 ([TvBackgroundServices.startsKeepAliveOnBoot]).
 */
class SubscriptionWakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val keepAlive = TvRemoteControl.keepAliveEnabled(context)
        val starts = when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> TvBackgroundServices.startsKeepAliveOnBoot(keepAlive)
            else -> TvBackgroundServices.startsKeepAliveOnWake(keepAlive, Build.VERSION.SDK_INT)
        }
        if (!starts) return
        RemoteKeepAliveService.wake(context)
    }
}
