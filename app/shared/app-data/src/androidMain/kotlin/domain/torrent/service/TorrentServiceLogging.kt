/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.torrent.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.concurrent.thread

/**
 * BT 服务进程 (`:torrent_service`) 里日志什么时候配好. 系统要 [AniTorrentService] 启动后 10 秒内挂上前台通知, 而这个进程起来到服务建好之间
 * 只有 Application.onCreate: 配日志 (slf4j 找实现、logback 解析配置) 在刚装完包、代码还没编译时要好几秒, 所以这个进程在后台线程配
 * ([configureInBackground]), 服务先挂通知. 服务里第一次拿 logger 会在那个线程上初始化日志, 配好以前要写的照 [afterConfigured] 等配好再写,
 * 照样进日志文件. 没在后台配 (别的进程、测试) 时当作已经配好.
 */
object TorrentServiceLogging {
    private val gate = LoggingSetupGate()

    /** 在后台线程上做 [configure] (配日志); 做完 (出错也算) 放行等着的 */
    fun configureInBackground(configure: () -> Unit) = gate.configureInBackground(configure)

    /** 等日志配好 */
    suspend fun awaitConfigured() = gate.awaitConfigured()

    /** 日志配好了当场做 [log]; 还没配好在 [scope] 里等配好再做 */
    fun afterConfigured(scope: CoroutineScope, log: () -> Unit) = gate.afterConfigured(scope, log)
}

/** [TorrentServiceLogging] 的做法: 没开始配 ([configureInBackground]) 时当作已经配好 */
internal class LoggingSetupGate {
    @Volatile
    private var pending: CompletableDeferred<Unit>? = null

    fun configureInBackground(configure: () -> Unit) {
        val done = CompletableDeferred<Unit>()
        pending = done
        thread(name = "TorrentServiceLogging") {
            try {
                configure()
            } finally {
                done.complete(Unit)
            }
        }
    }

    suspend fun awaitConfigured() {
        pending?.await()
    }

    fun afterConfigured(scope: CoroutineScope, log: () -> Unit) {
        val done = pending
        if (done == null || done.isCompleted) log() else scope.launch { done.await(); log() }
    }
}
