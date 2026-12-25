/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.continuation.DriveFolderLineage
import me.him188.ani.app.domain.media.continuation.DriveShareLineage
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.download.supervisor.CreateHolds
import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.media.download.supervisor.DownloadProblem
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.download.supervisor.RequestStatus
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.media.selection.Version
import me.him188.ani.app.domain.media.selection.torrentHashOf
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.EpisodeTrouble
import me.him188.ani.app.domain.subscription.FoundMedia
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.utils.httpdownloader.DownloadRejection

/**
 * 规则给出的一条结论 ([judge]): 协调器照它写回记录 (origin = Engine)、改自己记的, 并记一行决定日志 ([action]、[reason]; 只改自己记的那几样不记).
 * 每条注明它照的是产品设计哪一行 ([row]).
 */
sealed interface Verdict {
    val action: String?
    val reason: String

    /** 产品设计里对应的行号 */
    val row: String

    /**
     * E2 第 [episodeId] 集在用的那一路上查到了 [found] (资源 [media]); R8 学到这一集晚了 [lagSampleMillis] (不知道为 null).
     * [settled] = 照这一路办 (J4.5: 断更去掉、还没建下载的替你挑的清掉); 已经照另找到的那条在下、下好了的为 false (J4.6, 不回这一路)
     */
    data class Found(
        val episodeId: Int,
        val found: FoundMedia,
        val media: Media,
        val lagSampleMillis: Long?,
        val settled: Boolean,
        override val reason: String,
    ) : Verdict {
        override val action get() = "found"
        override val row get() = if (settled) "E2/J4.5" else "E2/J4.6"
    }

    /**
     * J4.5 补判 (E13): 第 [episodeId] 集下载列表读出来以前在用的那一路上查到了 [found] (那时只记查到的, 另找的留着), 读出来了另找的那条还没建:
     * 照这一路办 (断更去掉、替你挑的清掉), 不等这一路再答一次
     */
    data class FoundSettled(val episodeId: Int, val found: FoundMedia, override val reason: String) : Verdict {
        override val action get() = "found"
        override val row get() = "J4.5"
    }

    /** 第 [episodeId] 集在用的那一路上这一次还没有 (记着, 下一次有了学这一路晚多久, R8) */
    data class Missed(val episodeId: Int, val miss: LookMiss) : Verdict {
        override val action: String? get() = null
        override val reason: String get() = ""
        override val row get() = "R8"
    }

    /**
     * E5 第 [episodeId] 集在 [lineageKey] 那一路上断更了 ([row]: J4.1 / J4.2 / J4.4), 从 [atMillis] 起; [unreachable] = J4.2 来源打不开当成没有.
     * [search] = J5.1 自动下载的只为这一集另找; 不然 J5.2 不另找 (见 [searchesWhenLate])
     */
    data class Late(
        val episodeId: Int,
        val lineageKey: String,
        val atMillis: Long,
        val unreachable: Boolean,
        val search: Boolean,
        override val row: String,
        override val reason: String,
        /** 记着、此刻不显示的那一条问题 (7.1a), 照新的盖掉 */
        val over: EpisodeTrouble? = null,
    ) : Verdict {
        override val action get() = "late"
    }

    /**
     * E3 / J1.2 / J1.3 选版本定下了 [version]; 是有人要的那一次的清掉 [requestedAtMillis] (R9; 没有为 null);
     * [otherSites] 这一路 (BT) 在别的哪几个站上也出现过 (J4.1 平时那个站没答上来时问它们)
     */
    data class Picked(val version: PickedVersion, val requestedAtMillis: Long?, override val reason: String, val otherSites: Set<String> = emptySet()) : Verdict {
        override val action get() = "pick"
        override val row get() = "E3"
    }

    /** E4 选版本查完了, 没有满足偏好的; [dropAuto] = J1.5 重挑时存着的里没有满足的, 用着的自动版本作废 */
    data class Missing(
        val miss: VersionMiss,
        val requestedAtMillis: Long?,
        override val reason: String,
        val dropAuto: Boolean = false,
    ) : Verdict {
        override val action get() = "miss"
        override val row get() = if (dropAuto) "J1.5" else "E4"
    }

    /** E4 没有能查的集 (见 [unlistedMissOf]): 记成没有版本 [miss] (写明为什么; 首播后两天内、订阅的提示说过为什么的不告诉) */
    data class Unlisted(val miss: VersionMiss, override val reason: String) : Verdict {
        override val action get() = "unlisted"
        override val row get() = "E4"
    }

    /** J3.3 选版本一个源都没答上来: 不当查完, [retryAtMillis] 再来 */
    data class SelectionUnanswered(val retryAtMillis: Long, override val reason: String) : Verdict {
        override val action get() = "pick-unreachable"
        override val row get() = "J3.3"
    }

    /**
     * J1.2 / J1.3 照新那套重挑 ([startedAtMillis] 开始的那一次) 一个源都没存着结果. 偏好变了的 (J1.3): 版本不变, 这一次重挑算办完 (不联网再查);
     * 你那一次开关下载、再选「自动」要的 ([requestedAtMillis] 不为 null, J1.2): 那一次改成联网查 (不拿不合这一套的旧版本开新下载), 查完才算办完
     */
    data class RegroupUnstored(val startedAtMillis: Long, val requestedAtMillis: Long?, override val reason: String) : Verdict {
        override val action get() = "regroup-unstored"
        override val row get() = if (requestedAtMillis != null) "J1.2" else "J1.3"
    }

    /** E7 第 [episodeId] 集本机有了下好的一份 (要 (换) 的只认当前请求自己的那一份): 记交付, 当前请求结束; 规则定下时这一集是 [from] */
    data class Delivered(val episodeId: Int, val from: EpisodeState?, override val reason: String) : Verdict {
        override val action get() = "delivered"
        override val row get() = "E7"
    }

    /** E9 第 [episodeId] 集当前请求自己的那一份没了 (缓存页、手机控制台、看过后删、系统删的), 这一集没交付过: 记跳过, 不再自动下 */
    data class CopyGone(val episodeId: Int, override val reason: String) : Verdict {
        override val action get() = "copy-gone"
        override val row get() = "E9"
    }

    /**
     * E8 第 [episodeId] 集订阅那一份 ([mediaId]) 确定下不成了 ([why]; [stalledAfterHours] 是照设置判没进度的那一档), 照 [row]:
     * - J6.1 应用照版本取的: 记失效, 在同一路上换一条 ([replacing]), 不提醒;
     * - J6.4 你挑的: 不换, 那一份留着接着等, 提醒 ([remind]);
     * - J6.5 替你挑的: 记失效, 在所有来源里再替你挑一条 ([searchAgain], [replacing]).
     */
    data class Failed(
        val episodeId: Int,
        val mediaId: String,
        val why: FailWhy,
        val stalledAfterHours: Int?,
        val dead: Boolean,
        val remind: Boolean,
        val replacing: Boolean,
        val searchAgain: Boolean,
        override val row: String,
        override val reason: String,
        /** 那一条的种子 (认不出、不是 BT 为 null): 记失效时一起记 (R6.5) */
        val hash: String? = null,
    ) : Verdict {
        override val action get() = if (remind) "failed" else "replace"
    }

