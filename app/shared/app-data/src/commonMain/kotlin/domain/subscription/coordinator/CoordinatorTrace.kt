/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.domain.media.query.Query
import me.him188.ani.app.domain.media.query.QueryHold
import me.him188.ani.app.domain.media.query.QueryResult
import me.him188.ani.app.domain.media.query.QueryState
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.LookHold
import me.him188.ani.app.domain.subscription.schedule.SubjectStatus
import me.him188.ani.app.domain.subscription.rules.Need
import me.him188.ani.app.domain.subscription.rules.NeedKey
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.time.Instant

/**
 * 协调器的详细日志, 写进应用日志 (Android 上是应用目录的 `files/logs/app.log`, 按天滚动), 排查订阅时直接读, 不用另开程序盯着.
 * 每行以 `Subscription trace:` 开头, 跟决定日志 (`Subscription decision`) 穿插着读:
 * - 交了哪个需要: 哪个源、哪个查询、要晚于几时、什么档、为什么; 答回来什么: 几条、有哪几集、几时查的、是不是照存着的答的,
 *   挡着、冷却、查不成的原因; 撤了哪个、哪个因为变了重交;
 * - 每部每集的阶段、该看的时刻、挡着的原因、要不要下、在不在盯新剧集、能看的时刻、下载进度 (按四分之一记) 变了的那一刻; 下次看这一部的时刻;
 * - 循环下次醒的时刻.
 * 只记变化; 第一次看到时没事的集 (还没播出的、看过的) 不记, 所以一集没有 `(first seen)` 那一行就是没事 ([quietAtFirst]). 时刻按设备时区写到秒.
 */
internal class CoordinatorTrace {
    /** 上一次发布时各集的样子 (作品, 集) → 写出来的那一段 */
    private var episodes = emptyMap<Pair<Int, Int>, String>()
    private var nextLooks = emptyMap<Int, Long?>()
    private var lastWake: Long? = null
    private var woke = false

    fun asked(need: Need, query: Query) {
        logger.info { "Subscription trace: ask ${need.key} on ${need.sourceId} [${query.key}], after ${timeText(need.fetchedAfter)}, ${need.urgency}: ${need.reason}" }
    }

    fun answered(need: Need, state: QueryState) {
        logger.info { "Subscription trace: answer ${need.key} on ${need.sourceId}: ${stateText(state)}" }
    }

    /** [key] 的需要不要了 ([changed] = 变了 (时刻、档), 接着重交) */
    fun withdrawn(key: NeedKey, changed: Boolean) {
        logger.info { "Subscription trace: ${if (changed) "changed, asking again" else "withdraw"} $key" }
    }

    /** 这一次发布的样子: 只记跟上一次比变了的 (由循环调, 不并发) */
    fun published(subjects: Map<Int, SubjectStatus>) {
        val next = HashMap<Pair<Int, Int>, String>()
        for ((subjectId, subject) in subjects) {
            for (episode in subject.episodes) {
                val key = subjectId to episode.episodeId
                val text = episodeText(episode)
                next[key] = text
                val before = episodes[key]
                if (before != text && !(before == null && quietAtFirst(episode))) logger.info { "Subscription trace: subject $subjectId ep ${episode.sort}: ${before ?: "(first seen)"} -> $text" }
            }
            val look = subject.nextLookMillis
            if (subjectId !in nextLooks || nextLooks[subjectId] != look) {
                logger.info { "Subscription trace: subject $subjectId next look ${look?.let(::timeText) ?: "none"}" }
            }
        }
        for (gone in nextLooks.keys - subjects.keys) logger.info { "Subscription trace: subject $gone is no longer subscribed" }
        episodes = next
        nextLooks = subjects.mapValues { it.value.nextLookMillis }
    }

