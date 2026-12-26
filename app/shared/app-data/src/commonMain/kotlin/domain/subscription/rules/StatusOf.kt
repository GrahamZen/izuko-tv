/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.EpisodeTrouble
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.schedule.CopyOwner
import me.him188.ani.app.domain.subscription.schedule.EpisodeCopy
import me.him188.ani.app.domain.subscription.schedule.EpisodeDownload
import me.him188.ani.app.domain.subscription.schedule.EpisodeProblem
import me.him188.ani.app.domain.subscription.schedule.LateSource
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.LookHold
import me.him188.ani.app.domain.subscription.schedule.SearchState
import me.him188.ani.app.domain.subscription.schedule.SubjectStatus

/**
 * 一部作品现在的样子 (每集阶段照记录与下载那边的事实现算, J7, 见 [stageOf]; 只用来显示, 不拿来做决定).
 * [hold] = 这会儿不让查的原因 (查询中心挡着、站点冷却), 给还在找的集.
 */
internal fun statusOf(input: RuleInput, now: Long, hold: LookHold?): SubjectStatus {
    var nextLook: Long? = null
    var toDownload = 0
    val views = input.episodeViews(now)
    // 用的那一路上看得出已经有的最后一集在第几个 (照集的先后); 一集都没有为 -1
    val lastOnRoute = views.indexOfLast { it.found != null || input.onRoute(it.episodeId) }
    val statuses = views.mapIndexed { index, view ->
        val episode = view.episode
        val record = view.record
        val version = view.version
        val state = record.state
        // 跟需要同一个判法
        val looking = view.watching && view.found == null
        val next = version?.let { LookTimes.pointAfter(episode.lookFromMillis, episode.airMillis, input.lateWaitOf(it), input.offset, now) }
        if (looking && next != null) nextLook = minOf(nextLook ?: Long.MAX_VALUE, next)
        val expected = version?.let { input.expectedAt(episode, it) }
        val copies = input.downloads.filter { it.episodeId == view.episodeId && it.presence != Presence.GONE }
        val delivered = state == EpisodeState.DELIVERED
        // 盘没接上 (P4): 下好的那一份读不到, 照旧算下好的
        val unplugged = copies.isNotEmpty() && copies.all { it.presence == Presence.UNREADABLE } && (delivered || copies.any { it.finished })
        val requested = view.requested
        val current = view.ownCopy?.takeIf { requested != null && it.generation == requested.generation }
        val media = view.wantedMediaId
        // 要下而被整机的事挡着: 下载那边挡着建的 (E11), 或用的那一路的源被挡着 (网盘没登录, J4.7)
        // 只算挡着的是整机的事 (网盘没登录); 本机还没准备好 (选源器、这一集的查询资料) 的照还在查, 不写成被挡着
        val routeHold = (input.looks[view.episodeId]?.outcome as? LookOutcome.Unanswered)?.hold
        val routeBlocked = routeHold != null
        val holdNow = requested?.hold ?: input.deviceHold ?: routeHold
        // J7.3 排着: 交给下载那边了, 或这次要的那条在手里 (只查到一个资源编号、手里没有那条资源的不算, 7.1b)
        val inHand = media != null && (media in input.media || requested?.mediaId == media)
        val pending = view.wanted && current == null && (requested != null || inHand || routeBlocked)
        val held = pending && holdNow != null
        val downloading = current != null && !current.finished || pending && !held && !routeBlocked
        if (episode.released && (state == EpisodeState.WANT || state == EpisodeState.REPLACE)) toDownload++
        // 「播出后」通知 (不下的集): 首发了、在全站列表里出现了就写已播出, 不看用的那一路上有没有; 从 [RuleInput.airedAt] 起算能看 (通知照它)
        val onRoute = view.found != null || input.onRoute(view.episodeId)
        val byAiring = input.airedOnly && !view.wanted
        val aired = if (byAiring) input.airedAt(episode, now) else null
        val airedOrSeen = byAiring && (episode.released || aired != null)
        val stage = stageOf(
            StageFacts(
                aired = episode.released,
                trouble = view.shownTrouble != null,
                downloading = downloading,
                held = held,
                downloaded = view.finishedCopy != null || unplugged,
                delivered = delivered,
                downloadsRead = input.downloadsRead,
                skipped = state == EpisodeState.SKIP,
                wanted = view.wanted,
                // J7.8: 查到了这一集 (R6.6), 或顺手看得出这一路上已经有 (R10); 还没查过的照旧是等更新. 「播出后」通知的照首发与全站列表
                available = onRoute || airedOrSeen,
                hasVersion = version != null,
            ),
        )
        EpisodeStatus(
            episodeId = view.episodeId,
            sort = episode.sort,
            stage = stage,
            problem = problemOf(input, view, expected),
            hold = holdNow?.takeIf { held },
            // 那一份从哪一路下的照建它的请求记的; 刚建、归属还没记下的照查到它的那一路
            download = (current ?: view.ownCopy)?.let { episodeDownloadOf(it, it.lineageKey ?: view.found?.takeIf { found -> found.mediaId == it.mediaId }?.lineageKey) },
            unplugged = unplugged,
            wanted = view.wanted,
            userPicked = view.userPicked != null,
            dueMillis = next?.takeIf { looking },
            expectedAtMillis = expected,
            lateAtMillis = expected?.takeIf { now < it && input.lateAwaited(view, version, now) },
            searchedWhenLate = input.searchesWhenLate(view),
            lookHold = hold?.takeIf { looking },
            // 「播出后」通知的集在全站列表里先出了, 时间表上还没到也算在盯 (新剧集通知照它)
            tracked = episode.tracked && (episode.inRange || aired != null),
            availableAtMillis = view.found?.atMillis,
            watchableAtMillis = watchableAtOf(input, view, unplugged, aired),
            byAiring = airedOrSeen && !onRoute,
            missingOnRoute = stage == EpisodeStage.WAITING && !view.wanted && index < lastOnRoute,
            deadMediaIds = record.dead,
            deadHashes = record.deadHashes,
            copies = copies.map { copyOf(input, it, unplugged) },
            otherVersionOnly = delivered && otherVersionOnly(input.subjectId, view.episodeId, copies, version, view.found?.mediaId),
        )
    }
    return SubjectStatus(
        subjectId = input.subjectId,
        episodes = statuses,
        toDownload = toDownload,
        nextLookMillis = nextLook,
        airedOnly = input.airedOnly && !input.askedAny,
    )
}