    /**
     * J6.6 第 [episodeId] 集这次要的那一份出过问题, 下载那边确定地说它没问题了 (有了进度、重启后不再报错、停滞时限调长了): 下不成的提醒去掉
     * (你挑的、应用挑的都一样)
     */
    data class Resumed(val episodeId: Int, override val reason: String, override val row: String = "J6.6") : Verdict {
        override val action get() = "resumed"
    }

    /**
     * J6.2 第 [episodeId] 集应用挑的那一份下不成 ([replacing]), 这一路上没有别的了 (换的那一刻以后查完同一路也没有, 或替你挑的再挑也没挑到):
     * 提醒「下载失败」; [search] = 这一集要下 (自动下载自己要的、你要的都算): 在所有来源里只为这一集另找 (你挑的那条下不成的是 J6.4, 只提醒)
     */
    data class Exhausted(val episodeId: Int, val replacing: Replacing, val search: Boolean, override val reason: String) : Verdict {
        override val action get() = "stuck"
        override val row get() = "J6.2"
    }

    /**
     * 在所有来源里为第 [episodeId] 集找 (R6.8 记要找): J2.4 要下的集, 这一路成了用的那一路以前就播出了、这一路上没有 (替你挑);
     * J5.1 断更了的集之后打开了下载、要下了 (断更那一刻没开下载的没找过); J6.7 替你挑的那条 ([deniedPick]) 在这台设备上下不了的线路上, 换掉重挑
     */
    data class SearchNeeded(
        val episodeId: Int,
        override val reason: String,
        override val row: String = "J2.4",
        val deniedPick: String? = null,
    ) : Verdict {
        override val action get() = "search"
    }

    /**
     * E6 / J3.2 / J3.3 在所有来源里为第 [episodeId] 集找到头了: 找到 [media] (R6.4 记替你挑的); 没有为 null; 一个源都没答上来 ([answered] = 0)
     * 的 30 分钟后再来; 没找到而别的版本有、只是不满足偏好的 [outsidePreference] 为 true
     */
    data class Searched(
        val episodeId: Int,
        val media: Media?,
        val answered: Int,
        override val reason: String,
        val outsidePreference: Boolean = false,
    ) : Verdict {
        override val action get() = "searched"
        override val row get() = when {
            media != null -> "E6"
            answered == 0 -> "J3.3"
            else -> "J3.2"
        }
    }

    /** E17 第 [episodeId] 集查到过的那一条 ([mediaId], R6.6) 这一路上后来查不到了: R6.6 清掉 */
    data class Unfound(val episodeId: Int, val mediaId: String, override val reason: String) : Verdict {
        override val action get() = "unfound"
        override val row get() = "E17"
    }


    /** 7.1b 第 [episodeId] 集当前请求要的那条手里没有, 这一次没取回来: [retryAtMillis] 以后再取 (连着没取成的次数加一) */
    data class RefetchFailed(val episodeId: Int, val retryAtMillis: Long, override val reason: String) : Verdict {
        override val action get() = "refetch-failed"
        override val row get() = "7.1b"
    }
    /** R9 那一次 ([requestedAtMillis]) 不用挑了 (版本已经定了): 清掉 */
    data class RequestHandled(val requestedAtMillis: Long) : Verdict {
        override val action: String? get() = null
        override val reason: String get() = ""
        override val row get() = "R9"
    }

    /** J4.1 用的那一路在别的哪几个站上也有 ([sites], 版本列表列着的; 你指定的版本、挑的时候只在一个站上看到的): 记下 */
    data class RouteSitesListed(val sites: RouteSites) : Verdict {
        override val action: String? get() = null
        override val reason: String get() = ""
        override val row get() = "J4.1"
    }

    /**
     * E16 [key] 那一路上看得出已经有 [episodes] 这几集: 记进 R10 (同一路的并进去, 别的一路的换掉); [lagSamples] 是其中这一路晚发的几集各晚了多久
     * (照集的先后, R8, 见 [routeLagSamples])
     */
    data class RouteSeen(val key: String, val episodes: Set<Int>, val lagSamples: List<Long> = emptyList()) : Verdict {
        override val action: String? get() = null
        override val reason: String get() = ""
        override val row get() = "E16"
    }
}

/**
 * 照这一部此刻查到的与下载的样子给结论. 同样的输入 (协调器写回了上一次的结论以后) 不再给出同样的结论.
 */
internal fun judge(input: RuleInput, now: Long): List<Verdict> {
    val verdicts = ArrayList<Verdict>()
    val views = input.episodeViews(now)
    val enabled = input.sources.mapTo(HashSet()) { it.id }
    for (view in views) judgeLook(input, view, enabled, now, verdicts)
    // E10 / E13: 下载列表读出来以前什么都不判
    if (input.downloadsRead) {
        judgeDownloads(input, views, verdicts)
        for (view in views) judgeRefetch(input, view, enabled, now, verdicts)
    }
    judgeSearches(input, views, now, verdicts)
    judgeSelection(input, now, verdicts)
    // 「播出后」通知的不下载作品不选版本, 也就不记没有能查的集 (N2 不列它)
    val selects = !(input.airedOnly && !input.askedAny)
    if (input.memory.selection == null && selects) {
        unlistedMissOf(input.subject.version, input.unlisted, input.listingDueMillis, input.subject.subscribedAtMillis, now, toasted = input.subject.request?.userAsked == true)?.let { miss ->
            val told = if (miss.waiting) ", not told (within two days of the premiere, or the subscribing toast said why)" else ", told"
            verdicts += Verdict.Unlisted(miss, "no episodes to look for: ${miss.reason.name.lowercase()}$told")
        }
    }
    // R9 那一次: 版本已经定了 (指定的, 或自动的在那一次以后挑定了) 的不用挑了; 「播出后」通知的不下载作品不挑, 也算办完
    val request = input.subject.request
    val version = input.subject.version
    if (request != null && input.memory.selection == null && verdicts.none { it is Verdict.Picked || it is Verdict.Missing }) {
        val handled = version.mode == VersionMode.PINNED || version.auto?.let { it.chosenAt >= request.requestedAtMillis } == true || !selects
        if (handled) verdicts += Verdict.RequestHandled(request.requestedAtMillis)
    }
    // E16: 手上的结果看得出这一路已经有、R10 还没记的集记下
    version.inUse?.let { inUse ->
        val known = input.memory.onRoute?.takeIf { it.key == inUse.key }?.episodes.orEmpty()
        val seen = input.routeSeen - known
        if (seen.isNotEmpty()) verdicts += Verdict.RouteSeen(inUse.key, seen, input.routeLagSamples(inUse, views, seen))
    }
    // J4.1 版本列表列着的那一路在别的站上也有、还没记下的: 记下 (重启后照它问)
    input.listedRouteSites?.takeIf { input.memory.routeSites?.key != it.key && it.key == version.inUse?.key }?.let { verdicts += Verdict.RouteSitesListed(it) }
    return verdicts
}

