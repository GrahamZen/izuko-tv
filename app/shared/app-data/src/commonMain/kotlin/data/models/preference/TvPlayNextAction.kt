/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.models.preference

import kotlinx.serialization.Serializable

/**
 * 用户在系统主屏「继续观看」里添加 / 移除一张卡时改什么 (设置「订阅」里的「主屏操作」, 按用户档存在订阅文件里, 默认 [Doing]).
 * 在用户做这个操作时读, 改了设置只影响之后的操作, 已有的收藏与订阅不动. 「订阅」关着时照 [Doing].
 */
@Serializable
enum class TvPlayNextAction {
    /** 收藏 (默认): 添加 = 标成在看 (没收藏 / 想看 / 搁置的才改); 移除 = 在看的标成搁置. */
    Doing,

    /**
     * 订阅: 添加 = 照这部作品那一类的默认订阅, 不弹窗 (订着的不动); 移除 = 取消订阅 (下载留着).
     */
    Subscribe,
}
