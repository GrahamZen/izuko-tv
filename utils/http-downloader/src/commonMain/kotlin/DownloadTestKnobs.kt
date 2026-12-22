/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.httpdownloader

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import me.him188.ani.utils.coroutines.IO_
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/** 测试包: 缓存下载的几个条件运行时可调, 一个包对比完. 默认值同正式代码. */
@OptIn(ExperimentalAtomicApi::class)
object DownloadTestKnobs {
    const val DEFAULT_MAX = 16
    const val DEFAULT_THREADS = 4

    /** 所有下载一起最多几段在传. */
    @Volatile
    var max: Int = DEFAULT_MAX
        private set

    @Volatile
    var limiter: Semaphore = Semaphore(DEFAULT_MAX)
        private set

    /** 每个下载固定几路, 不自动调; null = 自动调. */
    @Volatile
    var fixed: Int? = null

    /** 自动调从几路起; null = 上次学到的或提示给的. */
    @Volatile
    var start: Int? = null

    /** 缓存下载占几个线程; 0 = 直接用共用的 IO 池. */
    @Volatile
    var threads: Int = DEFAULT_THREADS
        private set

    @Volatile
    var cacheDispatcher: CoroutineDispatcher = Dispatchers.IO_.limitedParallelism(DEFAULT_THREADS)
        private set

    val receivedBytes = AtomicLong(0L)
    val active = AtomicInt(0)
    val segmentsDone = AtomicInt(0)
    val crawls = AtomicInt(0)
    val failures = AtomicInt(0)

    fun useMax(value: Int) {
        max = value
        limiter = Semaphore(value)
    }

    fun useThreads(value: Int) {
        threads = value
        cacheDispatcher = if (value <= 0) Dispatchers.IO_ else Dispatchers.IO_.limitedParallelism(value)
    }
}
