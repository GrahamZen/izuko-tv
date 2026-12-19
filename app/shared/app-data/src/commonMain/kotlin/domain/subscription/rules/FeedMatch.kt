/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.query.FeedTitle
import me.him188.ani.app.domain.mediasource.search.TitleForms
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.contains
import me.him188.ani.datasources.api.topic.titles.RawTitleParser
import me.him188.ani.datasources.api.topic.titles.parse
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * 在全站列表里等的一集: 用的那一路是单集的 BT, 在源 [sourceId] 上; 标题里要有 [keywords] 之一 (比较写法, 见 [TitleForms.compact])
 * 与 [sorts] 之一.
 *
 * @property sinceMillis 列表要覆盖到这一刻才算数: 够不到时, 看到的可能是后来别的组发的, 最早那一条已经滚出去了. 不要求为 0
 */
data class FeedWait(
    val subjectId: Int,
    val episodeId: Int,
    val sourceId: String,
    val keywords: List<String>,
    val sorts: List<EpisodeSort>,
    val sinceMillis: Long = 0,
)

/**
 * 全站列表的标题怎么对上一集: 番名之一和这一集的集号都要有才算; 整季合集算提到了每一集; 集数认不出的哪一集都不算.
 * 只是疑似: 只用来当场顺着用的那一路去查这一集 (全站列表只当触发, 不当结果), 查回来的照样过「是这一集」的规则.
 * 拉取归查询中心 (`QueryWhat.Latest`), 隔多久拉照 [intervalOf].
 */
internal object FeedMatch {
    /** 标题的比较写法与解析出的集数 */
    class Title(val compact: String, val episodes: EpisodeRange?) {
        /** 提到了这部番的名字之一, 也有这一集 (整季包也算) */
        fun mentions(keywords: List<String>, sorts: List<EpisodeSort>): Boolean =
            episodes != null && sorts.any { it in episodes } && keywords.any { it in compact }
    }

    fun titleOf(title: String): Title = Title(TitleForms.compact(title), RawTitleParser.getDefault().parse(title, null).episodeRange)

    /** [items] (列表里的条目) 里提到了的那几集 (作品, 集) 与提到它的几条里最早的发布时刻 (都认不出为 null) */
    fun hits(items: List<FeedTitle>, waits: List<FeedWait>): Map<Pair<Int, Int>, Long?> {
        if (items.isEmpty() || waits.isEmpty()) return emptyMap()
        val parsed = items.map { titleOf(it.title) to it.publishedMillis }
        val oldest = items.mapNotNull { it.publishedMillis }.minOrNull()
        val hits = HashMap<Pair<Int, Int>, Long?>()
        for (wait in waits) {
            if (wait.sinceMillis != 0L && oldest != null && oldest > wait.sinceMillis) continue
            val mentioned = parsed.filter { (title, _) -> title.mentions(wait.keywords, wait.sorts) }
            if (mentioned.isNotEmpty()) hits[wait.subjectId to wait.episodeId] = mentioned.mapNotNull { it.second }.minOrNull()
        }
        return hits
    }

    /** 全站列表隔多久拉一次: 覆盖几天的 2 小时一次 (滚得慢, 也大), 只覆盖十几个小时的半小时一次 (要及时); 拉不成的照 [FAILED_RETRY] */
    fun intervalOf(coverage: Duration?): Duration = if (coverage != null && coverage >= 3.days) 2.hours else 30.minutes

    /** 拉不成的过这么久再拉 */
    val FAILED_RETRY: Duration = 30.minutes
}
