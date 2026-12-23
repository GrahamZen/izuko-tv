/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.httpdownloader

import kotlinx.io.IOException
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * 一次下载里各分段连接此刻的速度, 用来认出被压慢的连接.
 *
 * 网盘偶尔把个别连接压到每秒十几 KB, 同一段换个新连接就恢复正常. 这样的连接上的分段要下好几分钟, 占着一个并发名额,
 * 整个下载最后还要等它. 所以一段的连接下了 [crawlAfter] 以上、速度不到别的段此刻速度中位数的 1/[CRAWL_RATIO] 时,
 * 断开重下这一段 (见 [KtorHttpDownloader.downloadSegments]).
 * 别的段: 正在下、也下了 [crawlAfter] 以上的, 加上 [recent] 内下完、读了 [minSampleBytes] 以上的 (开头几十 KB 常一下就到,
 * 不代表限速后的速度); 少于 [MIN_PEERS] 个时不判断.
 * 只跟此刻的别的段比, 不跟以前的比: 所有连接一起变慢 (非会员每路本来就只有几十 KB/s, 或者网络本身变差) 时中位数也慢, 不会重下;
 * 跟以前比的话, 网络变差时会把所有段一起断开重连, 雪上加霜.
 * 判断一个连接时, 它的时长不含等限速与让路的时间 (见 [DownloadThroughputGate]), 那是这边自己压的. 拿来比的别的段反过来, 从发出请求算到此刻
 * (下完的算到下完), 什么都不扣: 这边停着不读时数据照样收进内存 (iOS 的网络层收多少存多少), 再读时一下就读完, 只算读的时间会得出每秒几十 MB,
 * 正常的连接全成了慢的. 这样算只会偏低, 不会比真实的快.
 */
@OptIn(ExperimentalAtomicApi::class)
class SegmentPace(
    private val crawlAfter: Duration = CRAWL_AFTER,
    private val minSampleBytes: Long = MIN_SAMPLE_BYTES,
    private val recent: Duration = RECENT,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    /** 一段正在下的那个连接: 下这一段的协程写进度, 别的段判断时读. */
    inner class Probe internal constructor(private val requestedAt: TimeMark) {
        private val bytes = AtomicLong(0L)
        private val activeNanos = AtomicLong(0L)

        /** 这个连接到现在读了 [bytes], 用了 [active] (不含限速等待). */
        fun update(bytes: Long, active: Duration) {
            this.bytes.store(bytes)
            activeNanos.store(active.inWholeNanoseconds)
        }

        /** 下了 [crawlAfter] 以上才有速度 (字节每秒). */
        internal fun rate(): Long? {
            val nanos = activeNanos.load()
            if (nanos < crawlAfter.inWholeNanoseconds) return null
            return bytes.load() * 1_000_000_000L / nanos
        }

        /** 别的段拿它来比时的速度: 从发出请求算起 (见 [SegmentPace]). 正在下的下了 [crawlAfter] 以上才有 */
        internal fun runningPeerRate(): Long? = if (rate() == null) null else rateSinceRequested()

        internal fun finishedPeerRate(): Long? = if (bytes.load() < minSampleBytes) null else rateSinceRequested()

        private fun rateSinceRequested(): Long? {
            val nanos = maxOf(requestedAt.elapsedNow().inWholeNanoseconds, activeNanos.load())
            return if (nanos <= 0) null else bytes.load() * 1_000_000_000L / nanos
        }
    }

    private class Finished(val at: TimeMark, val rate: Long)

    private val active = AtomicReference<List<Probe>>(emptyList())
    private val finished = AtomicReference<List<Finished>>(emptyList())

    /** 一段开始在一个新连接上下, 请求是 [requestedAt] 发出的. */
    fun start(requestedAt: TimeMark = timeSource.markNow()): Probe = Probe(requestedAt).also { probe -> change(active) { it + probe } }

    /** 这个连接不下了; [completed] 为 true 表示这一段下完了, 它的速度算进别的段的比较里. */
    fun finish(probe: Probe, completed: Boolean) {
        change(active) { list -> list.filter { it !== probe } }
        if (!completed) return
        val rate = probe.finishedPeerRate() ?: return
        val entry = Finished(timeSource.markNow(), rate)
        change(finished) { list -> (list.filter { it.at.elapsedNow() <= recent } + entry).takeLast(MAX_FINISHED) }
    }

    /** [probe] 的连接被压慢了时返回别的段此刻速度的中位数 (字节每秒), 没有被压慢或还说不准时为 null. */
    fun crawlingAgainst(probe: Probe): Long? {
        val rate = probe.rate() ?: return null
        val peers = active.load().filter { it !== probe }.mapNotNull { it.runningPeerRate() } +
                finished.load().filter { it.at.elapsedNow() <= recent }.map { it.rate }
        if (peers.size < MIN_PEERS) return null
        val median = peers.sorted()[peers.size / 2]
        return median.takeIf { rate * CRAWL_RATIO < it }
    }

    private inline fun <T> change(ref: AtomicReference<T>, transform: (T) -> T) {
        while (true) {
            val old = ref.load()
            if (ref.compareAndSet(old, transform(old))) return
        }
    }

    companion object {
        val CRAWL_AFTER = 3.seconds

        /** 下完的段在这么久之内才拿来比. */
        val RECENT = 10.seconds

        /** 连接速度不到别的段中位数的这么多分之一就算被压慢了: 被压的连接每秒十几 KB, 正常的几百 KB 到 1 MB 多. */
        const val CRAWL_RATIO = 8

        const val MIN_SAMPLE_BYTES = 256L * 1024
        const val MIN_PEERS = 2

        /** 最多记几个下完的段. */
        private const val MAX_FINISHED = 16

        /** 一段最多因为慢重下几次, 之后就由它下完. */
        const val MAX_CRAWL_RETRIES = 3
    }
}

/** 这一段的连接被压慢了 (见 [SegmentPace]), 断开重下. */
internal class SegmentConnectionCrawlingException(message: String) : IOException(message)
