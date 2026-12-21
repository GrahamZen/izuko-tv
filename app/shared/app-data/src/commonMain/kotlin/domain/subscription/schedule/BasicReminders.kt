/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.facts.SubscriptionFacts
import me.him188.ani.app.domain.subscription.rules.ResourceTimes
import me.him188.ani.app.domain.subscription.rules.ScheduledEpisode
import me.him188.ani.app.domain.subscription.rules.SubjectMemory
import me.him188.ani.app.domain.subscription.rules.scheduledEpisodesOf
import me.him188.ani.app.domain.subscription.rules.startOfDayMillis
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/*
 * 手机与 iPad 的基础订阅提醒 (产品设计 4a「手机与 iPad」): 应用不在后台跑, 打开时照时间表把每部接下来的几集排成系统的定时通知, 到点由系统发.
 * 这里只算该排哪几条、该清哪几条; 排、撤、清是各平台的事. 定在资源大概出来的时刻 ([ResourceTimes], 同电视上「播出后」通知 11.1a): 应用开着时
 * 协调器在全站列表里记下的发布时刻也用得上; 在列表里先看到了的不撤也不提前, 照样到点提醒.
 */

/**
 * 一条定时提醒: 作品 [subjectId] 的 [episodeIds] (集号 [sorts]) 在 [atMillis] 提醒, 同一时刻首发的几集一条; [final] = 含最后一集正片
 * (条目写了总集数、分集表列满时才知道; 通知写「（最终话）」). [key] 是这一条的编号 (作品与最早那一集): 平台排、撤、清都照它.
 */
data class BasicReminder(
    val subjectId: Int,
    val episodeIds: List<Int>,
    val sorts: List<String>,
    val atMillis: Long,
    val final: Boolean,
) {
    val key: String get() = basicReminderKey(subjectId, episodeIds.first())
}

/** [subjectId] 第 [firstEpisodeId] 集起的那一条提醒的编号 (见 [BasicReminder.key]) */
fun basicReminderKey(subjectId: Int, firstEpisodeId: Int): String = "subscription-$subjectId-$firstEpisodeId"

/**
 * 此刻该做的: 排 [upcoming] (接下来的; 已经排着的同 [BasicReminder.key] 照新的改时间), 撤掉排着而不在 [upcoming] 里的 (看过了、停播改期、取消订阅);
 * 清掉已经发出、编号在 [watched] 里的 (那几集都看过了).
 */
data class BasicReminderPlan(val upcoming: List<BasicReminder>, val watched: Set<String>)

/** 提前排多久以内的 */
val BASIC_REMINDER_AHEAD: Duration = 21.days

/** 一部至多排几条 */
const val BASIC_REMINDER_PER_WORK: Int = 3

/** 首发过了多久以内的还看它看没看过 (清掉已发的那一条) */
val BASIC_REMINDER_CLEAR_WITHIN: Duration = 30.days

/**
 * 一部订阅接下来要排的定时提醒: 订阅那天 0 点 ([sinceMillis]) 起首发 (新剧集, T14b)、当前用户档没看过、资源大概在 [now] 之后
 * [BASIC_REMINDER_AHEAD] 以内出 (照 [times]) 的正片, 同一时刻首发的几集并成一条, 照首发先后至多 [BASIC_REMINDER_PER_WORK] 条. 首发时刻不知道的 (没写日期) 不排. [lastEpisodeId] = 最后一集正片 (知道才给).
 */
internal fun basicRemindersOf(subjectId: Int, episodes: List<ScheduledEpisode>, times: ResourceTimes, sinceMillis: Long, now: Long, lastEpisodeId: Int?): List<BasicReminder> =
    groupsOf(episodes.filter { times.dueAt(it) > now && times.dueAt(it) - now <= BASIC_REMINDER_AHEAD.inWholeMilliseconds && it.releaseMillis >= sinceMillis && !it.watched })
        .take(BASIC_REMINDER_PER_WORK)
        .map { group ->
            BasicReminder(subjectId, group.map { it.episodeId }, group.map { it.sort }, times.dueAt(group.first()), final = lastEpisodeId != null && group.any { it.episodeId == lastEpisodeId })
        }

/**
 * 一部订阅里已经首发 (在 [now] 以前、[BASIC_REMINDER_CLEAR_WITHIN] 以内)、订阅那天起的各条提醒里, 那几集都看过了的编号 (已经发出的照它清掉)
 */
internal fun basicRemindersWatched(subjectId: Int, episodes: List<ScheduledEpisode>, sinceMillis: Long, now: Long): Set<String> =
    groupsOf(episodes.filter { it.releaseMillis in sinceMillis..now && now - it.releaseMillis <= BASIC_REMINDER_CLEAR_WITHIN.inWholeMilliseconds })
        .filter { group -> group.all { it.watched } }
        .mapTo(HashSet()) { basicReminderKey(subjectId, it.first().episodeId) }

/** 照首发时刻分组 (同一时刻首发的一组), 照时刻先后 */
private fun groupsOf(episodes: List<ScheduledEpisode>): List<List<ScheduledEpisode>> =
    episodes.filter { it.releaseMillis != 0L }.groupBy { it.releaseMillis }.entries.sortedBy { it.key }.map { it.value }

/**
 * 手机与 iPad 上照订阅算 [BasicReminderPlan] (平台打开应用时、回到前台时调 [plan]). 每部照本机读得到的条目与分集 (Bangumi 的播出日期加每周钟点,
 * 有平台先上线的照平台, 同 [scheduledEpisodesOf]), 看没看过照当前用户档.
 */
class BasicReminders internal constructor(
    private val reads: SubscriptionReads,
    private val facts: SubscriptionFacts,
    /** 协调器记着的各集发布时刻 ([SubjectMemory.feedSeen]) */
    private val feedSeen: suspend (subjectId: Int) -> Map<Int, Long>,
) {
    /** 此刻该排的与该清的 */
    suspend fun plan(): BasicReminderPlan {
        val now = facts.now()
        val zone = facts.timeZone()
        val upcoming = ArrayList<BasicReminder>()
        val watched = HashSet<String>()
        for ((subjectId, subscribed) in reads.subscriptions()) {
            val info = facts.collection(subjectId) ?: continue
            val since = startOfDayMillis(subscribed.subscribedAtMillis, zone)
            val episodes = scheduledEpisodesOf(info, sinceMillis = since, now = Instant.fromEpochMilliseconds(now), hints = facts.timeHints(subjectId, info))
            val total = info.subjectInfo.totalEpisodes
            val last = episodes.lastOrNull()?.episodeId?.takeIf { total > 0 && episodes.size >= total }
            upcoming += basicRemindersOf(subjectId, episodes, ResourceTimes(episodes, feedSeen(subjectId)), since, now, last)
            watched += basicRemindersWatched(subjectId, episodes, since, now)
        }
        return BasicReminderPlan(upcoming.sortedBy { it.atMillis }, watched)
    }
}
