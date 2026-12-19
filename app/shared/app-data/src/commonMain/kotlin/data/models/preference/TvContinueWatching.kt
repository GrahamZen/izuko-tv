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
 * TV 探索页「继续观看」那一行与系统主屏「继续观看」频道放什么 (设置「继续观看」), 见 [ThemeSettings.tvContinueWatching].
 * 三种都按接着看的那一集的播出时刻排, 新的在前. 「订阅」关着时后两种照 [Doing].
 */
@Serializable
enum class TvContinueWatching {
    /** 在看的番 (默认), 竖海报. */
    Doing,

    /** 这个用户档订了的番里有下一集能看的, 竖海报; 追平了的不放, 一部都没有就没有这一行. */
    Subscriptions,

    /** 同 [Subscriptions] 的那几部, 按各自的下一集画横版剧照 (同 Infuse 的「接下来」). */
    NextEpisodes,
}
