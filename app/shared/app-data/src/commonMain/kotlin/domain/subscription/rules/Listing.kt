/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import kotlinx.datetime.LocalDate
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.episode.EpisodeCompletionContext.resolveEpisodeAirTime
import me.him188.ani.app.domain.episode.isMainStory
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.airing
import me.him188.ani.app.domain.subscription.subscriptionAiringProgress
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/*
 * 暂时没有能查的集 (产品设计「选版本」): 版本只在有到了时候的正片分集时查. 没有的有两种 ——
 * - 还没开播: 平常的, 什么都不记; 开播前只在系列关系表上的首播日期变了时重读一次条目与分集 (见 coordinator.premiereChangesOf);
 * - 首播过了还没有能顺着找的正片分集 (Bangumi 上还没列分集、连载中的分集都没写播出日期、本地没有分集又取不到): 同查完没有满足偏好的一样算没有版本
 *   ([VersionMiss], 写明 [MissReason]); 条目与分集照「继续观看」刷新在看的频率重读 (见 coordinator.episodeRefreshesDue), 读到了能查的集当场选版本.
 * 在这台电视上订的 (订阅弹窗、导入收藏), 订阅的提示当场写为什么 ([nothingToLookForAtSubscribing]: 开播后查找版本 / 有了分集后查找版本).
 * 首播过了还没有能查的集, 同查不到版本一样首播后 [RuleTimes.PREMIERE_GRACE] 内只记着不告诉 ([VersionMiss.waiting]), 满了还没有进「暂时没有版本」那一条
 * (写「已开播，Bangumi 上还没有分集信息」); 订的时候已经首播过了、在这台电视上订的, 提示说过为什么, 一直不告诉 ([unlistedToldAtOf]).
 * 卡上、订阅详情一直写为什么.
 */

/** 订的那一刻为什么还没有能查的集 (订阅的提示照它写, 见 [nothingToLookForAtSubscribing]) */
enum class NothingToLookFor {
    /** 还没开播 (首播日期未到或未定): 开播后查找版本 */
    NOT_AIRED,

    /** 首播过了, Bangumi 上还没有这部作品的正片分集 ([MissReason.NO_EPISODES]) */
    NO_EPISODES,

    /** 连载中, Bangumi 上的正片分集都还没写播出日期 ([MissReason.UNDATED]) */
    UNDATED,

    /** 本地没有这部作品的分集, 从 Bangumi 也没取到 ([MissReason.UNREAD]) */
    UNREAD,
}

/**
 * 一部作品此刻有没有能查的集 ([episodes] 是照条目 [info] 排好的正片, 见 [scheduledEpisodesOf]): 有为 null; 没有时为什么.
 * 排好的正片里有集 (哪怕都还没播出) 就算有; 本地没有条目 ([info] 为 null) 或没有正片分集而最近一次没取到 ([unread]) 是读不到,
 * 没有正片分集是 Bangumi 上还没列, 有正片分集却一集都没排上 (连载中的都没写播出日期) 是没写日期.
 */
internal fun unlistedOf(info: SubjectCollectionInfo?, episodes: List<ScheduledEpisode>, unread: Boolean): MissReason? {
    if (episodes.isNotEmpty()) return null
    if (info == null) return MissReason.UNREAD
    val mains = info.episodes.filter { it.isMainStory() }
    return when {
        mains.isNotEmpty() -> MissReason.UNDATED
        unread -> MissReason.UNREAD
        else -> MissReason.NO_EPISODES
    }
}

/**
 * 没有能查的集时从哪一刻起算该有了: 条目的首播那一刻 (知道每周几点播出的照它; 只知道日期的是日本时间那天过完, 同分集算播出的办法);
 * 首播日期未定的不算 (0: 公布了还没定档, 等它定下); 本地连条目都读不到的从订上的那一刻 [subscribedAtMillis] 算.
 */
