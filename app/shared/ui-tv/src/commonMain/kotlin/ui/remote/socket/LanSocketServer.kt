/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote.socket

import io.ktor.network.selector.SelectorManager
import io.ktor.network.sockets.InetSocketAddress
import io.ktor.network.sockets.ServerSocket
import io.ktor.network.sockets.Socket
import io.ktor.network.sockets.aSocket
import io.ktor.network.sockets.openReadChannel
import io.ktor.network.sockets.openWriteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.readByteArray
import io.ktor.utils.io.readUTF8Line
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.him188.ani.app.domain.foundation.ForegroundListenerRefresh
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

/**
 * 开在局域网上的小 HTTP 服务: 一问一答就断开, 正文按 Content-Length 读. 给没有 Web 控制台的端 (iOS) 用: 调试接口 (DebugConsole) 与
 * 给别的设备同步用的几个接口 (SyncOnlyServer). 从 [serve] 起, 到它被取消为止.
 *
 * 应用在后台被挂起时系统会收回监听 socket: 回到前台时在原端口上重新监听 (见 [ForegroundListenerRefresh]).
 *
 * @param name 日志里叫什么
 * @param maxBodyBytes 正文最多收这么多, 再长的截断
 * @param lanAddress 本机在局域网上的地址, 换了 Wi-Fi 会变 (隔一会儿重新取); 没给时照系统选的出站网卡
 * @param onReachable 开始监听了 (含重新监听)、地址变了时调: 此刻的地址 (没连局域网为 null) 与端口
 * @param respond 答一次请求; null 按 404 回
 */
internal class LanSocketServer(
    private val name: String,
    private val maxBodyBytes: Int,
    private val lanAddress: (suspend () -> String?)? = null,
    private val onReachable: suspend (host: String?, port: Int) -> Unit,
    private val respond: suspend (LanSocketRequest) -> LanSocketResponse?,
) {
    private val logger = logger("LanSocketServer")

    /** 此刻的监听 socket */
    @Volatile
    private var listening: ServerSocket? = null

    /** 先试 [port], 被占了就随便挑一个; [onPort] = 定下来的是哪个 (存起来, 下次地址不变). 一个都监听不了时返回, 否则一直服务到被取消. */
    suspend fun serve(port: Int, onPort: suspend (Int) -> Unit) {
        val selector = SelectorManager(Dispatchers.IO_)
        try {
            val server = listen(selector, port) ?: listen(selector, 0) ?: return
            listening = server
            val actual = (server.localAddress as InetSocketAddress).port
            onPort(actual)
            logger.info { "$name listening on port $actual" }
            ForegroundListenerRefresh.register { listening?.close() }.use { accept(selector, server, actual) }
        } finally {
            listening?.let { runCatching { it.close() } }
            listening = null
            selector.close()
        }
    }

    private suspend fun accept(selector: SelectorManager, initial: ServerSocket, port: Int) = coroutineScope {
        var server = initial
        // 第几次开始监听: 变了就再报一次地址
        val rounds = MutableStateFlow(0)
        launch {
            var reported: Pair<String?, Int>? = null
            while (isActive) {
                val round = rounds.value
                val host = if (lanAddress != null) lanAddress.invoke() else outboundAddress(selector)
                if (reported != host to round) {
                    reported = host to round
                    logger.info { "$name reachable at ${host ?: "(no LAN address)"}:$port" }
                    onReachable(host, port)
                }
                withTimeoutOrNull(ADDRESS_REFRESH) { rounds.first { it != round } }
            }
        }
        while (isActive) {
            val socket = try {
                server.accept()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logger.warn(e) { "$name listener failed, rebinding port $port" }
                runCatching { server.close() }
                var rebound: ServerSocket? = null
                while (rebound == null) {
                    delay(REBIND_DELAY)
                    rebound = listen(selector, port)
                }
                server = rebound
                listening = rebound
                rounds.update { it + 1 }
                continue
            }
            launch {
                try {
                    answer(socket)
                } finally {
                    socket.close()
                }
            }
        }
    }

    private suspend fun listen(selector: SelectorManager, port: Int): ServerSocket? = try {
        aSocket(selector).tcp().bind("0.0.0.0", port) { reuseAddress = true }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        logger.warn(e) { "$name cannot listen on port $port" }
        null
    }

    private suspend fun answer(socket: Socket) {
        val input = socket.openReadChannel()
        val output = socket.openWriteChannel(autoFlush = false)
        try {
            val (line, body) = withTimeoutOrNull(REQUEST_TIMEOUT) { readHead(input) } ?: return
            val request = parseLanSocketRequest(line, body)
            val response = try {
                request?.let { respond(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // 路径里可能有口令, 不进日志
                logger.warn(e) { "$name request ${request?.path?.substringAfter('/')} failed" }
                LanSocketResponse.json(
                    buildJsonObject {
                        put("ok", false)
                        put("message", e.toString())
                    },
                    500,
                )
            }
            write(output, response ?: LanSocketResponse.text("not found", 404))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.warn(e) { "$name connection failed" }
        } finally {
            runCatching { output.flushAndClose() }
        }
    }

    /** 请求行与正文 (按 Content-Length 读); 连接没发东西就断了为 null. */
    private suspend fun readHead(input: ByteReadChannel): Pair<String, String>? {
        val line = input.readUTF8Line(MAX_LINE_LENGTH) ?: return null
        var length = 0
        while (true) {
            val header = input.readUTF8Line(MAX_LINE_LENGTH) ?: break
            if (header.isEmpty()) break
            if (header.substringBefore(':').trim().equals("content-length", ignoreCase = true)) {
                length = header.substringAfter(':').trim().toIntOrNull() ?: 0
            }
        }
        val body = if (length > 0) input.readByteArray(length.coerceAtMost(maxBodyBytes)).decodeToString() else ""
        return line to body
    }

    private suspend fun write(output: ByteWriteChannel, response: LanSocketResponse) {
        val reason = when (response.status) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Error"
        }
        val head = "HTTP/1.1 ${response.status} $reason\r\n" +
                "Content-Type: ${response.contentType}\r\n" +
                "Content-Length: ${response.body.size}\r\n" +
                "Cache-Control: no-store\r\n" +
                "Connection: close\r\n\r\n"
        output.writeFully(head.encodeToByteArray())
        output.writeFully(response.body)
    }

    /**
     * 系统选的出站网卡的地址: 连一个 UDP socket 到外网地址 (不发包), 读它的本机地址. 开着 VPN 时是 VPN 的.
     * 目标不在局域网里, iOS 不弹本地网络权限; 别人连进来的 TCP 也不需要那个权限.
     */
    private suspend fun outboundAddress(selector: SelectorManager): String? {
        val socket = try {
            aSocket(selector).udp().connect(InetSocketAddress("8.8.8.8", 53))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return null
        }
        val host = try {
            (socket.localAddress as? InetSocketAddress)?.hostname
        } finally {
            socket.close()
        }
        return host?.takeIf { it.isNotEmpty() && ':' !in it && it != "0.0.0.0" && !it.startsWith("127.") }
    }

    private companion object {
        const val MAX_LINE_LENGTH = 16 * 1024
        val REQUEST_TIMEOUT = 30.seconds
        val ADDRESS_REFRESH = 30.seconds
        val REBIND_DELAY = 2.seconds
    }
}
