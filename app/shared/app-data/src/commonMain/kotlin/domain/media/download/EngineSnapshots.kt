/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngineKey

/**
 * 只合 [engineKey] 那一类下载的快照 ([MediaDownload.snapshot]); 这一类一份都没有时一份快照都不订.
 *
 * 每份快照带计时器 (速度均值、按秒采样), 订着就每秒醒两次; 常年在后台订着的 (如网盘离线下载服务数自己在下的有几份) 要先挑出自己那一类,
 * 不然本机几十份下载的计时器一直开着, 压在 Default 调度器上.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun MediaDownloadManager.snapshotsOfEngine(engineKey: MediaCacheEngineKey): Flow<List<DownloadSnapshot>> =
    downloads.map { list -> list.filter { it.engineKey == engineKey } }
        .distinctUntilChanged()
        .flatMapLatest { list -> if (list.isEmpty()) flowOf(emptyList()) else combine(list.map { it.snapshot }) { it.toList() } }
        .distinctUntilChanged()