/** J6 这一集在用的那一路上有、只是下不成: 正在这一路上换一条 (J6.1), 或已经判过下不成 (R6.7) —— 照 J6.2 办, 不当成这一路上没有 (J2.4) */
private fun EpisodeView.failingOnRoute(input: RuleInput): Boolean =
    episodeId in input.replacing || shownTrouble?.let { it.kind == TroubleKind.FAILED && it.failWhy != FailWhy.NOT_ON_VERSION } == true

/**
 * R8 刚看出 [version] 这一路已经有的几集 ([seen]) 各晚了多久, 照集的先后: 判了断更、为它换了别的资源的集不再顺着这一路看 (J4.6), 这一路后来发了它,
 * 照发布时刻记. 只算这一路成了用的那一路以后播出的 (以前的在定版本时记过)、最近几集里的; 还在顺着这一路看的不算 (查到时照 E2 记)
 */
private fun RuleInput.routeLagSamples(version: PickedVersion, views: List<EpisodeView>, seen: Set<Int>): List<Long> = views.mapNotNull { view ->
    val episode = view.episode
    val published = routePublished[view.episodeId]?.takeIf { view.episodeId in seen && !view.watching } ?: return@mapNotNull null
    if (episode.airMillis == 0L || episode.airMillis < version.pickedAtMillis || !recentlyAired(episode)) return@mapNotNull null
    LookTimes.lagSample(episode.airMillis, foundAtMillis = 0, published, previousLookMillis = 0)
}

/** R8 [episode] 在最近播出的几集里 (之后又播出的不到 [LookTimes.RECENT_LAGS] 集): 它晚多久才说明这一路最近的速度 */
private fun RuleInput.recentlyAired(episode: ScheduledEpisode): Boolean =
    episodes.count { it.aired && it.airMillis > episode.airMillis } < LookTimes.RECENT_LAGS

/**
 * J4 第 [view] 集此刻能不能在用的那一路 [version] 上判断更: 这一路成了用的那一路以后 (订上、换版本以后) 播出的、在盯的、过了预计更新时刻 (T10a)、
 * 还没有问题、没查到过的, 这一路的源没被整机的事挡着 (J4.7). 你亲手要的 ([EpisodeView.asked]) 不判: 这一路上没有当场在所有来源里替你挑 (J2.4)
 */
internal fun RuleInput.lateJudgeable(view: EpisodeView, version: PickedVersion, now: Long): Boolean {
    val expected = expectedAt(view.episode, version) ?: return false
    return now >= expected && lateAwaited(view, version, now)
}

/** 第 [view] 集在 [version] 上等着, 过了预计更新时刻还没有就判断更: [lateJudgeable] 里不看到没到时刻的那几条 */
internal fun RuleInput.lateAwaited(view: EpisodeView, version: PickedVersion, now: Long): Boolean {
    val episode = view.episode
    val inScope = episode.airMillis != 0L && episode.airMillis >= version.pickedAtMillis
    return view.watching && inScope && !view.asked && episode.aired && view.shownTrouble == null && view.found == null && !holdBlocks(version.lineage, now)
}

/**
 * J4.7 此刻挡着 [lineage] 那一路的源的整机的事: 照各样挡 ([RuleInput.holds]) 里落在这一路的源上的 (别的网盘没登录不挡这个网盘, 网盘与 BT 同时挡着时 BT 的照样挡 BT);
 * 没给各样挡时照 [RuleInput.deviceHold]
 */
internal fun RuleInput.holdBlocks(lineage: PlaybackLineage, now: Long): Boolean {
    val scoped = holds ?: return deviceHold.blocks(lineage)
    return CreateHolds.heldForSource(scoped, lineage.mediaSourceId, lineage is TorrentLineage, now).any { it.hold.blocks(lineage) }
}

/**
 * J3.1 / J4.1 平时问的那个站 ([primary] 是它答的) 没答上来 (打不开、超时; J3a 站点冷却、额度用完同没答上来; 被整机的事挡着的不算), 这一集还在等:
 * 当场问这一路出现过的别的 BT 站 ([SubjectMemory.routeSites], 挑定版本时看到的) 里开着、能在后台问的; 没记下别的站的问开着的别的 BT 源.
 * 别的情况为空 (整季包的、不是 BT 的只问平时那个站; 这一路有、只是下不成的照 J6 换)
 */
internal fun RuleInput.sitesToAsk(view: EpisodeView, version: PickedVersion, primary: LookAnswer, now: Long): Set<String> {
    val lineage = version.lineage as? TorrentLineage ?: return emptySet()
    if (lineage.packMediaId != null) return emptySet()
    val outcome = primary.outcome as? LookOutcome.Unanswered ?: return emptySet()
    if (outcome.blocked || outcome.asking) return emptySet()
    if (!view.watching || view.found != null || view.failingOnRoute(this) || holdBlocks(lineage, now)) return emptySet()
    val askable = sources.filter { it.background && it.category == SourceCategory.BT && it.id != lineage.mediaSourceId }.mapTo(LinkedHashSet()) { it.id }
    val seen = routeSites?.takeIf { it.key == version.key }?.sites.orEmpty()
    return askable.filterTo(LinkedHashSet()) { it in seen }.ifEmpty { askable }
}

/**
 * J4.1 / J4.2 平时问的那个站 ([primary]) 没答上来时照别的站答的 ([sitesToAsk], 同一次「要晚于」的): 有一个查到了照它 (E2), 有一个说没有照它;
 * 还有没答的等它们 ([LookOutcome.Unanswered.asking]); 都没答上来、不用问为 null (照平时那个站的: J4.2 / J4.3)
 */
private fun RuleInput.elsewhereLook(view: EpisodeView, version: PickedVersion, primary: LookAnswer, now: Long): LookAnswer? {
    val sites = sitesToAsk(view, version, primary, now)
    if (sites.isEmpty()) return null
    val answered = looksElsewhere[view.episodeId].orEmpty().filter { (site, answer) -> site in sites && answer.fetchedAfter >= primary.fetchedAfter }
    answered.values.firstOrNull { it.outcome is LookOutcome.Found }?.let { return it.copy(key = primary.key) }
    answered.values.firstOrNull { it.outcome is LookOutcome.NotFound }?.let { return it.copy(key = primary.key) }
    if (sites.any { it !in answered }) return primary.copy(outcome = LookOutcome.Unanswered("asking the other sites of ${version.label}", asking = true))
    return null
}

/**
 * 7.1b 查到的那一条在这一路别的 BT 站上 (重启后手里没有, 照它的站取回; 平时问的那个站这次没问): 那个站这一次答的, 当作这一路的答案 —
 * 还发着那一条照常取到; 改发了同一路的另一条照新的记下; 答了没有就不再认它, 回到照这一路查. 这次取回就此结束, 不一直等. 没答、还没答为 null.
 */
