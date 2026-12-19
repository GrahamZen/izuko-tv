/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * 逐部查看弹窗读各部 ([read], 即 [TvSubscribeReviewSource.detailsOf]) 的那几次. [readIn] 照要的先后一部一部等着读好;
 * 一部开读了就在 [scope] 里读完: 换了看着的那一部、开了别的一层 (调 [readIn] 的那一次被取消) 也不从头再读, 下一次 [readIn] 接着等它
 * (新看着的那一部还没开读的当场开读, 不排在开读了的后面). 读出错的报给 [onFailed], 下一次 [readIn] 再读.
 * 只在一个线程上调 (界面的).
 */
internal class TvSubscribeReviewReads(
    private val scope: CoroutineScope,
    private val onFailed: (subjectId: Int, Exception) -> Unit = { _, _ -> },
    private val read: suspend (subjectId: Int) -> TvSubscribeReviewDetails,
) {
    private val started = HashMap<Int, Deferred<TvSubscribeReviewDetails?>>()

    /** 照 [order] 的先后把还没读好的 ([has] 为 false 的) 读上, 读好一部交给 [put] */
    suspend fun readIn(order: List<Int>, has: (Int) -> Boolean, put: (Int, TvSubscribeReviewDetails) -> Unit) {
        for (subjectId in order) {
            if (has(subjectId)) continue
            val pending = started.getOrPut(subjectId) { scope.async { readOrNull(subjectId) } }
            val details = pending.await()
            if (started[subjectId] === pending) started.remove(subjectId)
            if (details != null) put(subjectId, details)
        }
    }

    private suspend fun readOrNull(subjectId: Int): TvSubscribeReviewDetails? = try {
        read(subjectId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onFailed(subjectId, e)
        null
    }
}
