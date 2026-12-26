/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 安卓平板的后台刷新 ([BackgroundRefresh] 的叫醒那一层, 同 iOS 的 IosBackgroundRefresh): 进程活着时每隔 [interval] 用不精确的闹钟
 * ([AlarmManager.setAndAllowWhileIdle]: 不要权限, 休眠时也响, 系统限频) 叫醒一次, 应用不在前台时把登记的活跑一遍 (取反馈的回复、发系统通知),
 * 跑的时候拿着唤醒锁.
 *
 * 接收器随进程注册、不进清单: 进程没了闹钟白响. 退出 Izuko 后还要一直查, 靠「后台运行」(= 网页设置的「后台保持连接」) 的常驻服务把进程留着
 * (同订阅的后台运行, 见 ui-tv 的 AndroidSubscriptionWakeup); 没开的由系统每天拉起来查一次 (见 ui-tv 的 BackgroundRefreshJobService).
 */
object AndroidBackgroundRefresh : BackgroundRefresh.Scheduler {
    private val logger = logger<AndroidBackgroundRefresh>()

    @Volatile
    private var context: Context? = null

    @Volatile
    private var pendingIntent: PendingIntent? = null

    @Volatile
    override var interval: Duration = 30.minutes
        private set

    @Volatile
    override var lastSubmitText: String? = null
        private set

    override fun setInterval(value: Duration) {
        interval = value
        schedule()
    }

    /**
     * 开始: 注册接收器、排第一次. [isActive] 为 true (应用在前台) 时叫醒了也不跑, 只排下一次. 一个进程一次.
     */
    fun install(context: Context, scope: CoroutineScope, isActive: () -> Boolean) {
        if (this.context != null) return
        val app = context.applicationContext
        this.context = app
        val action = app.packageName + ".BACKGROUND_REFRESH"
        pendingIntent = PendingIntent.getBroadcast(
            app, 0, Intent(action).setPackage(app.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val wakeLock = app.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "izuko:background-refresh")
            .apply { setReferenceCounted(false) }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                // 先排下一次: 这一次跑挂了也不断
                schedule()
                if (isActive()) return
                wakeLock.acquire((BackgroundRefresh.DEFAULT_BUDGET + 5.seconds).inWholeMilliseconds)
                scope.launch {
                    try {
                        BackgroundRefresh.runAll("alarm")
                    } finally {
                        wakeLock.release()
                    }
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            app.registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag") // 33 以前没有这个参数; 闹钟的 Intent 指定了本包
            app.registerReceiver(receiver, IntentFilter(action))
        }
        BackgroundRefresh.scheduler = this
        schedule()
    }

    override fun schedule(): Boolean {
        val context = context ?: return false
        val intent = pendingIntent ?: return false
        val at = SystemClock.elapsedRealtime() + interval.inWholeMilliseconds
        val accepted = runCatching {
            context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, intent)
        }.isSuccess
        lastSubmitText = "at ${currentTimeMillis()}, earliest in ${interval.inWholeMinutes} min, accepted $accepted"
        logger.info { "Background refresh scheduled: $lastSubmitText" }
        return accepted
    }
}