private fun RuleInput.refetchedElsewhere(view: EpisodeView, version: PickedVersion): LookAnswer? {
    val found = view.found ?: return null
    val site = found.sourceId?.takeIf { it != version.lineage.mediaSourceId } ?: return null
    val answer = looksElsewhere[view.episodeId]?.get(site) ?: return null
    if (answer.outcome !is LookOutcome.Found && answer.outcome !is LookOutcome.NotFound) return null
    return answer.copy(key = version.key)
}

/** 两条 BT 的一路是同一字幕组、同分辨率、同字幕语言的 (站可以不同; 整季包不算) */
internal fun sameRoute(a: PlaybackLineage, b: TorrentLineage): Boolean =
    a is TorrentLineage && a.packMediaId == null && b.packMediaId == null && a.alliance == b.alliance && a.resolution == b.resolution &&
        a.subtitleLanguageIds == b.subtitleLanguageIds

/**
 * J4.7 整机的事 [this] 挡着 [lineage] 那一路的源: 存储用不了挡所有路, BT 服务没连上挡 BT 的一路, 网盘没登录或满了挡网盘的一路;
 * 空间不足不在 J4.7 里 (照旧判断更).
 */
internal fun DeviceHold?.blocks(lineage: PlaybackLineage): Boolean = when (this) {
    DeviceHold.STORAGE -> true
    DeviceHold.BT_SERVICE -> lineage is TorrentLineage
    DeviceHold.DRIVE_LOGIN, DeviceHold.DRIVE_SPACE -> lineage is DriveShareLineage || lineage is DriveFolderLineage
    DeviceHold.LOW_SPACE, null -> false
}

/**
 * 顺着用的那一路看一集查回来的:
 * - E2 查到了 (R6.6, R8 学这一集晚了多久);
 * - J4 断更 (只判这一路成了用的那一路以后播出的集, 过了预计更新时刻 T10a):
 *   J4.1 查了说没有; J4.2 没答上来而最近 1 小时别的数据源答上来过 (当成没有, 写来源打不开); J4.3 别的也都没答上来: 什么都不判;
 *   J4.4 这一路的源被删掉或关掉了: 当成没有; J4.7 被整机的事挡着 (查询自己报的、[blocks] 整机挡着这一路的源): 不算断更.
 *   J3a 站点冷却、这一小时的额度用完 (没去问) 同没答上来 (J4.1 问别的站, J4.2 / J4.3);
 * - J6.2 在同一路上换 (J6.1) 的那一刻以后这一路上也没有别的了: 查完没有; 没答上来而最近 1 小时别的数据源答上来过 (同 J4.2; 站点冷却、额度用完的等);
 *   这一路的源被删掉或关掉了 (同 J4.4);
 * - J2.4 你亲手要的集 (不分这一路成了用的那一路以前、以后播出的) 这一路上没有: 当场替你挑. 没有同断更的口径: 查了说没有, 或没答上来而最近 1 小时
 *   别的数据源答上来过, 或这一路的源被删掉、关掉了; 都没答上来的等下一次.
 */