/**
 * 这一集的问题 (R6.7, 此刻显示的那一条, 见 [EpisodeView.shownTrouble]; N3 照它写): 应用做了什么 (另找到哪一步)、你挑的、原来那份还在没有、来源打不开、
 * 别的版本已有 (J5.2)
 */
private fun problemOf(input: RuleInput, view: EpisodeView, expected: Long?): EpisodeProblem? {
    val trouble = view.shownTrouble ?: return null
    val search = view.search
    val searchState = when {
        view.appPicked != null -> SearchState.FOUND
        search == null -> SearchState.NOT_SEARCHED
        search.lookedAtMillis == 0L -> SearchState.LOOKING
        search.outsidePreference -> SearchState.OUTSIDE_PREFERENCE
        else -> SearchState.NONE
    }
    return EpisodeProblem(
        kind = trouble.kind,
        sinceMillis = trouble.sinceMillis,
        failWhy = trouble.failWhy,
        stalledAfterHours = trouble.stalledAfterHours?.takeIf { trouble.failWhy == FailWhy.STUCK },
        userPicked = trouble.kind == TroubleKind.FAILED && view.userPicked?.mediaId == trouble.mediaId,
        // J6.4 这一集原来交付过的那份还在
        keptCopy = trouble.kind == TroubleKind.FAILED && view.finishedCopy != null,
        // 判下不成的那一份 (停滞的) 此刻还在接着下: 你挑的留着等的 (J6.4), 或照版本取的、替你挑的在等替换的 (替换也下不成时问题记的是新的那条)
        leftDownloading = trouble.kind == TroubleKind.FAILED && (
            view.leftDownloading || (trouble.failWhy == FailWhy.STUCK || trouble.failWhy == FailWhy.NO_INFO) &&
                input.own.any { it.episodeId == view.episodeId && it.mediaId == trouble.mediaId && !it.finished && it.presence != Presence.GONE }
            ),
        lateSource = lateSourceOf(input, trouble),
        search = searchState,
        // J5.2 断更只通知的作品, 存着的版本列表看得出别的版本已经有这一集
        elsewhere = input.otherVersions[view.episodeId]?.takeIf { trouble.kind == TroubleKind.LATE && input.lateNotifyOnly },
        expectedAtMillis = expected,
    )
}

