/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.subject

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import me.him188.ani.app.domain.foundation.LoadError
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * 一次没刷新成功的条目: 本地缓存已经显示出来了, 去 Bangumi 刷新却失败了 (连不上、超时、回 5xx…).
 *
 * @property at 失败的时刻 (毫秒)
 */
data class SubjectRefreshFailure(
    val error: LoadError,
    val at: Long,
)

/**
 * 刷新已经显示出来的条目缓存 ([refreshShown]), 并记下没刷新成功的条目 ([flow]). 只存在内存里.
 *
 * 条目流先把库里的那份发出去, 过期了再去刷新 (见 [SubjectCollectionRepository.subjectCollectionFlow]).
 * 这时刷新失败要接着用缓存: 把异常抛出去, 下游会把已经显示的页面整个换成错误页, 用到条目流的
 * 播放页、首页大图也会跟着断. 本地还没有这个条目时不经过这里, 照常报错.
 *
 * @param retryAfter 失败之后多久内不再重试. 条目流在库表每次有写入时都会再判一次要不要刷新,
 *   Bangumi 连不上时不挡一下, 就会一遍遍白等到超时.
 */
internal class SubjectRefreshFailures(
    private val retryAfter: Duration = 1.minutes,
    private val clock: () -> Long = { currentTimeMillis() },
) {
    private val logger = logger<SubjectRefreshFailures>()
    private val failures = MutableStateFlow<Map<Int, SubjectRefreshFailure>>(emptyMap())

    /** [subjectId] 最近一次没刷新成功的记录; 刷新成功或正在重试时为 `null`. */
    fun flow(subjectId: Int): Flow<SubjectRefreshFailure?> =
        failures.map { it[subjectId] }.distinctUntilChanged()

    /**
     * 刷新 [subjectId] 已经显示出来的缓存: 失败了记下来、不抛出; 上次失败还不到 [retryAfter] 就先不刷新.
     * 自己所在的协程被取消 (换页、换焦点) 时照常取消.
     */
    suspend fun refreshShown(subjectId: Int, refresh: suspend () -> Unit) {
        val last = failures.value[subjectId]
        if (last != null && clock() - last.at < retryAfter.inWholeMilliseconds) return
        failures.update { it - subjectId }
        try {
            refresh()
        } catch (e: Exception) {
            // 超时等也可能以 CancellationException 的样子从取数任务里出来: 自己还活着就当作刷新失败
            currentCoroutineContext().ensureActive()
            logger.warn { "bgm-direct: subject $subjectId 刷新失败, 接着用本地缓存: ${e::class.simpleName}: ${e.message}" }
            failures.update { it + (subjectId to SubjectRefreshFailure(LoadError.fromException(e), clock())) }
        }
    }
}
