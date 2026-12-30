/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import kotlinx.coroutines.suspendCancellableCoroutine
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import platform.Foundation.timeIntervalSince1970
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationTrigger
import platform.UserNotifications.UNTimeIntervalNotificationTrigger
import platform.UserNotifications.UNUserNotificationCenter
import kotlin.coroutines.resume
import kotlin.time.Clock

/**
 * iOS 上到点发的通知 (见 [SystemNotificationSchedule]): 本地通知 (定时触发), 应用不在跑也由系统发. 一个应用最多排 64 条, 多的系统丢掉最远的,
 * 由调用方控制条数. slot 是通知的 threadIdentifier (同一部收成一组), 另放在 userInfo 里 ([SLOT_KEY]), [shown] 读回来.
 * 点开同 [IosSystemNotifier] (同一个代理, payload 在同一个键下).
 */
object IosSystemNotificationSchedule : SystemNotificationSchedule {
    private const val SLOT_KEY = "izuko.slot"

    private val logger = logger<IosSystemNotificationSchedule>()

    private val center: UNUserNotificationCenter get() = UNUserNotificationCenter.currentNotificationCenter()

    override fun schedule(notification: SystemNotification, atMillis: Long, slot: String) {
        val seconds = ((atMillis - Clock.System.now().toEpochMilliseconds()) / 1000.0).coerceAtLeast(1.0)
        add(notification, slot, UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(seconds, repeats = false))
    }

    override fun post(notification: SystemNotification, slot: String) = add(notification, slot, trigger = null)

    private fun add(notification: SystemNotification, slot: String, trigger: UNNotificationTrigger?) {
        val content = IosSystemNotifier.content(notification.copy(group = slot), mapOf(SLOT_KEY to slot))
        val request = UNNotificationRequest.requestWithIdentifier(notification.id, content, trigger)
        center.addNotificationRequest(request) { error ->
            if (error != null) logger.info { "Failed to add system notification ${notification.id}: ${error.localizedDescription}" }
        }
    }

    override fun cancel(ids: Collection<String>) {
        if (ids.isEmpty()) return
        center.removePendingNotificationRequestsWithIdentifiers(ids.toList())
    }

    override suspend fun pending(prefix: String): Set<String> = suspendCancellableCoroutine { cont ->
        center.getPendingNotificationRequestsWithCompletionHandler { requests ->
            val ids = requests.orEmpty().mapNotNullTo(HashSet()) { (it as? UNNotificationRequest)?.identifier?.takeIf { id -> id.startsWith(prefix) } }
            if (cont.isActive) cont.resume(ids)
        }
    }

    override suspend fun shown(prefix: String): List<ShownSystemNotification> = suspendCancellableCoroutine { cont ->
        center.getDeliveredNotificationsWithCompletionHandler { notifications ->
            val shown = notifications.orEmpty().mapNotNull { item ->
                val notification = item as? UNNotification ?: return@mapNotNull null
                val id = notification.request.identifier.takeIf { it.startsWith(prefix) } ?: return@mapNotNull null
                val slot = notification.request.content.userInfo[SLOT_KEY] as? String ?: notification.request.content.threadIdentifier
                ShownSystemNotification(id, slot, (notification.date.timeIntervalSince1970 * 1000).toLong())
            }
            if (cont.isActive) cont.resume(shown)
        }
    }

    override fun removeShown(notifications: Collection<ShownSystemNotification>) {
        if (notifications.isEmpty()) return
        center.removeDeliveredNotificationsWithIdentifiers(notifications.map { it.id })
    }
}
