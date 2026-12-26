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
import me.him188.ani.app.domain.media.continuation.WebSourceLineage
import me.him188.ani.app.domain.media.download.supervisor.DownloadProblem
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.download.supervisor.RequestStatus
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.media.query.Urgency
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.EpisodeMedia
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeRequest
import me.him188.ani.app.domain.subscription.EpisodeSearch
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.EpisodeTrouble
import me.him188.ani.app.domain.subscription.FoundMedia
import me.him188.ani.app.domain.subscription.LateAction
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.facts.QuerySource
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * 一次需要: 对源 [sourceId] 要 [what] (照第 [episodeId] 集建请求), 结果要晚于 [fetchedAfter], 档 [urgency];
 * 为什么要它 ([reason], 写进决定日志). 协调器照它向查询中心交查询, 同一个 [key] 的需要变了 (时刻、档) 就换一次.
 * [storedOnly] = 只要存着的结果 (重挑版本, J1.2 / J1.3): 没存着的当这个源没答上来, 不联网.
 */
data class Need(
    val key: NeedKey,
    val sourceId: String,
    val what: NeedWhat,
    val episodeId: Int,
    val fetchedAfter: Long,
    val urgency: Urgency,
    val reason: String,
    val storedOnly: Boolean = false,
)

/** 一个需要是为了什么 (协调器按它把查回来的交还给规则) */
sealed interface NeedKey {
    val subjectId: Int

    /** J3.1 顺着第 [episodeId] 集用的那一路看 (或认回查到过的那一条, R6.6) */
    data class Look(override val subjectId: Int, val episodeId: Int) : NeedKey

    /** J4.1 第 [episodeId] 集平时问的那个站没答上来: 问这一路出现过的别的 BT 站 [sourceId] */
    data class LookElsewhere(override val subjectId: Int, val episodeId: Int, val sourceId: String) : NeedKey

    /** 认回第 [episodeId] 集 R6.4 那一条 (你挑的、替你挑的) */
    data class Picked(override val subjectId: Int, val episodeId: Int) : NeedKey

    /** J3.2 在所有来源里为第 [episodeId] 集挑 (替你挑、另找): 问源 [sourceId] */
    data class Search(override val subjectId: Int, val episodeId: Int, val sourceId: String) : NeedKey

    /** 正在选版本: 问源 [sourceId] */
    data class Select(override val subjectId: Int, val sourceId: String) : NeedKey
}

/** 要什么 */
sealed interface NeedWhat {
    /** 照记住的位置取 (在线源的条目页、网盘的文件夹; 源打不开记住的位置时查询中心当场改成照搜索名搜) */
    data class Location(val lineage: PlaybackLineage) : NeedWhat

    /** 照搜索名搜 */
    data object Search : NeedWhat
}

/** 规则的时刻 */
internal object RuleTimes {
    /**
     * J3.2 查所有来源: 这一集 (没有版本时是最近一集) 播出后这几个时刻各查一次. 没有版本时到此为止 (之后出了新的一集、改了版本偏好、打开版本列表再查);
     * 替你挑、另找再往后每天一次 ([SEARCH_DAILY])
     */
    val MISS_RECHECKS: List<Duration> = listOf(Duration.ZERO, 1.hours, 3.hours, 6.hours, 1.days, 2.days)

    /** J3.2 播出 2 天以后每隔这么久查一次所有来源 */
    val SEARCH_DAILY: Duration = 1.days

    /** 首播后这么久内还没有满足偏好的版本算在等资源 (E4, 见 VersionMiss.waiting), 不告诉用户 */
    val PREMIERE_GRACE: Duration = 2.days

    /** 建好这么久里下载列表里还没有不算没了 (记录是异步写的, 见下载监督的 Presence.PENDING) */
    val DOWNLOAD_SETTLE: Duration = 2.minutes

    /** J4.2 用的那一路没答上来时, 看最近这么久里别的数据源有没有答上来 */
    val OTHERS_ANSWERED_WITHIN: Duration = 1.hours
}

/**
 * 一集在规则眼里的样子 (从 [RuleInput] 现算, 需要、结论、要下的、阶段共用).
 *
 * @property record R6 这一集的记录
 * @property version R4 用的那一路; 没有为 null
 * @property want J2 要不要下、哪一行定的
 * @property ownCopy 这一次订阅为这一集建的、还在的那一份 (一时读不到、刚建的也算): 先认这一回请求建的, 再认下好的
 * @property requested 这一集交给下载那边的请求与结果; 没交为 null
 * @property finishedCopy 本机这一集下好的一份 (谁的都算, 盘没接上的也算); 没有为 null
 * @property request 7.1b 当前请求 (见 [requestNow])
 * @property lateDue T10a 按此刻的断更等待时间, 这一集在用的那一路上的预计更新时刻已过 (见 [lateDueOf]); 没有用的那一路、没写播出日期的算过了
 * @property foundGone 当前请求查到的那一条手里没有 (没交给下载那边、没有那一份), 而它所在的源停用、删掉了: 取不回来, 当这一路没有 (J4.4、J2.4)
 * @property airedOnly 这部照「播出后」通知 ([RuleInput.airedOnly]): 在盯的那一批不顺着用的那一路看, 只有要下的集看
 * @property lateNotifyOnly 断更只通知、不为那一集另找 ([RuleInput.lateNotifyOnly])
 */