    /** 循环要睡到 [wakeAt] (null = 至多睡到兜底的时刻); 跟上一次一样不记 */
    fun sleeping(wakeAt: Long?) {
        if (woke && wakeAt == lastWake) return
        woke = true
        lastWake = wakeAt
        logger.info { "Subscription trace: next wake ${wakeAt?.let(::timeText) ?: "none (the fallback wake)"}" }
    }

    /** 第一次看到就是这样时不记: 没在盯的集里还没播出的 (要不要下都一样, 变了再记) 与看过、不下的 */
    private fun quietAtFirst(e: EpisodeStatus): Boolean = !e.tracked && when (e.stage) {
        EpisodeStage.NOT_AIRED -> true
        EpisodeStage.AVAILABLE, EpisodeStage.WAITING -> !e.wanted
        else -> false
    }

    private fun episodeText(e: EpisodeStatus): String = buildList {
        add(e.stage.name)
        e.dueMillis?.let { add("due ${timeText(it)}") }
        e.lookHold?.let { add("hold ${holdText(it)}") }
        if (e.wanted) add("wanted")
        if (e.tracked) add("tracked")
        e.availableAtMillis?.let { add("available ${timeText(it)}") }
        e.download?.let { d ->
            val progress = if (d.finished) "done" else "${(d.progress * 4).toInt().coerceIn(0, 3) * 25}%+"
            add("download $progress${if (d.bt) " BT" else ""}${if (d.awaitingInfo) " awaiting torrent info" else ""}")
        }
        e.hold?.let { add("held $it") }
        if (e.unplugged) add("unplugged")
        if (e.userPicked) add("user picked")
        e.problem?.let { p ->
            add("problem ${p.kind.name.lowercase()}${p.failWhy?.let { " $it" }.orEmpty()}, search ${p.search.name.lowercase()}" + p.lateSource?.let { ", source ${it.name.lowercase()}" }.orEmpty())
        }
    }.joinToString(", ")

    private fun holdText(hold: LookHold): String = when (hold) {
        is LookHold.Cooling -> "site cooling until ${timeText(hold.untilMillis)}"
        is LookHold.SiteBudget -> "site budget used up until ${timeText(hold.untilMillis)}"
        is LookHold.Busy -> "busy ${hold.reason}"
    }

    private fun stateText(state: QueryState): String = when (state) {
        is QueryState.Done -> when (val result = state.result) {
            is QueryResult.Found -> buildString {
                append("done, ${result.media.size} media")
                val ranges = result.media.mapNotNull { it.episodeRange?.toString() }.distinct()
                if (ranges.isNotEmpty()) append(" [${ranges.take(MAX_RANGES).joinToString(" ")}${if (ranges.size > MAX_RANGES) " …" else ""}]")
                append(", fetched ${timeText(state.fetchedAt)}")
                if (!state.sent) append(" (stored)")
                if (result.relocated) append(", relocated")
            }

            is QueryResult.Feed -> "feed, ${result.newTitles.size} new titles, fetched ${timeText(state.fetchedAt)}"
        }

        is QueryState.Failed -> "failed (${state.kind}): ${state.reason}"
        is QueryState.Cooling -> "site cooling until ${timeText(state.untilMillis)}"
        is QueryState.Held -> when (val hold = state.hold) {
            is QueryHold.Budget -> "held: site budget used up until ${timeText(hold.untilMillis)}"
            else -> "held: $hold"
        }

        is QueryState.NotAllowed -> "not allowed: ${state.reason}"
        QueryState.NeedsCaptcha -> "the site wants a captcha"
        else -> state.toString()
    }

    private companion object {
        private val logger = logger<CoordinatorTrace>()

        /** 一次结果里至多列几段集号 */
        private const val MAX_RANGES = 16

        private fun timeText(millis: Long): String {
            val t = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
            fun two(value: Int) = value.toString().padStart(2, '0')
            return "${t.date} ${two(t.hour)}:${two(t.minute)}:${two(t.second)}"
        }
    }
}
