/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import me.him188.ani.app.domain.subscription.SeriesWorks
/**
 * 「同系列作品」按番记着取到过的 (订阅详情、订阅确认的「同系列」一行): 订阅详情从播放器、详情页返回时整页重新组合, 照这份当场摆出来 ([peek]), 不晚出、
 * 不把按钮行挤动; 照旧马上再取一遍, 有变化跟着换 ([flowOf]). 没取到过的番照旧停一会儿再取 (左右翻过去的不发请求).
 * [settled] = 这一份读完了 (同系列作品: 主线各部的关联都取过了, [SeriesWorks.complete]): 记着读完的一份时, 再取先出的半截不给也不记,
 * 不从读完的退回半截 (再打开同系列列表时不先缩回去转圈、再长回来).
 */
internal class TvSubscribeSeriesSeen<T : Any>(private val settled: (T) -> Boolean = { true }) {
    private val seen = HashMap<Int, T>()
    private val lock = SynchronizedObject()

    /** [subjectId] 取到过的; 没有为 null */
    fun peek(subjectId: Int): T? = synchronized(lock) { seen[subjectId] }

    /** [subjectId] 的同系列作品: 取到过的先给、不等 [delayMillis]; 没取到过的停 [delayMillis] 再取. [fetch] 取到的都记下 */
    fun flowOf(subjectId: Int, delayMillis: Long, fetch: (Int) -> Flow<T>): Flow<T> = flow {
        val known = peek(subjectId)
        if (known != null) emit(known) else if (delayMillis > 0) delay(delayMillis)
        val keepSettled = known != null && settled(known)
        emitAll(fetch(subjectId).filter { !keepSettled || settled(it) }.onEach { works -> synchronized(lock) { seen[subjectId] = works } })
    }

    companion object {
        /** 整个进程这一份: 订阅详情重建时也在 */
        val process: TvSubscribeSeriesSeen<SeriesWorks> = TvSubscribeSeriesSeen { it.complete }
    }
}
