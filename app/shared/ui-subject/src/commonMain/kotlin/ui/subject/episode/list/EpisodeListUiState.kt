/*
 * Copyright (C) 2024-2025 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.list

import androidx.compose.runtime.Immutable
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectRecurrence
import me.him188.ani.app.data.models.subject.nameOrNameCn
import me.him188.ani.app.domain.episode.EpisodeTimes
import me.him188.ani.app.domain.episode.episodeTimeline
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.utils.platform.annotations.TestOnly
import me.him188.ani.utils.serialization.BigNum
import kotlin.time.Instant

@Immutable
data class EpisodeListUiState(
    val subjectTitle: String,
    val mainEpisodes: List<EpisodeListItem>,
    val otherEpisodes: List<EpisodeListItem>,
    /**
     * 全部分集, 保持数据源顺序 (数据库按类型分组: 正片在前, 特别篇按类型排在后面, 组内按序号; 见 EpisodeCollectionDao).
     * TV 选集卡片在此基础上按设置摆放特别篇, 见 `arrangeSpecials`.
     *
     * 需要"正片归正片、特别篇归特别篇"的分组视图 (如选集网格、旧版选集对话框)
     * 仍用 [mainEpisodes] / [otherEpisodes].
     */
    val allEpisodes: List<EpisodeListItem> = emptyList(),
    val isPlaceholder: Boolean = false,
    /** 条目原名, 供 "显示原名" 设置开启时使用; 默认与 [subjectTitle] 相同. */
    val subjectOriginalTitle: String = subjectTitle,
) {
    companion object {
        /**
         * @param playProgress 按剧集 id 索引的上次播放进度, 见 [EpisodeListItem.playProgress].
         */
        fun from(
            collection: SubjectCollectionInfo,
            currentTime: Instant,
            playProgress: Map<Int, Float> = emptyMap(),
        ): EpisodeListUiState {
            val timeline = collection.episodeTimeline()
            val allEpisodes = collection.episodes.map { episode ->
                EpisodeListItem.from(
                    episode,
                    isBroadcast = isEpisodeBroadcast(collection.recurrence, timeline[episode.episodeId], currentTime),
                    playProgress = playProgress[episode.episodeId],
                    airDate = timeline.airDateOf(episode.episodeInfo),
                )
            }
            val (mainEpisodes, otherEpisodes) = allEpisodes.partition {
                it.sort is EpisodeSort.Normal
            }

            return EpisodeListUiState(
                subjectTitle = collection.subjectInfo.displayName,
                mainEpisodes = mainEpisodes.sortedBy { it.sort },
                otherEpisodes = otherEpisodes.sortedBy { it.sort },
                subjectOriginalTitle = collection.subjectInfo.nameOrNameCn,
                allEpisodes = allEpisodes,
            )
        }

        /**
         * 剧集列表的 "未开播" 着色规则.
         *
         * - 能算出播出时刻 ([times]) 时, 以 [currentTime] 是否首发了 ([EpisodeTimes.isReleased]) 为准;
         * - 算不出时 (剧集没有上映日期): 有 [recurrence] 说明条目仍在连载, 没有日期的剧集视为未开播;
         *   没有 [recurrence] 时保持显示为已开播.
         *
         * 注意 [recurrence] 为 `null` 只表示 bangumi-data 没有该条目的 `broadcast` 信息, 与是否完结无关 (完结番同样保留 `broadcast`).
         */
        fun isEpisodeBroadcast(
            recurrence: SubjectRecurrence?,
            times: EpisodeTimes?,
            currentTime: Instant,
        ): Boolean = times?.isReleased(currentTime) ?: (recurrence == null)

        val Placeholder = EpisodeListUiState(
            subjectTitle = "",
            mainEpisodes = emptyList(),
            otherEpisodes = emptyList(),
            isPlaceholder = true,
        )
    }
}

@TestOnly
val TestEpisodeListUiState
    get() = run {
        val main = TestEpisodeListItems
        val other = main.take(2).map { it.copy(sort = EpisodeSort(BigNum(it.sort.number!!), EpisodeType.SP)) }
        EpisodeListUiState(
            subjectTitle = "测试标题",
            mainEpisodes = main,
            otherEpisodes = other,
            allEpisodes = main + other,
        )
    }

@TestOnly
val TestEpisodeListUiStateVeryLong
    get() = run {
        val main = buildList {
            repeat(100) {
                add(createTestEpisodeListItem(EpisodeSort(it + 1), imageMedium = testEpisodeStillUrlOrNull(it)))
            }
        }
        val other = TestEpisodeListItems.take(2)
            .map { it.copy(sort = EpisodeSort(BigNum(it.sort.number!!), EpisodeType.SP)) }
        EpisodeListUiState(
            subjectTitle = "测试标题",
            mainEpisodes = main,
            otherEpisodes = other,
            allEpisodes = main + other,
        )
    }

@TestOnly
val TestEpisodeListItems
    get() = buildList {
        repeat(12) {
            add(createTestEpisodeListItem(EpisodeSort(it + 1), imageMedium = testEpisodeStillUrlOrNull(it)))
        }
    }

/** 每三集里两集带剧照, 让预览与测试同时覆盖有图和无图的单元格. */
@TestOnly
private fun testEpisodeStillUrlOrNull(index: Int): String? = if (index % 3 != 2) TestEpisodeStillUrl else null
