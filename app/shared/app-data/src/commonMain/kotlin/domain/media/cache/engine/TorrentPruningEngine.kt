/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.him188.ani.app.domain.torrent.TorrentEngine
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.io.exists

/**
 * 启动清扫 ([TorrentMediaCacheEngine.deleteUnusedCaches]) 要 BT 服务 (列出下载引擎的种子目录): 先请求服务、等下载引擎能用, 再做 [block].
 *
 * 存储持锁清扫 (见 TorrentMediaCacheStorage), 等服务要在锁外: 应用在后台被拉起时服务可能很久都连不上 (电视睡着时一直连不上),
 * 持锁等会把这期间同一个存储的删除、新建都挡住 —— 删除卡在锁上, 片库认下之后也删不掉原缓存, 同一集两边各留一条.
 * 清扫用不着引擎时 (没有保存目录、引擎不可用, 同 [TorrentMediaCacheEngine.deleteUnusedCaches] 开头) 不等.
 */
@OptIn(EnsureTorrentEngineIsAccessible::class)
internal suspend fun <T> awaitEngineForPruning(
    engineAccess: TorrentEngineAccess,
    torrentEngine: TorrentEngine,
    token: Any,
    block: suspend () -> T,
): T {
    if (!torrentEngine.isSupported || !withContext(Dispatchers.IO_) { torrentEngine.saveDir.exists() }) return block()
    return engineAccess.withServiceRequest(token) {
        torrentEngine.getDownloader()
        block()
    }
}
