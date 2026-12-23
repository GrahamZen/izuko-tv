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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectProgressInfo
import me.him188.ani.app.data.repository.episode.EpisodeWatchedSink
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn

/**
 * R11 本机记的看过 ([SubscriptionProfileState.watchedHere], 按用户档): Bangumi 上没收藏的作品 (只订阅没收藏的、同一台电视别的档订的),
 * 看过、撤销看过、「全部看过」只记在这台电视的这个档里, 不动 Bangumi、不替你收藏. 已收藏的照常写 Bangumi, 同时去掉这里记的那几集
 * (以 Bangumi 为准: 在应用里撤销看过两边都撤). 取消订阅不清 (再订回来还认得); 换电视跟着这个档的文件搬.
 * 连着的手机与电视之间同步 ([SubscriptionSync]), 照每部最后一次改的时刻 ([SubscriptionProfileState.watchedHereAt]) 定谁的新.
 * 订阅里凡是看「看过」的 (新剧集通知、选集默认勾、J2、已播出那一批) 读收藏里的进度并上这里记的 ([withWatchedHere]).
 */
class SubscriptionWatchedHere internal constructor(private val store: SubscriptionRecordStore) : EpisodeWatchedSink {
    override suspend fun edited(subjectId: Int, episodeIds: Collection<Int>, type: UnifiedCollectionType, collected: Boolean) {
        if (episodeIds.isEmpty()) return
        val watched = !collected && type == UnifiedCollectionType.DONE
        val profile = store.state().profile
        if (profile.withWatchedHere(subjectId, episodeIds, watched, now = 0) == profile) return
        val written = store.write(SubscriptionOrigin.User) { state, now -> state.copy(profile = state.profile.withWatchedHere(subjectId, episodeIds, watched, now)) }
        if (!written.written) logger.warn { "Subscriptions: episodes $episodeIds of $subjectId marked $type here were not recorded" }
    }

    /** 这个档本机记的看过 (作品 → 集) */
    val flow: Flow<Map<Int, Set<Int>>>
        get() = store.flow.map { it.profile.watchedHere }.distinctUntilChanged()

    /** [flow] 此刻的值 */
    suspend fun current(): Map<Int, Set<Int>> = store.state().profile.watchedHere

    private companion object {
        val logger = logger<SubscriptionWatchedHere>()
    }
}

/** [subjectId] 的 [episodeIds] 在 [now] 记成看过 ([watched]) 或去掉; 改了的那部记下时刻 (总比上一次改的晚: 同步来的时刻是对方的钟) */
internal fun SubscriptionProfileState.withWatchedHere(subjectId: Int, episodeIds: Collection<Int>, watched: Boolean, now: Long): SubscriptionProfileState {
    val before = watchedHere[subjectId].orEmpty()
    val after = if (watched) before + episodeIds else before - episodeIds.toSet()
    if (after == before) return this
    return copy(
        watchedHere = if (after.isEmpty()) watchedHere - subjectId else watchedHere + (subjectId to after),
        watchedHereAt = watchedHereAt + (subjectId to maxOf(now, (watchedHereAt[subjectId] ?: 0) + 1)),
    )
}

/** 一集的收藏并上本机记的看过 [watched] (R11): 记过的当看过 (选集菜单照它给「看过 / 撤销」; 写的时候照原始收藏状态定写哪, 见 [EpisodeWatchedSink]) */
fun EpisodeCollectionInfo.withWatchedHere(watched: Set<Int>?): EpisodeCollectionInfo =
    if (watched != null && episodeInfo.episodeId in watched && collectionType != UnifiedCollectionType.DONE) copy(collectionType = UnifiedCollectionType.DONE) else this

/**
 * 收藏里的进度并上本机记的看过 [watched] (R11): 记过的集当看过, 别的照收藏; 「接着看哪一集」([SubjectCollectionInfo.progressInfo]) 照并好的重算
 * (同读库时的算法, [today] 是今天), 看过的集与播放键接着放的那一集是同一份
 */
fun SubjectCollectionInfo.withWatchedHere(watched: Set<Int>?, today: PackedDate = PackedDate.now()): SubjectCollectionInfo {
    if (watched.isNullOrEmpty()) return this
    if (episodes.none { it.episodeInfo.episodeId in watched && it.collectionType != UnifiedCollectionType.DONE }) return this
    val merged = episodes.map { it.withWatchedHere(watched) }
    return copy(episodes = merged, progressInfo = SubjectProgressInfo.compute(subjectInfo, merged, today, recurrence))
}