internal data class EpisodeView(
    val episode: ScheduledEpisode,
    val record: EpisodeRecord,
    val version: PickedVersion?,
    val want: Want,
    val ownCopy: SupervisedDownload?,
    val requested: RequestStatus?,
    val finishedCopy: SupervisedDownload?,
    val request: EpisodeRequest = record.request ?: EpisodeRequest(chosenAt = version?.pickedAtMillis ?: 0),
    val lateDue: Boolean = true,
    val foundGone: Boolean = false,
    val foundDenied: Boolean = false,
    val appPickDenied: Boolean = false,
    val ownCopyAliases: Set<String> = emptySet(),
    val airedOnly: Boolean = false,
    val lateNotifyOnly: Boolean = false,
) {
    val episodeId: Int get() = episode.episodeId

    /** T12a [ownCopy] 是资源 [mediaId] 的一份: 编号一样, 或在 [ownCopyAliases] 里 (别的站列出的同一个种子) */
    fun ownCopyIs(mediaId: String?): Boolean = ownCopy != null && mediaId != null && (ownCopy.mediaId == mediaId || mediaId in ownCopyAliases)

    /** J2 要下 */
    val wanted: Boolean get() = want.download

    /** 引擎写记录时认的当前请求 (见 [EpisodeEdit]) */
    val ref: RequestRef get() = RequestRef(request.id, request.chosenAt)

    /** R6.6 当前请求在这一集用的那一路上查到的 (照路认; 换了一路的不算; 手里没有、它所在的源停用、删掉了的不算, 7.1a) */
    val found: FoundMedia? get() = request.found?.takeIf { version != null && it.lineageKey == version.key && !foundGone }

    /** R6.4 你挑的: 当前请求的目标 */
    val userPicked: EpisodeMedia? get() = request.pick

    /** R6.7 当前请求上的断更, 记的那一路是此刻用的那一路; 显示不显示还看到没到期 ([shownTrouble]) */
    private val lateOnRoute: EpisodeTrouble?
        get() = request.trouble?.takeIf { it.kind == TroubleKind.LATE && it.lineageKey == version?.key }

    /**
     * 判过断更, 而此刻不该为它另找: 按此刻的断更等待时间 (调长了) 这一集还没到预计更新时刻 (J4.8, 提醒也不显示, 见 [shownTrouble]),
     * 或「当前版本断更时」选了「只通知」 ([lateNotifyOnly], 提醒照旧; 你亲手要的集照 J2.4 找, 不算). 为它另找 ([search]) 停下, 另找到了还没建下载的那一条
     * ([appPicked]) 不建; 已经照它建了的那一份照旧下完 (J4.6). 到了预计更新时刻、改回换其他版本时接着办
     */
    val lateSearchHeld: Boolean get() = lateOnRoute != null && (!lateDue || lateNotifyOnly && !asked)

    /** R6.4 当前请求替你挑的、没失效的; 断更这会儿不另找 ([lateSearchHeld]) 时只认已经照它建了的 */
    val appPicked: EpisodeMedia?
        get() = request.appPick?.takeIf { it.mediaId !in record.dead && !appPickDenied && (!lateSearchHeld || ownCopyIs(it.mediaId)) }

    /** R6.8 当前请求替你挑的进度; 断更这会儿不另找 ([lateSearchHeld]) 时停下; 没有为 null */
    val search: EpisodeSearch? get() = request.search?.takeIf { !lateSearchHeld }

    /**
     * 7.1a 这次要的资源: 你挑的 ([userPicked]), 用的那一路查到的、没失效的、不在这台设备上下不了的线路上的 ([found], [foundDenied]),
     * 替你挑的 ([appPicked]), 取第一个; 都没有为 null
     */
    val wantedMediaId: String?
        get() = userPicked?.mediaId ?: found?.takeIf { it.mediaId !in record.dead && !foundDenied }?.mediaId ?: appPicked?.mediaId

    /** 交给下载那边的请求是当前请求的 (编号一样, D1); 旧请求交的、还没交的为 null */
    val requestedNow: RequestStatus? get() = requested?.takeIf { it.request.requestId == request.id }

    /**
     * 7.1a 此刻显示的问题, 只看当前请求上的: 断更照此刻的预计更新时刻到了才显示 (J4.8); 下不成照当前请求此刻的样子 ——
     * 还没有别的资源 (另找中、换不到) 显示, 那一份又没问题了 (J6.6) 不显示; 跨版本替你挑的 (J6.2 / J6.5 另找到的) 留到交付 (提醒改写已更换);
     * 同一路接替的 (J6.1 查到的) 那一份建起来了不显示
     */
    val shownTrouble: EpisodeTrouble?
        get() {
            val trouble = request.trouble ?: return null
            if (trouble.kind == TroubleKind.LATE) return lateOnRoute?.takeIf { lateDue }
            val failed = trouble.mediaId ?: return trouble
            val wanted = wantedMediaId
            if (wanted == null || wanted == failed) {
                val copy = ownCopy?.takeIf { ownCopyIs(failed) && !it.finished }
                // 恢复了: 那一份在下、下载那边确定没问题
                if (copy != null && copy.problem == null && !copy.uncertain) return null
                return trouble
            }
            // 跨版本替你挑的: 提醒留到下好交付
            if (wanted == appPicked?.mediaId) return trouble
            // 同一路接替的: 它那一份建起来了就不显示
            val built = ownCopyIs(wanted) || requested?.let { it.mediaId == wanted && it.cacheId != null } == true
            return trouble.takeUnless { built }
        }

    /** J2.4 你亲手要的: 记录是「要」或「要 (换)」(下载管理里勾上、单集下载、换资源、打开下载时选集弹窗里勾着的已播出集); 开着下载照 J2.5 自己要的新集不算 */
    val asked: Boolean get() = record.state == EpisodeState.WANT || record.state == EpisodeState.REPLACE

    /**
     * 7.1a 手上一份卡着、不是这次要的那条: 订阅那一份没下完、没出错 (下到一半出错的照旧撤回), 停滞了 (没进度、拿不到种子信息), 或还没动起来
     * (没下到过字节) 而这一集判过下不成 (当前请求记着下不成, 或这一集有失效的资源 R6.5: 下不成以后再挑到、另找到、刚建好的; 换了版本开了新请求以后也算);
     * 照版本取的、替你挑的下不成换一条 (J6.1 / J6.2 / J6.5). 找到替换以前接着下, 新的一条接替它 (见 [requestsOf]).
     * 在动的 (下到过字节、没报问题)、这一集没出过问题正常在下的不换, 它下好照常交付
     */
    val leftDownloading: Boolean
        get() {
            val copy = ownCopy ?: return false
            if (copy.finished || ownCopyIs(wantedMediaId) || copy.problem is DownloadProblem.Failed) return false
            if (copy.stuck) return true
            if (copy.moving) return false
            return request.trouble?.kind == TroubleKind.FAILED || record.dead.isNotEmpty()
        }

    /** 照 R6.4 那一条 (当前请求的) 在下、下好了 (J4.6: 不回用的那一路) */
    val pickedBuilt: Boolean get() = (userPicked ?: appPicked)?.let { ownCopyIs(it.mediaId) } == true

    /**
     * J3.1 要顺着用的那一路看: 播出了或到了开始看的时候、要下 (J2) 或在盯的那一批 (照「播出后」通知的不算, [airedOnly])、有用的那一路、还没交付也没跳过、这一集要的还没有
     * (「要」本机有下好的一份就有了; 「要 (换)」本机原来那份不算, 只认当前请求自己的那一份)、不是你挑的资源、订阅还没为当前请求建那一份
     * (在下的接着下完, 换版本不动没出过问题的, O7; 照替你挑的那条在下的不回这一路, J4.6). 停滞了、等替换的那一份 ([leftDownloading]) 不算建了:
     * 照旧顺着这一路看, 看到了新的一条就接替它; 「要 (换)」手上那份下好的旧份也不算
     */
    val watching: Boolean get() = episode.inRange && awaited

    /** 同 [watching], 还没播出、没到开始看的时候的也算: 到了它的第一个查的时刻要醒 (见 [nextWakeAt]) */
    val awaited: Boolean
        get() {
            val replacing = record.state == EpisodeState.REPLACE
            return (wanted || episode.tracked && !airedOnly) && version != null &&
                record.state != EpisodeState.DELIVERED && record.state != EpisodeState.SKIP &&
                (replacing || finishedCopy == null) && userPicked == null &&
                (ownCopy == null || leftDownloading || replacing && ownCopy.finished)
        }
}

