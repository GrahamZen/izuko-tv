/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import me.him188.ani.app.domain.media.continuation.TorrentReleaseGroup
import me.him188.ani.datasources.api.topic.SubtitleLanguage

/**
 * 网盘版本的名字, 写法同 BT 版本 ([versionNameOf]): 「发布名 分辨率 字幕语言」(「NoxiaAI 4K 简中」「NF WEB-DL 1080P」).
 *
 * - 发布名照资源标题 [title] 认 ([driveReleaseNameOf]); 认不出时用 [fallback] (所在文件夹的名字, 没有时是分享在站点上的剧名), 也没有时不写.
 * - 分辨率 [resolution] 与字幕语言 [subtitleLanguageIds] 照这一集挑出的那条资源. 发布名里已经写着这个分辨率时不再写一遍.
 * - 字幕语言里没有简中、繁中时不写: 网盘标题里只认出日语、英语的, 多半是写配音的「日语」或番名里的字 (「坂本日常」的「日」).
 * - 发布名与分辨率都没有时用数据源名 [sourceName] 打头, 后面接字幕语言.
 *
 * 名字里不写是哪家网盘.
 */
internal fun driveNameOf(
    title: String,
    fallback: String,
    resolution: String,
    subtitleLanguageIds: List<String>,
    sourceName: String?,
): String {
    val release = driveReleaseNameOf(title).ifBlank { fallback.trim() }
    val shownResolution = resolution.trim().takeUnless { it.isEmpty() || release.contains(it, ignoreCase = true) }.orEmpty()
    val languages = subtitleLanguageIds.takeIf { ids -> ids.any { it in CHINESE_SUBTITLES } }.orEmpty()
        .sorted()
        .joinToString("") { SubtitleLanguage.tryParse(it)?.displayName ?: it }
    val lead = release.ifEmpty { if (resolution.isBlank()) sourceName.orEmpty() else "" }
    return listOf(lead, shownResolution, languages).filter { it.isNotBlank() }.joinToString(" ")
}

/**
 * 网盘资源标题 (「分享在站点上的剧名 / 文件夹 / 文件名」, 自己网盘是「文件夹 / 文件名」) 里的发布名, 依次认:
 * 1. 每一段开头方括号里的, 从文件名往前找 (「[LoliHouse] 黑暗召唤师… - 05 [WebRip 1080p]」→「LoliHouse」). 不算发布名的:
 *    方括号里只是集数、分辨率、季、月份的; 方括号里是存放的地方的 (「[某某网盘]番名」); 方括号后面紧跟冒号的是栏目名
 *    (分享标题「【标题】：孤独摇滚！ (2022) 1080P 全集」);
 * 2. 文件名 (去掉扩展名) 末尾「-」后面的发布组 (「….x265.10bit.FLAC.2.0-ZeroTV.mkv」→「ZeroTV」, 见 [trailingGroupOf]);
 * 3. 平台与片源, 从文件名往前找第一段写着的 (「….1080p.NF.WEB-DL.DUAL.DDP5.1.H.264.mkv」→「NF WEB-DL」, 见 [platformAndSourceOf]).
 *
 * 认不出为空.
 */
internal fun driveReleaseNameOf(title: String): String {
    val parts = title.split(" / ")
    for (part in parts.asReversed()) {
        val bracket = LEADING_BRACKET.find(part.trim()) ?: continue
        if (bracket.groups[2] != null) continue
        val name = bracket.groupValues[1].trim()
        if (name.isNotEmpty() && !NOT_A_RELEASE.matches(name)) return TorrentReleaseGroup.label(name)
    }
    trailingGroupOf(parts.last().trim().replace(VIDEO_EXTENSION, ""))?.let { return TorrentReleaseGroup.label(it) }
    for (part in parts.asReversed()) {
        platformAndSourceOf(part).takeIf { it.isNotEmpty() }?.let { return it }
    }
    return ""
}

/**
 * 欧美式文件名 [file] (已去掉扩展名) 末尾的发布组: 最后一个「-」后面直到结尾的一个词 (字母、数字, 至少一个字母).
 * 「-」前面挨着空格的 (「S01E01 - E09」)、后面还有「.」的 (「WEB-DL.DUAL.DDP5.1.H.264」的「-DL」)、
 * 是编码、音轨、分辨率、片源、语言、集号这类记号的 (「HEVC-10bit」) 不算. 认不出为 null.
 */
