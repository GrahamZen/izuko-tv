/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.domain.episode.EpisodeAirTime
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.LookHold
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/*
 * 订阅详情每集一行写什么 (产品设计 §12「订阅详情」, 阶段照 §10 J7): 一种 ([TvEpisodeRowKind], 见 TvSubscribeEpisodeRows.kt) 一种写法
 * ([tvSubscribeEpisodeStatus]); 详情里给不给「取消下载」([tvSubscribeCanCancel]).
 */

/**
 * [episode] (此刻是 [kind]) 的行上写什么. 「到了哪一步」那一格: 等待播出 / 出了问题 · 原因 (断更的写更新延迟, 下不成的写怎么下不成的) /
 * 下载中 64% (因空间停着的「已暂停 64%」) / 等待下载 · 原因 (挡着的整机的事) / 已下载 (盘没接上的「已下载 · 存储设备未连接」, 在等另下的那一份的
 * 「已下载其他版本 · 等待当前版本」, 见 [tvSubscribeAwaitsNewCopy]) / 已删除 /
 * 不下载 / 已播出 / 等待更新 / 等待版本. 靠右那句: 下好了的多大 · 看过了; 在下的还要多久; 还没播出的几点播、在等的播出多久了
 * (到哪一刻还没有会怎样写在详情里 [tvSubscribeLateNote], 与卡右边更新状态那一行 [tvSubscribeUpdateLine]); 断更的播出多久了;
 * 下不成的换过几条; 在等更新而那个站这会儿不让查的 ([EpisodeStatus.lookHold]: 站被拦、这个站这一小时的次数用完了) 写为什么、几点继续, 详情里再写一整句.
 * 订阅这一集没有任务 (不是在下、等待下载、下不成、已下载这几种) 而本机有一份在下的 (谁建的都算, 见 [tvSubscribeShownProgressOf]):
 * 「到了哪一步」那一格整句换成「下载中 56%」(停着的「已暂停 56%」); 种类、靠右那句、详情里那句、按确定做什么都不变.
 */
internal fun tvSubscribeEpisodeStatus(input: TvSubscribeHeroInput, episode: TvSubscribeEpisode, texts: TvSubscribeHeroTexts): TvEpisodeStatus {
    val kind = tvSubscribeEpisodeKind(episode)
    val status = tvSubscribeEpisodeStageStatus(input, episode, kind, texts)
    if (kind in TV_SUBSCRIBE_TASK_KINDS) return status
    val shown = tvSubscribeShownProgressOf(episode.copies, episode.state) ?: return status
    return TvEpisodeStatus(kind, tvSubscribeShownProgressText(shown, texts), status.resource, status.fact, status.note)
}

/** 订阅这一集有任务的几种 (见 [tvSubscribeHasTask]): 行上照订阅那一份写 */
private val TV_SUBSCRIBE_TASK_KINDS = setOf(TvEpisodeRowKind.DOWNLOADING, TvEpisodeRowKind.HELD, TvEpisodeRowKind.FAILED, TvEpisodeRowKind.DONE)

/** 一集写的进度 [shown] 写成「下载中 56%」/「已暂停 56%」/「正在获取种子信息」(行上、下载管理、播放键底下那行小字) */
internal fun tvSubscribeShownProgressText(shown: TvSubscribeShownProgress, texts: TvSubscribeHeroTexts): String =
    if (shown.awaitingInfo) texts.awaitingInfo
    else tvFill(if (shown.paused) texts.pausedAt else texts.downloadingPercent, "${tvSubscribeDownloadPercent(shown.fraction)}%")