private fun judgeLook(input: RuleInput, view: EpisodeView, enabled: Set<String>, now: Long, verdicts: MutableList<Verdict>) {
    val version = view.version ?: return
    val episode = view.episode
    val id = view.episodeId
    val expected = input.expectedAt(episode, version)
    val canLate = input.lateJudgeable(view, version, now)
    val searchOnLate = input.searchesWhenLate(view)
    // J2.4 (7.1a): 你亲手要的集 (不分新旧), 或要下、早于这一路成了用的那一路播出的集 (换版本以前就播出了, J4 不判), 还没另找、没挑、这一路上没查到;
    // 这一路有、只是下不成的不算 (正在 J6.1 换、判过下不成的照 J6.2 办)
    val beforeRoute = episode.airMillis != 0L && episode.airMillis < version.pickedAtMillis
    val askedAndOpen = view.wanted && (view.asked || beforeRoute) && view.search == null && view.userPicked == null && view.appPicked == null &&
            view.found == null && !view.failingOnRoute(input)
    // J6.7 这一路查到的、替你挑的那条在这台设备上下不了的线路上, 手上没有别的能下的: 照 J6.2 只为这一集在所有来源里找 (看得到、提醒照旧)
    if (view.wanted && (view.foundDenied || view.appPickDenied) && view.wantedMediaId == null && view.search == null) {
        verdicts += Verdict.SearchNeeded(
            id, "episode ${episode.sort}: what was found is on a line denied on this device, looking on all sources",
            deniedPick = view.request.appPick?.mediaId?.takeIf { view.appPickDenied },
        )
    }
    // T11 断更
    fun late(row: String, unreachable: Boolean, why: String) {
        verdicts += Verdict.Late(id, version.key, now, unreachable, searchOnLate, row, "episode ${episode.sort} is late on ${version.label}: $why", over = view.request.trouble)
    }

    // J6.2: 在同一路上换 (J6.1) 认的那一段 ([replacingAfter], 同 J6.1 的那条查询; 源停用、删除的不用等查询) 里查到的, 去掉失效的, 这一路上没有别的了.
    // 替你挑的 (J6.5) 不看这一路, 在所有来源里再挑挑不到才提醒 (judgeSearches)
    var exhausted = false
    fun exhaust(fetchedAfter: Long?, why: String) {
        val replacing = input.replacing[id]?.takeUnless { it.pickedForYou } ?: return
        if (exhausted || fetchedAfter != null && fetchedAfter < input.replacingAfter(view, replacing) || view.found != null || view.appPicked != null) return
        exhausted = true
        verdicts += Verdict.Exhausted(
            id, replacing, search = view.wanted,
            "nothing else of episode ${episode.sort} downloads on ${version.label} ($why)" + if (view.wanted) ": looking on all sources for this episode" else "",
        )
    }

    val primary = input.looks[id]?.takeIf { it.key == version.key }
    // J4.1 平时问的那个站没答上来: 照这一路出现过的别的 BT 站答的; 7.1b 重启后到查到它的那个别的站取回 (平时那个站没问): 照那个站答的
    val look = primary?.let { input.elsewhereLook(view, version, it, now) ?: it } ?: input.refetchedElsewhere(view, version)
    var judgedLate = false
    // J4.5 补判 (E13): 读出来以前查到的这一条 (存着的, 这一轮这一路没答) 照这一路办, 另找的那条还没建、这一条没失效
    val storedHit = view.found?.takeIf { it.lineageKey == version.key && it.mediaId !in view.record.dead }
    val elsewhere = view.appPicked
    // J6.7 查到的那一条在这台设备上下不了的线路上 ([EpisodeView.foundDenied]): 不接管、不清掉另挑的
    if (look?.outcome !is LookOutcome.Found && look?.outcome !is LookOutcome.NotFound && storedHit != null && elsewhere != null &&
        elsewhere.mediaId != storedHit.mediaId && input.downloadsRead && view.wanted && !view.pickedBuilt && !view.foundDenied
    ) {
        verdicts += Verdict.FoundSettled(
            id, storedHit,
            "episode ${episode.sort} was found on ${version.label} before the downloads read and the one found elsewhere is not built",
        )
    }
    when (val outcome = look?.outcome) {
        is LookOutcome.Found -> if (view.found?.mediaId != outcome.media.mediaId) {
            // R8: 上一次在这一路上查 (那时还没有) 的时刻: 晚多久只从「上次没有、这次有了」或发布时刻学; 只学最近几集的, 补下旧集不算
            val previous = input.memory.lastMiss[id]?.takeIf { it.key == version.key }?.fetchedAt ?: 0L
            val lag = episode.airMillis.takeIf { it != 0L && view.found == null && input.recentlyAired(episode) }
                ?.let { LookTimes.lagSample(it, outcome.fetchedAt, outcome.media.publishedTime, previous) }
            // J4.5 / J4.6 要看另找的那条建没建 (R6.4): 下载列表读出来以前看不出, 先只记查到的, 不清另找的 (E13)
            // J4.1 别的站查到的记下是哪个站 (重启后到那个站再取)
            val site = outcome.media.mediaSourceId.takeIf { it != version.lineage.mediaSourceId }
            verdicts += Verdict.Found(
                id, FoundMedia(outcome.media.mediaId, version.key, outcome.fetchedAt, site), outcome.media, lag,
                settled = input.downloadsRead && !view.pickedBuilt && !input.deniedFor(view, outcome.media),
                "episode ${episode.sort} on ${version.label}: ${outcome.media.originalTitle}",
            )
        } else if (input.downloadsRead && view.appPicked != null && !view.pickedBuilt && view.found != null && !view.foundDenied) {
            // J4.5: 读出来以前查到的, 读出来了另找的那条还没建: 照这一路办
            verdicts += Verdict.Found(
                id, checkNotNull(view.found), outcome.media, null, settled = true,
                "episode ${episode.sort} on ${version.label}, the one found elsewhere is not built: ${outcome.media.originalTitle}",
            )
        }

        is LookOutcome.NotFound -> {
            val miss = LookMiss(version.key, outcome.fetchedAt)
            if (input.memory.lastMiss[id] != miss) verdicts += Verdict.Missed(id, miss)
            // E17: 查到过的 (R6.6) 后来这一路查了确实没有 (那一条撤了), 照它下的那一份也没建: 不再认它, 下一轮照 J4 / J2.4 再判
            val stale = view.found
            if (stale != null && stale.lineageKey == version.key && outcome.fetchedAt > stale.atMillis && !view.ownCopyIs(stale.mediaId)) {
                verdicts += Verdict.Unfound(id, stale.mediaId, "episode ${episode.sort} is gone from ${version.label}: ${stale.mediaId}")
            }
            // J4.1
            if (canLate && expected != null && outcome.fetchedAt >= expected) {
                late("J4.1", unreachable = false, "past its expected time and the version says it is not there")
                judgedLate = true
            }
            // J6.2: 查完, 这一路上也没有别的了
            exhaust(look.fetchedAfter, "the version says there is nothing else")
            // J2.4: 你亲手要的集, 这一路上没有; 开着下载照 J2.5 自己要的新集等这一路 (断更照 J4)
            if (askedAndOpen) {
                verdicts += Verdict.SearchNeeded(id, "episode ${episode.sort} was asked for and is not on ${version.label}: looking on all sources")
            }
        }

        is LookOutcome.Unanswered -> when {
            // J4.7 被整机的事挡着: 不算断更; J4.1 还在问这一路别的站: 等它们答 (站点冷却、额度用完同没答上来, J3a)
            outcome.blocked || outcome.asking -> Unit
            // J4.3: 多半是断网, 等下一次
            !input.othersAnswered -> Unit
            else -> {
                when {
                    // J4.2
                    canLate -> {
                        late("J4.2", unreachable = true, "the version did not answer while other sources did (${outcome.reason})")
                        judgedLate = true
                    }
                    // J2.4: 你亲手要的集, 这一路问不了而别的源答上来过 (同 J4.2 的口径): 同这一路上没有
                    askedAndOpen -> verdicts += Verdict.SearchNeeded(
                        id, "episode ${episode.sort} was asked for and ${version.label} did not answer while other sources did (${outcome.reason}): looking on all sources",
                    )
                }
                // J6.2: 同 J4.2 当成这一路上没有别的了; 站点冷却、额度用完的等
                if (outcome.coolingUntil == null) exhaust(look.fetchedAfter, "the version did not answer while other sources did: ${outcome.reason}")
            }
        }

        null -> Unit
    }
    // J5.1: 早先断更时没另找 (没开下载, 或「当前版本断更时」选着「只通知」), 现在该另找了, 还没找过、没挑过: 只为这一集另找
    val trouble = view.shownTrouble
    if (!judgedLate && trouble?.kind == TroubleKind.LATE && searchOnLate && view.search == null && view.userPicked == null && view.appPicked == null && view.found == null) {
        verdicts += Verdict.SearchNeeded(id, "episode ${episode.sort} is late on ${version.label} and to be replaced now: looking on all sources for it", row = "J5.1")
    }
    // J2.4: 你亲手要的集, 这一路的源被删掉或关掉了 (问不了这一路, 一个源都没读出来时不算): 同这一路上没有, 在所有来源里替你挑
    val sourceGone = enabled.isNotEmpty() && version.lineage.mediaSourceId !in enabled
    // J6.2: 这一路的源被删掉或关掉了 (同 J4.4), 换不到别的
    if (sourceGone) exhaust(null, "its source is removed or disabled")
    if (sourceGone && askedAndOpen) {
        verdicts += Verdict.SearchNeeded(id, "episode ${episode.sort} was asked for and the source of ${version.label} is removed or disabled: looking on all sources")
    }
    if (judgedLate || !canLate) return
    // J4.4: 这一路的源被删掉或关掉了 (一个源都没读出来时不算)
    if (sourceGone) {
        late("J4.4", unreachable = false, "its source is removed or disabled")
        return
    }
    // 控制台拨的: 当场算断更 (不用再查一次)
    if (id in input.debug.lateNow) late("J4.1", unreachable = false, "debug: counts as late now")
}

/**
 * 订阅下的各份与交给下载那边的请求 (下载列表读出来以后才看, E13):
 * - E7 这一集本机有了下好的一份 (谁的都算; 要 (换) 的只认这一次请求的那一份, 或本机已经有的、正好就是这次要的那一条的一份 (谁的都算, 归属不动);
 *   你指定了种子里文件的 (O10b) 只认本机有一份取的正是那个文件、那个文件下完了, 谁的都算、归属不动, 见 [pinnedFileHere]): 记交付;
 * - J6 订阅那一份确定下不成了 (D6): 下载那边说不准的时候 (见 [SupervisedDownload.uncertain]) 什么都不判; 建了 3 次建不成的同下不成;
 * - J6.6 这次要的那一份出过问题, 下载那边确定地说它没问题了: 提醒去掉 (你挑的、应用挑的都一样);
 * - 只判这次要的那一份 (7.1a); 别的 (你换了一条、换了版本以后留着的) 不再判, 提醒每一轮照此刻显示 ([EpisodeView.shownTrouble]): 下不成提醒过、之后用的那一路
 *   另查到一条没失效的、它那份建起来了, 原来那一条的提醒自然不显示 (它再下不成照 J6.1 重新判).
 */
