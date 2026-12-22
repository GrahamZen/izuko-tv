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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.him188.ani.app.torrent.api.files.FilePriority
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn

/**
 * 一份 BT 缓存打开它那个文件的过程 ([TorrentMediaCacheEngine.FileHandle] 的状态).
 *
 * 要先拿到种子信息 (文件列表) 才知道下哪个文件. 建缓存、恢复缓存不等它就返回 (不挡存储的锁、不挡建下一集): 停在 [Phase.AwaitingMetadata],
 * 后台等到了再选文件 —— 磁力链接在节点少的网络里常要几分钟; 还在等不算失败, 启动出错是 [Phase.Failed] (报成下载失败).
 * 等到以后照最后一次 [resume] / [pause] 办 (存储建好缓存当场就调了 resume, 那时还没有文件可下); 等的时候 [close] 了
 * (删除、刷新替换), 等到也不再打开文件, 没有别的缓存在等这个种子时连下载会话一起关掉 ([onWaitEnded], [TorrentSessionWaiters]).
 */
internal class TorrentFileStartup(initial: Phase = Phase.AwaitingMetadata) {
    sealed interface Phase {
        /** 种子信息还没拿到, 后台在等 */
        data object AwaitingMetadata : Phase

        /** 拿到了; [TorrentMediaCacheEngine.FileHandle.State.handle] 为 null = 种子里没有这一集的文件 */
        class Started(val state: TorrentMediaCacheEngine.FileHandle.State) : Phase

        /** 打不开 (启动出错) */
        class Failed(val cause: Throwable?) : Phase
    }

    private val _phase = MutableStateFlow(initial)
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    /** 此刻打开着的; 还在等、打不开时为 null */
    val started: TorrentMediaCacheEngine.FileHandle.State? get() = (_phase.value as? Phase.Started)?.state

    private val lock = Mutex()

    /** 最后一次要它下 (true) 还是停 (false); 还没说过为 null */
    private var wantsRunning: Boolean? = null
    private var closed = false

    /** 后台在等种子信息的那一段; [close] 时取消 */
    var waiting: Job? = null

    /**
     * 等种子信息的这一段结束时调一次: 等到了 (或启动出错, 参数 false), 或还没等到就 [close] 了 (true). 见 [TorrentSessionWaiters]:
     * 没人再等的种子会话要关掉.
     */
    var onWaitEnded: (suspend (abandoned: Boolean) -> Unit)? = null

    /** [onWaitEnded] 调过了 (或一开始就不在等) */
    private var waitEnded = initial !is Phase.AwaitingMetadata

    /**
     * [close] 关打开着的文件 (参数是关它的那一下): 没给时当场关; 引擎给的照同一个种子还有没有缓存在等办 ([TorrentSessionWaiters.closeAfterWaiters]).
     */
    var closeOpened: (suspend (close: suspend () -> Unit) -> Unit)? = null

    suspend fun resume() = lock.withLock {
        wantsRunning = true
        started?.handle?.resume(FilePriority.NORMAL)
    }

    suspend fun pause() = lock.withLock {
        wantsRunning = false
        started?.handle?.pause()
    }

    suspend fun close() {
        var abandoned = false
        val state = lock.withLock {
            closed = true
            waiting?.cancel()
            if (!waitEnded) {
                waitEnded = true
                abandoned = true
            }
            started
        }
        if (abandoned) {
            try {
                onWaitEnded?.invoke(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn(e) { "Failed to release the torrent session nobody waits for" }
            }
        }
        state ?: return
        val closeFile: suspend () -> Unit = {
            state.sidecars?.close()
            state.handle?.close()
        }
        val deferring = closeOpened
        if (deferring != null) deferring(closeFile) else closeFile()
    }

    /**
     * 等到了结果: 已经关掉的不留 (打开的文件关上), 否则记下, 照最后一次要的下或停. 在后台那条线上调, 出错只记日志
     * (它挂在缓存存储的协程下面, 不能把存储带着取消).
     */
    suspend fun settle(result: Phase) {
        try {
            var ended = false
            val discard = lock.withLock {
                if (!waitEnded) {
                    waitEnded = true
                    ended = true
                }
                if (closed) return@withLock (result as? Phase.Started)?.state
                _phase.value = result
                val handle = (result as? Phase.Started)?.state?.handle
                when (wantsRunning) {
                    true -> handle?.resume(FilePriority.NORMAL)
                    false -> handle?.pause()
                    null -> Unit
                }
                null
            }
            if (ended) onWaitEnded?.invoke(false)
            discard ?: return
            discard.sidecars?.close()
            discard.handle?.close() ?: discard.session.closeIfNotInUse()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Failed to apply the late torrent info" }
        }
    }

    private companion object {
        private val logger = logger<TorrentFileStartup>()
    }
}
