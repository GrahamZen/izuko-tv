/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import me.him188.ani.app.domain.media.continuation.BorrowedLineages
import me.him188.ani.app.domain.media.continuation.PlaybackLineage

/**
 * 订阅着的番开播时借给播放的线索 ([BorrowedLineages]): 当前用户档订阅着这部、订阅开着时, 整机那一份版本此刻在用的那一路
 * ([SubscribedVersion.inUse]; 指定的用指定的, 自动的用自动挑的; 还没定、查完了也定不下时没有).
 * 不论下不下载: 「只看更新」的订阅也查好了版本, 点开新一集顺着它找, 不用把数据源都搜一遍 (网盘直接列那个文件夹, 在线源只等那一个源);
 * 下载了的那几集播放先用本机那份 (缓存那一步在线索之前). 版本换了 (你改了版本) 借的跟着换.
 * 通知里「播放第 N 集」从别的版本播 (J5.2) 的那一次经 [playOnce] 记下 (只在内存里), 那一集下一次开播先顺着它, 用一次就没了; 订阅的版本不变.
 */
internal class SubscriptionBorrowedLineages(private val reads: SubscriptionReads) : BorrowedLineages {
    private val lock = SynchronizedObject()
    private val once = HashMap<Pair<Int, Int>, PlaybackLineage>()

    override suspend fun lineageOf(subjectId: Int): PlaybackLineage? {
        if (!reads.settings().enabled) return null
        return reads.subscriptions()[subjectId]?.version?.inUse?.lineage
    }

    override suspend fun onceFor(subjectId: Int, episodeId: Int): PlaybackLineage? = synchronized(lock) { once.remove(subjectId to episodeId) }

    /** [subjectId] 第 [episodeId] 集下一次开播先顺着 [lineage] (J5.2「播放第 N 集」, 只显示、不改订阅) */
    fun playOnce(subjectId: Int, episodeId: Int, lineage: PlaybackLineage) {
        synchronized(lock) { once[subjectId to episodeId] = lineage }
    }
}
