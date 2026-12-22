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
import kotlinx.coroutines.Runnable
import me.him188.ani.utils.httpdownloader.DownloadTestKnobs
import kotlin.coroutines.CoroutineContext

/** 测试包: 占几个线程运行时可切 (见 [DownloadTestKnobs.useThreads]), 默认 4 个. */
actual fun createCacheDownloadDispatcher(): CoroutineDispatcher = object : CoroutineDispatcher() {
    override fun dispatch(context: CoroutineContext, block: Runnable) = DownloadTestKnobs.cacheDispatcher.dispatch(context, block)
}