/** [episode] 照它此刻的阶段 ([kind]) 写的那一行 (见 [tvSubscribeEpisodeStatus]) */
private fun tvSubscribeEpisodeStageStatus(input: TvSubscribeHeroInput, episode: TvSubscribeEpisode, kind: TvEpisodeRowKind, texts: TvSubscribeHeroTexts): TvEpisodeStatus {
    val state = episode.state
    val copy = episode.copy
    // 照「播出后」通知算能看的 (没查过用的那一路上有没有) 写「已播出」, 不写「可播放」
    val name = if (kind.stage == EpisodeStage.AVAILABLE && state?.byAiring == true) texts.aired else texts.stages[kind.stage].orEmpty()
    val watched = texts.watched.takeIf { episode.watched }.orEmpty()
    return when (kind) {
        // 下好了而盘没接上: 照旧算下好了, 写明盘没接上
        // 要了照当前版本另下一份、还没查到 (本机那份是别的版本的): 写明在等
        TvEpisodeRowKind.DONE -> TvEpisodeStatus(
            kind,
            when {
                state?.unplugged == true || copy?.unreadable == true -> texts.doneStorageMissing.ifEmpty { name }
                tvSubscribeAwaitsNewCopy(kind, state) -> texts.awaitingNewCopy
                else -> name
            },
            fact = listOfNotNull(copy?.totalBytes?.bytes?.toString(), watched.ifEmpty { null }).joinToString(" · "),
        )

        // 在下的只写进度; 进度照订阅请求的那一份 (实时), 还没列出来的照领域层这一轮读到的 (同卡上, 见 tvSubscribeShownProgressOf);
        // BT 还在获取种子信息的只写这一句, 不写还要多久; 新的那份还没建起来、手上只有下好的旧份时也不写 (那是旧份的大小)
        TvEpisodeRowKind.DOWNLOADING -> {
            val shown = tvSubscribeShownProgressOf(episode.copies, state)
            val awaiting = shown?.awaitingInfo == true
            TvEpisodeStatus(
                kind, shown?.let { tvSubscribeShownProgressText(it, texts) } ?: name,
                fact = if (awaiting || copy?.completed == true) "" else tvSubscribeRemaining(copy, texts),
            )
        }

        TvEpisodeRowKind.UPCOMING -> TvEpisodeStatus(kind, name, fact = tvSubscribeAirFact(episode.air, input, texts))

        TvEpisodeRowKind.WAITING -> {
            val hold = state?.lookHold
            val until = when (hold) {
                is LookHold.Cooling -> hold.untilMillis
                is LookHold.SiteBudget -> hold.untilMillis
                is LookHold.Busy, null -> null
            }?.takeIf { it > input.nowMillis }
            if (state?.missingOnRoute == true) {
                // 用的那一路已经出到后面的集了, 不写等更新、播出多久
                TvEpisodeStatus(kind, texts.missingOnRoute, fact = watched)
            } else if (until == null) {
                TvEpisodeStatus(
                    kind, name,
                    fact = tvSubscribeAirFact(episode.air, input, texts),
                    note = tvSubscribeLateNote(state, input, texts),
                )
            } else {
                val blocked = hold is LookHold.Cooling
                val time = tvSubscribeResumeTime(until, input, texts)
                TvEpisodeStatus(
                    kind, name,
                    fact = tvFill(if (blocked) texts.lookBlocked else texts.lookLimit, time),
                    note = tvFill(if (blocked) texts.lookBlockedNote else texts.lookLimitNote, time),
                )
            }
        }

        // 等待下载 · 存储空间不足 (挡着的整机的事)
        TvEpisodeRowKind.HELD -> TvEpisodeStatus(kind, listOfNotNull(name, state?.hold?.let { texts.holdReasons[it] }).joinToString(" · "))

        // 靠右写换过几条都下不成 (领域层记的失效的资源)
        TvEpisodeRowKind.FAILED -> TvEpisodeStatus(
            kind,
            texts.failReasonText(tvSubscribeFailReason(state?.problem?.failWhy, state?.problem?.stalledAfterHours, state?.download?.bt == true)),
            fact = state?.deadMediaIds?.size?.takeIf { it > 0 }?.let { tvFill(texts.attempts.of(it), it) }.orEmpty(),
        )

        TvEpisodeRowKind.LATE -> TvEpisodeStatus(kind, texts.lateReason, fact = tvSubscribeAirFact(episode.air, input, texts))
        TvEpisodeRowKind.WATCHED -> TvEpisodeStatus(kind, name, fact = texts.watched)
        TvEpisodeRowKind.UNWATCHED, TvEpisodeRowKind.DELETED, TvEpisodeRowKind.SKIPPED, TvEpisodeRowKind.NO_VERSION -> TvEpisodeStatus(kind, name, fact = watched)
    }
}

