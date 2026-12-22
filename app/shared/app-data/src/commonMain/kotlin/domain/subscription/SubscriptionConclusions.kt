/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.serialization.Serializable

/** 一次写订阅记录是谁做的 */
@Serializable
enum class SubscriptionOrigin {
    /** 本机按的、本机改收藏 */
    User,

    /** 你在别的设备上做的: 同步进来的收藏改动 (记进收藏通知)、同步进来的订阅与取消订阅 ([SubscriptionSync]) */
    UserElsewhere,

    /** 导入收藏 */
    Import,

    /** 后台记下新作、对收藏 */
    Automatic,

    /** 协调器写回 */
    Engine,
}

/**
 * R9 选版本是谁要的: [origin] 在 [requestedAtMillis] 要的. 这台电视上点的、导入的 ([userAsked]) 排在后台的补查前面、照用户按的查;
 * 别的照后台排. 跨重启; 选完清掉.
 */
@Serializable
data class SelectionRequest(val origin: SubscriptionOrigin, val requestedAtMillis: Long) {
    /** 在这台电视上按的 (用户按的、导入的): 查询照用户按的档 (站点冷却、播放页开着时也查), 全部源都查 */
    val userAsked: Boolean get() = origin == SubscriptionOrigin.User || origin == SubscriptionOrigin.Import
}
