/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import me.him188.ani.app.domain.subscription.coordinator.CoordinatorRecords
import me.him188.ani.app.domain.subscription.coordinator.RecordSnapshot
import me.him188.ani.app.domain.subscription.coordinator.RecordedSubject
import me.him188.ani.app.domain.subscription.rules.EpisodeEdit
import me.him188.ani.app.domain.subscription.rules.LookTimes
import me.him188.ani.app.domain.subscription.rules.airedRead
import me.him188.ani.app.domain.subscription.rules.requestHandled
import me.him188.ani.app.domain.subscription.rules.versionMissed
import me.him188.ani.app.domain.subscription.rules.versionPicked
import me.him188.ani.app.domain.subscription.rules.withEachEpisode
import me.him188.ani.app.domain.subscription.rules.withSelection
import me.him188.ani.app.domain.subscription.rules.withSubject

/**
 * 协调器读写订阅记录的那一层 ([CoordinatorRecords]) 照 [SubscriptionRecordStore] 的存法实现: 读的是订阅着的每一部, 写回的都记成
 * [SubscriptionOrigin.Engine]. 版本 (R4、R8、R9) 写进版本那一份 ([SubjectSelection]), 每集记录与 R7 写进订阅着的那一部 ([Subscription]).
 */
internal class SubscriptionCoordinatorRecords(
    private val store: SubscriptionRecordStore,
) : CoordinatorRecords {
    override suspend fun snapshot(): RecordSnapshot {
        val state = store.state()
        return RecordSnapshot(
            // 照这一档实际办的 (基础订阅不下载、照「播出后」, 产品设计 4a)
            state.device.settings.applied(),
            state.subjects.mapValues { (id, subject) ->
                RecordedSubject(
                    subjectId = id,
                    subscribedAtMillis = subject.subscribedAtMillis,
                    version = subject.version,
                    download = subject.download,
                    episodes = subject.episodes,
                    request = subject.selection.request,
                    news = subject.news,
                    finished = subject.subscription.finished,
                )
            },
            ended = state.device.ended.keys,
            readFailed = store.readFailed,
            noticed = state.profile.newEpisodesOf(state.subjects).keys,
        )
    }

    override val changes: Flow<Unit> get() = store.changes.map { }

    override suspend fun versionPicked(subjectId: Int, version: PickedVersion) {
        store.write(SubscriptionOrigin.Engine) { state, now -> state.versionPicked(subjectId, version, now) }
    }

    override suspend fun versionMissed(subjectId: Int, miss: VersionMiss, dropAuto: Boolean) {
        store.write(SubscriptionOrigin.Engine) { state, now -> state.versionMissed(subjectId, miss, dropAuto, now) }
    }

    override suspend fun lagLearned(subjectId: Int, lineageKey: String, sampleMillis: Long) {
        fun PickedVersion?.withLag(): PickedVersion? {
            if (this == null || key != lineageKey) return this
            // 只知道一个数的 (指定时取的版本列表上写的): 当作一集
            val recent = LookTimes.recentLagsWith(recentLags.ifEmpty { listOfNotNull(lagMillis.takeIf { it != 0L }) }, sampleMillis)
            return copy(recentLags = recent, lagMillis = LookTimes.usualLagOf(recent))
        }
        store.write(SubscriptionOrigin.Engine) { state, _ ->
            state.withSelection(subjectId) { it.copy(version = it.version.copy(auto = it.version.auto.withLag(), pinned = it.version.pinned.withLag())) }
        }
    }

    override suspend fun requestHandled(subjectId: Int, requestedAtMillis: Long) {
        store.write(SubscriptionOrigin.Engine) { state, _ -> state.requestHandled(subjectId, requestedAtMillis) }
    }

    override suspend fun airedRead(subjectId: Int, aired: Set<Int>) {
        store.write(SubscriptionOrigin.Engine) { state, _ -> state.withSubject(subjectId) { it.airedRead(aired) } }
    }

    override suspend fun episodesEdited(subjectId: Int, subscribedAtMillis: Long, edits: Map<Int, List<EpisodeEdit>>) {
        if (edits.isEmpty()) return
        store.write(SubscriptionOrigin.Engine) { state, _ ->
            state.withSubject(subjectId) { sub ->
                if (sub.subscribedAtMillis != subscribedAtMillis) sub
                else sub.withEachEpisode(edits.keys) { id, record -> edits.getValue(id).fold(record) { acc, edit -> edit.applyTo(acc) } }
            }
        }
    }
}