/** 7.1b 引擎写记录时认的当前请求: 编号 [id] 与开的时候用的那一路这一次选定的时刻 [chosenAt] (见 [EpisodeRequest]) */
data class RequestRef(val id: Long, val chosenAt: Long)

/**
 * 7.1b 第 [record] 那一集此刻的当前请求: 存着的; 没存的当作这一刻的「照版本取」(用的那一路 [version] 这一次选定的时刻); 照版本取的请求开的时候用的那一路
 * 这一次选定的时刻变了 (O7 换版本、换回原来那一路、引擎重挑到另一路) 而它那一份 ([ownCopy]) 不在动, 开新请求照新的一路.
 * 在动 = 下好了、下到过字节而没报问题, 或这个请求没判过下不成而它没报问题正常在下: 照旧 (下好照常交付), 卡住了再开; 判过下不成的那个请求照旧时
 * 它记着的下不成当场不算 (那一份是下不成以后另找到的, A63). 判过下不成、另找到的那一份还没下到字节的不算在动, 由新的一路接替 ([EpisodeView.leftDownloading]).
 * 你挑的请求照旧 (判过下不成的换版本那一刻由 O7 开新请求)
 */
internal fun requestNow(record: EpisodeRecord, version: PickedVersion?, ownCopy: SupervisedDownload?, ownCopyAliases: Set<String> = emptySet()): EpisodeRequest {
    val chosenAt = version?.pickedAtMillis ?: 0L
    val stored = record.request ?: return EpisodeRequest(chosenAt = chosenAt)
    if (stored.pick != null || stored.chosenAt == chosenAt) return stored
    val itsMedia = stored.found?.mediaId ?: stored.appPick?.mediaId
    val failed = stored.trouble?.kind == TroubleKind.FAILED
    val inMotion = ownCopy != null && (ownCopy.mediaId == itsMedia || itsMedia in ownCopyAliases) && (ownCopy.finished || ownCopy.moving || ownCopy.problem == null && !failed)
    if (!inMotion) return EpisodeRequest(chosenAt = chosenAt)
    return if (failed) stored.copy(trouble = null) else stored
}

/** 在动: 下到过字节, 此刻没报问题 (停滞、拿不到种子信息、出错) */
internal val SupervisedDownload.moving: Boolean
    get() = progress > 0f && problem == null

/** 停滞了 (没进度、拿不到种子信息): 还可能动起来, 接着下 */
internal val SupervisedDownload.stuck: Boolean
    get() = problem is DownloadProblem.Stalled || problem is DownloadProblem.NoTorrentInfo

/** J6.7 [mediaId] 在第 [episodeId] 集此刻下载时不要的线路上, 而那一集还没有它的那一份 ([ownCopy]) */
private fun RuleInput.deniedHere(episodeId: Int, mediaId: String, ownCopy: SupervisedDownload?): Boolean {
    if (isCopyOf(ownCopy, mediaId)) return false
    val line = media[mediaId]?.let(::lineKeyOf) ?: return false
    return line in blockedLines[episodeId].orEmpty()
}

/** J6.7 刚查到的 [found] 在 [view] 那一集此刻下载时不要的线路上 (那一集手里已经有它的那一份的不算): 不拿来接管、不清掉另挑的 */
internal fun RuleInput.deniedFor(view: EpisodeView, found: Media): Boolean {
    if (view.ownCopyIs(found.mediaId)) return false
    val line = lineKeyOf(found) ?: return false
    return line in blockedLines[view.episodeId].orEmpty()
}

/**
 * O10b 第 [episodeId] 集本机有一份资源 [mediaId] (同一条资源照 T12a 认) 取的正是种子里的 [file]、这个文件下完了 (见 [SupervisedDownload.file]):
 * 谁的都算 (你自己缓存的也算, 归属不动). 你指定了文件的请求只照它认这次的文件到手没有; 别的成片、只看完成标记的都不算
 */
