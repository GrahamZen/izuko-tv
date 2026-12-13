/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.datasources.api.topic.titles

import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.isSingleEpisode

/**
 * 单独发布的 BD 特典. 发布组把光盘里的特典一个个单独发, 标题写「[特典08]」「[映像特典02]」「[EX01]」, 或只写「[特典]」.
 * 这样的发布不是正片, 也不是一整季.
 *
 * 标题解析 ([LabelFirstRawTitleParser]) 用到两处:
 * - [bonusEpisodeOf]: 带编号的特典认成第 NN 个特典 (SP NN), 不是第 NN 集;
 * - [isBonusTitle]: 不按「有 BD 没集数就是季度全集」认它, 只写「[特典]」的看不出几集, 集数留空.
 *
 * 只认一整个词: 「特典NN」「映像特典NN」「特典映像NN」「特典」是方括号里的一段或空格隔开的一个词, `EXNN` 要在括号里.
 * 合集里捎带的特典 (「[正片+特典映像]」「[01-26全集+OVA+特典]」「（附特典）」) 是另一个词, 照旧;
 * 词「特典映像」后面另跟着集号 (「[特典映像] [01]」) 的, 由解析器原有的规则认成 SP.
 */
fun isBonusTitle(title: String): Boolean =
    BRACKETED_EX.containsMatchIn(title) || title.splitWords().any { BONUS_WORD.matches(it.trim()) }

/**
 * 标题里带编号的特典 (「[特典08]」「[EX01]」「[特典映像 3]」) 是第几个特典. 别的词认出的 [parsed] 是一段集数 (合集) 时照它, 返回 `null`;
 * 没认出或只认出一集 (「特典映像 3」的 3) 时返回这个特典. 没有带编号的特典时为 `null`. 见 [isBonusTitle]
 */
internal fun bonusEpisodeOf(title: String, words: List<String>, parsed: EpisodeRange?): EpisodeRange? {
    if (parsed != null && !parsed.isSingleEpisode()) return null
    val number = words.firstNotNullOfOrNull { BONUS_WORD.matchEntire(it.trim())?.groups?.get(1)?.value }
        ?: BRACKETED_EX.find(title)?.groups?.get(1)?.value
        ?: return null
    return EpisodeRange.single(EpisodeSort(number.toInt(), EpisodeType.SP))
}

private val BONUS_WORD = Regex("""(?:映像特典|特典映像|特典)\s*(?:0*(\d{1,3}))?""")

@Suppress("RegExpRedundantEscape") // required on android
private val BRACKETED_EX = Regex("""[\[【(（]\s*EX\s*0*(\d{1,3})\s*[\]】)）]""", RegexOption.IGNORE_CASE)
