/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.episode.AIRING_STALE_WINDOW
import me.him188.ani.app.domain.episode.AiringProgress
import me.him188.ani.app.domain.episode.EpisodeAirTime
import me.him188.ani.app.domain.episode.airingProgress
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.airing
import me.him188.ani.app.domain.subscription.schedule.BasicReminder
import me.him188.ani.app.domain.subscription.schedule.BasicReminderPlan
import me.him188.ani.app.domain.subscription.schedule.basicReminderKey
import me.him188.ani.app.platform.ShownSystemNotification
import me.him188.ani.app.ui.subject.collection.compact
import me.him188.ani.app.ui.subject.collection.playKeyEpisodeId
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.time.Instant

// 手机与 iPad 的基础订阅: 订阅页的一行照什么写、提醒跟系统里排着的与留着的怎么对. 都是纯函数, 数据由 TouchSubscriptions 读;
// 该排哪几条提醒、该清哪几条由订阅那边算 (BasicReminders, 设计文档 4a「手机与 iPad」).

/**
 * 订阅着的一部此刻在订阅页上的样子: [next] 下一集 (都播完了为 null), [finished] 正片都播完了, [mainCount] 正片集数,
 * [watched] 看过的那几集 (变了就跟系统再对一遍: 看过的那条已发提醒要清), [playEpisodeId] 点右边播哪一集 (同追番页的播放键).
 */
internal data class TouchSubscriptionLine(
    val subjectId: Int,
    val title: String,
    val cover: String,
    val nsfw: Boolean,
    val next: TouchNextEpisode?,
    val finished: Boolean,
    val mainCount: Int,
    val watched: Set<Int>,
    val playEpisodeId: Int?,
)

/**
 * 下一集 (集号 [sort]; 同一时刻首发的几集写「5–6」): 界面写电视播出的时刻 [airTime], 先后照首发 [releaseMillis]
 * (有平台比电视早上线的早于 [airTime]); 都为 null = 还没定.
 */
internal data class TouchNextEpisode(val sort: String, val airTime: EpisodeAirTime?, val releaseMillis: Long?)

/** 一共至多排这么多条提醒 (iOS 一个应用最多排 64 条, 留几条余量) */
internal const val TOUCH_REMINDER_LIMIT = 60

/**
 * [info] 此刻的样子, 播到哪同追番卡片 (见 airingProgress): 下一集 = 已播的最后一集后面那一集, 只知道日期的不写钟点.
 * 都播完了见 [allMainsAired].
 */
internal fun touchSubscriptionLine(info: SubjectCollectionInfo, nowMillis: Long): TouchSubscriptionLine {
    val progress = info.airingProgress(Instant.fromEpochMilliseconds(nowMillis))
    val finished = progress != null && info.allMainsAired(progress, nowMillis)
    return TouchSubscriptionLine(
        subjectId = info.subjectId,
        title = info.subjectInfo.displayName,
        cover = info.subjectInfo.imageLarge,
        nsfw = info.subjectInfo.nsfw,
        next = progress?.nextEpisode().takeUnless { finished },
        finished = finished,
        mainCount = progress?.mains?.size ?: 0,
        watched = info.episodes.filter { it.collectionType == UnifiedCollectionType.DONE }.mapTo(HashSet()) { it.episodeId },
        playEpisodeId = info.playKeyEpisodeId(),
    )
}

/**
 * 正片都播完了没有: 列着的都播了, 而且正片集数列满总集数, 或最后一集播了超过 [AIRING_STALE_WINDOW] (总集数照 Bangumi 写的话数, 有的把特别篇也算在内,
 * 正片永远凑不满; 刚播不久的可能只是后面几集还没列上). 一集都没写日期的 (老番) 照条目信息推算, 同订阅引擎.
 */
private fun SubjectCollectionInfo.allMainsAired(progress: AiringProgress, nowMillis: Long): Boolean {
    if (progress.times.all { it == null }) {
        val now = Instant.fromEpochMilliseconds(nowMillis)
        return airing(now, now.toLocalDateTime(TimeZone.currentSystemDefault()).date).state == AiringState.FINISHED
    }
    if (!progress.allAired) return false
    val listedAll = subjectInfo.totalEpisodes > 0 && progress.mains.size >= subjectInfo.totalEpisodes
    val lastAiredAt = progress.times.last()?.releaseMillis ?: return false
    return listedAll || nowMillis - lastAiredAt > AIRING_STALE_WINDOW.inWholeMilliseconds
}

