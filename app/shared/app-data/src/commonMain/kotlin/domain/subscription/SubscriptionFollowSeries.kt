/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlin.concurrent.Volatile

/** 这台设备上订阅是不是连同系列一起跟 (见 [SubscriptionFollowSeries]) */
enum class FollowSeriesMode {
    /** 电视: 订阅弹窗里勾 */
    Never,

    /** 安卓平板: 「订阅方式」选着「播出提醒」时是, 选着「跟踪版本」时照电视 */
    WhenBasic,

    /** 手机与 iPad */
    Always,
}

/**
 * 用户订上、取消一部作品, 连同它所在系列的新作通知 (产品设计 4a「手机与 iPad」「安卓平板的播出提醒」、13): 手机、iPad 与选着「播出提醒」的安卓平板上
 * 没有订阅弹窗, 也没有单独的新作通知开关, 订阅一部就是连同它所在的系列一起跟 —— 订上时开这个系列的新作通知 ([SubscriptionNewWorks.turnOn]:
 * 已经开着的不动, 你关过的也开), 取消订阅后这个系列一部都不订着了就一起关 ([SubscriptionNewWorks.dropUnfollowed], 不记成你关的).
 * 新作照旧只通知、不替你订. 别的地方 (见 [follows]) 新作通知在订阅弹窗里勾, 这里只订与取消.
 */
class SubscriptionFollowSeries internal constructor(
    private val commands: SubscriptionCommands,
    private val newWorks: SubscriptionNewWorks,
    private val store: SubscriptionRecordStore,
) {
    /** 应用起来、数据层建好就设 (不等界面: 连着别的设备时一起来就同步), 同步来的订阅与取消 ([changedElsewhere]) 才照这个办 */
    @Volatile
    var mode: FollowSeriesMode = FollowSeriesMode.Never

    /** 此刻订阅是不是连同系列一起跟: 照 [mode] 与这台设备此刻的「订阅方式」 */
    suspend fun follows(): Boolean = when (mode) {
        FollowSeriesMode.Never -> false
        FollowSeriesMode.WhenBasic -> !store.state().device.settings.advancedOn
        FollowSeriesMode.Always -> true
    }

    /**
     * 订阅 [subjectId] (同 [SubscriptionCommands.subscribe], 记成 [SubscriptionOrigin.User]), 订上了的再 [joined]; [name] 是作品名.
     * 没订上 (已经订着、写不进) 的不开新作通知.
     */
    suspend fun subscribe(subjectId: Int, name: String): SubscribeResult {
        val result = commands.subscribe(subjectId, SubscriptionOrigin.User)
        if (result.subscribed) joined(mapOf(subjectId to name))
        return result
    }

    /** 用户刚订上了 [subjects] (作品 → 名字, 系列关系表还答不了时当系列名): 连同系列一起跟的, 开它们各自所在系列的新作通知 */
    suspend fun joined(subjects: Map<Int, String>) {
        if (subjects.isEmpty() || !follows()) return
        for ((subjectId, name) in subjects) newWorks.turnOn(subjectId, name, SubscriptionOrigin.User)
    }

    /** 取消订阅 [subjectId] (同 [SubscriptionCommands.unsubscribe]), 取消了的再 [left]. 返回取消了没有. */
    suspend fun unsubscribe(subjectId: Int): Boolean {
        val done = commands.unsubscribe(subjectId, SubscriptionOrigin.User)
        if (done) left(listOf(subjectId), SubscriptionOrigin.User)
        return done
    }

    /** 已经取消了 [subjectIds] 的订阅: 连同系列一起跟的, 看它们所在的系列, 一部都不订着了的新作通知一起关 */
    internal suspend fun left(subjectIds: Collection<Int>, origin: SubscriptionOrigin) {
        if (subjectIds.isEmpty() || !follows()) return
        for (subjectId in subjectIds) newWorks.dropUnfollowed(subjectId, origin)
    }

    /** 从别的设备同步来的 ([SubscriptionSync]): 订上了 [subscribed] (作品 → 名字)、取消了 [cancelled] 以后, 同在这台上做的一样连同系列办 */
    internal suspend fun changedElsewhere(subscribed: Map<Int, String>, cancelled: Collection<Int>) {
        if (!follows()) return
        newWorks.turnOnFor(subscribed, SubscriptionOrigin.UserElsewhere)
        left(cancelled, SubscriptionOrigin.UserElsewhere)
    }
}
