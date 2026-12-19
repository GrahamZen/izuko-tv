/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.query.QueryHold
import me.him188.ani.app.domain.media.query.QueryState

/**
 * 一个源的查询这一轮还等不等: 查完、查不成 (冷却、要过验证码、不让后台查、出错), 或被这个源自己的挡拦着 (网盘要登录、
 * 这个站这一小时的次数用完) 都不等, 选版本、顺着版本看、版本列表照其余源的结果办; 这种挡可能很久不放开, 放开了也不为它重来.
 * 只有全局的挡 (没网全停; 播放页在眼前、内存低只挡批量的) 与还在排队、在查的才等.
 */
internal val QueryState.answeredForNow: Boolean
    get() = isSettled || this is QueryState.Held && hold.ofOneSource

/** 只拦一个源 (或一个站) 的挡 */
internal val QueryHold.ofOneSource: Boolean
    get() = this is QueryHold.DriveLogin || this is QueryHold.Budget

/** 这个源这一次为什么没答上来 (写进结论与决定日志); 答上来了为 null */
internal fun QueryState.unansweredReason(): String? = when (this) {
    is QueryState.Done -> null
    is QueryState.Failed -> reason
    is QueryState.Cooling -> "the site is cooling down until $untilMillis"
    QueryState.NeedsCaptcha -> "the site wants a captcha"
    is QueryState.NotAllowed -> reason
    is QueryState.Held -> when (val hold = hold) {
        is QueryHold.DriveLogin -> "the drive needs a login"
        is QueryHold.Budget -> "the requests of the site for this hour are used up until ${hold.untilMillis}"
        else -> "held: $hold"
    }

    else -> this::class.simpleName.orEmpty()
}
