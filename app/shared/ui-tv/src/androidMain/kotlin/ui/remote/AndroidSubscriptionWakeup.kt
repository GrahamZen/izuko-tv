/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.subscription.coordinator.SubscriptionCoordinator
import me.him188.ani.app.domain.subscription.schedule.SubscriptionWakeup
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.koin.mp.KoinPlatformTools
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * 把后台运行的叫醒接到订阅下载上: 进程起来时调一次, 常驻服务重启进程时也走到这里.
 * 回到前台时告诉协调器 (见 [SubscriptionCoordinator.foregrounded]): 在等的集当场查一次, 在后台建不成的下载 (BT 服务连不上) 不用等到下一次叫醒.
 */
internal fun attachSubscriptionWakeup(context: Context) {
    val coordinator = KoinPlatformTools.defaultContext().getOrNull()?.getOrNull<SubscriptionCoordinator>() ?: return
    coordinator.attachWakeup(AndroidSubscriptionWakeup(context.applicationContext))
    val lifecycle = ProcessLifecycleOwner.get().lifecycle
    lifecycle.coroutineScope.launch {
        lifecycle.currentStateFlow
            .map { it.isAtLeast(Lifecycle.State.RESUMED) }
            .distinctUntilChanged()
            .drop(1)
            .filter { it }
            .collect { coordinator.foregrounded() }
    }
}

/**
 * 后台运行与「退出后保留 Web 控制台」共用一个开关 ([TvRemoteControl.keepAliveEnabled]): 它的前台服务保住进程和网络, 这里补上叫醒 CPU.
 *
 * 用不精确的 [AlarmManager.setAndAllowWhileIdle]: 不要权限, 休眠时也响, 系统限制频率 (安卓 12 约 9 分钟一次), 够用.
 * 这里的接收器随进程注册, 叫醒协调器; 进程没了 (常驻服务的重启又被系统撤掉) 时, app 模块 izukoTv 清单里的 `SubscriptionWakeReceiver`
 * 收同一条广播, 把应用叫起来、补起常驻服务, 进程起来后照常接着排.
 */
private class AndroidSubscriptionWakeup(private val context: Context) : SubscriptionWakeup {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val wakeLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "izuko:subscription")
        .apply { setReferenceCounted(false) }

    private val action = context.packageName + ".SUBSCRIPTION_WAKE"
    private val pendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(action).setPackage(context.packageName),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    @Volatile
    private var onWake: (() -> Unit)? = null

    init {
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    // 系统只保证 onReceive 这段醒着: 先持锁, 等循环接手
                    holdAwake(HANDOVER)
                    logger.info { "Subscription: woken by the alarm" }
                    onWake?.invoke()
                }
            },
            IntentFilter(action),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override val allowed: Boolean get() = TvRemoteControl.keepAliveEnabled(context)

    override val inForeground: Boolean
        get() = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    override fun schedule(atMillis: Long, onWake: () -> Unit) {
        this.onWake = onWake
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pendingIntent)
    }

    override fun cancel() {
        alarms.cancel(pendingIntent)
    }

    @SuppressLint("WakelockTimeout")
    override fun holdAwake(timeout: Duration) {
        wakeLock.acquire(timeout.inWholeMilliseconds)
    }

    override fun releaseAwake() {
        if (wakeLock.isHeld) wakeLock.release()
    }

    private companion object {
        val logger = logger<AndroidSubscriptionWakeup>()
        val HANDOVER = 30.seconds
    }
}
