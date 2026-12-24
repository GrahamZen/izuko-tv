/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.httpdownloader

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import me.him188.ani.utils.ktor.ScopedHttpClient

/** 自己调路数的下载 ([DownloadOptions.adaptiveConcurrency]) 提示给到这么多路, 就是每条连接都很慢 (网盘非会员每条几十 KB/s). */
const val SLOW_CONNECTIONS_HINT = 16

/**
 * 每条连接都很慢的下载一起最多几段在传. 网盘非会员实测每条约 32 KB/s, 4 路到 48 路总速度一直按路数涨;
 * 64 路时遇到过下载节点整组连不上 (没排除跟路数有关), 不再往上开.
 */
const val MAX_SLOW_SEGMENTS = 48

/**
 * 所有下载一起最多几段在传, 跨下载任务.
 *
 * 每个下载各自的 [DownloadOptions.maxConcurrentSegments] 只管自己, 批量缓存一季时任务数一多, 同时在传的分段就会线性增长;
 * 而下载线程池是 cached 的 (不能设固定上限, 否则"一个任务等另一个任务"时会死锁), 阻塞线程数跟着无限涨 —— 内存、调度、系统响应都受影响.
 * 在这里封顶: 线程池仍可伸缩, 但真正在传的分段有数.
 *
 * 名额分两份, 互不占用:
 * - [normal]: 一般的下载. 每段都快, 几路就卡在设备的 CPU 与写盘上.
 * - [slow]: 每条连接都很慢的下载 (见 [SLOW_CONNECTIONS_HINT]), 最多 [MAX_SLOW_SEGMENTS] 路. 路数多而总流量小, 一段要传两三分钟,
 *   和 [normal] 共用的话会让别的下载等上几分钟才轮到.
 *
 * @param segmentClient 见 [KtorHttpDownloader] 的同名参数; 两份各用自己的那几路
 */
internal class SegmentLimits(
    maxSegments: Int,
    segmentClient: ((lane: Int) -> ScopedHttpClient)?,
) {
    private val normal = SegmentLimit(maxSegments, segmentClient)
    private val slow = SegmentLimit(maxOf(maxSegments, MAX_SLOW_SEGMENTS), segmentClient?.let { client -> { lane -> client(maxSegments + lane) } })

    fun of(options: DownloadOptions): SegmentLimit = if (options.hasSlowConnections) slow else normal
}

/** 每条连接都很慢的下载, 见 [SLOW_CONNECTIONS_HINT]. */
internal val DownloadOptions.hasSlowConnections: Boolean
    get() = adaptiveConcurrency && maxConcurrentSegments >= SLOW_CONNECTIONS_HINT

/**
 * 给 [KtorHttpDownloader] 的 client 要让每个主机放行多少个并发请求: 容得下 [maxGlobalSegments] 路一般的下载、
 * 每条连接都很慢的下载, 以及它们之外的零散请求 (探范围、列表、密钥).
 */
fun downloaderRequestsPerHost(maxGlobalSegments: Int): Int =
    maxGlobalSegments + maxOf(maxGlobalSegments, MAX_SLOW_SEGMENTS) + SPARE_REQUESTS

private const val SPARE_REQUESTS = 16

/** [SegmentLimits] 里的一份名额: 一起最多 [max] 段在传. */
internal class SegmentLimit(val max: Int, segmentClient: ((lane: Int) -> ScopedHttpClient)?) {
    private val permits = Semaphore(max)

    /** 每段一个独立的 client (见 [SegmentClients]); 没有分开的 client 时为 `null`. */
    val clients: SegmentClients? = segmentClient?.let { SegmentClients(List(max, it)) }

    suspend fun <R> withPermit(block: suspend () -> R): R = permits.withPermit { block() }
}