private fun judgeDownloads(input: RuleInput, views: List<EpisodeView>, verdicts: MutableList<Verdict>) {
    for (view in views) {
        val id = view.episodeId
        val record = view.record
        val state = record.state
        val requested = view.requested
        val copy = view.ownCopy
        // D5 → E7
        if (state != EpisodeState.DELIVERED) {
            // 要 (换) 的只认当前请求自己的那一份 (7.1b: 交给下载那边的是当前请求的、那一份是这一回建的、资源是此刻要的那一条; 你又挑了、换了版本的,
            // 旧请求那一回下好了不算)
            // 你指定了种子里的文件 (O10b 换文件): 只照那个文件认 —— 本机有一份 (这一回请求的、你自己缓存的都算, 归属不动) 取的正是它、它下完了才交付;
            // 别的成片 (这条资源别的文件的、刚删掉还列着的)、只看完成标记的都不算 (下载列表是几路异步汇总的, 旧的完成不能配上新的请求)
            val pin = view.userPicked
            val pinnedFile = pin?.fileInTorrent
            val delivered = if (pin != null && pinnedFile != null) {
                input.pinnedFileHere(id, pin.mediaId, pinnedFile)
            } else if (state == EpisodeState.REPLACE) {
                val now = view.requestedNow
                // 换了版本以后照旧下的那一份 (在动的旧请求照旧, 它查到的、替你挑的不再是这一路的): 认它自己的那条资源
                val itsMedia = view.wantedMediaId ?: view.request.found?.mediaId ?: view.request.appPick?.mediaId
                copy != null && copy.finished && now != null && copy.generation == now.generation && view.ownCopyIs(itsMedia) ||
                    // 要换成的那一条本机已经有一份下好的 (你自己缓存的、换回原来那一份): 替换到此为止, 照它交付 (那一份的归属不动)
                    itsMedia != null && input.finishedHere(id, itsMedia)
            } else {
                view.finishedCopy != null
            }
            if (delivered) {
                verdicts += Verdict.Delivered(id, state, "episode ${view.episode.sort} has a finished copy here")
                continue
            }
        }
        if (!view.wanted) continue
        // 当前请求交的这一回建的那一份 (旧请求的、换了资源的旧份不算: 7.1b 只有当前请求的事能改当前请求)
        val requestedNow = view.requestedNow
        // E9 那一份没了 (列表与持久记录都没了; 盘拔了、读不到的不算): 删的人不要它了, 记跳过
        if (requestedNow != null && requestedNow.copyGone) {
            verdicts += Verdict.CopyGone(id, "episode ${view.episode.sort}: the copy of ${requestedNow.mediaId} was removed")
            continue
        }
        val current = copy?.takeIf { requestedNow != null && it.generation == requestedNow.generation && it.presence == Presence.PRESENT }
        if (current != null && !current.finished) {
            // P3 / E10 说不准: 什么都不判 (记着的提醒不清、不报新问题), 读到了再照下载那边的判
            if (current.uncertain) continue
            // 7.1a 只判这次要的那一份 (同一条资源照 T12a 认: 别的站列出的同一个种子的那一份也是, 照要的那一条判); 不是这次要的照卡着留着、出错撤回办, 不再判、不另提醒
            val wanted = view.wantedMediaId?.takeIf { view.ownCopyIs(it) } ?: continue
            val why = failWhyOf(current.problem)
            val trouble = view.request.trouble?.takeIf { it.kind == TroubleKind.FAILED && it.mediaId == wanted }
            // 提醒过同一个原因的不再报: 只看此刻显示的那一条
            val reminded = view.shownTrouble?.takeIf { it.kind == TroubleKind.FAILED && it.mediaId == wanted }
            if (why == null) {
                // J6.6 下载那边确定地说它没问题了: 提醒去掉 (你挑的、应用挑的都一样)
                if (trouble != null) {
                    verdicts += Verdict.Resumed(id, "episode ${view.episode.sort}: the download ${current.mediaId} no longer has a problem")
                }
                continue
            }
            if (current.pausedForSpace) continue
            failure(view, wanted, why, (current.problem as? DownloadProblem.Stalled)?.settingHours, reminded?.failWhy, hashOf(requestedNow, wanted))
                ?.let(verdicts::add)
            continue
        }
        // 当前请求建了 3 次建不成 (视频地址那边明确拒绝的: 换了新地址还被拒, 照它记原因); 你又挑了它的是新请求, 交了新的一回再算 (O10)
        if (requestedNow != null && requestedNow.createFailed && requestedNow.mediaId == view.wantedMediaId) {
            val reminded = view.shownTrouble?.takeIf { it.kind == TroubleKind.FAILED && it.mediaId == requestedNow.mediaId }
            failure(view, requestedNow.mediaId, requestedNow.rejection?.let(::failWhyOf) ?: FailWhy.FAILED, null, reminded?.failWhy, hashOf(requestedNow, requestedNow.mediaId))
                ?.let(verdicts::add)
        }
    }
}

/** D6 建的时候视频地址那边明确拒绝 (换了新地址还被拒) 的原因 */
internal fun failWhyOf(rejection: DownloadRejection): FailWhy = when (rejection) {
    DownloadRejection.REGION_DENIED -> FailWhy.REGION_DENIED
    DownloadRejection.FORBIDDEN -> FailWhy.FORBIDDEN
    DownloadRejection.NOT_FOUND -> FailWhy.LINK_GONE
    DownloadRejection.CERTIFICATE_UNTRUSTED -> FailWhy.CERT_UNTRUSTED
}

/** D6 报的问题换成下不成的原因; 没问题为 null */
private fun failWhyOf(problem: DownloadProblem?): FailWhy? = when (problem) {
    is DownloadProblem.NoTorrentInfo -> FailWhy.NO_INFO
    is DownloadProblem.Stalled -> FailWhy.STUCK
    is DownloadProblem.Failed -> if (problem.episodeMissing) FailWhy.NO_FILE else FailWhy.FAILED
    null -> null
}

/** 交给下载那边的 [requested] 照 [mediaId] 下时那一条的种子 (同那一份的名额键); 认不出、不是这一条为 null */
private fun hashOf(requested: RequestStatus?, mediaId: String): String? =
    requested?.request?.media?.takeIf { it.mediaId == mediaId }?.let(::torrentHashOf)

/**
 * J6 第 [view] 集订阅那一份 ([mediaId], 种子 [hash]) 下不成 ([why]) 照资源是谁挑的给结论; 已经办过的 ([remindedWhy] 同一个原因已提醒、已失效的) 为 null.
 * 记失效的连种子一起记 (R6.5: 别的站上同一个种子也不再替你挑)
 */
