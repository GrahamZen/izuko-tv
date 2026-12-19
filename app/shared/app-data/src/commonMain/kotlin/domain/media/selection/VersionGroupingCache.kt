/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.RatingInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionStats
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.models.subject.SubjectSeriesInfo
import me.him188.ani.datasources.api.source.MediaFetchRequest

/**
 * 分一次版本的认法: 认法一样, 分出来的版本就一样.
 *
 * 认的东西:
 * - 这一集: [episode]、[request];
 * - 这部条目里选源用到的: [subject]、[episodes]、[series]、[completed];
 * - 范围 [scope]、偏好 [preferences];
 * - 各源交出的结果 [mediaIds]: 只认 mediaId, 本地缓存不算;
 * - 还没发这一集的版本照的上一集 [previous]。
 *
 * 条目、各集里拉一次就会变的不算 (见 [forSelection]): 评分、收藏数、标签、简介、图、吐槽数、自己的收藏与进度、拉取时刻。
 */
internal data class GroupingKey(
    val subject: SubjectInfo,
    val episodes: List<EpisodeInfo>,
    val episode: EpisodeInfo,
    val series: SubjectSeriesInfo,
    val completed: Boolean,
    val request: MediaFetchRequest?,
    val scope: SelectionScope,
    val preferences: SelectionPreferences,
    val mediaIds: Set<String>,
    val previous: PreviousKey?,
) {
    /** 上一集那一份的认法: 那一集、查它的请求、它的结果 (多半就是这一集的那一批) */
    data class PreviousKey(val episode: EpisodeInfo, val request: MediaFetchRequest?, val mediaIds: Set<String>)

    companion object {
        /** [input] (结果去掉本地缓存、去重后的 mediaId 是 [mediaIds]) 照 [preferences] 分、上一集照 [previous] (它的结果的 mediaId 是 [previousIds]) */
        fun of(
            input: SelectionInput,
            mediaIds: Set<String>,
            preferences: SelectionPreferences,
            previous: SelectionInput?,
            previousIds: Set<String>?,
        ): GroupingKey {
            val bundle = input.bundle
            return GroupingKey(
                subject = bundle.subjectCollectionInfo.subjectInfo.forSelection(),
                episodes = bundle.subjectCollectionInfo.episodes.map { it.episodeInfo.forSelection() },
                episode = bundle.episodeCollectionInfo.episodeInfo.forSelection(),
                series = bundle.seriesInfo,
                completed = bundle.subjectCompleted,
                request = input.request,
                scope = input.scope,
                preferences = preferences,
                mediaIds = mediaIds,
                previous = previous?.let { PreviousKey(it.bundle.episodeCollectionInfo.episodeInfo.forSelection(), it.request, previousIds.orEmpty()) },
            )
        }

        /** 条目里选源用不到、拉一次就会变的清掉 */
        private fun SubjectInfo.forSelection(): SubjectInfo = copy(
            summary = "",
            imageLarge = "",
            imageThumb = "",
            tags = emptyList(),
            ratingInfo = RatingInfo.Empty,
            collectionStats = SubjectCollectionStats.Zero,
            tmdbArt = null,
        )

        /** 一集里选源用不到、拉一次就会变的清掉 */
        private fun EpisodeInfo.forSelection(): EpisodeInfo = copy(comment = 0, desc = "", imageMedium = null, imageLarge = null)
    }
}

/**
 * 分好的版本记在内存里, 后台挑版本 (协调器) 与版本列表、预览共用。
 *
 * - 同一份 ([GroupingKey]) 只分一次, 后来的直接拿;
 * - 正在分的那一份, 后来的等它分完, 不另分一遍; 分的那个被取消了, 等的接着自己分;
 * - 分不出 (选源器没准备好) 的不记。
 *
 * 大小按结果的条数算: 记着的各份加起来至多 [maxResults] 条结果、至多 [maxEntries] 份, 超了先清最久没用的。
 */
internal class VersionGroupingCache<V : Any>(
    private val maxResults: Int,
    private val maxEntries: Int,
) {
    /** 拿到的那一份 [value] (分不出为 null); [computed] = 这一回真分了 (没记着、也没别人在分) */
    data class Got<V>(val value: V?, val computed: Boolean)

    private val lock = SynchronizedObject()

    /** 记着的, 最久没用的在前 */
    private val done = LinkedHashMap<GroupingKey, V>()
    private var weight = 0
    private val building = HashMap<GroupingKey, CompletableDeferred<V?>>()

    /** [key] 记着的就给它; 别人在分就等它; 不然照 [compute] 分一次, 分出来了记下 */
    suspend fun getOrCompute(key: GroupingKey, compute: suspend () -> V?): Got<V> {
        while (true) {
            val mine = CompletableDeferred<V?>()
            val other = synchronized(lock) {
                done.remove(key)?.let { value ->
                    done[key] = value
                    return Got(value, computed = false)
                }
                building[key] ?: run {
                    building[key] = mine
                    null
                }
            }
            if (other != null) {
                try {
                    return Got(other.await(), computed = false)
                } catch (e: CancellationException) {
                    // 分的那个被取消了: 自己还要就接着分
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }
            val value = try {
                compute()
            } catch (e: Throwable) {
                synchronized(lock) { building.remove(key) }
                mine.cancel(CancellationException("the grouping was abandoned", e))
                throw e
            }
            synchronized(lock) {
                building.remove(key)
                if (value != null) remember(key, value)
            }
            mine.complete(value)
            return Got(value, computed = true)
        }
    }

    /** 在锁里调 */
    private fun remember(key: GroupingKey, value: V) {
        done.remove(key)?.let { weight -= weightOf(key) }
        done[key] = value
        weight += weightOf(key)
        while (done.size > 1 && (weight > maxResults || done.size > maxEntries)) {
            val oldest = done.keys.first()
            done.remove(oldest)
            weight -= weightOf(oldest)
        }
    }

    private fun weightOf(key: GroupingKey): Int = maxOf(1, key.mediaIds.size)
}
