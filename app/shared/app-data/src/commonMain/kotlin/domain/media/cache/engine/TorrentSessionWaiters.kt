/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.him188.ani.app.torrent.api.TorrentSession
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn

/**
 * 各个种子有几份缓存在等它的种子信息 ([TorrentFileStartup.Phase.AwaitingMetadata]), 与它的下载会话.
 *
 * 同一个种子只开一个下载会话: 整季包的几集、边播边缓存的那一份都共用它, 而 BT 缓存都经 [TorrentMediaCacheEngine] 开会话,
 * 所以在这里按种子数 [begin] / [end] 就数得全. 种子信息还没来、最后一份在等的缓存就不要了 (删除、被刷新替换) 时把会话也关掉:
 * 不然它一直挂在 BT 服务里找节点、连 tracker, 直到应用重启. 等到了种子信息的不归这里管 (打开了文件的由文件句柄关会话).
 *
 * 会话在最后一个打开的文件关掉时跟着关, 不看有没有缓存还在等它的文件列表. 所以有缓存在等时, 别的缓存要关的这个种子的文件
 * ([closeAfterWaiters]: 刷新时换下来的旧对象, 新恢复的那份正在同一个会话上等) 记下, 等的都打开了自己的文件或不等了 ([waitEnded]) 再关:
 * 先关的话会话没了, 等的那份打不开文件, 读成下载失败.
 *
 * 键是种子数据 ([TorrentMediaCacheEngine] 给的, 同一个种子同一个键).
 */
internal class TorrentSessionWaiters {
    private class Waiting {
        var count = 0
        var session: TorrentSession? = null

        /** 等的时候要关的这个种子的文件 (见 [closeAfterWaiters]) */
        val closes = ArrayList<suspend () -> Unit>()
    }

    /** 一份缓存等完 ([end]): 不要了的最后一份要关掉的会话 [session] (没有为 null), 最后一份等完时该关了的文件 [closes] */
    class Ended(val session: TorrentSession?, val closes: List<suspend () -> Unit>)

    private val lock = Mutex()
    private val waiting = HashMap<String, Waiting>()

    /** 一份缓存开始等 [key] 这个种子的信息 */
    suspend fun begin(key: String) = lock.withLock {
        waiting.getOrPut(key) { Waiting() }.count++
    }

    /** [startup] 这一份开始等 [key] 这个种子 ([begin]): 等完时报 [waitEnded], 关打开的文件照 [closeAfterWaiters] */
    suspend fun attach(key: String, startup: TorrentFileStartup) {
        begin(key)
        startup.onWaitEnded = { abandoned -> waitEnded(key, abandoned) }
        startup.closeOpened = { close -> closeAfterWaiters(key, close) }
    }

    /** 关一份缓存打开着的 [key] 这个种子的文件 ([close]): 有缓存在等这个种子时记下, 最后一份等完再关 ([waitEnded]); 没有在等的当场关 */
    suspend fun closeAfterWaiters(key: String, close: suspend () -> Unit) {
        val deferred = lock.withLock { waiting[key]?.closes?.add(close) == true }
        if (!deferred) close()
    }

    /** 一份缓存等完 ([end]): 最后一份时先关记下的文件, 不要了的再关会话 */
    suspend fun waitEnded(key: String, abandoned: Boolean) {
        val ended = end(key, abandoned) ?: return
        for (close in ended.closes) {
            try {
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn(e) { "Failed to close a torrent file kept open for the caches waiting on it" }
            }
        }
        ended.session?.closeIfNotInUse()
    }

    /**
     * [key] 的下载会话开好了. 已经没人在等时 (开会话的那一下取消不掉, 开好时缓存已经删了) 返回 false: 调用方关掉它.
     */
    suspend fun sessionStarted(key: String, session: TorrentSession): Boolean = lock.withLock {
        val entry = waiting[key] ?: return@withLock false
        entry.session = session
        true
    }

    /**
     * 只拿种子信息开的会话 [session] (长按列文件、丢没有记录取着的文件) 用完了 (见 withTorrentInfoSession): 没有缓存在等 [key] 这个种子时关掉 (有文件开着的不关, 见 [TorrentSession.closeIfNotInUse]).
     * 在锁里关: 同一时刻开始等这个种子的缓存 ([begin]) 要么先登记上 (这里不关), 要么等它关完再开会话, 不会拿到一个正在关的会话
     */
    suspend fun closeIfNoneWaiting(key: String, session: TorrentSession) = lock.withLock {
        if (waiting[key] == null) session.closeIfNotInUse()
    }

    /**
     * 一份缓存不再等了: 等到了种子信息或启动出错 ([abandoned] 为 false), 或还没等到就不要了 (true). 不是最后一份为 null.
     * 是最后一份时给出等的时候记下要关的文件, 而且是不要了时给出该关掉的会话 (会话还没开好时为 null, 开好时由 [sessionStarted] 告诉调用方).
     */
    suspend fun end(key: String, abandoned: Boolean): Ended? = lock.withLock {
        val entry = waiting[key] ?: return@withLock null
        entry.count--
        if (entry.count > 0) return@withLock null
        waiting.remove(key)
        Ended(entry.session.takeIf { abandoned }, entry.closes.toList())
    }

    private companion object {
        private val logger = logger<TorrentSessionWaiters>()
    }
}
