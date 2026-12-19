/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.continuation

/**
 * 开播时借来顺着找的线索 (只读: 不记进线索表, 顺着它找不到照常选, 失效时什么都不忘, 同 [PlaybackLineageSelection.selectAlong]):
 * - [lineageOf]: 一部番自己没有播放线索 ([PlaybackLineageRepository] 里没记) 时借的一条 (订阅着这部番时它在用的那个版本). 用它播起来以后,
 *   播放那边照「没有线索时记下」把它记成这部番自己的线索 (PlaybackLineageExtension);
 * - [onceFor]: 这一集下一次开播先顺着的一条 (订阅通知里「播放第 N 集」从别的版本播, 产品设计 J5.2), 用一次就没了, 有自己的线索也先用它.
 */
fun interface BorrowedLineages {
    /** [subjectId] 能借的线索; 没有为 null */
    suspend fun lineageOf(subjectId: Int): PlaybackLineage?

    /** [subjectId] 第 [episodeId] 集下一次开播先顺着的线索 (取了就没了); 没有为 null */
    suspend fun onceFor(subjectId: Int, episodeId: Int): PlaybackLineage? = null

    companion object {
        val None: BorrowedLineages = BorrowedLineages { null }
    }
}
