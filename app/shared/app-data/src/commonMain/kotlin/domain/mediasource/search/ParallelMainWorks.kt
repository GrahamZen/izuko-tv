/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.search

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import me.him188.ani.app.data.network.SeriesGraphTable
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.app.domain.mediasource.clouddrive.DriveSeriesParts
import me.him188.ani.datasources.api.toLocalDateOrNull

/**
 * 同时播出的本篇: 本条目的名字是「它的名字 + 一段」(「黑暗召唤师在地下恋爱中」之于「黑暗召唤师在地下恋爱中 迷你动画剧场」),
 * 两部同时播出、集号也重叠. Bangumi 只用「主线故事」挂着这种番外, 前传续集里没有它; 它的名字又含在本条目的名字里,
 * 按系列名的规矩谁也不点名 ([TitleIdentity]). 字幕组发本篇时标题只写本篇的名字和集号, 不认出来就成了本条目同一集的资源.
 *
 * 所以只写着它的名字的标题是它的 ([claims]). 写着本条目的名字、本条目比它多出来的那段 (「迷你动画剧场」)、番外一类的字样
 * (「迷你」「ミニ」「番外」, 与剧场版、外传、OVA 这些作品类别 [WorkKinds]) 的不算: 番外的发布标题常把多出来的那段换个写法.
 *
 * 只认名字表 ([AnimeNameIndex]) 里正叫这个名字、不在本条目前传续集链上 (那是季, 按季认) 的作品:
 * - 名字取本条目各个名字 (原名、中文名、别名) 在空格、副标题分隔符处断开的前几段, 够长的 ([TitleForms.isDistinctive]);
 * - 播出时间重叠: 两部各从首播起按每周一集推到最后一集, 集数不知道的只算首播那天;
 * - 集号重叠: 各从本篇第一集的 sort 起. 本条目接着它往下编号的 (TV 13 集之后的 OVA 记成第 14 集) 在它的页上找
 *   ([me.him188.ani.app.data.network.findHostWork]), 不是这种.
 *
 * 认不出的: 本篇早已播完才出的番外 (时间不重叠, 照系列名的规矩); 本篇的标题里写着番外 (「XX 迷你动画 01」之于本篇) 的, 本篇那边不查.
 */
internal object ParallelMainWorks {
    /** 条目 [subjectId] 同时播出的本篇的全部名字 (原名、中文名、别名里够长的); 表里没有本条目或没有这种本篇时为空 */
    fun namesOf(subjectId: Int, table: SeriesGraphTable, index: AnimeNameIndex): List<String> {
        val own = table.nodeOf(subjectId) ?: return emptyList()
        val ownSpan = Span.of(own) ?: return emptyList()
        val leading = table.namesOf(subjectId).flatMap(::leadingPartsOf).distinct()
        if (leading.isEmpty()) return emptyList()
        val series = DriveSeriesParts.seriesNodesOf(subjectId, table).mapTo(HashSet()) { it.id } + subjectId
        return leading.asSequence()
            .flatMap { index.worksNamed(it) }
            .distinctBy { it.id }
            .filter { it.id !in series && Span.of(it)?.overlaps(ownSpan) == true }
            .flatMap { table.namesOf(it.id) }
            .filter { TitleForms.isDistinctive(TitleForms.compact(it)) }
            .distinct()
            .toList()
    }

    /**
     * 标题 [title] 是同时播出的本篇的 (见类说明): 写着本篇的名字 ([parallelNames]), 没写本条目的名字 ([ownNames])、
     * 本条目比本篇多出来的那段与番外一类的字样.
     */
    fun claims(title: String, parallelNames: Collection<String>, ownNames: Collection<String>): Boolean {
        if (parallelNames.isEmpty()) return false
        val text = TitleForms.compact(title)
        val parallel = parallelNames.map(TitleForms::compact).filter { it.isNotEmpty() }
        if (parallel.none { it in text }) return false
        val own = ownNames.map(TitleForms::compact).filter { it.isNotEmpty() }
        if (own.any { it in text }) return false
        val extra = own.flatMap { name -> parallel.filter { it in name }.map { name.replace(it, "") } }.filter { it.length >= MIN_EXTRA_LENGTH }
        if (extra.any { it in text }) return false
        return !SPIN_OFF.containsMatchIn(title) && WorkKinds.of(title).isEmpty()
    }

    /** 名字在空格、副标题分隔符处断开的前几段 (不含整个名字), 够长的 */
    private fun leadingPartsOf(name: String): List<String> =
        BREAK.findAll(name).map { name.substring(0, it.range.first).trim() }
            .filter { TitleForms.isDistinctive(TitleForms.compact(it)) }
            .toList()

    /** 一部作品播出的日子与集号: 从首播起按每周一集推到最后一集 */
    private class Span(val start: LocalDate, val end: LocalDate, val firstSort: Int, val lastSort: Int) {
        fun overlaps(other: Span): Boolean =
            start <= other.end && other.start <= end && firstSort <= other.lastSort && other.firstSort <= lastSort

        companion object {
            fun of(node: SeriesNode): Span? {
                val start = node.airDate.toLocalDateOrNull() ?: return null
                val episodes = node.episodes?.takeIf { it > 0 } ?: 1
                val firstSort = node.firstSort ?: 1
                return Span(start, start.plus((episodes - 1) * 7, DateTimeUnit.DAY), firstSort, firstSort + episodes - 1)
            }
        }
    }

    /** 名字里断开的地方: 空格, 副标题的分隔符 */
    private val BREAK = Regex("""\s+|\s*[～~:：｜|/／]\s*""")

    /** 番外一类的字样 */
    private val SPIN_OFF = Regex(
        """迷你|ミニ|(?<![A-Za-z])mini(?![A-Za-z])|番外|小剧场|小劇場|特别篇|特別篇|特別編|短篇|ショート|(?<![A-Za-z])short(?![A-Za-z])""",
        RegexOption.IGNORE_CASE,
    )

    /** 本条目比本篇多出来的那段至少几个字 */
    private const val MIN_EXTRA_LENGTH = 2
}
