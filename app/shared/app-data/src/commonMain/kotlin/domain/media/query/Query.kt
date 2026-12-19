/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import me.him188.ani.app.domain.episode.servesWholeSubject
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.encodedKey
import me.him188.ani.datasources.api.source.MediaFetchRequest

/**
 * 交给查询中心 ([QueryCenter]) 的一次查询: 对源 [sourceId] 要 [what], 结果要晚于 [fetchedAfter] (绝对时刻, 毫秒), 急不急看 [urgency].
 * 查询中心只认这些属性, 不认是谁要的.
 *
 * [fetchedAfter] 不是「至多多旧」: 重算时照同一个时刻提交, 存着的结果够新就一直够新, 不会一次次重查.
 * 回前台、追平、用户按下时是那一刻; 定期的是时刻表上的一个点.
 */
data class Query(
    val sourceId: String,
    val what: QueryWhat,
    val fetchedAfter: Long,
    val urgency: Urgency,
) {
    val key: QueryKey get() = QueryKey.of(this)
}

/** 要什么 */
sealed interface QueryWhat {
    /**
     * 照搜索名搜. [request] 是给源的请求: 条目、这一集、分集列表、搜索名、港台名、用户为这部改过的搜索名.
     * 分集列表已知且不太长时 ([servesWholeSubject]) 源给出整部各集的结果, 否则只给这一集的.
     */
    data class Search(val request: MediaFetchRequest) : QueryWhat

    /**
     * 照记住的位置取: [lineage] 是在线源的条目页或网盘的文件夹 / 分享, [request] 给这一集与范围 (同 [Search]).
     * 位置失效时当场改成照搜索名搜同一个源, 见 [QueryCenter].
     */
    data class Location(val lineage: PlaybackLineage, val request: MediaFetchRequest) : QueryWhat

    /** 全站最新列表, 见 [LatestFeeds]. 第一轮只当「该去查了」的触发, 不当结果 */
    data object Latest : QueryWhat
}

/** 急不急, 是请求的属性, 不是身份. 排在前面的先查 (同一个站上插队), 也决定全局挡与额度挡不挡它 */
enum class Urgency {
    /** 有人盯着屏幕, 用户按的 */
    Interactive,

    /** 刚发生了事、有人在等 (回前台、全站列表里出现了、位置失效当场重搜) */
    Event,

    /** 时刻表上的 */
    Periodic,

    /** 一次查很多源 (选版本) */
    Bulk,
}

/**
 * 合并键: 同键在查的并进去, 存着的结果按键给. [text] 写明是哪个源、要什么:
 * - 搜索: 源 + 条目 + 名字版本 (实际要搜、要认的名字) + 范围 (整部或第几集);
 * - 位置: 源 + 位置 + 范围;
 * - 全站列表: 源.
 *
 * 分集列表不在键里: 新集开播分集列表变了还是同一个查询, 结果写明照哪份分集列表查的 ([QueryResult.Found.episodesDigest]).
 */
data class QueryKey(val sourceId: String, val text: String) {
    override fun toString(): String = "$sourceId/$text"

    companion object {
        fun of(query: Query): QueryKey = QueryKey(
            query.sourceId,
            when (val what = query.what) {
                is QueryWhat.Search -> "search:${what.request.subjectId}:${scopeOf(what.request)}:n=${namesDigest(what.request)}"
                is QueryWhat.Location -> "location:${stableDigest(what.lineage.encodedKey())}:${scopeOf(what.request)}"
                QueryWhat.Latest -> "latest"
            },
        )

        /** 范围: 整部 (源给出各集) 或第几集 */
        private fun scopeOf(request: MediaFetchRequest): String =
            if (request.servesWholeSubject) "whole" else "ep:${request.episodeSort}:${request.episodeEp}"

        /** 名字版本: 源搜、认这部用的名字 (改了搜索名、多了港台名就是另一个版本) */
        private fun namesDigest(request: MediaFetchRequest): String = stableDigest(
            listOf(
                request.subjectNameCN.orEmpty(),
                request.subjectNames.joinToString("\u0001"),
                request.fallbackSearchKeywords.joinToString("\u0001"),
                request.catalogSubjectName.orEmpty(),
                request.nameHints.ownNames.joinToString("\u0001"),
                request.nameHints.seriesNames.joinToString("\u0001"),
                request.nameHints.otherWorkNames.joinToString("\u0001"),
            ).joinToString("\u0002"),
        )
    }
}

/** 请求照的哪份分集列表 */
internal fun episodesDigestOf(request: MediaFetchRequest): String =
    stableDigest(request.episodes.joinToString("\u0001") { "${it.episodeId}:${it.sort}:${it.ep}" })

/** 跨进程、跨平台都一样的摘要 (FNV-1a 64 位, 十六进制): 存盘的键与文件名用 */
internal fun stableDigest(text: String): String {
    var hash = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
    for (byte in text.encodeToByteArray()) {
        hash = hash xor (byte.toLong() and 0xff)
        hash *= 0x100000001b3L
    }
    return hash.toULong().toString(16).padStart(16, '0')
}
