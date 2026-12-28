/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import me.him188.ani.app.domain.subscription.schedule.SubscriptionWakeup

/**
 * 订阅的唤醒闹钟: 整个应用只有这一个, 后排的盖掉先排的, 响一次就没了.
 *
 * 平时由协调器排 (经 [attachSubscriptionWakeup] 接上的 `SubscriptionWakeup`). 从进程起来到协调器第一次排之间隔着整个应用的初始化
 * (缺内存的电视上十来秒), 进程常在这时又被系统收掉, 而叫起它的那个闹钟已经响过了; 所以进程一起来先由 [guardProcessStart] 排一个保底的.
 *
 * 用不精确的 [AlarmManager.setAndAllowWhileIdle]: 不要权限, 休眠时也响, 系统限制频率 (安卓 12 约 9 分钟一次), 够用.
 */
object SubscriptionWakeAlarm {
    private val slot = SubscriptionWakeSlot()

    /** 广播的 action; 应用模块 izukoTv 清单里的 `SubscriptionWakeReceiver` 收同一条 */
    internal fun action(context: Context): String = context.packageName + ".SUBSCRIPTION_WAKE"

    internal fun set(context: Context, atMillis: Long) = slot.take { arm(context, atMillis) }

    internal fun cancel(context: Context) = slot.takeEmpty { alarms(context).cancel(pendingIntent(context)) }

    /**
     * 进程刚起来 (`Application.attachBaseContext`) 时调一次: 排一个 [SubscriptionWakeup.GUARD] 之后的闹钟, 协调器接手后由它换掉或撤掉.
     * 只在闹钟响了能把后台运行补起来的设备上排 ([TvBackgroundServices.startsKeepAliveOnWake]): 别的设备上协调器要等界面打开才接手,
     * 没有东西去撤它, 会每一刻钟白白把应用叫起来一次.
     *
     * 在单独的线程里跑, 不占冷启动的主线程. 这时日志还没配置, 出错写系统日志.
     */
    fun guardProcessStart(context: Context) {
        Thread({
            runCatching {
                // 直接读这一项, 不碰 TvRemoteControl 对象本身: 它的初始化要留到界面或常驻服务起来时
                val keepAlive = context.getSharedPreferences(TvRemoteControl.PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(TvRemoteControl.KEY_KEEP_ALIVE, false)
                if (!TvBackgroundServices.startsKeepAliveOnWake(keepAlive, Build.VERSION.SDK_INT)) return@runCatching
                slot.guard { arm(context, System.currentTimeMillis() + SubscriptionWakeup.GUARD.inWholeMilliseconds) }
            }.onFailure { Log.w("SubscriptionWakeAlarm", "Failed to arm the guard alarm at process start", it) }
        }, "subscription-wake-guard").start()
    }

    private fun alarms(context: Context) = context.getSystemService(AlarmManager::class.java)

    private fun arm(context: Context, atMillis: Long) =
        alarms(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pendingIntent(context))

    private fun pendingIntent(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(action(context)).setPackage(context.packageName),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** 那一个闹钟归谁排: 协调器排过或撤过以后, 进程起来时的保底不再盖它 (两边在不同线程上, 先后不定) */
internal class SubscriptionWakeSlot {
    private var taken = false
    private var empty = false

    /** 协调器排一个 */
    @Synchronized
    fun take(arm: () -> Unit) {
        taken = true
        empty = false
        arm()
    }

    /** 协调器撤掉; 已经撤过就不再调系统 (没开后台运行时每一轮都走到这里) */
    @Synchronized
    fun takeEmpty(cancel: () -> Unit) {
        taken = true
        if (empty) return
        cancel()
        empty = true
    }

    /** 进程起来时的保底 */
    @Synchronized
    fun guard(arm: () -> Unit) {
        if (!taken) arm()
    }
}