internal fun RuleInput.pinnedFileHere(episodeId: Int, mediaId: String, file: String): Boolean =
    downloads.any { it.episodeId == episodeId && it.presence == Presence.PRESENT && isCopyOf(it, mediaId) && it.file?.let { f -> f.path == file && f.downloaded } == true }

/** 第 [episodeId] 集资源 [mediaId] 在本机有一份下好的 (谁的都算, 读得到的; 同一条资源照 T12a 认, 见 [isCopyOf]) */
internal fun RuleInput.finishedHere(episodeId: Int, mediaId: String): Boolean =
    downloads.any { it.episodeId == episodeId && it.finished && it.presence == Presence.PRESENT && isCopyOf(it, mediaId) }

/** 各集现算的样子 */

internal fun RuleInput.episodeViews(now: Long): List<EpisodeView> = episodes.map { episode ->
    val id = episode.episodeId
    val record = subject.episode(id)
    val requested = requests[id]
    val finished = downloads.firstOrNull { it.episodeId == id && it.finished && it.presence != Presence.GONE }
    val version = subject.version.inUse
    val ownCopy = ownCopyOf(id)
    val aliases = aliasesOf(ownCopy)
    val request = requestNow(record, version, ownCopy, aliases)
    // 你指定了种子里的文件 (O10b 换文件): 只有这个文件下完了的一份才算本机已有, 这一集别的成片不算
    val pin = request.pick
    val pinnedFile = pin?.fileInTorrent
    val hasFinishedCopy = if (pin != null && pinnedFile != null) pinnedFileHere(id, pin.mediaId, pinnedFile) else finished != null
    EpisodeView(
        episode = episode,
        record = record,
        version = version,
        want = wantOf(record.state, episode, subject.download, hasFinishedCopy = hasFinishedCopy),
        ownCopy = ownCopy,
        requested = requested,
        finishedCopy = finished,
        request = request,
        lateDue = lateDueOf(episode, version, now),
        foundGone = request.found?.let { found ->
            val inHand = found.mediaId in media || requested?.mediaId == found.mediaId || isCopyOf(ownCopy, found.mediaId)
            val site = found.sourceId ?: version?.lineage?.mediaSourceId
            !inHand && sources.isNotEmpty() && site != null && sources.none { it.id == site }
        } == true,
        // J6.7 查到的、替你挑的那条在这台设备上下不了的线路上 (看得到、能提醒, 只是应用不拿它建下载; 已经建了的那一份照旧下)
        foundDenied = request.found?.let { deniedHere(id, it.mediaId, ownCopy) } == true,
        appPickDenied = request.appPick?.let { deniedHere(id, it.mediaId, ownCopy) } == true,
        ownCopyAliases = aliases,
        airedOnly = airedOnly,
        lateNotifyOnly = lateNotifyOnly,
    )
}

/** J5.2 这一部断更只通知、不为那一集另找: 不下载的, 或「当前版本断更时」([LateAction]) 选了「只通知」 */
internal val RuleInput.lateNotifyOnly: Boolean get() = !subject.download.on || settings.lateAction == LateAction.NOTIFY

/** J5.1 第 [view] 集断更时为它在所有来源里另找: 这一部断更要另找 ([lateNotifyOnly])、这一集要下 */
internal fun RuleInput.searchesWhenLate(view: EpisodeView): Boolean = !lateNotifyOnly && view.wanted

/** T10a 第 [episode] 集按此刻的断更等待时间在 [version] 上到了预计更新时刻 (见 [EpisodeView.lateDue]); 没有用的那一路、没写播出日期的算到了 */
internal fun RuleInput.lateDueOf(episode: ScheduledEpisode, version: PickedVersion?, now: Long): Boolean {
    version ?: return true
    return expectedAt(episode, version)?.let { now >= it } ?: true
}

/** 这一部的错峰 */
internal val RuleInput.offset: Long get() = LookTimes.offsetOf(subjectId, salt)

/** T10 [version] 在播出以后等多久才算断更 (毫秒) */
internal fun RuleInput.lateWaitOf(version: PickedVersion): Long =
    LookTimes.lateWaitOf(settings.lateWait, version.kind, version.usualLag)

/** R8 这一路通常比播出晚多久 (毫秒): 最近几集的中位数; 一集都没记的 (刚指定的) 照版本列表上写的; 不知道为 0 */
internal val PickedVersion.usualLag: Long get() = if (recentLags.isEmpty()) lagMillis else LookTimes.usualLagOf(recentLags)

/** T10a 第 [episode] 集在 [version] 上的预计更新时刻 (播出 + 断更等待时间); 控制台拨过的照拨的; 没写播出日期的为 null */
internal fun RuleInput.expectedAt(episode: ScheduledEpisode, version: PickedVersion): Long? {
    debug.lateNow[episode.episodeId]?.let { return it }
    return episode.airMillis.takeIf { it != 0L }?.let { LookTimes.expectedAt(it, lateWaitOf(version)) }
}

// ---------------------------------------------------------------- 需要

/**
 * 这一部此刻要的查询:
 * - **顺着版本看** (J3.1): 要看的集照时刻表 ([LookTimes.pointAtOrBefore]) 查用的那一路所在的源 (怎么查见 [lookWhatOf]), 「要晚于」取时刻表上的那个点;
 *   刚变成要看的、回前台、全站列表里出现了的已播出的集, 「要晚于」是那一刻 ([Urgency.Event]). 几样取最晚的那个.
 * - **问这一路别的站** (J4.1): 平时问的那个站没答上来、要判断更的那一刻, 问这一路出现过的别的 BT 站 ([sitesToAsk]), 「要晚于」同平时那一次.
 * - **认回资源**: 查到了 (R6.6)、要下、还没交给下载那边而手里没有那条资源 (重启后) 时, 照查到它的那次查询的时刻再取一次 (存着的结果答, 不发请求);
 *   R6.4 那一条同理 ([NeedKey.Picked]).
 * - **查所有来源** (J3.2): 替你挑、另找 (见 [searchNeeds]).
 * - **选版本**: 正在选的那一次对它的各源 (后台的 [Urgency.Bulk], 有人要的 [Urgency.Interactive]).
 */
