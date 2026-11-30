/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector

import androidx.compose.ui.util.fastFirstOrNull
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaPreference.Companion.ANY_FILTER
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.topic.hasSeason

/** Pure preference matching shared by [MediaSelector] operations and [MediaAutoSelector]. */
internal object MediaSelectionDecider {
    /** 按偏好挑 ([findPreferred]); 挑不出时在类别允许的里随便挑一个 ([anyOf]) */
    fun findByPreference(
        candidates: List<MaybeExcludedMedia.Included>,
        mergedPreference: MediaPreference,
        availableAlliances: List<String>,
        mediaSelectorContext: MediaSelectorContext,
        mediaSelectorSettings: MediaSelectorSettings,
    ): Media? = findPreferred(candidates, mergedPreference, availableAlliances, mediaSelectorContext, mediaSelectorSettings)
        ?: anyOf(
            candidates.filter { KindOrder.allows(it.result, mediaSelectorSettings, mediaSelectorContext) }.map { it.result },
            preferSeasons = mediaSelectorContext.subjectFinished == true && mediaSelectorSettings.preferSeasons,
        )

    /** 只按偏好挑: 分辨率、字幕语言都对不上, 或类别都不在「数据源类型的先后」里时为 null */
    fun findPreferred(
        candidates: List<MaybeExcludedMedia.Included>,
        mergedPreference: MediaPreference,
        availableAlliances: List<String>,
        mediaSelectorContext: MediaSelectorContext,
        mediaSelectorSettings: MediaSelectorSettings,
    ): Media? {
        // 类别不在「数据源类型的先后」里的不选 (见 KindOrder)
        val candidates = candidates.filter { KindOrder.allows(it.result, mediaSelectorSettings, mediaSelectorContext) }
        val selectedSubtitleLanguageId = mergedPreference.subtitleLanguageId
        val selectedResolution = mergedPreference.resolution
        val selectedAlliance = mergedPreference.alliance
        val selectedMediaSource = mergedPreference.mediaSourceId
        val allianceRegexes = mergedPreference.alliancePatterns.orEmpty().map { it.toRegex() }
        val shouldPreferSeasons = mediaSelectorContext.subjectFinished == true
                && mediaSelectorSettings.preferSeasons

        val languageIds = sequence {
            selectedSubtitleLanguageId?.let {
                yield(it)
                return@sequence
            }
            yieldAll(mergedPreference.fallbackSubtitleLanguageIds.orEmpty())
        }
        val resolutions = sequence {
            selectedResolution?.let {
                yield(it)
                return@sequence
            }
            yieldAll(mergedPreference.fallbackResolutions.orEmpty())
        }
        val alliances = sequence {
            selectedAlliance?.let {
                yield(it)
                return@sequence
            }
            if (allianceRegexes.isEmpty()) {
                yield(ANY_FILTER)
            } else {
                for (regex in allianceRegexes) {
                    for (alliance in availableAlliances) {
                        // lazy 匹配, 但没有 cache, 若 `alliances` 反复访问则会进行多次匹配
                        if (regex.find(alliance) != null) yield(alliance)
                    }
                }
            }
        }
        val mediaSources = sequence {
            selectedMediaSource?.let {
                yield(it)
                return@sequence
            }
            val fallback = mediaSelectorContext.mediaSourcePrecedence
            if (fallback != null) {
                yieldAll(fallback) // 如果有设置, 那就优先使用设置的
            }
            yield(null) // 最后 (未匹配到时) 总是任意选一个
        }

        // For rules discussion, see #174

        // 选择顺序
        // 1. 分辨率
        // 2. 字幕语言
        // 3. 字幕组
        // 4. 数据源

        // 规则:
        // - 分辨率最高优先: 1080P >> 720P, 但不能为了要 4K 而选择不想要的字幕语言
        // - 不要为了选择偏好字幕组而放弃其他字幕组的更好的语言

        // 实际上这些 loop 都只需要跑一次, 除了分辨率. 而这也只需要多遍历两次 list 而已.
        // 例如: 4K (无匹配) -> 2K (无匹配) -> 1080P -> 简中 -> 桜都 -> Mikan

        fun selectAny(list: List<Media>): Media? = anyOf(list, shouldPreferSeasons)

        // TODO: too complex, should refactor

        fun selectImpl(candidates: List<Media>): Media? {
            for (resolution in resolutions) { // DFS 尽可能匹配第一个分辨率
                val filteredByResolution =
                    if (resolution == ANY_FILTER) candidates
                    else candidates.filter { resolution == it.properties.resolution }
                if (filteredByResolution.isEmpty()) continue

                for (languageId in languageIds) {
                    val filteredByLanguage =
                        if (languageId == ANY_FILTER) filteredByResolution
                        else filteredByResolution.filter { languageId in it.properties.subtitleLanguageIds }
                    if (filteredByLanguage.isEmpty()) continue

                    for (alliance in alliances) { // 能匹配第一个最好
                        // 这里是消耗最大的地方, 因为有正则匹配
                        val filteredByAlliance =
                            if (alliance == ANY_FILTER) filteredByLanguage
                            else filteredByLanguage.filter { alliance == it.properties.alliance }
                        if (filteredByAlliance.isEmpty()) continue

                        for (mediaSource in mediaSources) {
                            val filteredByMediaSource =
                                if (mediaSource == ANY_FILTER) filteredByAlliance
                                else filteredByAlliance.filter {
                                    mediaSource == null || mediaSource == it.mediaSourceId
                                }
                            if (filteredByMediaSource.isEmpty()) continue
                            return selectAny(filteredByMediaSource)
                        }
                    }

                    // 字幕组没匹配到, 但最好不要换更差语言

                    for (mediaSource in mediaSources) {
                        val filteredByMediaSource =
                            if (mediaSource == ANY_FILTER) filteredByLanguage
                            else filteredByLanguage.filter {
                                mediaSource == null || mediaSource == it.mediaSourceId
                            }
                        if (filteredByMediaSource.isEmpty()) continue
                        return selectAny(filteredByMediaSource)
                    }
                }

                // 该分辨率下无字幕语言, 换下一个分辨率
            }
            return null
        }

        fun selectImpl(maybeExcludedMedia: List<MaybeExcludedMedia.Included>) =
            selectImpl(maybeExcludedMedia.map { it.result })

        // 「数据源类型的先后」(KindOrder): 先在第一类里挑, 不看季度全集; 再挑季度全集; 再按先后挑其余几类.
        // 在线一类先在条目名相似度高的里挑 (#1521)
        val order = mediaSelectorSettings.effectiveKindOrder
        order.firstOrNull()?.let { first ->
            KindOrder.selectFrom(first, candidates, mediaSelectorContext) { selectImpl(it) }?.let { return it }
        }

        if (shouldPreferSeasons) {
            val seasons = candidates.filter { it.result.episodeRange?.hasSeason() == true }
            selectImpl(seasons)?.let {
                return it
            }
        }
        for (category in order.drop(1)) {
            KindOrder.selectFrom(category, candidates, mediaSelectorContext) { selectImpl(it) }?.let { return it }
        }
        return selectImpl(candidates)
    }

    private fun anyOf(list: List<Media>, preferSeasons: Boolean): Media? {
        if (list.isEmpty()) {
            return null
        }
        if (preferSeasons) {
            return list.fastFirstOrNull { it.episodeRange?.hasSeason() == null }
                ?: list.first()
        }
        return list.first()
    }
}
