/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

/**
 * 手机与 iPad 上的订阅 (产品设计 4a「手机与 iPad」、「新作通知」): 没有订阅弹窗, 也没有单独的新作通知开关, 订阅一部就是连同它所在的系列一起跟 ——
 * 订上时开这个系列的新作通知 ([SubscriptionNewWorks.turnOn]: 已经开着的不动, 你关过的也开), 取消订阅后这个系列一部都不订着了就一起关
 * ([SubscriptionNewWorks.dropUnfollowed], 不记成你关的). 新作照旧只通知、不替你订. 电视与安卓平板在订阅弹窗里勾, 不经这里.
 */
class SubscriptionFollowSeries internal constructor(
    private val commands: SubscriptionCommands,
    private val newWorks: SubscriptionNewWorks,
) {
    /**
     * 订阅 [subjectId] (同 [SubscriptionCommands.subscribe], 记成 [SubscriptionOrigin.User]), 订上了再开它所在系列的新作通知;
     * [name] 是作品名, 系列关系表还答不了时当系列名. 没订上 (已经订着、写不进) 的不开.
     */
    suspend fun subscribe(subjectId: Int, name: String): SubscribeResult {
        val result = commands.subscribe(subjectId, SubscriptionOrigin.User)
        if (result.subscribed) newWorks.turnOn(subjectId, name, SubscriptionOrigin.User)
        return result
    }

    /**
     * 取消订阅 [subjectId] (同 [SubscriptionCommands.unsubscribe]), 取消了再看它所在的系列: 一部都不订着了, 这个系列的新作通知一起关.
     * 返回取消了没有.
     */
    suspend fun unsubscribe(subjectId: Int): Boolean {
        val done = commands.unsubscribe(subjectId, SubscriptionOrigin.User)
        if (done) newWorks.dropUnfollowed(subjectId, SubscriptionOrigin.User)
        return done
    }
}