/**
 * 详情里给不给「取消下载」(产品设计 O6: 这一集记跳过, 没下完的停下删掉): J2 说要下 ([EpisodeStatus.wanted]) 而还没交付的 —— 在下、被挡着、
 * 等更新、等版本、出了问题的。旧版已下好而新请求仍待查时，J7.5 显示已下载，取消只结束新请求。
 */
internal fun tvSubscribeCanCancel(kind: TvEpisodeRowKind, state: EpisodeStatus?): Boolean =
    state?.wanted == true && (kind in TV_SUBSCRIBE_CANCELLABLE_KINDS ||
            kind == TvEpisodeRowKind.DONE && state.copies.any { it.finished })

/**
 * 这一集本机下好的是别的版本的, 照当前版本另下的那一份还没查到 (O5a; 查到了在下时是下载中): 行上写「已下载其他版本 · 等待当前版本」.
 * 你挑了一条资源换的 (O10) 不算: 等的不是当前版本
 */
internal fun tvSubscribeAwaitsNewCopy(kind: TvEpisodeRowKind, state: EpisodeStatus?): Boolean =
    kind == TvEpisodeRowKind.DONE && tvSubscribeCanCancel(kind, state) && state?.userPicked != true

/** 要下而还没交付的几种 */
private val TV_SUBSCRIBE_CANCELLABLE_KINDS = setOf(
    TvEpisodeRowKind.UPCOMING, TvEpisodeRowKind.NO_VERSION, TvEpisodeRowKind.WAITING, TvEpisodeRowKind.HELD,
    TvEpisodeRowKind.DOWNLOADING, TvEpisodeRowKind.LATE, TvEpisodeRowKind.FAILED,
)

/** 详情里的整句: 当前版本通常晚多久 (知道、满一小时的才写), 到哪一刻还没有会怎样; 到时不判的为空 */
private fun tvSubscribeLateNote(state: EpisodeStatus?, input: TvSubscribeHeroInput, texts: TvSubscribeHeroTexts): String {
    val at = state?.lateAtMillis?.takeIf { it > input.nowMillis } ?: return ""
    val usual = input.subscription.version.inUse?.lagMillis?.takeIf { it >= 1.hours.inWholeMilliseconds }?.let(::tvSubscribeSpanAround)
    return listOfNotNull(
        usual?.let { tvFill((if (it.days) texts.usualLagDays else texts.usualLagHours).of(it.amount), it.amount) },
        tvFill(if (state.searchedWhenLate) texts.searchNote else texts.alertNote, tvSubscribeResumeTime(at, input, texts)),
    ).joinToString("\n")
}

/** 站点放行的时刻、判断更的时刻写成几点 (本机时区, 进到整分: 到点后的那一轮才去查); 不在今天的带上日子 */
private fun tvSubscribeResumeTime(untilMillis: Long, input: TvSubscribeHeroInput, texts: TvSubscribeHeroTexts): String {
    val minute = 1.minutes.inWholeMilliseconds
    val at = Instant.fromEpochMilliseconds((untilMillis + minute - 1) / minute * minute)
    val local = at.toLocalDateTime(input.zone)
    val today = Instant.fromEpochMilliseconds(input.nowMillis).toLocalDateTime(input.zone).date
    return if (local.date == today) tvSubscribeClock(local.hour, local.minute) else tvSubscribeDate(EpisodeAirTime(at, exact = true), input.zone, texts)
}

/** 下载中那一集靠右的一句: 还要多久 (知道速度和大小时), 或下了多少 / 共多大 */
private fun tvSubscribeRemaining(download: TvSubscribeDownload?, texts: TvSubscribeHeroTexts): String {
    download ?: return ""
    val total = download.totalBytes ?: return ""
    val fraction = download.progress ?: return ""
    val left = (total * (1 - fraction)).toLong()
    val speed = download.speedBytes ?: 0
    if (speed > 0) {
        val seconds = left / speed
        return if (seconds < 3600) tvFill(texts.remainingMinutes, (seconds / 60).coerceAtLeast(1)) else tvFill(texts.remainingHours, (seconds + 1800) / 3600)
    }
    return tvFill(texts.sizeOf, (total * fraction).toLong().bytes.toString(), total.bytes.toString())
}
