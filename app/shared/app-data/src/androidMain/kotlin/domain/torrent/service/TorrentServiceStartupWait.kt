/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.torrent.service

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import me.him188.ani.utils.logging.debug
import me.him188.ani.utils.logging.logger

private val logger = logger<AniTorrentServiceStarter>()

/**
 * [AniTorrentServiceStarter.start] 的前一半: 注册启动广播的接收器, 照 [retry] 调 [startServiceImpl] 起 BT 服务并等广播
 * (等不到就再起, 见 [TorrentServiceStartupRetry]). 服务回了「起来了」返回; 起不成、服务回了启动失败抛 [ServiceStartException].
 */
internal suspend fun awaitTorrentServiceStartup(
    context: Context,
    filter: IntentFilter,
    startServiceImpl: () -> ComponentName?,
    retry: TorrentServiceStartupRetry,
) {
    // 与连接循环那两行一起用: 这行到 [1/4] 之间只有注册广播接收器与 startService 调用,
    // 如果这一段耗了几十秒, 那就是系统侧 (主线程 / binder) 卡住, 而不是我们没去启动
    logger.debug { "[0/4] Starting service: registering receiver." }
    val started = CompletableDeferred<Boolean>()
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            logger.debug { "[2/4] Received service startup result broadcast: $intent" }
            started.complete(intent?.getBooleanExtra(AniTorrentService.INTENT_STARTUP_EXTRA, false) == true)
        }
    }
    ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    try {
        val ok = retry.startAndAwait(
            start = {
                val startResult = try {
                    startServiceImpl()
                } catch (e: Exception) {
                    throw ServiceStartException.StartFailed(e)
                }
                if (startResult == null) throw ServiceStartException.StartFailed()
                logger.debug { "[1/4] Started service, result: $startResult" }
            },
            started = started,
        )
        if (!ok) throw ServiceStartException.StartRespondFailure()
    } finally {
        context.unregisterReceiver(receiver)
    }
}