private fun trailingGroupOf(file: String): String? {
    val name = TRAILING_GROUP.find(file)?.groupValues?.get(1) ?: return null
    return name.takeIf { it.any(Char::isLetter) && !NOT_A_GROUP.matches(it) }
}

/** 一段名字 [part] 里写着的平台与片源 (「NF WEB-DL」「CR WEBRip」「BDRip」); 都没写为空 */
private fun platformAndSourceOf(part: String): String {
    val platform = PLATFORM.find(part)?.value?.let { found -> PLATFORMS.first { it.equals(found, ignoreCase = true) } }
    val source = SOURCES.firstNotNullOfOrNull { (pattern, name) -> name.takeIf { pattern.containsMatchIn(part) } }
    return listOfNotNull(platform, source).joinToString(" ")
}

/** 开头的方括号, 第 2 组是紧跟着的冒号 (有冒号时是栏目名) */
private val LEADING_BRACKET = Regex("""^[\[【]([^\]】]{1,40})[\]】]\s*([:：])?""")

/** 开头方括号里不是发布名的: 集数、分辨率、季 (S01、第二季)、月份 (10月新番)、存放的地方 (以「网盘」「云盘」结尾的) */
private val NOT_A_RELEASE = Regex("""(?i)\d+|\d{3,4}[pi]|[48]k|s\d+(e\d+)?|第.{1,3}[季期]|\d{1,2}月.*|.*(网盘|網盤|云盘|雲端硬碟)""")

private val VIDEO_EXTENSION = Regex("""(?i)\.(mkv|mp4|avi|ts|m2ts|mov|wmv|flv|webm|rmvb|m4v|mpg|mpeg)$""")

/** 文件名末尾的「-发布组」: 「-」前面不挨着空格与「-」, 后面到结尾没有「.」与空格 */
private val TRAILING_GROUP = Regex("""(?<=[^\s-])-([A-Za-z0-9][A-Za-z0-9_@&]{1,23})$""")

/** 末尾「-」后面不是发布组的记号: 集号、季、版本号、位深、分辨率、编码、音轨、HDR、片源、平台、语言、完结标记 */
private val NOT_A_GROUP = Regex(
    """(?i)e\d+|s\d+(e\d+)?|v\d+|\d+(bit|p|i|k)|[xh]26[45]|hevc|avc|av1|vp9|aac\w*|flac|opus|ddp\w*|e?ac3|dts\w*|truehd|atmos""" +
        """|hdr\w*|sdr|dv|dovi|web|webrip|webdl|dl|rip|bd|bdrip|bluray|remux|hdtv|uhd|chs|cht|gb|big5|jpn|eng|sub|subs|dual|multi|end|fin""" +
        """|nf|amzn|dsnp|atvp|hmax|hulu|cr|abema|baha""",
)

/** 平台记号, 认出后照这里的写法写 (长的在前, 先认「B-Global」) */
private val PLATFORMS = listOf("B-Global", "ABEMA", "AMZN", "DSNP", "ATVP", "HMAX", "Hulu", "Baha", "NF", "CR")

private val PLATFORM = Regex(
    PLATFORMS.joinToString("|", prefix = """(?i)(?<![A-Za-z0-9])(?:""", postfix = """)(?![A-Za-z0-9])""") { Regex.escape(it) },
)

/** 片源记号与写法, 先认长的 (「WEB-DL」不当成「WEB」) */
private val SOURCES: List<Pair<Regex, String>> = listOf(
    """WEB[-. ]?DL""" to "WEB-DL",
    """WEB[-. ]?Rip""" to "WEBRip",
    """BD[-. ]?Remux""" to "BDRemux",
    """BD[-. ]?Rip""" to "BDRip",
    """Blu[-. ]?Ray""" to "BluRay",
    """DVD[-. ]?Rip""" to "DVDRip",
    """HDTV""" to "HDTV",
    """REMUX""" to "Remux",
    """WEB""" to "WEB",
).map { (pattern, name) -> Regex("""(?i)(?<![A-Za-z0-9])$pattern(?![A-Za-z0-9])""") to name }

/** 写着它们才写字幕语言 (见 [driveNameOf]) */
private val CHINESE_SUBTITLES = setOf(SubtitleLanguage.ChineseSimplified.id, SubtitleLanguage.ChineseTraditional.id)