internal fun needsOf(input: RuleInput, now: Long): List<Need> {
    val sources = input.sources.associateBy { it.id }
    val needs = ArrayList<Need>()
    for (view in input.episodeViews(now)) {
        lookNeed(input, view, sources, now)?.let(needs::add)
        needs += elsewhereNeeds(input, view, now)
        pickedNeed(input, view, now)?.let(needs::add)
        needs += searchNeeds(input, view, now)
    }
    input.memory.selection?.let { run ->
        for (source in run.sources) {
            if (source !in sources) continue
            // 偏好变了、开关下载的重挑 (J1.2 / J1.3): 只照存着的答, 没存着的这个源当没答上来, 不联网
            val urgency = when {
                run.regroup -> Urgency.Event
                run.userAsked -> Urgency.Interactive
                else -> Urgency.Bulk
            }
            needs += Need(
                NeedKey.Select(input.subjectId, source), source, NeedWhat.Search, run.episodeId, run.fetchedAfter, urgency,
                "select a version: ${run.kind.name.lowercase()}" + if (run.regroup) " from the stored results" else "", storedOnly = run.regroup,
            )
        }
    }
    return needs
}

private fun lookNeed(input: RuleInput, view: EpisodeView, sources: Map<String, QuerySource>, now: Long): Need? {
    val version = view.version ?: return null
    val sourceId = version.lineage.mediaSourceId
    val key = NeedKey.Look(input.subjectId, view.episodeId)
    val found = view.found
    if (found != null) {
        // 查到了、要下、还没交给下载那边: 手里没有那条资源 (重启后) 时照查到它的那次查询再取一次; 这一路别的站查到的 (J4.1) 到那个站取.
        // 停滞了、等替换的那一份不算建了 (查到的就是接替它的)
        if (!view.wanted || view.ownCopy != null && !view.leftDownloading || view.userPicked != null || view.appPicked != null || found.mediaId in input.media) return null
        if (view.requested?.mediaId == found.mediaId) return null
        // 7.1b 没取成的隔 30 分钟再取, 每次往后排
        val due = refetchDueAt(view, found.atMillis, now) ?: return null
        val site = found.sourceId?.takeIf { it != sourceId && version.lineage is TorrentLineage }
        if (site != null) {
            return Need(
                NeedKey.LookElsewhere(input.subjectId, view.episodeId, site), site, NeedWhat.Search, view.episodeId, due, Urgency.Event,
                "take the found media again from $site",
            )
        }
        return Need(key, sourceId, lookWhatOf(version.lineage), view.episodeId, due, Urgency.Event, "take the found media again")
    }
    if (!view.watching || sourceId !in sources) return null
    val episode = view.episode
    val wait = input.lateWaitOf(version)
    val times = buildList {
        // E1 / J3.1 按时刻: 播出起每小时一次, 到预计更新时刻后一天; 再往后三天每 6 小时一次, 之后每天一次
        val lookPoint = LookTimes.pointAtOrBefore(episode.lookFromMillis, episode.airMillis, wait, input.offset, now)
        lookPoint?.let { add(Triple(it, Urgency.Periodic, "the look time")) }
        // J3.1 当场: 刚变成要看的 (追平、打开下载、把已播出的集加进下载)、回到前台、全站列表里出现了
        if (episode.aired) {
            input.memory.wantedSince[view.episodeId]?.let { add(Triple(it, Urgency.Event, "it became wanted")) }
            input.foregroundAtMillis.takeIf { it > 0 }?.let { add(Triple(it, Urgency.Event, "back to the foreground")) }
            input.feedHits[view.episodeId]?.let { add(Triple(it, Urgency.Event, "seen in the site-wide feed")) }
        }
        // J6.1 在同一路上换一条: 照下不成那一刻所在的那一段 (查的时刻) 存着的那一份接着换, 不为换一条再去取 (同 Judge 判这一路没别的了, [replacingAfter])
        input.replacing[view.episodeId]?.let { add(Triple(input.replacingAfter(view, it), Urgency.Event, "replacing a download that failed")) }
    }
    // 要晚于取最晚的那个; 急不急取还没办到的那几样里最急的 (这一路上这一集上一次查回来以后才有的)
    val (at, _, why) = times.maxWithOrNull(compareBy<Triple<Long, Urgency, String>> { it.first }.thenByDescending { it.second }) ?: return null
    val lastFetched = input.looks[view.episodeId]?.takeIf { it.key == version.key }?.outcome?.fetchedAtOrNull() ?: 0L
    val pending = times.filter { it.first > lastFetched }
    val (_, urgency, urgentWhy) = pending.minByOrNull { it.second } ?: times.first { it.first == at && it.third == why }
    val reason = if (urgentWhy == why) why else "$why; $urgentWhy"
    // 标了不让后台查询的源只有用户按的才查
    if (urgency != Urgency.Interactive && sources[sourceId]?.background == false) return null
    return Need(key, sourceId, lookWhatOf(version.lineage), view.episodeId, at, urgency, "episode ${episode.sort} on ${version.label}: $reason")
}

/**
 * J6.1 在同一路上换一条认的「要晚于」: 下不成那一刻 ([Replacing.sinceMillis], 存着的) 所在的那一段的起点 —— J3.1 查的时刻里不晚于它的最后一个,
 * 还没到第一个查的时刻的照下不成那一刻. 只从存着的开始时刻推, **不读此刻**: 发查询 ([lookNeed])、判这一路没别的了 (Judge 的 J6.2) 都照它, 每轮一样
 */
internal fun RuleInput.replacingAfter(view: EpisodeView, replacing: Replacing): Long {
    val version = view.version ?: return replacing.sinceMillis
    val episode = view.episode
    return LookTimes.pointAtOrBefore(episode.lookFromMillis, episode.airMillis, lateWaitOf(version), offset, replacing.sinceMillis) ?: replacing.sinceMillis
}

