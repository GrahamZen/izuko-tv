/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import kotlinx.coroutines.flow.Flow
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SelectionRequest
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionNews
import me.him188.ani.app.domain.subscription.rules.EpisodeEdit

/**
 * 协调器读写订阅记录经这一层: 读出来的是快照 ([snapshot]), 写回的都是 origin = Engine (产品设计 §7.1 记录表里「引擎」写的那几样).
 * 记录怎么存不归协调器管: 换了存法只换实现, 协调器不动.
 */
interface CoordinatorRecords {
    /** 此刻的快照: 订阅着的各部与订阅设置 */
    suspend fun snapshot(): RecordSnapshot

    /** 记录变了 (谁写的都发, 协调器自己写的也发): 只当叫醒, 协调器照最新的快照重算 */
    val changes: Flow<Unit>

    /** E3 / J1.2 / J1.3 自动挑定了 [version] (R4); 第一次有了版本的 R7 记没看过 */
    suspend fun versionPicked(subjectId: Int, version: PickedVersion)

    /** E4 / J1.5 查完了也没有满足偏好的 ([miss]); 用着的自动版本只在 [dropAuto] 时作废 (重挑时存着的里没有满足的) */
    suspend fun versionMissed(subjectId: Int, miss: VersionMiss, dropAuto: Boolean = false)

    /** R8 [lineageKey] 那一路这一集比播出晚了 [sampleMillis]: 记进它最近几集 (见 LookTimes.usualLagOf); 记在键对得上的那一路上 */
    suspend fun lagLearned(subjectId: Int, lineageKey: String, sampleMillis: Long)

    /** R9 [requestedAtMillis] 那一次选版本办完了 (定下、查完没有): 清掉 (那之后又要的不清) */
    suspend fun requestHandled(subjectId: Int, requestedAtMillis: Long)

    /** E14 打开下载时没读出来的已播出那一批这回读到了 ([aired]): 记「要」, R5a 清掉; 不是待读取的不动 */
    suspend fun airedRead(subjectId: Int, aired: Set<Int>)

    /**
     * 这几集的记录照 [edits] 改 (R6.3–R6.8 里引擎写的那几样): 在写锁里照那一刻的记录改, 你在这期间改了的照各自的规矩让着
     * (见 [EpisodeEdit]); [subscribedAtMillis] 对不上 (取消再订了) 的不动
     */
    suspend fun episodesEdited(subjectId: Int, subscribedAtMillis: Long, edits: Map<Int, List<EpisodeEdit>>)
}

/**
 * [CoordinatorRecords.snapshot] 的结果. [ended] = 记录里写着在整机上取消了的作品 (SubscriptionStoreState.ended).
 * [readFailed] = 订阅记录这会儿没读出来 (IO 错, 见 SubscriptionRecordStore.readFailed): [subjects] 是空的而不是真没有,
 * 协调器这一遍什么都不做 (不撤回、不交、不动自己记的), 过一会儿再来.
 * [noticed] = 当前用户档还留着新剧集通知的作品 (完结了的也算): 这个进程里还没对过进度的要对一次 (11.1, 在别的设备上看过了的通知照进度清)
 */
data class RecordSnapshot(
    val settings: SubscriptionSettings,
    val subjects: Map<Int, RecordedSubject>,
    val ended: Set<Int> = emptySet(),
    val readFailed: Boolean = false,
    val noticed: Set<Int> = emptySet(),
)

/**
 * 一部订阅着的作品在协调器眼里的样子.
 *
 * @property subscribedAtMillis R1 这一次订阅订上的时刻 (取消再订是新的一次): 下载监督的归属照它认是不是这一次建的
 * @property finished R2 类
 * @property version R3、R4 版本
 * @property download R5 下载开关、R5a
 * @property episodes R6 每集记录
 * @property request R9 要挑版本的那一次是谁、什么时候按的; 没人按过为 null
 * @property news R7 还在「已查到版本」里、没看过 (改了偏好、开关下载只重挑这样的, J1.2 / J1.3)
 */
data class RecordedSubject(
    val subjectId: Int,
    val subscribedAtMillis: Long,
    val version: SubscribedVersion,
    val download: DownloadSwitch = DownloadSwitch(),
    val episodes: Map<Int, EpisodeRecord> = emptyMap(),
    val request: SelectionRequest? = null,
    val news: VersionNews? = null,
    val finished: Boolean = false,
) {
    /** 第 [episodeId] 集的记录; 没有为空的 */
    fun episode(episodeId: Int): EpisodeRecord = episodes[episodeId] ?: EpisodeRecord.Empty
}