private fun failure(view: EpisodeView, mediaId: String, why: FailWhy, stalledHours: Int?, remindedWhy: FailWhy?, hash: String?): Verdict? {
    val sort = view.episode.sort
    return when {
        // J6.4 你挑的: 不换, 那一份留着接着等, 提醒 (同一个原因提醒过的不再报)
        view.userPicked?.mediaId == mediaId -> if (remindedWhy == why) null else Verdict.Failed(
            view.episodeId, mediaId, why, stalledHours, dead = false, remind = true, replacing = false, searchAgain = false,
            "J6.4", "episode $sort: the picked $mediaId cannot download ($why), kept waiting",
        )

        mediaId in view.record.dead -> null

        // J6.5 替你挑的: 记失效, 在所有来源里再替你挑一条
        view.appPicked?.mediaId == mediaId -> Verdict.Failed(
            view.episodeId, mediaId, why, stalledHours, dead = true, remind = false, replacing = true, searchAgain = true,
            "J6.5", "episode $sort: $mediaId picked from all sources cannot download ($why), picking again", hash,
        )

        // J6.1 应用照版本取的: 记失效, 在同一路上换一条 (这一路上没别的了照 J6.2, 见 judgeLook)
        else -> Verdict.Failed(
            view.episodeId, mediaId, why, stalledHours, dead = true, remind = false, replacing = true, searchAgain = false,
            "J6.1", "episode $sort: $mediaId cannot download ($why), replacing it on ${view.version?.label}", hash,
        )
    }
}

/**
 * J3.2 在所有来源里为一集找到头了 (要晚于这会儿该找的那一次, 见 [searchDueAt]): E6 找到了记替你挑的; 没找到记下找完的时刻 (照 J3.2 往后排),
 * 一个源都没答上来的 30 分钟后再来 (J3.3); 替你挑的那条下不成、再挑也没挑到的提醒 (J6.5 → J6.2).
 * 这一轮用的那一路上出了这一集 ([Verdict.Found]) 的, 另找的结果不要 (J4.5).
 */
private fun judgeSearches(input: RuleInput, views: List<EpisodeView>, now: Long, verdicts: MutableList<Verdict>) {
    val foundNow = verdicts.filterIsInstance<Verdict.Found>().mapTo(HashSet()) { it.episodeId }
    for (view in views) {
        if (view.episodeId in foundNow) continue
        val due = input.searchDueAt(view, now) ?: continue
        val answer = input.searches[view.episodeId]?.takeIf { it.fetchedAfter >= due } ?: continue
        val sort = view.episode.sort
        val reason = when {
            answer.media != null -> "episode $sort is on another version: ${answer.media.originalTitle}"
            answer.answered == 0 -> "episode $sort: no source answered the search on all sources"
            answer.outsidePreference -> "episode $sort is on other versions, none of them meets the preference"
            else -> "episode $sort is on no other version yet"
        }
        verdicts += Verdict.Searched(view.episodeId, answer.media, answer.answered, reason, answer.outsidePreference)
        // J6.5 挑不到: 照 J6.2 提醒
        val replacing = input.replacing[view.episodeId]
        if (answer.media == null && answer.answered > 0 && replacing != null) {
            verdicts += Verdict.Exhausted(view.episodeId, replacing, search = view.wanted, "nothing else of episode $sort downloads on any source")
        }
    }
}

/** 正在选版本的那一次到头了: 定下、查完没有、一个源都没答上来 */
private fun judgeSelection(input: RuleInput, now: Long, verdicts: MutableList<Verdict>) {
    val run = input.memory.selection ?: return
    val requested = input.subject.request?.takeIf { run.userAsked }?.requestedAtMillis
    val why = run.kind.name.lowercase()
    val answer = input.selection?.takeIf { it.fetchedAfter == run.fetchedAfter } ?: return
    if (answer.answered == 0) {
        // J3.3 算这一部的时候出了错 (偏好写错、选源抛出): 同没答上来, 放开名额, 隔一会儿再来 (重挑的照旧照存着的重挑)
        if (answer.failed != null) {
            verdicts += Verdict.SelectionUnanswered(now + SelectionQueue.RETRY.inWholeMilliseconds, "$why: working out the versions failed (${answer.failed})")
            return
        }
        // J3a 本机还没准备好 (查询资料读不出、选源器没准备好): 不当查完, 重挑的也不当没存着; 隔一会儿再来 (重挑的照旧照存着的重挑)
        if (answer.notReady) {
            val reason = answer.failures.entries.take(3).joinToString { (source, failure) -> "$source: $failure" }.ifEmpty { "not ready" }
            verdicts += Verdict.SelectionUnanswered(now + SelectionQueue.RETRY.inWholeMilliseconds, "$why: not ready on this device ($reason)")
            return
        }
        if (run.regroup) {
            val reason = if (requested != null) "nothing stored to pick again from, asking the sources" else "nothing stored to pick again from, the version stays"
            verdicts += Verdict.RegroupUnstored(run.startedAtMillis, requested, "$why: $reason")
            return
        }
        val reason = answer.failures.entries.take(3).joinToString { (source, failure) -> "$source: $failure" }.ifEmpty { "no source answered" }
        verdicts += Verdict.SelectionUnanswered(now + SelectionQueue.RETRY.inWholeMilliseconds, "$why: $reason")
        return
    }
    val candidates = answer.versions
    val chosen = answer.chosen
    // J3a 还有外站没答上来 (查不成、没去问、超时)、答上来的里挑不出: 不算查完没有, 放开名额, 隔一会儿再查 (J3.3)
    if (chosen == null && !answer.complete && !run.regroup) {
        val missing = answer.failures.entries.take(3).joinToString { (source, failure) -> "$source: $failure" }.ifEmpty { "some sources did not answer" }
        verdicts += Verdict.SelectionUnanswered(now + SelectionQueue.RETRY.inWholeMilliseconds, "$why: not every source answered and none of the answers meets the preference ($missing)")
        return
    }
    if (chosen == null) {
        // 记清楚是哪一种 (见 missOf): 不满足偏好的几个、差在哪, 被排除的几个、为什么
        val waiting = waitingForReleases(input, now)
        val miss = missOf(now, waiting, candidates)
        val note = if (waiting) ", still waiting for releases after the premiere" else ""
        verdicts += Verdict.Missing(miss, requested, "$why: no version meets the preference (${missSummaryOf(miss)})$note", dropAuto = run.kind == SelectionKind.RELIST)
        return
    }
    val picked = pickedVersionOf(input, chosen, candidates, answer.followedKey, now)
    val before = input.subject.version.auto?.takeIf { it.key != picked.key }?.let { ", was ${it.label}" }.orEmpty()
    // J4.1 这一路在别的哪几个站上也出现过
    val otherSites = (picked.lineage as? TorrentLineage)?.let { route ->
        // 同一个发布合并成一行时，其他站的资源仍在 Version.media 里。主站没应答时按 J4.1 逐站补查。
        buildSet {
            for (version in candidates) {
                if (!sameRoute(version.lineage, route)) continue
                add(version.mediaSourceId)
                version.media.mapTo(this) { it.mediaSourceId }
            }
            remove(route.mediaSourceId)
        }
    }.orEmpty()
    verdicts += Verdict.Picked(picked, requested, "$why: ${picked.label} (${picked.kind})$before", otherSites)
}