/**
 * J3.1 / J4.1 平时问的那个站没答上来: 问这一路别的 BT 站 ([sitesToAsk]), 跟平时那一次同一个「要晚于」.
 */
private fun elsewhereNeeds(input: RuleInput, view: EpisodeView, now: Long): List<Need> {
    val version = view.version ?: return emptyList()
    val primary = input.looks[view.episodeId]?.takeIf { it.key == version.key } ?: return emptyList()
    return input.sitesToAsk(view, version, primary, now).map { site ->
        Need(
            NeedKey.LookElsewhere(input.subjectId, view.episodeId, site), site, NeedWhat.Search, view.episodeId, primary.fetchedAfter, Urgency.Periodic,
            "episode ${view.episode.sort}: ${version.label} did not answer, asking $site",
        )
    }
}

/**
 * 顺着 [lineage] 看用什么查: 记着位置的 (在线源的条目页、网盘的文件夹或分享) 照位置取; 别的 (BT) 照搜索名搜 ——
 * 跟选版本、版本列表那几次是同一个查询, 能并进去、照存着的答 (顺手带回的别的版本也存进版本列表, J1.6).
 */
internal fun lookWhatOf(lineage: PlaybackLineage): NeedWhat = when (lineage) {
    is WebSourceLineage -> if (lineage.subjectUrl != null) NeedWhat.Location(lineage) else NeedWhat.Search
    is DriveFolderLineage, is DriveShareLineage -> NeedWhat.Location(lineage)
    else -> NeedWhat.Search
}

private fun pickedNeed(input: RuleInput, view: EpisodeView, now: Long): Need? {
    // R6.4 当前请求的那一条 (你挑的、替你挑的; 替你挑的失效了的不再取, 你自己又挑了它的照取)
    val picked = view.userPicked ?: view.appPicked ?: return null
    if (!view.wanted || view.ownCopy?.mediaId == picked.mediaId || picked.mediaId in input.media) return null
    // 已经交给下载那边了 (请求带着那条资源): 不用再取
    if (view.requested?.mediaId == picked.mediaId) return null
    // 7.1b 没取成的隔 30 分钟再取, 每次往后排
    val due = refetchDueAt(view, 0, now) ?: return null
    return Need(
        NeedKey.Picked(input.subjectId, view.episodeId), picked.sourceId, NeedWhat.Search, view.episodeId, due, Urgency.Event,
        "take the picked media of episode ${view.episode.sort} again",
    )
}

// ---------------------------------------------------------------- 选版本

/**
 * 这一部想不想选版本: 自动的版本才选; 定下的版本应用不整部重挑 (断更、资源下不成只为那一集另找, J5、J6).
 * - 还没有版本、也没查完过: 新订上的、从指定改回自动的 (J1.1; R9 这台电视上点的当场选, 见 [me.him188.ani.app.domain.subscription.SelectionRequest.userAsked]);
 *   有源一直没答上来而隔一会儿再来的 (J3.3), 答过的源照下面同一串时刻重问;
 * - 查完没有满足偏好的: 最近一集播出时、之后 1 小时、3 小时、6 小时、1 天、2 天各再选一次 (J3.2, [RuleTimes.MISS_RECHECKS]);
 * - 查完没有以后有网盘登录上了 ([RuleInput.driveSignedInAtMillis]): 当场再选一次, 别的站照上一次补查的那个点以后取过的答, 只多问刚登录的网盘;
 * - 全站最新列表里提到了最近那一集 ([RuleInput.feedHits], 见 [versionWaitOf]): 当场再选一次, 不等下一个补查的时刻;
 * - J1.3 版本偏好在 [preferencesChangedAt] 变了 (存在 [SubjectMemory.preferenceChangedAt]): 还没有版本的照存着的结果重挑 (只用存着的, 不联网;
 *   要晚于 0, 不排总量); 已经有版本的不动 (之后新订的照新偏好);
 * - J1.2 开关了下载、已经是自动时又选了「自动」(R9 记着、晚于挑定的时刻): 照存着的结果用此刻那一套重挑 (看没看过 R7 不管).
 * 正在选的、没有到了时候的集的为 null.
 */
