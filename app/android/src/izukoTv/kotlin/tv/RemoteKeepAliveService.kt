/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import me.him188.ani.R
import me.him188.ani.app.ui.foundation.tv.TvInterfaceModeGate
import me.him188.ani.app.ui.remote.TvRemoteControl
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn

/**
 * Web 控制台「退出 Ani 后保留」(网页设置里的开关, 默认关, 见 TvRemoteControl.keepAliveOnExit) 的前台服务, 只为抬高进程优先级:
 * 只剩网页服务的后台进程在别的应用要内存时最先被回收 (实测正式版 status=9 importance=400), 进程一死手机就连不上.
 * 真被回收了系统会按 START_STICKY 重启本服务: 这时顺带把 Web 控制台的监听起起来 (没有界面, 网页照样能连, 能「切到前台」拉起 Ani).
 * Android 12 起只在 Ani 在前台时启动 (后台起不了前台服务), 更早的系统后台也启动; 开关一关就停. 强制停止 / 覆盖安装挡不住.
 */
class RemoteKeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!TvRemoteControl.keepAliveEnabled(applicationContext)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val started = runCatching {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, buildNotification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
            )
        }.onFailure { logger.warn(it) { "Failed to start remote keep-alive foreground service" } }.isSuccess
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        // 被回收后由系统重启进来的: 没有界面, 把 Web 控制台的监听起起来 (界面在时这是空操作)
        TvRemoteControl.keepAliveService = { on -> set(applicationContext, on) }
        TvRemoteControl.ensureStarted(applicationContext)
        installTorrentServiceRevive(applicationContext)
        logger.info { "Remote keep-alive foreground service running" }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        // 平板模式下这个开关叫「后台运行」(设置里也有), 通知照它说; 电视上是网页设置的「后台保持连接」
        val tablet = TvInterfaceModeGate.isTabletMode(this)
        val name = getString(if (tablet) R.string.service_tablet_background_running_name else R.string.service_remote_keep_alive_name)
        val text = getString(if (tablet) R.string.service_tablet_background_running_text else R.string.service_remote_keep_alive_text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // 每次都建: 渠道已在时只改名字 (换了界面模式、换了应用语言)
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_MIN))
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(name)
            .setContentText(text)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    companion object {
        private val logger = logger<RemoteKeepAliveService>()
        private const val CHANNEL_ID = "remote_keep_alive"
        private const val NOTIFICATION_ID = 41893

        /** 这个进程里常驻服务在跑 (已经是前台服务): 这时应用不算在后台, 能用 `startService` 起别的服务 (见 [AndroidTorrentServiceRevive]) */
        @Volatile
        var running: Boolean = false
            private set

        /**
         * 订阅的唤醒闹钟叫起应用时补起常驻服务 (见 [SubscriptionWakeReceiver]): 先用 `startService` (没有「10 秒内要变成前台服务」的死线,
         * 冷启动慢的包也不会被系统杀掉), 系统不让 (应用算在后台) 再用 `startForegroundService`.
         */
        fun wake(context: Context) {
            val intent = Intent(context, RemoteKeepAliveService::class.java)
            try {
                context.startService(intent)
            } catch (e: IllegalStateException) {
                logger.info { "Remote keep-alive: startService refused in the background ($e), starting as a foreground service" }
                runCatching { ContextCompat.startForegroundService(context, intent) }
                    .onFailure { logger.warn(it) { "Failed to start remote keep-alive service on wake" } }
            }
        }

        /** 起 / 停常驻服务 (TvRemoteControl.keepAliveService 调); Android 12 起只在 Ani 在前台时起. */
        fun set(context: Context, on: Boolean) {
            val intent = Intent(context, RemoteKeepAliveService::class.java)
            if (on) {
                runCatching { ContextCompat.startForegroundService(context, intent) }
                    .onFailure { logger.warn(it) { "Failed to start remote keep-alive service" } }
            } else {
                context.stopService(intent)
            }
        }
    }
}
