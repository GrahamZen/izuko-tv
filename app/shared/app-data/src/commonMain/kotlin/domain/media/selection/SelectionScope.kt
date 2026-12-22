/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.domain.media.selector.MaybeExcludedMedia
import me.him188.ani.app.domain.media.selector.MediaAutoSelectSnapshot
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.media.selector.UnsafeOriginalMediaAccess
import me.him188.ani.app.domain.media.selector.MediaFilterMemo
import me.him188.ani.app.domain.media.selector.filter.MediaSelectorFilterSortAlgorithm
import me.him188.ani.datasources.api.Media

/**
 * 选的是哪一种 (订阅设计 J0), 调用方明说:
 * - [WholeSubject]: 选整部的一路 (订阅挑版本、整部的版本列表、逐部查看与订阅弹窗的预览), 比这一路整季的样子;
 * - [Episode]: 为输入里的那一集选 (单集「更换资源…」列表、顺着用的那一路看这一集、为一集在所有来源里挑、同一路换一条; 播放时自动选源也是它),
 *   只要覆盖这一集的, 不看作品完结与否.
 */
sealed interface SelectionScope {
    /**
     * 整部. [finished] 照订阅自己的播出状态 (正片都播完, 订阅设计 T2), 不照播放端的「完结满一年」(`SubjectEpisodeInfoBundle.subjectCompleted`):
     * 完结的这一季各路都列 (缺最后一集的合集也算), 档位照整季的有效候选定、档内比覆盖; 连载中的照最新一集 (连同还没发这一集的) 比.
     */
    data class WholeSubject(val finished: Boolean) : SelectionScope

    /** 第 N 集: 分组以前只留覆盖这一集的 (单集是这一集、范围含这一集、整季包; 认不出集号的合集不算) */
    data object Episode : SelectionScope
}

/** 完结作品的整部选: 不按集裁, 这一季的都分组 */
internal val SelectionScope.wholeFinished: Boolean get() = this is SelectionScope.WholeSubject && finished

/**
 * 每条结果是不是这部作品这一季 (订阅设计 J0): 不是这部的 (作品名对不上)、续作或系列别的季的、开播 (这部最早一集正片的播出日) 前很早就发的
 * (同名的前几季、老番, 见 [WholeSubjectCoverage.isPublishedBeforeAiring]) 不算. 同一条资源只在这里判一次: 版本列表、一路出到第几集与覆盖几集、
 * 各集发布时刻、还没发这一集的那一路、保存时的核对都照它.
 *
 * 选源器给一条资源只记一个排除原因, 排除的字幕组、标题须包含 / 排除、生肉排在季的核对前面, 被它们先拦下的看不出是哪一季;
 * 所以这里照什么都不排除的偏好对整部的结果再过一遍条目级的过滤, 跟偏好里的排除完全分开. 还没发这一集的那一路、一路出到第几集与覆盖几集、
 * 各集发布时刻、第 N 集的分组都只看它.
 */
internal class SeasonMatch private constructor(
    private val otherSeason: Map<String, MediaExclusionReason>,
    private val coverage: WholeSubjectCoverage,
) {
    /** 是这部这一季的 */
    fun isOfThisSeason(media: Media): Boolean = reasonOf(media) == null

    /** 不是这一季时为什么 (不是这部、续作、系列别的季、开播前很早就发的); 是这一季的为 null */
    fun reasonOf(media: Media): MediaExclusionReason? =
        otherSeason[media.mediaId] ?: MediaExclusionReason.PublishedBeforeAiring.takeIf { coverage.isPublishedBeforeAiring(media) }

    /** 完结作品的整部选: 不是这一季的照 [reasonOf], 是的再核对是不是这一季的正片 ([WholeSubjectCoverage.reasonOf]); 不算的列成已排除写原因 */
    @OptIn(UnsafeOriginalMediaAccess::class)
    fun checkedWhole(entry: MaybeExcludedMedia): MaybeExcludedMedia =
        (reasonOf(entry.original) ?: coverage.reasonOf(entry.original))?.let { MaybeExcludedMedia.Excluded(entry.original, it) } ?: entry

    companion object {
        /** 偏好里的排除都不设 (排除的字幕组、标题须包含 / 排除都没有, 生肉照列) */
        private val NO_EXCLUSIONS: MediaPreference = MediaPreference.Empty.copy(showWithoutSubtitle = true)

        /** [network] (整部的结果, 不含本机缓存) 照 [snapshot] 的上下文核对; [episodes] 是这部的分集 (开播日、正片集号从它来) */
        @OptIn(UnsafeOriginalMediaAccess::class)
        fun of(
            algorithm: MediaSelectorFilterSortAlgorithm,
            network: List<Media>,
            snapshot: MediaAutoSelectSnapshot,
            episodes: List<EpisodeInfo>,
            /** 逐条筛选的记忆表 (同一部的结果分几批交来时只筛新来的); 不记为 null */
            memo: MediaFilterMemo? = null,
        ): SeasonMatch {
            // 字幕种类隐藏也排在季的核对前面, 一起关掉
            val context = snapshot.context.copy(subtitlePreferences = null)
            val other = HashMap<String, MediaExclusionReason>()
            val prepared = memo?.prepare(network, NO_EXCLUSIONS, snapshot.settings, context)
            for (entry in algorithm.filterMediaListForSubject(network, NO_EXCLUSIONS, snapshot.settings, context, prepared)) {
                val reason = (entry as? MaybeExcludedMedia.Excluded)?.exclusionReason ?: continue
                if (reason.isOtherSeason()) other[entry.original.mediaId] = reason
            }
            return SeasonMatch(other, WholeSubjectCoverage.of(episodes))
        }

        private fun MediaExclusionReason.isOtherSeason(): Boolean =
            this == MediaExclusionReason.SubjectNameMismatch || this == MediaExclusionReason.FromSequelSeason ||
                this == MediaExclusionReason.FromSeriesSeason
    }
}
