/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.torrent.service

import androidx.lifecycle.Lifecycle
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * 用户在 BT 服务的通知里按了「停止」的记号. 服务进程按停止时记下, 应用进程在服务断开时读它, 分得清是用户停的还是被系统杀掉的.
 * 两个进程都要读得到, 应用进程不在时按的也要记得 (安卓上是缓存目录里的一个文件, 见 `TorrentServiceUserStop`). 应用回到前台时去掉.
 */
interface TorrentServiceStopMark {
    fun isMarked(): Boolean
    fun clear()
}

/**
 * BT 服务的连接该处在什么状态 ([decisions]; 安卓的 `TorrentServiceConnectionManager` 照它设连接的生命周期):
 *
 * - 应用在前台: 要用 BT (有请求、有后台请求或有没下完的 BT 任务, 暂停的也算) 时 [Lifecycle.State.RESUMED] (保持连接, 没连上就起服务),
 *   不用时 [Lifecycle.State.STARTED] (允许断开).
 * - 应用不在前台: 有在下的 BT 任务 (没下完、没暂停, 见 [TorrentTasks.downloading]) 或后台请求 ([requestInBackground]) 时照样
 *   [Lifecycle.State.RESUMED]: 缓存在后台接着下, 服务被系统杀掉后重连. 否则跟着进程的状态, 不起服务; 只剩暂停着的任务时不用服务, 在跑的会被停掉.
 *
 * 不在前台时, 下面几种情况一直不起服务, 等应用回到前台 ([HoldReason]):
 * - 用户在通知里按了停止 ([TorrentServiceStopMark]);
 * - 前台服务在后台跑满了系统给的时长 ([onTimeLimit], 安卓 15 起);
 * - [LOSS_WINDOW] 里有 [MAX_LOSSES] 次没连住 (起不来, 或连上又被系统杀掉): 内存紧的盒子会一遍遍杀它, 再起只是跟系统拉锯;
 *   安卓 12 起没有别的前台服务撑着时后台也起不来服务, 也在这里停下.
 */
