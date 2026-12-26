/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.ui.settings.framework.ConnectionTestResult
import me.him188.ani.app.ui.settings.framework.ConnectionTester
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** 一次测多个数据源的连接 (测试全部、多选后测试): 同时测 [PARALLELISM] 个, 每个最多 [TIMEOUT]. 结果写在各自的 [ConnectionTester] 里. */
@Stable
internal class SourceTestRunner(private val scope: CoroutineScope) {
    private var job: Job? = null

    /** 第几轮: 上一轮收尾时别把新一轮的 [running] 关掉 */
    private var round = 0

    var running: Boolean by mutableStateOf(false)
        private set

    fun test(testers: List<ConnectionTester>) {
        job?.cancel()
        testers.forEach { it.reset() }
        running = true
        val current = ++round
        job = scope.launch {
            try {
                val permits = Semaphore(PARALLELISM)
                supervisorScope {
                    for (tester in testers) launch { permits.withPermit { testOne(tester) } }
                }
            } finally {
                withContext(NonCancellable + Dispatchers.Main) { if (round == current) running = false }
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    private suspend fun testOne(tester: ConnectionTester) {
        val finished = try {
            withTimeoutOrNull(TIMEOUT) {
                tester.test()
                true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Connection test of ${tester.id} failed" }
            true
        }
        if (finished == null) withContext(Dispatchers.Main) {
            tester.time = Duration.INFINITE
            tester.result = ConnectionTestResult.FAILED
        }
    }

    private companion object {
        const val PARALLELISM = 8
        val TIMEOUT = 20.seconds
        val logger = logger<SourceTestRunner>()
    }
}
