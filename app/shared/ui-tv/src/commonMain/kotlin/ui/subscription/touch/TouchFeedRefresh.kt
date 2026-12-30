/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * 动态的一轮刷新 (见 [TouchSubscriptions.refresh]): 订着的每一部重取一次分集与自己的看过状态. 新的一集播出了没有照本地存着的播出时刻算
 * (见 [touchFeedItems]), 不等这里; 这里对上的是改了的播出日期、新加的集、在别处看过的集.
 *
 * 没播完的先取 (会出新集的是它们), 同时至多 [REFRESH_PARALLELISM] 部; [REFRESH_FRESH_FOR] 以内刚取过的不再取, 算取成了.
 *
 * @param fetchedAt 这一部的分集上次取的时刻, 没取过为 null
 * @param fetch 重取这一部, 返回取成了没有
 */
internal class TouchFeedRefresh(
    private val fetchedAt: suspend (subjectId: Int) -> Long?,
    private val fetch: suspend (subjectId: Int) -> Boolean,
    private val now: () -> Long,
) {
    /** 取 [subjectIds] ([finished] 是其中播完了的), 返回取成了几部; 没播完的都取过了 (都播完了的话是全部取过了) 时完成 [airingDone] */
    suspend fun run(subjectIds: List<Int>, finished: Set<Int>, airingDone: CompletableDeferred<Unit>): Int = coroutineScope {
        val permits = Semaphore(REFRESH_PARALLELISM)
        // UNDISPATCHED: 照这里的先后排队
        val started = subjectIds.sortedBy { it in finished }.map { id ->
            id to async(start = CoroutineStart.UNDISPATCHED) { permits.withPermit { isFresh(id) || fetch(id) } }
        }
        started.filter { (id, _) -> id !in finished }.ifEmpty { started }.map { it.second }.awaitAll()
        airingDone.complete(Unit)
        started.map { it.second }.awaitAll().count { it }
    }

    private suspend fun isFresh(subjectId: Int): Boolean {
        val since = now() - (fetchedAt(subjectId) ?: return false)
        return since in 0 until REFRESH_FRESH_FOR.inWholeMilliseconds
    }
}

/** 刷新时转圈转到什么时候: [airingDone] 完成就停, 至多 [REFRESH_SPIN_AT_MOST] (没取完的接着在后台取); 至少 [REFRESH_SPIN_AT_LEAST], 界面才看得到转过 */
internal suspend fun awaitFeedRefreshSpin(airingDone: CompletableDeferred<Unit>) {
    delay(REFRESH_SPIN_AT_LEAST)
    withTimeoutOrNull(REFRESH_SPIN_AT_MOST - REFRESH_SPIN_AT_LEAST) { airingDone.await() }
}

/** 刷新动态时同时重取几部: 订得多时不一下子把请求全发出去 */
internal const val REFRESH_PARALLELISM = 8

/** 分集这么久以内取过的不再取: 刚打开应用、刚刷新过就再刷新时不重复请求 */
internal val REFRESH_FRESH_FOR = 10.seconds

private val REFRESH_SPIN_AT_LEAST = 300.milliseconds
private val REFRESH_SPIN_AT_MOST = 1.seconds
