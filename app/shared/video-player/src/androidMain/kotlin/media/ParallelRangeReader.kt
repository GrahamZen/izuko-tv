/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.media

import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import java.io.Closeable
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 一个已经打开的范围请求.
 */
internal interface RangeConnection : Closeable {
    /** 读到 [buffer]; 读完返回 -1. */
    fun read(buffer: ByteArray, offset: Int, length: Int): Int
}

/**
 * @param totalLength 整个资源的长度, 服务端没说 (没有 `Content-Range`, 即没按范围回) 时为 -1
 */
internal class OpenedRange(val connection: RangeConnection, val totalLength: Long)

internal fun interface RangeOpener {
    /**
     * 打开 `[start, start + length)` 这一段. [length] 为 -1 表示到资源末尾.
     */
    fun open(start: Long, length: Long): OpenedRange
}

/**
 * 把一段范围切成块, 同时最多 [maxConnections] 块在下 (平时是 [connections]), 按顺序交给读的一方.
 *
 * 每次 [open] 之后头一轮每块 [firstChunkSize], 之后每轮翻倍, 到 [chunkSize] 为止; 一轮是打开那一刻的 [maxConnections] 块 (多开着时就是多开的路数):
 * 开播 / 跳转后马上要的那几 MB 由所有连接一起下、一起到, 不用等一个连接把一整块下完 —— 连接被限速得很慢时 (非会员网盘每路几十 KB/s),
 * 一整块要等上一两分钟. 一轮的块一样大, 同时到; 大小不一的话, 排在前面的小块到了, 读的一方还得等后面的大块.
 * 读的一方可以读一块里已经到了的部分, 不用等整块下完, 所以开播不比单连接慢.
 * [maxConnections] 随时可变 (播放跟不上时多开, 见 [ThrottledSourceLoadControl.boosted]), 每读一次照它补块; 比 [connections] 多时
 * 每块按 [maxWindowBytes] 平分 (不小于 [firstChunkSize]), 各块缓冲常驻的总量不随连接数一起涨.
 * 一块下到一半断了就从断的地方重新请求, 第一次打开连不上也当场再试 (连不上的节点会被跳过, 见 [RangeHttpClients]),
 * 连续失败 [MAX_RETRIES] 次才把错误交给读的一方. [retryable] 判为不值得重试的错误 (例如 HTTP 403) 直接交出去.
 *
 * [open] / [read] / [close] 只能在同一个线程上调用 (播放器的加载线程); 各块在 [executor] 上下载.
 *
 * 每块的连接只在下这一块的线程上读和关; [close] 只是告诉各块别再下了. 读到一半的连接关掉就断了, 不能再用; 预计 [drainMillis] 内能下完的块
 * 接着下完再关, 连接回到连接池 (见 [drainForReuse]), 跳转后接着发的请求不用重新建连.
 *
 * 被压慢的连接换掉: 网盘偶尔把个别连接压到每秒十几 KB (同一段换个新连接就恢复正常), 这个连接上的块迟迟下不完, 读的一方按顺序读,
 * 就卡在它上面, 其余连接下完手上的块也只能闲着. 所以读的一方在最前面那块上累计等了 [crawlAfterMillis] 以后, 看窗口里每块此刻的速度,
 * 不到它们中位数的 1/[CRAWL_RATIO] 的, 让它断开、从下到的地方换新连接接着下 (每块最多 [MAX_CRAWL_RECONNECTS] 次, 不算失败).
 * 一块此刻的速度: 下完了取它最后那个连接的速度 (读够 [minRateSampleBytes] 的才算, 开头几十 KB 常一下就到, 不代表限速后的速度),
 * 正在下取当前连接下了 [crawlAfterMillis] 以上的速度; 少于 [MIN_RATE_PEERS] 块有速度时不判断.
 * 只跟此刻的别的块比, 不跟以前的比: 所有连接一起变慢 (非会员每路本来就只有几十 KB/s, 或者网络本身变差) 时中位数也慢, 不会换;
 * 跟以前的速度比的话, 网络变差时会把几十个连接一起断开重连, 雪上加霜.
 *
 * 日志: 读的一方等数据每满 [SLOW_WAIT_LOG_MILLIS] 记一次 (带这一块的进度和下载线程的栈); 每次下载失败、换掉慢连接、
 * 下得特别慢的块 ([SLOW_CHUNK_LOG_MILLIS])、关得慢的 [close] 也记.
 */
