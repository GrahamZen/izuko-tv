/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Duration

/**
 * 订阅界面读的各部作品本机的下载 ([TvSubscribeDownload] 的列表), 两份 (见 [TvSubscribeModel.steadyDownloadsOf] / [TvSubscribeModel.downloadsOf]):
 * - [steady]: 每一份读 [steadySnapshot] (不带计时器, 缓存推来新值才变, 速度为 null). 订着的番一直收着 ([keepOnly]), 卡片、卡上的百分比、播放键读它.
 * - [live]: 每一份读 [liveSnapshot] (带计时器: 进度按秒采样、速度每秒). 只在屏上写速度的地方看着时收, 没人收 [keep] 后停下、放掉记着的值;
 *   每次开始收先出一次 [steady] 此刻的值 (打开时不先空一下), 带速度的第一拍到了接着它.
 * 带计时器的那个快照每份每秒两拍, 常年订着几十份就压满 Default 调度器 (12-12 订阅协调器卡住): 没有哪个界面在显示速度时不订它.
 *
 * 读不到的那几份照 [finishedOf] (cacheId → 调度知道的大小) 算下好了
 * (见 [tvSubscribeWithUnreadableFinished]). 读出来之前为 null.
 *
 * @param D 一份下载 (应用里是 MediaDownload); [downloadsOf] 是这一部本机的各份
 */
internal class TvSubscribeDownloadFlows<D>(
    private val scope: CoroutineScope,
    private val downloadsOf: (subjectId: Int) -> Flow<List<D>>,
    private val steadySnapshot: (D) -> Flow<TvSubscribeDownload?>,
    private val liveSnapshot: (D) -> Flow<TvSubscribeDownload?>,
    private val finishedOf: (subjectId: Int) -> Flow<Map<String, Long>>,
    private val keep: Duration,
) {
    private val steadyFlows = HashMap<Int, StateFlow<List<TvSubscribeDownload>?>>()
    private val liveFlows = HashMap<Int, StateFlow<List<TvSubscribeDownload>?>>()

    /** 一直收着 [steady] 的几部 */
    private val keepers = HashMap<Int, Job>()

    /** 三张表各自的锁 (多平台: 不拿集合本身当锁) */
    private val steadyLock = SynchronizedObject()
    private val liveLock = SynchronizedObject()
    private val keepersLock = SynchronizedObject()

    /** [subjectId] 的下载, 不带速度 */
    fun steady(subjectId: Int): StateFlow<List<TvSubscribeDownload>?> = synchronized(steadyLock) {
        steadyFlows.getOrPut(subjectId) {
            listFlow(subjectId, steadySnapshot).stateIn(scope, SharingStarted.WhileSubscribed(keep.inWholeMilliseconds), null)
        }
    }

    /** [subjectId] 的下载, 带速度; 只在看着时收 */
    fun live(subjectId: Int): StateFlow<List<TvSubscribeDownload>?> = synchronized(liveLock) {
        liveFlows.getOrPut(subjectId) {
            val steady = steady(subjectId)
            listFlow(subjectId, liveSnapshot)
                .onStart { steady.value?.let { emit(it) } }
                .stateIn(scope, SharingStarted.WhileSubscribed(keep.inWholeMilliseconds, replayExpirationMillis = 0), null)
        }
    }

    /** 一直收着 [subjectIds] 各自的 [steady]; 不在里面的放开 */
    fun keepOnly(subjectIds: Set<Int>) = synchronized(keepersLock) {
        (keepers.keys - subjectIds).forEach { keepers.remove(it)?.cancel() }
        (subjectIds - keepers.keys).forEach { id -> keepers[id] = scope.launch { steady(id).collect { } } }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun listFlow(subjectId: Int, snapshotOf: (D) -> Flow<TvSubscribeDownload?>): Flow<List<TvSubscribeDownload>> {
        val local = downloadsOf(subjectId).flatMapLatest { list ->
            if (list.isEmpty()) flowOf(emptyList()) else combine(list.map(snapshotOf)) { it.toList() }
        }
        return combine(local, finishedOf(subjectId)) { list, done ->
            tvSubscribeWithUnreadableFinished(list.filterNotNull(), done)
        }
    }
}
