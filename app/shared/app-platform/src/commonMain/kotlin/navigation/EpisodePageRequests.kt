/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.navigation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import me.him188.ani.utils.platform.currentTimeMillis

/**
 * 点开播放页的记录: [AniNavigator.navigateEpisodeDetails] 每点开一次, 那一集换一个编号.
 *
 * 播放页里换集 (选集、自动连播、跟着电视) 不改路由, 返回栈里的那一页可能早就在播别的集. 这时再点开它路由上写的那一集, 压进去的路由与原来的相等,
 * 导航认为还是原来那一页 (连同它存着的状态), 只看路由看不出又点了一次. 播放页照这里的编号判断, 变了就回到点开的那一集 (见 PlayerPageState).
 */
@Stable
object EpisodePageRequests {
    private val ids = mutableStateMapOf<NavRoutes.EpisodeDetail, Long>()

    // 播放页把看过的编号存进返回栈条目的状态里, 进程被回收后还在: 从当前时刻数起, 不与上一个进程里的重复
    private var lastId = currentTimeMillis()

    /** 点开了 [route] */
    fun record(route: NavRoutes.EpisodeDetail) {
        ids[route] = ++lastId
    }

    /** 这个进程里最近一次点开 [route] 的编号, 没点开过是 null (进程被回收后恢复出来的播放页) */
    fun idOf(route: NavRoutes.EpisodeDetail): Long? = ids[route]
}