class TorrentServiceKeepAlive(
    private val stopMark: TorrentServiceStopMark,
    private val clock: () -> Long = { currentTimeMillis() },
) {
    /** 不在前台时为什么不起服务 */
    enum class HoldReason {
        USER_STOPPED,
        TIME_LIMIT,
        LOST_REPEATEDLY,
    }

    private val backgroundRequests = MutableStateFlow(persistentSetOf<Any>())
    private val held = MutableStateFlow(if (stopMark.isMarked()) HoldReason.USER_STOPPED else null)
    private val mutableConnectsInBackground = MutableStateFlow(false)

    private val lock = SynchronizedObject()
    private var losses: List<Long> = emptyList()

    @Volatile
    private var lastDecision: TorrentServiceDecision? = null

    /** 应用不在前台时也该连着服务 (有没下完的任务或后台请求, 也没因上面几种情况停下) */
    val connectsInBackground: StateFlow<Boolean> = mutableConnectsInBackground.asStateFlow()

    /** 同一个 [token] 要几次都只算一个 */
    fun requestInBackground(token: Any, use: Boolean) {
        backgroundRequests.update { if (use) it.add(token) else it.remove(token) }
    }

    /**
     * @param tasks 库里的 BT 任务没完的有没有 (服务没连上也知道, 见 [torrentTasksFlow])
     * @param requested 有 [me.him188.ani.app.domain.media.cache.engine.TorrentEngineAccess.requestService] 的请求
     * @param process 应用进程的生命周期状态
     */
    fun decisions(
        tasks: Flow<TorrentTasks>,
        requested: Flow<Boolean>,
        process: Flow<Lifecycle.State>,
    ): Flow<TorrentServiceDecision> = combine(
        tasks,
        requested,
        backgroundRequests,
        held,
        process.onEach { if (it == Lifecycle.State.RESUMED) onForeground() },
    ) { task, request, background, hold, state ->
        torrentServiceDecision(state, task, request, background.isNotEmpty(), hold)
    }.distinctUntilChanged().onEach {
        lastDecision = it
        mutableConnectsInBackground.value = it.keepsInBackground
    }

    /**
     * 服务断开了 (在主线程上回调). 返回要当场换成的连接状态: 不该再连时先降下来, 不然连接会照着 [Lifecycle.State.RESUMED] 马上把服务又起起来;
     * 照旧重连时为 null.
     */
    fun onDisconnected(process: Lifecycle.State): Lifecycle.State? {
        if (process == Lifecycle.State.RESUMED || lastDecision?.keepsInBackground != true) return null
        val reason = when {
            stopMark.isMarked() -> HoldReason.USER_STOPPED
            recordLoss() -> HoldReason.LOST_REPEATEDLY
            else -> return null
        }
        hold(reason)
        return process
    }

    /** 起服务失败了 (应用不在前台时算一次没连住, 见 [MAX_LOSSES]) */
    fun onStartFailed(process: Lifecycle.State) {
        if (process == Lifecycle.State.RESUMED || lastDecision?.keepsInBackground != true) return
        if (recordLoss()) hold(HoldReason.LOST_REPEATEDLY)
    }

    /** 起服务: 调 [start] 并把失败 (抛错或给 null) 记进 [onStartFailed] */
    fun <T : Any> watchStart(process: () -> Lifecycle.State, start: () -> T?): T? {
        val result = try {
            start()
        } catch (e: Exception) {
            onStartFailed(process())
            throw e
        }
        if (result == null) onStartFailed(process())
        return result
    }

    /** 前台服务在后台跑满了系统给的时长, 服务已经自己停了. 返回同 [onDisconnected] */
    fun onTimeLimit(process: Lifecycle.State): Lifecycle.State? {
        if (process == Lifecycle.State.RESUMED) return null
        hold(HoldReason.TIME_LIMIT)
        return process
    }

    private fun hold(reason: HoldReason) {
        if (held.value == reason) return
        logger.info { "Not connecting the torrent service until the app comes to the foreground: $reason" }
        held.value = reason
    }

    private fun onForeground() {
        synchronized(lock) { losses = emptyList() }
        if (held.value != null || stopMark.isMarked()) {
            stopMark.clear()
            held.value = null
        }
    }

    /** 记一次没连住, 返回 [LOSS_WINDOW] 里是不是已经有 [MAX_LOSSES] 次 */
    private fun recordLoss(): Boolean = synchronized(lock) {
        val now = clock()
        losses = losses.filter { now - it < LOSS_WINDOW.inWholeMilliseconds } + now
        losses.size >= MAX_LOSSES
    }

    companion object {
        /** [LOSS_WINDOW] 里没连住几次就停到回前台 */
        const val MAX_LOSSES = 3

        val LOSS_WINDOW: Duration = 30.minutes

        private val logger = logger<TorrentServiceKeepAlive>()
    }
}

/**
 * 一次算出的连接状态.
 * @property state 连接的生命周期状态, 见 [TorrentServiceKeepAlive]
 * @property useEngine 要用 BT: 为 false 且服务连着时停掉服务
 * @property keepsInBackground 应用不在前台也连着 (见 [TorrentServiceKeepAlive.connectsInBackground])
 */
data class TorrentServiceDecision(
    val state: Lifecycle.State,
    val useEngine: Boolean,
    val keepsInBackground: Boolean,
)

internal fun torrentServiceDecision(
    process: Lifecycle.State,
    tasks: TorrentTasks,
    requested: Boolean,
    backgroundRequested: Boolean,
    held: TorrentServiceKeepAlive.HoldReason?,
): TorrentServiceDecision {
    if (process == Lifecycle.State.RESUMED) {
        val useEngine = requested || tasks.unfinished || backgroundRequested
        return TorrentServiceDecision(if (useEngine) Lifecycle.State.RESUMED else Lifecycle.State.STARTED, useEngine, keepsInBackground = false)
    }
    val keepsInBackground = held == null && (tasks.downloading || backgroundRequested)
    return TorrentServiceDecision(
        state = if (keepsInBackground) Lifecycle.State.RESUMED else process,
        useEngine = requested || tasks.downloading || backgroundRequested,
        keepsInBackground = keepsInBackground,
    )
}