internal fun selectionWantOf(input: RuleInput, now: Long, preferencesChangedAt: Long = input.memory.preferenceChangedAt): SelectionWant? {
    if (input.memory.selection != null) return null
    val version = input.subject.version
    if (version.mode != VersionMode.AUTO) return null
    // 「播出后」通知的不下载作品不在后台选版本 (你按的 R9 也不选: 不下载时用不着版本); 有你亲手要下的集时照旧选
    if (input.airedOnly && !input.askedAny) return null
    val episodes = input.episodes
    // 照哪一集认版本 (J1); 什么时候选、补查照实际首发 (J3.2: 有平台先上线的照平台上线那一刻, 不多提前)
    val target = selectionEpisodeOf(episodes) ?: return null
    val latestRelease = latestReleaseOf(input)
    val request = input.subject.request
    val userAsked = request?.userAsked == true
    val feedHit = newestReleasedEpisodeOf(episodes)?.let { input.feedHits[it.episodeId] } ?: 0L
    val retryAt = input.memory.selectionRetryAt.takeIf { request == null || request.requestedAtMillis <= input.memory.selectionRetryFor } ?: 0
    fun want(kind: SelectionKind, reason: String, fetchedAfter: Long, asked: Boolean = userAsked, regroup: Boolean = false) = SelectionWant(
        subjectId = input.subjectId,
        title = input.title,
        kind = kind,
        reason = reason,
        userAsked = asked,
        requestedAtMillis = request?.requestedAtMillis ?: 0,
        sinceMillis = input.memory.selectionWantedSince.takeIf { it > 0 } ?: now,
        // J3.3 上一次源没答上来定的再来时刻只挡那一次请求与后台的补查; 之后你又按的当场选 (J1.1、规则 14)
        // 上一次以后列表里提到了这一集的也当场选
        retryAtMillis = retryAt.takeUnless { feedHit > it - SelectionQueue.RETRY.inWholeMilliseconds } ?: 0,
        episodeId = target.episodeId,
        fetchedAfter = fetchedAfter,
        regroup = regroup,
    )

    val auto = version.auto
    if (auto == null) {
        // J3.2 最近到了的那个补查点 (最近一集播出时也算一个)
        val due = if (latestRelease == 0L) null else RuleTimes.MISS_RECHECKS.map { latestRelease + it.inWholeMilliseconds }.lastOrNull { it <= now }
        val miss = version.miss ?: return want(SelectionKind.NEW, "no version yet", maxOf(due ?: latestRelease, feedHit))
        // 先前没有能查的集 (见 unlistedMissOf), 现在有了: 当场查
        if (miss.reason != MissReason.NO_MATCH) return want(SelectionKind.NEW, "there are episodes to look for now", due ?: latestRelease)
        if (maxOf(preferencesChangedAt, request?.requestedAtMillis ?: 0) > miss.atMillis) {
            // J1.2 你那一次照存着的重挑而一个源都没存着结果: 联网查
            if (request != null && input.memory.regroupUnstoredFor == request.requestedAtMillis) {
                return want(SelectionKind.RELIST, "asked to pick again and nothing is stored: asking the sources", request.requestedAtMillis, asked = true)
            }
            return want(SelectionKind.RELIST, "the preference changed, stored results first", 0, asked = true, regroup = true)
        }
        if (feedHit > miss.atMillis) return want(SelectionKind.RELIST, "the site-wide feed mentions the latest episode", feedHit)
        // 还没到下一个补查点: 答过的站照这一个点以后存着的答
        if (input.driveSignedInAtMillis > miss.atMillis && (due == null || miss.atMillis >= due)) {
            return want(SelectionKind.RELIST, "a cloud drive was signed in after nothing met the preference", due ?: latestRelease)
        }
        if (due == null || miss.atMillis >= due) return null
        return want(SelectionKind.RELIST, "nothing met the preference, checking again after the latest episode aired", due)
    }
    // J1.2 开关了下载、已经是自动时又选了「自动」(R9 晚于挑定的时刻): 照此刻那一套在存着的版本里重挑. 偏好变了 (J1.3) 只让还没有版本的重挑
    if (request != null && request.requestedAtMillis > auto.chosenAt) {
        // 一个源都没存着结果: 联网查 (不拿不合这一套的旧版本开新下载; 查完以前新的自动下载先不交, 见 [regroupPending])
        if (input.memory.regroupUnstoredFor == request.requestedAtMillis) {
            return want(SelectionKind.RELIST, "asked to pick again and nothing is stored: asking the sources", request.requestedAtMillis, asked = true)
        }
        return want(SelectionKind.RELIST, "asked to pick again with the preference in use, stored results first", 0, asked = true, regroup = true)
    }
    return null
}

/** 首发了的最近一集的首发时刻 ([ScheduledEpisode.releaseMillis]); 没有写了日期的首发了的集为 0 */
private fun latestReleaseOf(input: RuleInput): Long =
    input.episodes.filter { it.released && it.releaseMillis != 0L }.maxOfOrNull { it.releaseMillis } ?: 0L

/**
 * J1.2 开关了下载 (或已经是自动时又选了「自动」)、照此刻那一套重挑还没挑定 (R9 晚于自动挑定的时刻): 这时不交新的自动下载 (见 [requestsOf];
 * 已经交了的、在下的照旧). 指定了版本的不重挑.
 */
internal val RuleInput.regroupPending: Boolean
    get() {
        val version = subject.version
        val auto = version.auto ?: return false
        if (version.mode != VersionMode.AUTO) return false
        return subject.request?.let { it.requestedAtMillis > auto.chosenAt } == true
    }

/**
 * 选版本问哪些源: 没登录的网盘不问; 后台的跳过标了不让后台查询的源, 有人要的查其余全部. 要起网页内核的源照样问 (查不起网页内核; 挑到它上面的版本以后,
 * 建下载时才起, 见 [me.him188.ani.app.domain.media.download.supervisor.DownloadQueue])
 */
internal fun selectionSourcesOf(input: RuleInput, want: SelectionWant): Set<String> =
    input.sources.filter { !it.signedOut && (want.userAsked || it.background) }.mapTo(LinkedHashSet()) { it.id }

// ---------------------------------------------------------------- 下次醒

/**
 * 这一部下一个要重算的时刻 (协调器睡到这里): 在等的集 (还没播出的下一集也算) 时刻表上的下一个点、断更的时刻、查所有来源的下一个点、查完没有的补查、选版本再来与超时、
 * 刚建的过了落盘的时限. 没有为 null. 在下的下载不排 (P1: 它们由下载那边的事件叫醒协调器).
 */
