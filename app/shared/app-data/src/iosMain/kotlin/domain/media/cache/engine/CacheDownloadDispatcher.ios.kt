/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.engine

import kotlinx.coroutines.CoroutineDispatcher
import me.him188.ani.utils.coroutines.IO_
import kotlinx.coroutines.Dispatchers

/**
 * iOS 上没有对应的线程优先级控制: 从 IO 池里只占 [CACHE_DOWNLOAD_THREADS] 个线程. 分段收数据每 8 KB 就在调度器上续一次, 不限的话
 * 几部缓存一起下能占满整个池, 读数据库、本机服务都排在后面. 收数据是挂起等网络的, 几个线程就够跑满带宽.
 */
actual fun createCacheDownloadDispatcher(): CoroutineDispatcher =
    Dispatchers.IO_.limitedParallelism(CACHE_DOWNLOAD_THREADS, "CacheDownload")

private const val CACHE_DOWNLOAD_THREADS = 4

/** iPhone 会员实测 (正式包): 16 路 17.5 MiB/s、32 路 35.5, 48 路起到顶; 32 路连续下几分钟机身就很热了, 不再往上放. */
actual val cacheMaxGlobalSegments: Int get() = 32

/** 实测 16 路时界面与数据库都不用排队, 不必从会员提示的 4 路慢慢加; 不直接从最大值开始: 宽带慢的家里几路就满了, 开多了只是挤占别人. */
actual val cacheMinStartSegments: Int get() = 16