internal class ParallelRangeReader(
    private val opener: RangeOpener,
    private val executor: Executor,
    private val connections: Int,
    private val chunkSize: Int,
    private val firstChunkSize: Int = chunkSize,
    private val maxConnections: () -> Int = { connections },
    private val maxWindowBytes: Int = connections * chunkSize,
    /** 小范围拆给几个连接时每块至少多大 (见 [open]). */
    private val minPartBytes: Long = MIN_PART_BYTES,
    /** 不要了的块预计这么久内能下完就下完再关 (见 [drainForReuse]); 0 表示一律当场关. */
    private val drainMillis: Long = DRAIN_MILLIS,
    /** 读的一方等数据多久、一个连接下了多久之后才看它是不是被压慢了 (见类说明). */
    private val crawlAfterMillis: Long = CRAWL_AFTER_MILLIS,
    /** 下完的块在最后那个连接上读了这么多, 它的速度才算数 (见类说明). */
    private val minRateSampleBytes: Long = MIN_RATE_SAMPLE_BYTES,
    private val retryable: (IOException) -> Boolean = { true },
) {
    private class Chunk(val start: Long, val length: Int, val data: ByteArray) {
        private val lock = Object()
        private var filled = 0
        private var error: IOException? = null

        /** [error] 原样交给读的一方, 不包一层 (不值得重试的错误, 例如 HTTP 403: 播放器据异常类型判断). */
        private var errorAsIs = false

        /** 下载线程正在等一个请求的响应头 (见 [startOpening]). */
        private var opening = false

        val scheduledAt = System.nanoTime()

        /** 正在下这一块的线程, 等得久时记它的栈. 只在持有 [lock] 时改. */
        @Volatile
        var downloader: Thread? = null
            private set

        @Volatile
        var failures = 0

        @Volatile
        var cancelled = false
            private set

        /** 当前连接什么时候开始读 ([System.nanoTime]), 没有连接 (正在打开) 时为 0; 与 [readOnConnection] 一起由下载线程写, 读的一方看. */
        @Volatile
        var connectionSince = 0L

        /** 当前连接上读了多少字节. */
        @Volatile
        var readOnConnection = 0L

        /** 读的一方判定当前连接被压慢了, 下载线程读完手上这一次就断开、换新连接 (见 [ParallelRangeReader.reconnectCrawling]). */
        @Volatile
        var reconnectRequested = false

        /** 因为慢换过几次连接. */
        @Volatile
        var crawlReconnects = 0

        /** 下完时最后那个连接的速度 (字节每秒); 没下完, 或者那个连接读得太少不算数时为 -1. */
        @Volatile
        var finishedRate = -1L

        val isComplete: Boolean get() = synchronized(lock) { filled >= length }

        fun filledCount(): Int = synchronized(lock) { filled }

        fun advance(count: Int) = synchronized(lock) {
            filled += count
            lock.notifyAll()
        }

        fun fail(e: IOException, asIs: Boolean = false) = synchronized(lock) {
            error = e
            errorAsIs = asIs
            lock.notifyAll()
        }

        fun startDownload() = synchronized(lock) { downloader = Thread.currentThread() }

        /** 下载线程收工. 之后 [cancel] 不会再打断这个线程, 收工后清掉可能留下的打断标记 (线程要回线程池接着用). */
        fun finishDownload() {
            synchronized(lock) {
                downloader = null
                opening = false
            }
            Thread.interrupted()
        }

        /** 下载线程要发一个请求、等响应头; 已经取消了就返回 false, 不必发. */
        fun startOpening(): Boolean = synchronized(lock) {
            if (cancelled) return false
            opening = true
            true
        }

        fun endOpening() = synchronized(lock) { opening = false }

        /**
         * 标记取消. 还在等响应头的请求 (可能还排在 OkHttp 的队列里) 打断下载线程, OkHttp 数据源被打断时会把这个请求取消掉,
         * 别让不要了的请求占着位子、挡住读的一方接下来要的请求.
         * 已经在读的连接由下载线程读完手上这一次后自己关 (卡在读里的最多等到读超时).
         * 不能从这边关: OkHttp 的响应在别的线程正读着时关不掉 (抛 `Unbalanced enter/exit`), 之后下载线程再关也不管用了,
         * 连接一直占着, 到被回收时才关 (日志里的 `A connection … was leaked`).
         */
        fun cancel() {
            synchronized(lock) {
                cancelled = true
                if (opening) downloader?.interrupt()
                lock.notifyAll()
            }
        }

        /**
         * 等到 [offset] 之后有数据可读, 返回可读的字节数. 每等 [sliceMillis] 调一次 [onWaiting], 每等满 [SLOW_WAIT_LOG_MILLIS] 调一次 [onSlow]
         * (参数都是已等的毫秒数).
         */
        fun awaitAvailable(offset: Int, sliceMillis: Long, onWaiting: (Long) -> Unit, onSlow: (Long) -> Unit): Int = synchronized(lock) {
            val startedAt = System.nanoTime()
            var nextReport = SLOW_WAIT_LOG_MILLIS
            while (filled <= offset && error == null && !cancelled) {
                try {
                    lock.wait(sliceMillis)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("Interrupted while waiting for data")
                }
                val waited = millisSince(startedAt)
                if (filled <= offset && error == null && !cancelled) {
                    onWaiting(waited)
                    if (waited >= nextReport) {
                        onSlow(waited)
                        nextReport += SLOW_WAIT_LOG_MILLIS
                    }
                }
            }
            if (filled > offset) return filled - offset
            error?.let { if (errorAsIs) throw it else throw IOException("Failed to download bytes ${start + offset}..${start + length}", it) }
            throw InterruptedIOException("Reader closed")
        }
    }

    /** 不分块, 直接读一个连接 (请求本身就小, 或者服务端不支持范围请求). */
    private var direct: RangeConnection? = null

    private val window = ArrayDeque<Chunk>()

    /** 读完的块留下的缓冲, 给接着排的块用 (见 [schedule]); 最多留 [MAX_FREE_BUFFERS] 个. */
    private val freeBuffers = ArrayDeque<ByteArray>()
    private var nextStart = 0L
    private var end = 0L
    private var readOffset = 0
    private var remaining = 0L

    /** 本次 [open] 以来排了几块, 定下一块多大 (见 [nextChunkLength]). */
    private var scheduledCount = 0

    /** 本次 [open] 每轮排几块 (见 [nextChunkLength]): 打开那一刻的 [maxConnections]. */
    private var roundSize = 0

    /** 本次 [open] 每块固定多长 (小范围拆给几个连接时, 见 [open]); 0 表示按 [nextChunkLength] 的规则. */
    private var fixedChunkLength = 0L

    /** 资源总长, 打开时从响应里知道的或调用方给的; 不知道时为 -1. */
    var totalLength = -1L
        private set

    // 速度小结 (见 [throughputSummary]), 各下载线程累加
    private val downloadedBytes = AtomicLong()
    private val completedChunks = AtomicInteger()
    private val completedChunkBytes = AtomicLong()
    private val completedChunkNanos = AtomicLong()

    private val crawlReconnects = AtomicInteger()

    /**
     * 读的一方在 [waitedChunk] (窗口最前面那块) 上累计等了多久: 被压慢的连接也一点点给数据, 每次只等一小会儿就有,
     * 要累计着看 (见 [reconnectCrawling]).
     */
    private var waitedChunk: Chunk? = null
    private var waitedOnChunkMillis = 0L

    /** 读的一方等数据时多久醒一次看各连接的速度. */
    private val waitSliceMillis = (crawlAfterMillis / 4).coerceIn(10, WAIT_SLICE_MILLIS)

    @Volatile
    private var closed = false

    /** [open] 之后: 是否在分块并发下载 (请求本身小、或服务端不支持范围请求时为 false). */
    val isParallel: Boolean get() = direct == null

    /** 留着的空闲缓冲个数 (见 [MAX_FREE_BUFFERS]); 同 [read] 在读的线程上取. */
    internal val freeBufferCount: Int get() = freeBuffers.size

    /**
     * 打开 `[position, position + length)` ([length] 为 -1 表示到资源末尾), 返回要读的字节数, 不知道时为 -1.
     *
     * @param knownTotalLength 资源总长, 之前按范围读到过时给 (说明服务端支持范围请求): 这时各块 (包括第一块) 在第一次 [read] 时一起排出去,
     * 不先在调用线程上发一个请求问长度. 网盘每个请求首字节要两三秒, 串着问一次, 跳转后就要多等这一轮.
     * 打开后一个字节都没读就关的 (播放器读完文件尾的索引, 先在正文开头打开, 紧接着就跳到观看进度) 不发任何请求:
     * 当场排的话一整轮几十个请求刚发出就取消.
     * 小范围 (不到一块, 例如跳到文件尾读索引) 也拆给几个连接, 每块不小于 [minPartBytes]: 连接被限速时一个连接读一百多 KB 要好几秒
     */
    fun open(position: Long, length: Long, knownTotalLength: Long = -1): Long {
        scheduledCount = 0
        roundSize = limit()
        fixedChunkLength = 0
        totalLength = knownTotalLength
        if (knownTotalLength >= 0) {
            end = if (length < 0) knownTotalLength else minOf(position + length, knownTotalLength)
            remaining = (end - position).coerceAtLeast(0)
            nextStart = position
            if (remaining in 1..chunkSize.toLong()) {
                val parts = (remaining / minPartBytes).coerceIn(1, connections.toLong())
                fixedChunkLength = (remaining + parts - 1) / parts
            }
            // 第一次 read 才排 (read 开头就补满): 打开了却一个字节都不读就关的不发请求
            return remaining
        }
        if (length in 0..chunkSize.toLong()) {
            direct = openWithRetry(position, length).connection
            return length
        }
        // 不知道要读到哪、又不是从头读时 (播放器跳到文件尾读索引), 第一次请求不封口 (`bytes=p-`), 第一块只从它读一块的量:
        // 封口的范围可能越过文件末尾, 有的网盘下载节点对这种请求回整个文件 (200), 播放器的 HTTP 数据源会把前面的全读掉再给,
        // 位置靠后时要等一两分钟. 从头读时照旧封口: 从 0 开始又不封口的请求, HTTP 数据源根本不带 Range 头, 服务端回整个文件, 就分不了块了
        val firstChunk = nextChunkLength()
        val firstLength = when {
            length >= 0 -> minOf(length, firstChunk)
            position > 0 -> -1
            else -> firstChunk
        }
        val first = openWithRetry(position, firstLength)
        if (first.totalLength < 0) {
            // 服务端没按范围回 (整个文件都在这个连接里, 数据源已经跳到 position): 不能分块, 直接读.
            // 不封口的那次就是要的范围, 接着用; 封口的那次只给了一块, 重开一次要的长度
            direct = if (firstLength < 0) {
                first.connection
            } else {
                runCatching { first.connection.close() }
                openWithRetry(position, length).connection
            }
            return length
        }
        totalLength = first.totalLength
        end = if (length < 0) first.totalLength else minOf(position + length, first.totalLength)
        remaining = (end - position).coerceAtLeast(0)
        nextStart = position
        if (remaining == 0L) {
            runCatching { first.connection.close() }
            return 0
        }
        schedule(initial = first.connection)
        topUp()
        return remaining
    }

    fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        direct?.let { return it.read(buffer, offset, length) }
        if (length == 0) return 0
        if (remaining == 0L) return -1
        topUp()
        val chunk = window.first()
        if (chunk !== waitedChunk) {
            waitedChunk = chunk
            waitedOnChunkMillis = 0
        }
        val waitedBefore = waitedOnChunkMillis
        val waitStartedAt = System.nanoTime()
        val available = chunk.awaitAvailable(
            readOffset,
            waitSliceMillis,
            onWaiting = { waited -> if (waitedBefore + waited >= crawlAfterMillis) reconnectCrawling() },
            onSlow = { waited -> logSlowWait(chunk, waited) },
        )
        val waited = millisSince(waitStartedAt)
        waitedOnChunkMillis += waited
        if (waited > 0 && waitedOnChunkMillis >= crawlAfterMillis) reconnectCrawling()
        if (waited >= SLOW_WAIT_LOG_MILLIS) {
            logger.info { "Got bytes at ${chunk.start + readOffset} after waiting ${waited}ms (chunk at ${chunk.start}, ${chunk.failures} failures)" }
        }
        val count = minOf(length, available)
        System.arraycopy(chunk.data, readOffset, buffer, offset, count)
        readOffset += count
        remaining -= count
        if (readOffset >= chunk.length) {
            window.removeFirst()
            if (freeBuffers.size < MAX_FREE_BUFFERS) freeBuffers.addLast(chunk.data)
            readOffset = 0
            topUp()
        }
        return count
    }

    /**
     * 一行速度小结, 关之前取 (分块下载时才有, 否则 null): 一共下了多少、平均多快, 以及下完的块平均每块多快 ——
     * 那就是一个连接的速度, 网盘按连接限速时就是那个上限 (用户发来的日志里看得出是不是被限速).
     */
    fun throughputSummary(elapsedMillis: Long): String? {
        if (!isParallel) return null
        val bytes = downloadedBytes.get()
        val chunkNanos = completedChunkNanos.get()
        val perConnection = if (chunkNanos > 0) "${completedChunkBytes.get() * 1_000_000_000L / chunkNanos / 1024} KiB/s" else "unknown"
        val reconnects = crawlReconnects.get()
        return "downloaded ${bytes / 1024} KiB at ${if (elapsedMillis > 0) bytes * 1000 / elapsedMillis / 1024 else 0} KiB/s, " +
                "$perConnection per connection over ${completedChunks.get()} chunks" +
                if (reconnects > 0) ", $reconnects slow connections replaced" else ""
    }

    /** [chunk] 此刻的速度 (字节每秒, 见类说明), 还说不准时为 null. */
    private fun rateOf(chunk: Chunk, now: Long): Long? {
        chunk.finishedRate.takeIf { it >= 0 }?.let { return it }
        val since = chunk.connectionSince
        if (since == 0L) return null
        val elapsed = now - since
        if (elapsed < crawlAfterMillis * 1_000_000) return null
        return chunk.readOnConnection * 1_000_000_000L / elapsed
    }

    /**
     * 读的一方在最前面那块上累计等了 [crawlAfterMillis] 以上时调: 窗口里正在下、速度不到各块此刻速度中位数 1/[CRAWL_RATIO] 的块,
     * 让下载线程换个连接接着下 (见类说明).
     */
    private fun reconnectCrawling() {
        val now = System.nanoTime()
        val rates = window.mapNotNull { rateOf(it, now) }
        if (rates.size < MIN_RATE_PEERS) return
        val median = rates.sorted()[rates.size / 2]
        for (chunk in window) {
            if (chunk.finishedRate >= 0 || chunk.reconnectRequested || chunk.crawlReconnects >= MAX_CRAWL_RECONNECTS) continue
            val rate = rateOf(chunk, now) ?: continue
            if (rate * CRAWL_RATIO >= median) continue
            chunk.reconnectRequested = true
            logger.info {
                "Chunk at ${chunk.start}: its connection gets ${rate / 1024} KiB/s while chunks in the window get ${median / 1024} KiB/s " +
                        "(median of ${rates.size}), reconnecting (${chunk.readOnConnection} bytes on it)"
            }
        }
    }

    fun close() {
        val startedAt = System.nanoTime()
        closed = true
        direct?.let { connection ->
            runCatching { connection.close() }.onFailure { logger.warn { "Failed to close the direct connection: $it" } }
        }
        direct = null
        window.forEach { it.cancel() }
        window.clear()
        waitedChunk = null
        freeBuffers.clear()
        val took = millisSince(startedAt)
        if (took >= SLOW_CLOSE_LOG_MILLIS) logger.warn { "Closing took ${took}ms" }
    }

    private fun logSlowWait(chunk: Chunk, waited: Long) {
        logger.warn {
            val downloader = chunk.downloader
            val thread = if (downloader == null) {
                "no download thread"
            } else {
                "download thread ${downloader.name}: " + downloader.stackTrace.take(STACK_DEPTH).joinToString(" <- ")
            }
            "Waiting ${waited}ms for bytes at ${chunk.start + readOffset} " +
                    "(chunk at ${chunk.start}: ${chunk.filledCount()}/${chunk.length} downloaded, ${chunk.failures} failures, " +
                    "scheduled ${millisSince(chunk.scheduledAt)}ms ago); $thread"
        }
    }

    /** 在调用线程上打开, 连不上就当场再试, 规则同各块下载. */
    private fun openWithRetry(start: Long, length: Long): OpenedRange {
        var failures = 0
        while (true) {
            try {
                return opener.open(start, length)
            } catch (e: InterruptedIOException) {
                throw e
            } catch (e: IOException) {
                if (closed || Thread.currentThread().isInterrupted || !retryable(e) || ++failures > MAX_RETRIES) throw e
            }
        }
    }

    private fun limit(): Int = maxConnections().coerceAtLeast(1)

    /** 补到 [maxConnections] 块. */
    private fun topUp() {
        val limit = limit()
        while (window.size < limit && nextStart < end) schedule(initial = null)
    }

    /**
     * 下一块多大: 头一轮 [firstChunkSize], 之后每轮 ([roundSize] 块) 翻倍, 到 [chunkSize] 为止;
     * 连接比 [connections] 多时不超过 [maxWindowBytes] 的平分.
     */
    private fun nextChunkLength(): Long {
        if (fixedChunkLength > 0) return fixedChunkLength
        val round = (scheduledCount / roundSize.coerceAtLeast(1)).coerceAtMost(MAX_RAMP_ROUNDS)
        val ramped = minOf(chunkSize.toLong(), firstChunkSize.toLong() shl round)
        val limit = limit()
        if (limit <= connections) return ramped
        return minOf(ramped, (maxWindowBytes / limit).toLong().coerceAtLeast(firstChunkSize.toLong()))
    }

    private fun schedule(initial: RangeConnection?) {
        val length = minOf(nextChunkLength(), end - nextStart).toInt()
        scheduledCount++
        // 缓冲按块长分配, 一样长的才复用: 块长随连接数变 (见 nextChunkLength), 都按最大的块分配的话多开连接时常驻的缓冲跟着翻倍
        val data = freeBuffers.removeFirstOrNull()?.takeIf { it.size == length } ?: ByteArray(length)
        val chunk = Chunk(nextStart, length, data)
        nextStart += length
        window.addLast(chunk)
        executor.execute { download(chunk, initial) }
    }

    private fun download(chunk: Chunk, initial: RangeConnection?) {
        var connection = initial
        var failures = 0
        // 当前连接从什么时候开始读、读了多少: 不要这一块时估还要多久下完 (见 drainForReuse)
        var connectionSince = System.nanoTime()
        var readOnConnection = 0L
        if (initial != null) chunk.connectionSince = connectionSince
        chunk.startDownload()
        try {
            while (!chunk.isComplete && !chunk.cancelled && !closed) {
                try {
                    val filled = chunk.filledCount()
                    val current = connection ?: run {
                        // 等响应头期间取消的话会被打断 (见 Chunk.cancel), 抛 InterruptedIOException, 下面按取消处理
                        if (!chunk.startOpening()) return
                        try {
                            opener.open(chunk.start + filled, (chunk.length - filled).toLong()).connection
                        } finally {
                            chunk.endOpening()
                        }
                    }.also {
                        connection = it
                        connectionSince = System.nanoTime()
                        readOnConnection = 0
                        chunk.readOnConnection = 0
                        chunk.connectionSince = connectionSince
                    }
                    val count = current.read(chunk.data, filled, chunk.length - filled)
                    if (count < 0) throw IOException("Connection ended early at ${chunk.start + filled}")
                    chunk.advance(count)
                    downloadedBytes.addAndGet(count.toLong())
                    readOnConnection += count
                    chunk.readOnConnection = readOnConnection
                    if (chunk.reconnectRequested && !chunk.isComplete) {
                        // 被压慢的连接 (见 reconnectCrawling): 读到一半关掉就不会回连接池, 下一轮从下到的地方开新连接
                        runCatching { current.close() }
                        connection = null
                        chunk.connectionSince = 0
                        chunk.crawlReconnects++
                        chunk.reconnectRequested = false
                        crawlReconnects.incrementAndGet()
                    }
                } catch (e: IOException) {
                    connection?.let { runCatching { it.close() } }
                    connection = null
                    chunk.connectionSince = 0
                    if (chunk.cancelled || closed) return
                    chunk.failures = ++failures
                    logger.warn { "Chunk at ${chunk.start} failed at ${chunk.filledCount()}/${chunk.length} (failure $failures): $e" }
                    if (!retryable(e)) {
                        // 原样交出去: 同一个错误在调用线程上打开时就会直接抛给播放器
                        chunk.fail(e, asIs = true)
                        return
                    }
                    if (failures > MAX_RETRIES) {
                        chunk.fail(e)
                        return
                    }
                }
            }
            connection?.let { if (!chunk.isComplete) drainForReuse(chunk, it, connectionSince, readOnConnection) }
            val took = millisSince(chunk.scheduledAt)
            if (chunk.isComplete) {
                completedChunks.incrementAndGet()
                completedChunkBytes.addAndGet(chunk.length.toLong())
                completedChunkNanos.addAndGet(System.nanoTime() - chunk.scheduledAt)
                if (readOnConnection >= minRateSampleBytes) {
                    chunk.finishedRate = readOnConnection * 1_000_000_000L / (System.nanoTime() - connectionSince).coerceAtLeast(1)
                }
            }
            if (chunk.isComplete && took >= SLOW_CHUNK_LOG_MILLIS) {
                logger.info { "Chunk at ${chunk.start} (${chunk.length} bytes) took ${took}ms, $failures failures" }
            }
        } catch (e: Exception) {
            chunk.fail(e as? IOException ?: IOException(e))
        } finally {
            connection?.let { runCatching { it.close() } }
            chunk.finishDownload()
        }
    }

    /**
     * 读的一方不要这一块了 (关了, 多半是跳转), 连接正读到一半: 照这个连接到目前的速度估计 [drainMillis] 内能读完的话接着读完 (数据不用),
     * 读完的连接关的时候回到连接池. 读不完的照旧断开, 别占着连接. 最多读 [drainMillis] 的两倍, 超过就放弃.
     */
    private fun drainForReuse(chunk: Chunk, connection: RangeConnection, since: Long, readOnConnection: Long) {
        var filled = chunk.filledCount()
        val remaining = chunk.length - filled
        if (drainMillis <= 0 || remaining <= 0 || readOnConnection <= 0) return
        val elapsed = (System.nanoTime() - since).coerceAtLeast(1)
        if (remaining * elapsed / readOnConnection > drainMillis * 1_000_000) return
        val deadline = System.nanoTime() + drainMillis * 2_000_000
        while (filled < chunk.length) {
            if (System.nanoTime() > deadline) return
            val count = try {
                connection.read(chunk.data, filled, chunk.length - filled)
            } catch (e: IOException) {
                return
            }
            if (count < 0) return
            filled += count
        }
    }

    companion object {
        const val MAX_RETRIES = 3

        /** 不要了的块预计这么久内能下完就下完, 连接留着用 (见 [drainForReuse]). */
        const val DRAIN_MILLIS = 1_500L

        /** 读的一方等数据这么久、一个连接下了这么久之后, 才看它是不是被压慢了 (见类说明). */
        const val CRAWL_AFTER_MILLIS = 2_000L

        /** 连接速度不到各连接平均的这么多分之一就算被压慢了: 被压的连接每秒十几 KB, 正常的几百 KB 到 1 MB 多. */
        const val CRAWL_RATIO = 8

        /** 一块最多因为慢换几次连接, 再慢就由它下完. */
        const val MAX_CRAWL_RECONNECTS = 3

        /** 下完的块在最后那个连接上读了这么多, 它的速度才算数. */
        const val MIN_RATE_SAMPLE_BYTES = 256L * 1024

        /** 窗口里至少这么多块有速度才判断哪个连接被压慢了. */
        const val MIN_RATE_PEERS = 3

        /** 块大小最多翻几轮 (防移位溢出; 实际几轮就到 chunkSize 了). */
        private const val MAX_RAMP_ROUNDS = 16

        /** 小范围拆给几个连接时每块至少多大: 再小的话一块省下的传输时间抵不上多一个请求. */
        const val MIN_PART_BYTES = 32L * 1024

        /**
         * 空闲缓冲最多留几个. 平时读完一块紧接着就排下一块, 留一个就够. 留下的个数只增不减 (之后读完一块放一个、排一块取一个),
         * 而多开连接收回时一下会空出几十块, 所以要封顶.
         */
        const val MAX_FREE_BUFFERS = 1

        private val logger = logger<ParallelRangeReader>()

        private const val WAIT_SLICE_MILLIS = 1_000L
        private const val SLOW_WAIT_LOG_MILLIS = 5_000L
        private const val SLOW_CHUNK_LOG_MILLIS = 15_000L
        private const val SLOW_CLOSE_LOG_MILLIS = 1_000L
        private const val STACK_DEPTH = 12

        private fun millisSince(nanos: Long) = (System.nanoTime() - nanos) / 1_000_000
    }
}
