/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.episode.airingProgress
import me.him188.ani.app.domain.episode.episodeTimeline
import me.him188.ani.app.domain.episode.isMainStory
import me.him188.ani.app.ui.subject.collection.compact
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.time.Instant

/**
 * 订阅动态里的一张: [subjectId] 那部的 [episodeId] (集号 [sort], 集名 [episodeName], 简介 [summary]) 在 [airedAtMillis] 播出了、还没看.
 * [final] = 最终话 (总集数知道、正片列满, 这是最后一集); [durationSeconds] Bangumi 记的片长;
 * [comments] Bangumi 上这一集的吐槽条数 (最近一次取分集时的, 不知道为 0).
 */
internal data class TouchFeedItem(
    val subjectId: Int,
    val subjectTitle: String,
    val cover: String,
    val nsfw: Boolean,
    val episodeId: Int,
    val sort: String,
    val episodeName: String,
    val summary: String,
    val airedAtMillis: Long,
    val final: Boolean,
    val durationSeconds: Int?,
    val comments: Int = 0,
)

/**
 * 订阅页的动态 (手机与 iPad 的订阅页): 订着的每部 ([subscribed]) 里已经播出、还没看 (看过、抛弃都算看了) 的正片, 一集一张,
 * 播得晚的在前 (同一时刻的按集号倒排). 看过就不再出; 跟什么时候订的无关, 订上时已经播了的也出; 还没播的、不知道播没播的不出.
 * 播没播、什么时候播的同别处: 照首发 (见 EpisodeTimeline).
 */
internal fun touchFeedItems(
    infos: Collection<SubjectCollectionInfo>,
    subscribed: Set<Int>,
    nowMillis: Long,
): List<TouchFeedItem> = buildList {
    for (info in infos) {
        if (info.subjectId !in subscribed) continue
        val mains = info.episodes.filter { it.isMainStory() }.sortedBy { it.episodeInfo.sort }
        val listedAll = info.subjectInfo.totalEpisodes > 0 && mains.size >= info.subjectInfo.totalEpisodes
        val lastId = mains.lastOrNull()?.episodeId.takeIf { listedAll }
        val timeline = info.episodeTimeline()
        for (episode in mains) {
            if (episode.collectionType == UnifiedCollectionType.DONE || episode.collectionType == UnifiedCollectionType.DROPPED) continue
            val airedAt = timeline[episode.episodeId]?.releaseMillis ?: continue
            if (airedAt > nowMillis) continue
            add(
                TouchFeedItem(
                    subjectId = info.subjectId,
                    subjectTitle = info.subjectInfo.displayName,
                    cover = info.subjectInfo.imageLarge,
                    nsfw = info.subjectInfo.nsfw,
                    episodeId = episode.episodeId,
                    sort = episode.episodeInfo.sort.compact(),
                    episodeName = episode.episodeInfo.nameCn.ifBlank { episode.episodeInfo.name }.trim(),
                    summary = feedSummaryOf(episode.episodeInfo.desc),
                    airedAtMillis = airedAt,
                    final = episode.episodeId == lastId,
                    durationSeconds = episode.episodeInfo.durationSeconds,
                    comments = episode.episodeInfo.comment,
                ),
            )
        }
    }
}.sortedWith(compareByDescending<TouchFeedItem> { it.airedAtMillis }.thenByDescending { it.sort.toFloatOrNull() ?: 0f })

/**
 * 动态顶上那一排头像里的一部 (照 B 站动态的「最常访问」): [latestAiredMillis] 最近播出的一集正片的首发时刻 (还没开播的为 null),
 * [unwatched] 动态里这部有几张 (已播、没看的集数; 头像上的点照它).
 */
internal data class TouchFeedSubject(
    val subjectId: Int,
    val title: String,
    val cover: String,
    val nsfw: Boolean,
    val latestAiredMillis: Long?,
    val unwatched: Int,
)

/**
 * 头像那一排: 订着的每部 ([subscribed], 后订的在前) 里读出来了的 ([infos]) 一部一个, 按更新时间排 —— 最近播出新集的在前,
 * 还没开播的排在最后, 一样的照 [subscribed] 的先后. [feed] 是同一时刻的动态 (见 [touchFeedItems]), 数每部还有几集没看.
 */
internal fun touchFeedSubjects(
    infos: Collection<SubjectCollectionInfo>,
    subscribed: List<Int>,
    feed: List<TouchFeedItem>,
    nowMillis: Long,
): List<TouchFeedSubject> {
    val byId = infos.associateBy { it.subjectId }
    val unwatched = feed.groupingBy { it.subjectId }.eachCount()
    return subscribed.mapNotNull { id ->
        val info = byId[id] ?: return@mapNotNull null
        val latest = info.airingProgress(Instant.fromEpochMilliseconds(nowMillis))?.run { times.getOrNull(airedIndex)?.releaseMillis }
        TouchFeedSubject(
            subjectId = id,
            title = info.subjectInfo.displayName,
            cover = info.subjectInfo.imageLarge,
            nsfw = info.subjectInfo.nsfw,
            latestAiredMillis = latest,
            unwatched = unwatched[id] ?: 0,
        )
    }.sortedByDescending { it.latestAiredMillis ?: Long.MIN_VALUE }
}

/** 卡片上的简介: 段落照旧分行, 去掉空行 (收起时只有三行, 空行会占掉一行) */
internal fun feedSummaryOf(desc: String): String = desc.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