internal fun nextWakeAt(input: RuleInput, now: Long): Long? {
    var wake = Long.MAX_VALUE
    fun at(time: Long?) {
        if (time != null && time > now) wake = minOf(wake, time)
    }
    for (view in input.episodeViews(now)) {
        val version = view.version
        if (view.awaited && version != null) {
            val episode = view.episode
            at(LookTimes.pointAfter(episode.lookFromMillis, episode.airMillis, input.lateWaitOf(version), input.offset, now))
            at(input.expectedAt(episode, version))
        }
        at(input.searchNextAt(view, now))
        // 7.1b 没取成的到了再取
        at(view.request.refetch?.retryAtMillis)
    }
    val version = input.subject.version
    if (version.mode == VersionMode.AUTO && version.auto == null) {
        // 还没有版本: 下一集首发 (还没开播的就是首播; 有平台先上线的照它) 那一刻选一次 (J3.2、平台 P1); 查完没有的再照最近一集首发补查
        input.episodes.filter { it.releaseMillis > now }.minOfOrNull { it.releaseMillis }?.let(::at)
        val latestRelease = latestReleaseOf(input).takeIf { it != 0L }
        if (version.miss != null && latestRelease != null) RuleTimes.MISS_RECHECKS.map { latestRelease + it.inWholeMilliseconds }.firstOrNull { it > now }?.let(::at)
    }
    // 「播出后」通知: 首发那一刻 (写成已播出)、列表里一直没出现时算能看的那一刻醒来重算
    if (input.airedOnly) {
        for (episode in input.episodes) {
            at(episode.releaseMillis)
            at(input.airedDueAt(episode))
        }
    }
    // 没有能查的集: 到了首播那一刻记下, 到了告诉的时刻改成告诉过的 (见 unlistedMissOf); 「播出后」通知的不记 (不选版本)
    if (input.unlisted != null && input.listingDueMillis != 0L && version.mode == VersionMode.AUTO && version.auto == null && !(input.airedOnly && !input.askedAny)) {
        at(input.listingDueMillis)
        at(unlistedToldAtOf(input.listingDueMillis, input.subject.subscribedAtMillis, toasted = input.subject.request?.userAsked == true))
    }
    at(input.memory.selectionRetryAt)
    input.memory.selection?.let { at(it.startedAtMillis + SelectionQueue.TIMEOUT.inWholeMilliseconds) }
    for (copy in input.own) {
        if (copy.presence == Presence.PENDING) copy.createdAtMillis?.let { at(it + RuleTimes.DOWNLOAD_SETTLE.inWholeMilliseconds + 1) }
    }
    return wake.takeIf { it != Long.MAX_VALUE }
}

/**
 * J3.2 还没有版本的作品在全站列表里等的那一集 (首发了的最近一集): 首发以后补查的那几次 ([RuleTimes.MISS_RECHECKS]) 排完以前等着, 列表里提到了它就当场再选一次
 * (见 [selectionWantOf]); 不等为 null. 在哪个源的列表里等由 [versionFeedSourcesOf] 定.
 */
internal fun versionWaitOf(input: RuleInput, now: Long): ScheduledEpisode? {
    val version = input.subject.version
    if (version.mode != VersionMode.AUTO || version.auto != null || input.memory.selection != null) return null
    if (input.airedOnly && !input.askedAny) return null
    return newestReleasedEpisodeOf(input.episodes)
        ?.takeIf { it.releaseMillis != 0L && now - it.releaseMillis <= RuleTimes.MISS_RECHECKS.last().inWholeMilliseconds }
}

/**
 * 「播出后」通知 ([RuleInput.airedOnly]) 在全站最新列表里等的集, 列表里提到了就算能看 (见 [RuleInput.airedAt]), 已经提到过的不再等:
 * - 在盯的那一批里还没到首发时刻、首发在 [AIRED_FEED_AHEAD] 以内的 (资源比时间表早出: 先行配信、时间表晚记的);
 * - 首发了、还在 [AIRED_FEED_AFTER] 以内的 (在不在盯都等: 等到了就知道这部平常比首发晚多久, 见 [ResourceTimes]); 列表要覆盖到首发那一刻才算数.
 */
internal fun airedFeedWaitsOf(input: RuleInput, now: Long): List<ScheduledEpisode> {
    if (!input.airedOnly) return emptyList()
    return input.episodes.filter {
        val wait = if (it.released) now - it.releaseMillis <= AIRED_FEED_AFTER.inWholeMilliseconds
        else it.tracked && it.releaseMillis - now <= AIRED_FEED_AHEAD.inWholeMilliseconds
        wait && it.episodeId !in input.memory.feedSeen
    }
}

/** 「播出后」通知提前多久开始在全站列表里等一集 (首发时刻以前): 时间表晚记一周的 (首周连播两集) 也等得到 */
internal val AIRED_FEED_AHEAD: Duration = 8.days

/** 首发后在全站列表里接着等多久: 一周更一集的够得到上一集, 刚订上就知道平常晚多久 */
internal val AIRED_FEED_AFTER: Duration = 8.days

/** [airedFeedWaitsOf] 的集在哪几个源的全站列表里等: 每个有全站列表、可以后台查的 BT 源 (列表一个请求管所有作品) */
internal fun airedFeedSourcesOf(sources: List<QuerySource>): List<String> =
    sources.filter { it.siteFeed && it.background && it.category == SourceCategory.BT }.map { it.id }

/** [versionWaitOf] 的集在哪几个源的全站列表里等: 别的作品本来就在拉的 ([polled]); 一个都没有时拉排在最前的那一个有列表的 BT 源 */
internal fun versionFeedSourcesOf(sources: List<QuerySource>, polled: Set<String>): List<String> {
    val feeds = sources.filter { it.siteFeed && it.background && it.category == SourceCategory.BT }.map { it.id }
    return feeds.filter { it in polled }.ifEmpty { feeds.take(1) }
}

/** 第 [view] 那一集在全站列表里等 (用的那一路是单集的 BT, 已播出); 不是为 null */
internal fun feedWaitOf(input: RuleInput, view: EpisodeView, keywords: List<String>, sorts: List<EpisodeSort>): FeedWait? {
    val torrent = view.version?.lineage as? TorrentLineage ?: return null
    if (torrent.packMediaId != null || !view.watching || !view.episode.aired) return null
    // 拉全站列表是定期的: 标了不让后台查询的源不拉
    if (input.sources.firstOrNull { it.id == torrent.mediaSourceId }?.background != true) return null
    return FeedWait(input.subjectId, view.episodeId, torrent.mediaSourceId, keywords, sorts)
}

/** 7.1b 取回手里没有的那条资源 (查到的、你挑的、替你挑的) 这会儿的「要晚于」: 没取成过照 [since]; 没取成过的到了再取的时刻才取 (还没到为 null) */
internal fun refetchDueAt(view: EpisodeView, since: Long, now: Long): Long? {
    val retry = view.request.refetch?.retryAtMillis ?: return since
    return retry.takeIf { now >= it }
}
