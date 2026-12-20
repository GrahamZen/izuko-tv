/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.httpdownloader

import kotlinx.coroutines.channels.Channel
import me.him188.ani.utils.ktor.ScopedHttpClient

/**
 * 同时下的几段从这里借 client, 一段传输时独占一个 (见 [KtorHttpDownloader] 的 `segmentClient`).
 *
 * 一个 client 同时发出的请求可能被挤进一条 HTTP/2 连接 (iOS 的 NSURLSession 没有只用 HTTP/1.1 的开关),
 * 按连接限速的网盘直链开几路都只有一条连接的速度; 每路一个独立的 client 才各是一条连接.
 * 先借出最久没用的: 一段的连接被压慢、换连接重下时 (见 [SegmentPace]) 落到别的 client 上.
 * 都借出去了就等有人还.
 */
internal class SegmentClients(clients: List<ScopedHttpClient>) {
    private val free = Channel<ScopedHttpClient>(Channel.UNLIMITED)

    init {
        require(clients.isNotEmpty()) { "clients must not be empty" }
        clients.forEach { free.trySend(it) }
    }

    suspend fun <R> use(block: suspend (ScopedHttpClient) -> R): R = lend(free.receive(), block)

    /** 同 [use], 但都借出去了时不等, 用 [otherwise]. */
    suspend fun <R> useIfFree(otherwise: ScopedHttpClient, block: suspend (ScopedHttpClient) -> R): R {
        val client = free.tryReceive().getOrNull() ?: return block(otherwise)
        return lend(client, block)
    }

    private suspend fun <R> lend(client: ScopedHttpClient, block: suspend (ScopedHttpClient) -> R): R {
        try {
            return block(client)
        } finally {
            free.trySend(client)
        }
    }
}
