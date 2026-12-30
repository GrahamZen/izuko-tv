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
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.json.JSONObject
import kotlin.concurrent.Volatile

/**
 * 安卓上到点发的通知 (见 [SystemNotificationSchedule]): 每条一个带窗口的闹钟 (`setWindow`, 到点后 [WINDOW_MILLIS] 之内发; 不要精确闹钟的权限,
 * 不带窗口的 `setAndAllowWhileIdle` 系统会给到一小时; 待机深睡时等系统的维护窗口),
 * 到点由 [SystemNotificationAlarmReceiver] 发出来, 进程不在也会被拉起. 要发的内容记在本机记录里 (闹钟只带 id), 发完就删.
 * 发出来的通知 tag 是 slot (同一格替换), 通知里另放 id 与 slot ([EXTRA_ID] / [EXTRA_SLOT]), [shown] 从系统的通知列表里读回来.
 * 重启会清掉闹钟: 开机时 [restore] 照本机记录重排, 关机期间到点的当场补发; 强停也会清掉闹钟 (系统不另行通知),
 * 由调用方每次回到应用把要排的重排一遍 (同一个 id 照新的改) 补上.
 */
object AndroidSystemNotificationSchedule : SystemNotificationSchedule {
    private const val PREFS = "scheduled_system_notices"
    private const val ACTION = "me.him188.ani.app.SCHEDULED_NOTICE"
    internal const val EXTRA_ID = "izuko.schedule.id"
    internal const val EXTRA_SLOT = "izuko.schedule.slot"

    /** 到点之后多久之内发 (系统允许的最小窗口) */
    private const val WINDOW_MILLIS = 10 * 60_000L

    private val logger = logger<AndroidSystemNotificationSchedule>()

    @Volatile
    private var app: Context? = null

    /** 进程起来时调一次 (同 [AndroidSystemNotifier.install] 那一处). */
    fun install(context: Context) {
        app = context.applicationContext
    }

    override fun schedule(notification: SystemNotification, atMillis: Long, slot: String) {
        val context = app ?: return
        val record = JSONObject()
            .put("at", atMillis)
            .put("slot", slot)
            .put("title", notification.title)
            .put("body", notification.body)
            .put("group", notification.group)
            .put("payload", notification.payload)
        prefs(context).edit().putString(notification.id, record.toString()).apply()
        val alarms = context.getSystemService(AlarmManager::class.java)
        runCatching { alarms.setWindow(AlarmManager.RTC_WAKEUP, atMillis, WINDOW_MILLIS, alarmIntent(context, notification.id)) }
            .onFailure { logger.warn(it) { "Failed to schedule system notification ${notification.id}" } }
    }

    override fun post(notification: SystemNotification, slot: String) {
        post(app ?: return, notification, slot)
    }

    private fun post(context: Context, notification: SystemNotification, slot: String) {
        AndroidSystemNotifier.ensureChannel(context)
        val extras = Bundle().apply {
            putString(EXTRA_ID, notification.id)
            putString(EXTRA_SLOT, slot)
        }
        AndroidSystemNotifier.post(context, notification, tag = slot, extras = extras)
    }

    override fun cancel(ids: Collection<String>) {
        val context = app ?: return
        if (ids.isEmpty()) return
        val alarms = context.getSystemService(AlarmManager::class.java)
        val edit = prefs(context).edit()
        for (id in ids) {
            runCatching { alarms.cancel(alarmIntent(context, id)) }
            edit.remove(id)
        }
        edit.apply()
    }

    override suspend fun pending(prefix: String): Set<String> {
        val context = app ?: return emptySet()
        return withContext(Dispatchers.IO) { prefs(context).all.keys.filterTo(HashSet()) { it.startsWith(prefix) } }
    }

    override suspend fun shown(prefix: String): List<ShownSystemNotification> {
        val context = app ?: return emptyList()
        val manager = context.getSystemService(NotificationManager::class.java)
        return runCatching { manager.activeNotifications }.getOrDefault(emptyArray()).mapNotNull { status ->
            val extras = status.notification.extras
            val id = extras.getString(EXTRA_ID)?.takeIf { it.startsWith(prefix) } ?: return@mapNotNull null
            ShownSystemNotification(id, extras.getString(EXTRA_SLOT) ?: status.tag.orEmpty(), status.postTime)
        }
    }

    override fun removeShown(notifications: Collection<ShownSystemNotification>) {
        val context = app ?: return
        val manager = context.getSystemService(NotificationManager::class.java)
        notifications.forEach { manager.cancel(it.slot, AndroidSystemNotifier.NOTIFICATION_ID) }
    }

    /** 闹钟到了: 照记下的发出来 (进程可能是闹钟刚拉起的), 发完删掉记录. */
    internal fun deliver(context: Context, id: String) {
        val prefs = prefs(context)
        val record = prefs.getString(id, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        prefs.edit().remove(id).apply()
        if (record == null) return logger.warn { "Scheduled system notification $id has no record" }
        val slot = record.optString("slot", id)
        val notification = SystemNotification(
            id = id,
            title = record.optString("title"),
            body = record.optString("body").takeIf { record.has("body") && !record.isNull("body") },
            group = record.optString("group").takeIf { record.has("group") && !record.isNull("group") },
            payload = record.optString("payload"),
        )
        post(context, notification, slot)
        logger.info { "Delivered scheduled system notification $id" }
    }

    /**
     * 开机后: 记录里还没到点的重新排上闹钟, 关机期间已经到点的按时刻先后补发 (同一格后发的替换先发的, 只留最近那条).
     */
    internal fun restore(context: Context) {
        val now = System.currentTimeMillis()
        val records = prefs(context).all.mapNotNull { (id, value) ->
            val at = (value as? String)?.let { runCatching { JSONObject(it).optLong("at", 0L) }.getOrNull() } ?: return@mapNotNull null
            id to at
        }
        val (late, upcoming) = records.partition { (_, at) -> at <= now }
        val alarms = context.getSystemService(AlarmManager::class.java)
        for ((id, at) in upcoming) {
            runCatching { alarms.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW_MILLIS, alarmIntent(context, id)) }
                .onFailure { logger.warn(it) { "Failed to restore system notification $id" } }
        }
        for ((id, _) in late.sortedBy { it.second }) deliver(context, id)
        logger.info { "Restored ${upcoming.size} scheduled system notifications after boot, ${late.size} delivered late" }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 每条一个闹钟: 按 id 区分 (放在 data 里, 同一个 id 的闹钟改时刻即替换) */
    private fun alarmIntent(context: Context, id: String): PendingIntent {
        val intent = Intent(context, SystemNotificationAlarmReceiver::class.java)
            .setAction(ACTION)
            .setData(Uri.fromParts("izuko-notice", id, null))
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    internal fun idOf(intent: Intent?): String? = intent?.data?.schemeSpecificPart
}

/** 到点的闹钟与开机广播 (见 [AndroidSystemNotificationSchedule]); 清单里登记, 不导出. */
class SystemNotificationAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) return AndroidSystemNotificationSchedule.restore(context)
        val id = AndroidSystemNotificationSchedule.idOf(intent) ?: return
        AndroidSystemNotificationSchedule.deliver(context, id)
    }
}