/**
 * E4 这一次查不到算不算在等资源 ([VersionMiss.waiting]): 首播 (最早一集开始看的时刻, 配信比电视早的照它) 后 [RuleTimes.PREMIERE_GRACE] 内,
 * 这一部还没定下过版本、也没告诉过查不到. 有没写日期的正片 (当早就播出了) 的不算刚开播.
 */
internal fun waitingForReleases(input: RuleInput, now: Long): Boolean {
    val version = input.subject.version
    if (version.auto != null || version.miss?.waiting == false) return false
    val started = input.episodes.filter { it.inRange }
    if (started.isEmpty() || started.any { it.airMillis == 0L }) return false
    val premiere = started.minOf { minOf(it.lookFromMillis, it.airMillis) }
    return now < premiere + RuleTimes.PREMIERE_GRACE.inWholeMilliseconds
}

/**
 * 选源服务挑出 [chosen] 以后照附加规则 ([VersionRules]) 定下的版本 (一样好的里有这部作品在看的那一路 [followedKey] 就是它), 记上它最近几集各晚多久
 * (R8; 记过的照记过的, 没记过照它最近几集的发布时刻比播出, 见 [VersionRules.recentLagsOf]) 与通常晚多久.
 */
private fun pickedVersionOf(input: RuleInput, chosen: Version, candidates: List<Version>, followedKey: String?, now: Long): PickedVersion {
    val version = input.subject.version
    val recorded = listOfNotNull(version.auto, version.pinned).filter { it.lagMillis != 0L }.associateBy { it.key }
    val airMillis = input.episodes.filter { it.airMillis != 0L }.associate { EpisodeSort(it.sort) to it.airMillis }
    fun recentOf(v: Version): List<Long> = recorded[v.key]?.recentLags?.takeIf { it.isNotEmpty() } ?: VersionRules.recentLagsOf(v) { airMillis[it] }
    fun lagOf(v: Version): Long? = recorded[v.key]?.lagMillis ?: LookTimes.usualLagOf(VersionRules.recentLagsOf(v) { airMillis[it] }).takeIf { it != 0L }
    val followed = candidates.firstOrNull { it.key == followedKey }
    val picked = VersionRules.pick(chosen, candidates.ifEmpty { listOf(chosen) }, input.airing == AiringState.AIRING, input.episodes.size, followed) { lagOf(it) }
    return PickedVersion(picked.lineage, picked.name, lagMillis = lagOf(picked) ?: 0L, pickedAtMillis = now, recentLags = recentOf(picked), chosenAtMillis = now)
}

/** 7.1b 你挑的那条取回连着没取成这么多次, 算下不成 */
internal const val REFETCH_ATTEMPTS = 3

/**
 * 7.1b 当前请求要的那条手里没有 (重启后)、还没交给下载那边、也没有那一份时取回的结果 (下载列表读出来以后才看):
 * - 你挑的那条: 它所在的源停用、删掉了, 或连着 [REFETCH_ATTEMPTS] 次没取成, 算下不成 (J6.4, 原因「所选资源已无法获取」), 等你再挑;
 * - 替你挑的那条: 同样取不回来照 J6.5 记失效、再挑;
 * - 别的没取成 (查到的那条照这一路取: 这一路没答上来): 隔 30 分钟再取 (J3.3), 每次往后排. 查到的那条所在的源停用、删掉了的当这一路没有 (见 [EpisodeView.found]).
 */
private fun judgeRefetch(input: RuleInput, view: EpisodeView, enabled: Set<String>, now: Long, verdicts: MutableList<Verdict>) {
    if (!view.wanted) return
    val mediaId = view.wantedMediaId ?: return
    if (mediaId in input.media || view.requested?.mediaId == mediaId || view.ownCopyIs(mediaId)) return
    val id = view.episodeId
    val sort = view.episode.sort
    val picked = view.userPicked?.takeIf { it.mediaId == mediaId } ?: view.appPicked?.takeIf { it.mediaId == mediaId }
    val failures = view.request.refetch?.failures ?: 0
    val failedNow = if (picked != null) {
        val due = refetchDueAt(view, 0, now)
        val answer = input.picks[id]
        due != null && answer != null && answer.fetchedAfter >= due && !answer.got
    } else {
        val found = view.found ?: return
        val version = view.version ?: return
        val due = refetchDueAt(view, found.atMillis, now)
        val site = found.sourceId?.takeIf { it != version.lineage.mediaSourceId }
        val answer = if (site != null) input.looksElsewhere[id]?.get(site) else input.looks[id]?.takeIf { it.key == version.key }
        val outcome = answer?.outcome as? LookOutcome.Unanswered
        due != null && answer != null && answer.fetchedAfter >= due && outcome != null && !outcome.blocked && !outcome.asking
    }
    val gone = picked != null && enabled.isNotEmpty() && picked.sourceId !in enabled
    if (picked != null && (gone || failedNow && failures + 1 >= REFETCH_ATTEMPTS)) {
        val why = if (gone) "its source is removed or disabled" else "it could not be taken again $REFETCH_ATTEMPTS times"
        if (view.userPicked?.mediaId == mediaId) {
            if (view.shownTrouble?.failWhy != FailWhy.RELEASE_GONE) {
                verdicts += Verdict.Failed(
                    id, mediaId, FailWhy.RELEASE_GONE, null, dead = false, remind = true, replacing = false, searchAgain = false,
                    "J6.4", "episode $sort: the picked $mediaId is gone ($why), waiting for a new pick",
                )
            }
            // 提醒以后照旧隔 30 分钟再取 (源停用、删掉了的不取): 取回来了照它下、提醒去掉, 不用重启
            if (failedNow && !gone) {
                verdicts += Verdict.RefetchFailed(
                    id, now + SelectionQueue.RETRY.inWholeMilliseconds,
                    "episode $sort: the picked $mediaId could not be taken again (${failures + 1} in a row), trying again later",
                )
            }
        } else if (mediaId !in view.record.dead) {
            verdicts += Verdict.Failed(
                id, mediaId, FailWhy.RELEASE_GONE, null, dead = true, remind = false, replacing = true, searchAgain = true,
                "J6.5", "episode $sort: $mediaId picked from all sources is gone ($why), picking again",
            )
        }
        return
    }
    if (failedNow) {
        verdicts += Verdict.RefetchFailed(
            id, now + SelectionQueue.RETRY.inWholeMilliseconds,
            "episode $sort: $mediaId could not be taken again (${failures + 1} in a row), trying again later",
        )
    }
}