internal fun listingDueOf(info: SubjectCollectionInfo?, unlisted: MissReason?, subscribedAtMillis: Long): Long {
    if (unlisted == null) return 0
    if (info == null) return subscribedAtMillis
    @Suppress("DEPRECATION")
    val air = resolveEpisodeAirTime(info.subjectInfo.airDate, info.recurrence) ?: return 0
    return (if (air.exact) air.instant else air.instant + 1.days).toEpochMilliseconds()
}

/**
 * 该有了的时刻 [dueMillis] 过后还没有能查的集时, 从哪一刻起告诉 (进「暂时没有版本」): 同查不到版本一样等 [RuleTimes.PREMIERE_GRACE];
 * 订上的时刻 [subscribedAtMillis] 不早于 [dueMillis] (订的时候已经首播过了) 而在这台电视上订的 ([toasted]: 订阅弹窗、导入收藏, 订阅的提示写了为什么)
 * 一直不告诉, 为 null. 别的订上的 (没有那条提示) 照样告诉.
 */
internal fun unlistedToldAtOf(dueMillis: Long, subscribedAtMillis: Long, toasted: Boolean): Long? =
    if (toasted && subscribedAtMillis >= dueMillis) null else dueMillis + RuleTimes.PREMIERE_GRACE.inWholeMilliseconds

/**
 * 没有能查的集 ([unlisted]) 而过了该有的时刻 [dueMillis] 时要记下的没有版本: 到了告诉的时刻 ([unlistedToldAtOf]) 前记成在等 ([VersionMiss.waiting]),
 * 到了改成告诉过的; 告诉过的原因变了照旧算告诉过. 已经照样记着的 (同一个原因, 同样告诉没告诉) 为 null, 不重记;
 * 自动的版本已经有了的、指定的不管 (有用的那一路, 不用查).
 */
internal fun unlistedMissOf(
    version: SubscribedVersion,
    unlisted: MissReason?,
    dueMillis: Long,
    subscribedAtMillis: Long,
    now: Long,
    toasted: Boolean = true,
): VersionMiss? {
    if (unlisted == null || version.mode != VersionMode.AUTO || version.auto != null) return null
    if (dueMillis == 0L || now < dueMillis) return null
    val miss = version.miss
    val toldAt = unlistedToldAtOf(dueMillis, subscribedAtMillis, toasted)
    val told = miss?.waiting == false || toldAt != null && now >= toldAt
    if (miss != null && miss.reason == unlisted && miss.waiting == !told) return null
    return VersionMiss(now, waiting = !told, reason = unlisted)
}

/** 记着没有能查的集 (见 [unlistedMissOf]): 自动的版本还没有, 没有版本的原因不是查完了没有满足偏好的 */
internal val SubscribedVersion.unlisted: Boolean
    get() = mode == VersionMode.AUTO && auto == null && miss?.reason.let { it != null && it != MissReason.NO_MATCH }

/**
 * 订的那一刻这部作品为什么还没有能查的集 (订阅的提示照它写): [info] 是订之前读到的条目与分集 (读不到为 null, [unread] 为 true 时是取了没取到).
 * 还没开播的 (首播日期未到或未定) 为 [NothingToLookFor.NOT_AIRED]; 首播过了的照 [unlistedOf] 的原因; 已完结的、有写了日期的正片的为 null.
 */
fun nothingToLookForAtSubscribing(info: SubjectCollectionInfo?, unread: Boolean, now: Instant, today: LocalDate): NothingToLookFor? {
    if (info == null) return if (unread) NothingToLookFor.UNREAD else null
    val state = info.airing(now, today).state
    if (state == AiringState.NOT_AIRED) return NothingToLookFor.NOT_AIRED
    val mains = info.episodes.filter { it.isMainStory() }
    return when {
        mains.isEmpty() -> if (unread) NothingToLookFor.UNREAD else NothingToLookFor.NO_EPISODES
        state == AiringState.FINISHED -> null
        info.subscriptionAiringProgress(now)?.airTimes?.all { it == null } == true -> NothingToLookFor.UNDATED
        else -> null
    }
}