/** 已播的最后一集后面那一集, 连同与它同一时刻首发的; 都播完了为 null */
private fun AiringProgress.nextEpisode(): TouchNextEpisode? {
    val first = airedIndex + 1
    if (first > mains.lastIndex) return null
    val at = times[first]
    val together = if (at == null) 1 else times.drop(first).takeWhile { it?.releaseMillis == at.releaseMillis }.size
    val sorts = mains.subList(first, first + together).map { it.episodeInfo.sort.compact() }
    return TouchNextEpisode(sortsText(sorts), at?.tvAir, at?.releaseMillis)
}

/** 一条提醒的集号, 前导零去掉 (「01」写「1」) */
internal fun reminderSorts(reminder: BasicReminder): String = sortsText(reminder.sorts.map { it.withoutLeadingZeros() })

/** 日志里写的提醒时刻「12-22 20:55」(本地时间) */
internal fun reminderClock(atMillis: Long): String {
    val at = Instant.fromEpochMilliseconds(atMillis).toLocalDateTime(TimeZone.currentSystemDefault())
    fun two(value: Int) = value.toString().padStart(2, '0')
    return "${two(at.month.number)}-${two(at.day)} ${two(at.hour)}:${two(at.minute)}"
}

/** 一集写「5」, 同一时刻首发的几集写「5–6」 */
private fun sortsText(sorts: List<String>): String =
    if (sorts.size <= 1) sorts.firstOrNull().orEmpty() else "${sorts.first()}–${sorts.last()}"

/** 「01」写「1」; 不全是数字的 (「SP1」「12.5」) 照原样 */
private fun String.withoutLeadingZeros(): String = if (isNotEmpty() && all { it.isDigit() }) trimStart('0').ifEmpty { "0" } else this

/**
 * 提醒在系统里的编号与格. 编号就是 [BasicReminder.key] (排、撤、清都照它, 也是点开时交回来的 payload);
 * 一部一格 ([slotOf]: 安卓的通知 tag、iOS 的 threadIdentifier), 新的一条替换旧的.
 */
internal object TouchReminderKeys {
    /** 编号的开头 (同 [basicReminderKey]): 读系统里排着的、留着的只看这一类 */
    const val PREFIX = "subscription-"

    fun slotOf(subjectId: Int): String = "$PREFIX$subjectId"

    /** 从编号拆回作品; 不是提醒编号的 (格名、别的通知) 为 null */
    fun subjectOf(key: String): Int? {
        if (!key.startsWith(PREFIX)) return null
        val parts = key.removePrefix(PREFIX).split('-')
        if (parts.size != 2 || parts[1].toIntOrNull() == null) return null
        return parts[0].toIntOrNull()
    }
}

/** 对一遍要做的: 排 [schedule] (已经排着的同编号照新的改), 撤掉排着的 [cancel], 拿掉通知栏里的 [removeShown]. */
internal data class TouchReminderActions(
    val schedule: List<BasicReminder>,
    val cancel: Set<String>,
    val removeShown: List<ShownSystemNotification>,
)

/**
 * 照 [plan] 跟系统里排着的 ([pending]) 与留着的 ([shown]) 对一遍; [subscribed] 此刻订着的作品.
 *
 * - 排: [plan] 要排的, 按时刻取最近的 [limit] 条;
 * - 撤: 排着而不在要排的里面的 (看过了、改期了、取消订阅了、超过了条数);
 * - 拿掉: 留着的里面那几集都看过了的 ([BasicReminderPlan.watched])、作品不订了的; 同一格留着几条的只留最新发的那条
 *   (安卓上同一格本来就只有一条, iOS 上是同一组里的几条).
 */
internal fun touchReminderActions(
    plan: BasicReminderPlan,
    subscribed: Set<Int>,
    pending: Set<String>,
    shown: List<ShownSystemNotification>,
    limit: Int = TOUCH_REMINDER_LIMIT,
): TouchReminderActions {
    val schedule = plan.upcoming.sortedBy { it.atMillis }.take(limit)
    val wanted = schedule.mapTo(HashSet()) { it.key }
    val cancel = pending.filterTo(HashSet()) { it !in wanted }
    val stale = shown.filter { notification ->
        notification.id in plan.watched || TouchReminderKeys.subjectOf(notification.id).let { it == null || it !in subscribed }
    }
    val superseded = (shown - stale.toSet())
        .groupBy { it.slot }
        .values
        .flatMap { inSlot -> inSlot.sortedByDescending { it.postedAtMillis }.drop(1) }
    return TouchReminderActions(schedule, cancel, stale + superseded)
}
