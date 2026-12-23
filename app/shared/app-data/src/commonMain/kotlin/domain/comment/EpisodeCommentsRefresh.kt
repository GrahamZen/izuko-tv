/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.comment

import androidx.paging.PagingSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * 发出评论之后让那一集的评论重拉: 记着每一集最近用的分页源 ([track], 在 `EpisodeCommentRepository` 建分页源处),
 * 发送成功时让它们失效 ([invalidate]). 播放页与订阅动态里开着的评论列表都会重新取一次 (Bangumi 的吐槽箱一次给全部楼层),
 * 新发的那条就在里面.
 *
 * 分页源被换掉 (失效) 时自己从这里移走; 没失效就不再用的 (页面关了) 不会通知谁, 所以每集只记最近 [PER_EPISODE] 个、
 * 一共只记最近 [EPISODES] 集. 让一个已经没人用的分页源失效什么也不发生.
 */
object EpisodeCommentsRefresh {
    private const val PER_EPISODE = 4
    private const val EPISODES = 32

    /** 分集 id -> 分页源, 按记下的先后 (LinkedHashMap 保持插入顺序). */
    private val live = MutableStateFlow<Map<Long, List<PagingSource<*, *>>>>(emptyMap())

    fun track(episodeId: Long, source: PagingSource<*, *>) {
        live.update { map ->
            val sources = (map[episodeId].orEmpty() + source).takeLast(PER_EPISODE)
            // 挪到最后 = 最近用的; 超出的从最早的那集丢
            (map - episodeId + (episodeId to sources)).entries.toList().takeLast(EPISODES).associate { it.key to it.value }
        }
        source.registerInvalidatedCallback {
            live.update { map ->
                val rest = map[episodeId].orEmpty().filterNot { it === source }
                if (rest.isEmpty()) map - episodeId else map + (episodeId to rest)
            }
        }
    }

    fun invalidate(episodeId: Long) {
        live.value[episodeId]?.forEach { it.invalidate() }
    }
}
