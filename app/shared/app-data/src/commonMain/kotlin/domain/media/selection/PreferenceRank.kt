/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaPreference.Companion.ANY_FILTER
import me.him188.ani.app.domain.media.selector.MediaSelectionDecider
import me.him188.ani.app.domain.media.selector.preferredAllianceRegexes
import me.him188.ani.datasources.api.Media

/**
 * 一条资源在一套偏好里排在第几档: 依次比分辨率、字幕语言、字幕组, 各是在偏好那一列里的位置, 小的在前.
 * 选源器只按偏好挑时 ([MediaSelectionDecider.findPreferred]) 依次试的就是这三样, 挑中的那条档最小;
 * 同一档里它再照数据源的先后挑, 那不算偏好 (订阅在同一档里另照附加规则分先后, 见 `VersionRules`).
 *
 * - 分辨率: 这部作品记的那个, 没记时「分辨率」那一列; 列里的 [ANY_FILTER] 什么都对得上.
 * - 字幕语言: 同分辨率.
 * - 字幕组: 这部作品记的字幕组对上为 0、对不上为 1; 没记时照「字幕组」那一列 (正则) 第一条对上的位置,
 *   一条都对不上的在最后, 同一条对上的几个字幕组同一档; 那一列空着时都是 0.
 */
data class PreferenceRank(val resolution: Int, val language: Int, val alliance: Int) {
    companion object {
        /** [media] 在 [preference] (这部作品记的叠在默认偏好上的那份) 里的档; 分辨率或字幕语言不在偏好里为 null */
        fun of(media: Media, preference: MediaPreference): PreferenceRank? {
            val properties = media.properties
            val resolutions = preference.resolution?.let(::listOf) ?: preference.fallbackResolutions.orEmpty()
            val resolution = resolutions.indexOfFirst { it == ANY_FILTER || it == properties.resolution }.takeIf { it >= 0 } ?: return null
            val languages = preference.subtitleLanguageId?.let(::listOf) ?: preference.fallbackSubtitleLanguageIds.orEmpty()
            val language = languages.indexOfFirst { it == ANY_FILTER || it in properties.subtitleLanguageIds }.takeIf { it >= 0 } ?: return null
            return PreferenceRank(resolution, language, allianceRankOf(properties.alliance, preference))
        }

        private fun allianceRankOf(alliance: String, preference: MediaPreference): Int {
            preference.alliance?.let { return if (it == ANY_FILTER || it == alliance) 0 else 1 }
            val patterns = preferredAllianceRegexes(preference.alliancePatterns)
            if (patterns.isEmpty()) return 0
            return patterns.indexOfFirst { it.find(alliance) != null }.takeIf { it >= 0 } ?: patterns.size
        }
    }
}

/**
 * 不满足偏好的版本里的 [media] 差在哪 (见 [Version.mismatches]): 类别不在「数据源类型的先后」里 ([kindListed] 为 false)、分辨率或字幕语言不在偏好里
 * ([preference] 里定了一个的照那一个, 没定时那几档; [ANY_FILTER] 什么都对得上).
 */
internal fun mismatchesOf(media: Media, kindListed: Boolean, preference: MediaPreference): Set<VersionMismatch> = buildSet {
    val properties = media.properties
    if (!kindListed) add(VersionMismatch.KIND)
    val resolutions = preference.resolution?.let(::listOf) ?: preference.fallbackResolutions.orEmpty()
    if (resolutions.isNotEmpty() && resolutions.none { it == ANY_FILTER || it == properties.resolution }) add(VersionMismatch.RESOLUTION)
    val languages = preference.subtitleLanguageId?.let(::listOf) ?: preference.fallbackSubtitleLanguageIds.orEmpty()
    if (languages.isNotEmpty() && languages.none { it == ANY_FILTER || it in properties.subtitleLanguageIds }) add(VersionMismatch.LANGUAGE)
}
