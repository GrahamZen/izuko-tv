/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

/**
 * 到点由系统发的通知: 应用不在跑也照发 (iOS 的本地通知、安卓的闹钟). 订阅的播出提醒用 (见 ui-tv 的 TouchSubscriptionReminders);
 * 与它占同一格的也可以当场发 ([post]).
 * 权限与点开同 [SystemNotifier]: 点开一条照样从 [SystemNotifier.opened] 交回它的 [SystemNotification.payload].
 *
 * 发出来的通知占 [slot] 那一格: 同一格里后发的顶掉先发的 (安卓同一个 tag 直接替换; iOS 收在同一组里, 旧的由调用方打开应用时清掉,
 * 见 [shown] / [removeShown]).
 */
interface SystemNotificationSchedule {
    /** 到 [atMillis] 发 [notification], 占 [slot] 那一格; 同一个 [SystemNotification.id] 已经排着的照新的改. */
    fun schedule(notification: SystemNotification, atMillis: Long, slot: String)

    /** 当场发 [notification], 占 [slot] 那一格. */
    fun post(notification: SystemNotification, slot: String)

    /** 撤掉排着还没发的这几条. */
    fun cancel(ids: Collection<String>)

    /** 排着还没发的里面, id 以 [prefix] 开头的. */
    suspend fun pending(prefix: String): Set<String>

    /** 发出来了、还留在系统通知里的里面, id 以 [prefix] 开头的. */
    suspend fun shown(prefix: String): List<ShownSystemNotification>

    /** 从系统通知里拿掉这几条. */
    fun removeShown(notifications: Collection<ShownSystemNotification>)
}

/** 一条留在系统通知里的: [id] 排的时候给的, [slot] 它占的那一格, [postedAtMillis] 发出来的时刻. */
data class ShownSystemNotification(val id: String, val slot: String, val postedAtMillis: Long)
