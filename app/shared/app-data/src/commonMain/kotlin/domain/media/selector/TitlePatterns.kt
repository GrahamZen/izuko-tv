/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector

import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.domain.mediasource.toSimplifiedChinese
import me.him188.ani.datasources.api.Media

/**
 * 用户写的标题排除 / 包含 ([MediaPreference.excludedTitlePatterns] / [MediaPreference.requiredTitlePatterns]), 选源器每一轮过滤编一次:
 * 标题或线路名匹配到任意一条排除的、或者写了包含而一条都没匹配到的, 归进 [MediaExclusionReason.ExcludedTitle].
 *
 * 写法同字幕组排除 ([compileUserPatterns]). 比的是标题 ([Media.originalTitle]) 与字幕组名: 在线源的标题多半只有集名, 线路名在字幕组那一栏.
 */
class TitlePatterns(preference: MediaPreference) {
    private val excluded = compileUserPatterns(preference.excludedTitlePatterns)
    private val required = compileUserPatterns(preference.requiredTitlePatterns)

    /** [media] 按标题该不该排除 */
    fun excludes(media: Media): Boolean {
        if (excluded.isEmpty() && required.isEmpty()) return false
        val texts = textsOf(media)
        if (excluded.any { regex -> texts.any { regex.containsMatchIn(it) } }) return true
        return required.isNotEmpty() && required.none { regex -> texts.any { regex.containsMatchIn(it) } }
    }

    private fun textsOf(media: Media): List<String> {
        val title = media.originalTitle
        val alliance = media.properties.alliance
        return listOf(title, title.toSimplifiedChinese(), alliance, alliance.toSimplifiedChinese()).distinct()
    }
}

/**
 * 用户在设置里写的匹配规则 (排除的字幕组、标题关键词): 空白的忽略 (空串会匹配所有), 不是合法正则的按字面匹配
 * (随手写的括号之类不该让选源出错). 每条再加上它的简体写法, 与被比的文字的简体写法一起比 (繁简都认).
 */
fun compileUserPatterns(patterns: List<String>?): List<Regex> =
    patterns.orEmpty().flatMap { pattern ->
        val trimmed = pattern.trim().takeIf { it.isNotEmpty() } ?: return@flatMap emptyList()
        setOf(trimmed, trimmed.toSimplifiedChinese()).map { p -> runCatching { Regex(p) }.getOrElse { Regex.fromLiteral(p) } }
    }