/**
 * 断更时用的那一路的来源怎么了 ([LateSource]): 这一路的源此刻停用了、删掉了 (一个源都没读出来时不算), 都不是时看判的时候来源打不开没有 (J4.2).
 * 不是断更为 null.
 */
private fun lateSourceOf(input: RuleInput, trouble: EpisodeTrouble): LateSource? {
    if (trouble.kind != TroubleKind.LATE) return null
    val sourceId = input.subject.version.inUse?.lineage?.mediaSourceId
    if (sourceId != null && input.sources.isNotEmpty() && input.sources.none { it.id == sourceId }) {
        return if (sourceId in input.disabledSources) LateSource.DISABLED else LateSource.REMOVED
    }
    return LateSource.UNREACHABLE.takeIf { trouble.unreachable }
}

/**
 * T13 这一集能看了的时刻 (见 [EpisodeStatus.watchableAtMillis]): 自动下载的作品要交付了 (本机有下好的一份; 订阅下的那一份照下好的时刻, 不知道时照查到它的时刻,
 * 别处下好的为 0), 不下载的要用的那一路上查到了 (从查到的那一刻算); 「播出后」通知的不下的集照 [aired] (见 [RuleInput.airedAt]),
 * 用的那一路上更早查到的照查到的. 不能看为 null.
 */
private fun watchableAtOf(input: RuleInput, view: EpisodeView, unplugged: Boolean, aired: Long?): Long? {
    val found = view.found?.atMillis
    val finished = view.finishedCopy
    if (finished != null) return finished.takeIf { it.owner == input.owner }?.finishedAtMillis ?: found ?: 0L
    if (unplugged) return 0L
    if (input.subject.download.on) return null
    return listOfNotNull(found, aired).minOrNull()
}

/** 本机的一份换成界面读的样子 (谁建的照这一次订阅认; 盘没接上的照 [unplugged] 当下好的) */
private fun copyOf(input: RuleInput, copy: SupervisedDownload, unplugged: Boolean): EpisodeCopy = EpisodeCopy(
    cacheId = copy.cacheId,
    owner = when (val owner = copy.owner) {
        input.owner -> CopyOwner.THIS_SUBSCRIPTION
        is DownloadOwner.Subscription -> if (owner.subjectId == input.subjectId) CopyOwner.EARLIER_SUBSCRIPTION else CopyOwner.OTHER
        DownloadOwner.Other -> CopyOwner.OTHER
    },
    mediaId = copy.mediaId,
    finished = copy.finished || copy.presence == Presence.UNREADABLE && unplugged,
    progress = copy.progress,
    totalBytes = copy.totalBytes,
    readable = copy.presence == Presence.PRESENT,
)

/** 订阅下的那一份换成界面读的样子 (是不是 BT 照名额键: 种子的名额键带种子散列, 在等种子信息的也是) */
internal fun episodeDownloadOf(copy: SupervisedDownload, lineageKey: String? = null): EpisodeDownload = EpisodeDownload(
    mediaId = copy.mediaId,
    progress = copy.progress,
    totalBytes = copy.totalBytes,
    finished = copy.finished,
    bt = copy.slotKey.startsWith("torrent:") || copy.awaitingTorrentInfo,
    awaitingInfo = copy.awaitingTorrentInfo,
    pausedForSpace = copy.pausedForSpace,
    pausedByUser = copy.pausedByUser,
    lineageKey = lineageKey,
)
