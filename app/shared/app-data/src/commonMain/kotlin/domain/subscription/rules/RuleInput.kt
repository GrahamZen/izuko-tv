/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import kotlinx.serialization.Serializable
import me.him188.ani.app.domain.episode.ReleaseLag
import me.him188.ani.app.domain.media.download.supervisor.CreateHold
import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.download.supervisor.RequestStatus
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.media.selection.Version
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.EpisodeRequest
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.NoDownloadNotice
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.coordinator.RecordedSubject
import me.him188.ani.app.domain.subscription.facts.QuerySource
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.OtherVersion
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.app.domain.media.selection.torrentHashOf
import me.him188.ani.datasources.api.Media

/**
 * 规则的输入: 一部订阅着的作品此刻的样子, 协调器照记录、事实、查询中心、下载监督与自己记的拼好交来.
 * 规则 ([needsOf]、[judge]、[requestsOf]、[statusOf]) 都是它的纯函数.
 *
 * @property subject 记录 (R1–R9)
 * @property title 给人看的名字 (决定日志、选版本进度)
 * @property episodes 正片 (照当前用户档的进度, 见 [scheduledEpisodesOf])
 * @property sources 订阅能查的源 (带类别、要不要起网页内核)
 * @property disabledSources 数据源列表里有、停用着的源 (J4.4: 用的那一路的源不在 [sources] 里时, 在这里的是停用了, 不在的是删掉了)
 * @property downloads 这一部本机的各份 (谁建的都在, 见 [own] / [others])
 * @property downloadsRead 下载列表读出来了 (还没读出来时 [downloads] 是空的, 不当成一份都没有; E13 什么都不判)
 * @property requests 这一次订阅交给下载那边的请求 (按集) 与结果
 * @property deviceHold 整机挡着新下载的原因 (E11; 写阶段、通知用的那一个)
 * @property holds J4.7 此刻挡着新下载的各样, 按受影响的那一类 (整机的挡全部, BT 服务的挡 BT, 网盘的只挡那一个网盘; 见 CreateHolds):
 *   判断更时照这一路的源核; 没给 (null) 时照 [deviceHold]
 * @property memory 协调器为这一部记的
 * @property salt 每台设备固定的数 (错峰)
 * @property foregroundAtMillis 最近一次回前台 (进应用也算) 的时刻
 * @property othersAnswered J4.2: 最近 1 小时里用的那一路所在的源以外的数据源有查询答上来过
 * @property looks 顺着版本看各集上一次查到的 (按集)
 * @property looksElsewhere J4.1 / J4.2 平时问的那个站没答上来时, 这一路出现过的别的 BT 站答的 (集 → 站 → 答的)
 * @property selection 正在选版本的那一次查到的 (各源都到头了才有)
 * @property searches 在所有来源里为一集挑 (替你挑、另找, R6.8) 到头了的 (按集)
 * @property picks 7.1b 取回当前请求那条 (你挑的、替你挑的) 手里没有的资源到头了的 (按集)
 * @property media 协调器手里有的资源 (按 mediaId): 交请求要它
 * @property feedHits 全站列表里出现了的集 (要顺着用的那一路去查的、还没有版本的) 与看到的时刻
 * @property debug 控制台拨的 (只在内存里)
 * @property unlisted 没有能查的集时为什么 (见 [unlistedOf]); 有为 null
 * @property listingDueMillis 没有能查的集时从哪一刻起算该有了 (见 [listingDueOf]); 不算为 0
 * @property otherVersions J5.2 存着的版本列表 (顺着用的那一路查时带回的, J1.6) 看得出别的版本已经有了的集 (集 → 那一路)
 * @property pickedLineages R6.4 记的那一条 (你挑的、替你挑的) 认得出是哪一路的: 资源 → 线索的键 (交下载请求时记着, 界面照它标「其他版本」); 认不出的不在里面
 * @property blockedLines J6.7 各集此刻应用挑来下载时不要的在线线路 (这台设备上被拒了的, 见 coordinator.DeniedLines; 只管建下载, 顺着这一路看、提醒不受影响)
 * @property listedRouteSites J4.1 版本列表列着的 (内存里那一份, 不联网) 用的那一路 (BT) 在别的哪几个站上也有; 记着的里没有这一路时才给 (见 [routeSites])
 * @property driveSignedInAtMillis J3a 最近一次有启用着的网盘登录上的时刻: 在那以前查完没有的 (选版本、所有来源里另找) 补查一次; 没有过为 0
 * @property routeSeen E16 此刻手上的结果看得出用的那一路上已经有的已播出集 (顺着这一路查回来的、挑版本那一轮各源查回来的、
 *   版本列表里指定时列到的; 只算没查过、不下的集), 不另发请求; 记进 [SubjectMemory.onRoute] (R10)
 * @property routePublished [routeSeen] 里顺着这一路查回来的结果带着发布时刻的几集各在什么时候发布: 这一路上晚发的集照它学晚了多久 (R8)
 */
internal data class RuleInput(
    val subject: RecordedSubject,
    val settings: SubscriptionSettings,
    val airing: AiringState,
    val title: String,
    val episodes: List<ScheduledEpisode>,
    val sources: List<QuerySource>,
    val disabledSources: Set<String> = emptySet(),
    val downloads: List<SupervisedDownload>,
    val downloadsRead: Boolean = true,
    val deviceHold: DeviceHold?,
    val holds: Map<String, CreateHold>? = null,
    val memory: SubjectMemory,
    val salt: Int,
    val foregroundAtMillis: Long,
    val othersAnswered: Boolean = true,
    val looks: Map<Int, LookAnswer> = emptyMap(),
    val looksElsewhere: Map<Int, Map<String, LookAnswer>> = emptyMap(),
    val selection: VersionsAnswer? = null,
    val searches: Map<Int, SearchAnswer> = emptyMap(),
    val picks: Map<Int, PickAnswer> = emptyMap(),
    val media: Map<String, Media> = emptyMap(),
    val feedHits: Map<Int, Long> = emptyMap(),
    val requests: Map<Int, RequestStatus> = emptyMap(),
    val debug: SubjectDebug = SubjectDebug(),
    val unlisted: MissReason? = null,
    val listingDueMillis: Long = 0,
    val otherVersions: Map<Int, OtherVersion> = emptyMap(),
    val routeSeen: Set<Int> = emptySet(),
    val routePublished: Map<Int, Long> = emptyMap(),
    val listedRouteSites: RouteSites? = null,
    val pickedLineages: Map<String, String> = emptyMap(),
    val blockedLines: Map<Int, Set<String>> = emptyMap(),
    val driveSignedInAtMillis: Long = 0,
) {
    /**
     * T12a 此刻手上的各条资源 ([media]、交给下载那边的请求带着的) 照种子分: 种子 → 资源编号; 认不出种子的不在里面.
     * 写在 [replacing] 前面: 它在构造时就照当前请求 ([requestOf]) 认, 要用到这里
     */
    val mediaIdsByTorrent: Map<String, Set<String>> by lazy {
        (media.values.asSequence() + requests.values.asSequence().map { it.request.media })
            .mapNotNull { m -> torrentHashOf(m)?.let { it to m.mediaId } }
            .groupBy({ it.first }, { it.second })
            .mapValues { it.value.toSet() }
    }

    val subjectId: Int get() = subject.subjectId

    /**
     * 「不下载作品的新集通知」选了「播出后」而这部下载关着 (产品设计 11.1, [NoDownloadNotice.AIRED]): 不在后台为它选版本、顺着用的那一路看、判断更;
     * 正片在全站最新列表里出现了, 或过了首发时刻 (时间表) 又过了这部平常晚出的那么久, 就算能看 (见 [airedAt]). 你亲手要下的集 ([askedAny])
     * 照旧要版本、照旧找
     */
    val airedOnly: Boolean get() = settings.noDownloadNotice == NoDownloadNotice.AIRED && !subject.download.on

    /** J2.4 有你亲手要下的集 (记录是「要」或「要 (换)」): 不下载的作品也要为它们选版本、找资源 */
    val askedAny: Boolean get() = subject.episodes.values.any { it.state == EpisodeState.WANT || it.state == EpisodeState.REPLACE }

    private val resourceTimes: ResourceTimes by lazy { ResourceTimes(episodes, memory.feedSeen) }

    /** [airedOnly] 时第 [episode] 集在全站最新列表里一直没出现的话, 从哪一刻起算能看: 资源大概出来的那一刻 (见 [ResourceTimes]; 没写日期的当早就能看了, 为 0) */
    fun airedDueAt(episode: ScheduledEpisode): Long = resourceTimes.dueAt(episode)

    /**
     * [airedOnly] 时第 [episode] 集算能看的时刻: 在全站最新列表里那一条的发布时刻与 [airedDueAt] (到了的) 取早的; 都还没有为 null.
     * 不看用的那一路上有没有
     */
    fun airedAt(episode: ScheduledEpisode, now: Long): Long? =
        listOfNotNull(memory.feedSeen[episode.episodeId], airedDueAt(episode).takeIf { it <= now }).minOrNull()

    /** J4.1 用的那一路 (BT) 在别的哪几个站上也有: 记着的 ([SubjectMemory.routeSites]), 没记这一路的照版本列表列着的 ([listedRouteSites]) */
    val routeSites: RouteSites?
        get() {
            val key = subject.version.inUse?.key ?: return null
            return memory.routeSites?.takeIf { it.key == key } ?: listedRouteSites?.takeIf { it.key == key }
        }

    /** J7.8 用的那一路上看得出已经有第 [episodeId] 集: 此刻手上的结果 ([routeSeen]) 或记下的 (R10, 只认此刻用的那一路的) */
    fun onRoute(episodeId: Int): Boolean =
        episodeId in routeSeen || memory.onRoute?.takeIf { it.key == subject.version.inUse?.key }?.episodes?.contains(episodeId) == true

    /**
     * 正在换的各集 ([SubjectMemory.replacing]) 里此刻还算的: 记在当前请求上的 (7.1b: 换了版本、你挑了、改回自动、取消再要开了新请求的不算), 记的那一路是此刻用的那一路;
     * 替你挑的下不成再挑 (J6.5) 跟着当前请求的另找 (R6.8): 另找清掉了 (取消这一集 O6) 就不算, 再要时从头来
     */
    val replacing: Map<Int, Replacing> = memory.replacing.filter { (episodeId, replacing) ->
        val request = requestOf(episodeId)
        replacing.requestId == request.id && replacing.chosenAt == request.chosenAt && request.pick == null &&
            replacing.key == subject.version.inUse?.key && (!replacing.pickedForYou || request.search != null)
    }

    /** 这一次订阅为第 [episodeId] 集建的、还在的那一份 (见 [EpisodeView.ownCopy]): 先认这一回请求建的 (换了资源、新旧两份都在时认新的), 再认下好的 */
    fun ownCopyOf(episodeId: Int): SupervisedDownload? {
        val requested = requests[episodeId]
        val mine = downloads.filter { it.owner == owner && it.episodeId == episodeId && it.presence != Presence.GONE }
        return mine.firstOrNull { requested != null && it.generation == requested.generation } ?: mine.firstOrNull { it.finished } ?: mine.firstOrNull()
    }

    /** 第 [episodeId] 集此刻的当前请求 (见 [requestNow]) */
    fun requestOf(episodeId: Int): EpisodeRequest = ownCopyOf(episodeId).let { requestNow(subject.episode(episodeId), subject.version.inUse, it, aliasesOf(it)) }

    /** T12a 跟 [copy] 同一个种子的各条资源 (此刻手上的, 编号与它不同的也在里面); 认不出种子的为空 */
    fun aliasesOf(copy: SupervisedDownload?): Set<String> = copy?.torrentHash?.let { mediaIdsByTorrent[it] }.orEmpty()

    /** T12a [copy] 是资源 [mediaId] 的一份: 编号一样, 或是同一个种子 (别的站列出的同一个种子编号不同) */
    fun isCopyOf(copy: SupervisedDownload?, mediaId: String?): Boolean =
        copy != null && mediaId != null && (copy.mediaId == mediaId || mediaId in aliasesOf(copy))

    /**
     * 有用的那一路 (R4: 你指定的, 或自动挑定的; J1.3 / J1.4): 顺着它查每一集时不套偏好里的排除 (排除的字幕组、标题须包含等;
     * 定下以后才加进排除的照样取), 作品、季、集照常核对 (不是这部的、别的季的、不是这一集的不要), 失效的也不要.
     * 新的偏好只在开关下载、再选「自动」、还没有版本时挑版本用到.
     */
    val followsUnfiltered: Boolean get() = subject.version.inUse != null

    /** 下载监督认的这一次订阅 */
    val owner: DownloadOwner.Subscription get() = DownloadOwner.Subscription(subject.subjectId, subject.subscribedAtMillis)

    /** 这一次订阅建的各份 (没了的也在) */
    val own: List<SupervisedDownload> get() = downloads.filter { it.owner == owner }
}

/**
 * 协调器为一部作品记的 (整机一份, 存在协调器自己的文件里, 换电视不搬; 见 CoordinatorMemory). 都是怎么查、什么时候查的进度, 不是订阅记录.
 *
 * @property subscribedAtMillis 记这些时那一次订阅订上的时刻: 取消再订是新的一次, 记的全不算
 * @property wantedSince 各集变成要看 (要下或在盯) 的时刻: 刚变成要看的当场查一次 (J3.1 当场的触发), 之后照它算「要晚于」
 * @property selection 正在选版本的那一次; 没有为 null
 * @property selectionWantedSince 想要选版本的起点 (后台排队的先后); 不想要时为 0
 * @property selectionRetryAt 上次选版本一个源都没答上来, 这一刻以后再来 (J3.3); 没有为 0
 * @property selectionRetryFor 记下 [selectionRetryAt] 的那一次选版本是为哪一次请求 (R9 记的时刻; 后台自己的为 0): 只有这一次请求与后台的补查等到
 *   [selectionRetryAt], 之后你又按的 (再选「自动」、开关下载) 当场选 (J1.1、规则 14)
 * @property lastMiss 各集上一次在用的那一路上没查到的那次查询 (学这一路晚多久, R8: 上一次没有、这一次有了)
 * @property replacing 各集应用挑的那一份下不成、在同一路上换一条 (J6.1): 从什么时候起、怎么下不成的; 换上了、这一路上没别的了 (J6.2) 清掉
 * @property onRoute R10 用的那一路上看得出已经有的已播出集 (E16 记下, 只用来算阶段 J7.8); 记的是哪一路, 换了版本就不算 (下一次记时换掉)
 * @property preferenceChangedAt J1.3 这一部此刻用的那一套版本偏好最近一次变的时刻 (存着, 重启后还照它重挑); 没变过为 0
 * @property preferenceSeenAt J1.3 这一部已经补过的那一次偏好变化 (CoordinatorMemoryState.preferenceChanges 里的时刻); 没补过为 0
 * @property routeSites J4.1 用的那一路 (BT, 记的是哪一路) 在别的哪几个站上也出现过 (挑定版本时看到的同一字幕组、同分辨率、同字幕语言); 不知道为 null
 * @property feedSeen 「播出后」通知 ([RuleInput.airedOnly]) 的各集在全站最新列表里最早那一条的发布时刻 (留最近 [FEED_SEEN_KEPT] 集): 出现了就算能看,
 *   也照它估这部平常比首发晚多久 ([ResourceTimes])
 * @property regroupUnstoredFor J1.2 你那一次开关下载、再选「自动」(R9 记的时刻) 照存着的结果重挑而一个源都没存着结果: 那一次改成联网查 (见 [selectionWantOf]); 没有为 0
 */
@Serializable
data class SubjectMemory(
    val subscribedAtMillis: Long = 0,
    val wantedSince: Map<Int, Long> = emptyMap(),
    val selection: SelectionRun? = null,
    val selectionWantedSince: Long = 0,
    val selectionRetryAt: Long = 0,
    val selectionRetryFor: Long = 0,
    val lastMiss: Map<Int, LookMiss> = emptyMap(),
    val replacing: Map<Int, Replacing> = emptyMap(),
    val onRoute: RouteEpisodes? = null,
    val preferenceChangedAt: Long = 0,
    val routeSites: RouteSites? = null,
    val preferenceSeenAt: Long = 0,
    val regroupUnstoredFor: Long = 0,
    val feedSeen: Map<Int, Long> = emptyMap(),
) {
    /** 记下 [seen] (集 → 全站列表里那一条的发布时刻): 记过的取早的 (几个站都有时), 只留最近发布的 [FEED_SEEN_KEPT] 集 */
    internal fun withFeedSeen(seen: Map<Int, Long>): SubjectMemory {
        val merged = feedSeen + seen.mapValues { (episodeId, at) -> minOf(at, feedSeen[episodeId] ?: at) }
        return copy(feedSeen = merged.entries.sortedByDescending { it.value }.take(FEED_SEEN_KEPT).associate { it.key to it.value })
    }

    companion object {
        /** 留几集: 估平常晚多久要最近 [ReleaseLag.RECENT] 集, 另有还没到首发时刻、列表里先出了的 */
        const val FEED_SEEN_KEPT = 8
    }
}

/** R10 [key] 那一路上看得出已经有的几集 ([episodes]) */
@Serializable
data class RouteEpisodes(val key: String, val episodes: Set<Int>)

/** J4.1 [key] 那一路 (BT) 也出现过的别的站 [sites] */
@Serializable
data class RouteSites(val key: String, val sites: Set<String>)

/**
 * 一集应用挑的那一份 ([mediaId]) 下不成 ([why]; [stalledAfterHours] 是照设置判没进度的那一档), 从 [sinceMillis] 起换一条:
 * 用的那一路上的在同一路上换 (J6.1), 替你挑的 ([pickedForYou]) 在所有来源里再挑 (J6.5); 换不到时照它提醒 (J6.2:
 * J6.1 的看这一路上还有没有别的, J6.5 的看所有来源里再挑挑不挑得到).
 * [key] 是记的时候在用的那一路 (还没有版本为 null); [requestId] / [chosenAt] 是记的时候的当前请求 (7.1b): 开了新请求就不算 ([RuleInput.replacing])
 */
@Serializable
data class Replacing(
    val sinceMillis: Long,
    val mediaId: String,
    val why: FailWhy,
    val stalledAfterHours: Int? = null,
    val pickedForYou: Boolean = false,
    val key: String? = null,
    val requestId: Long = 0,
    val chosenAt: Long = 0,
)

/** 照这一次订阅此刻的记录 [subject] 去掉取消了的那几集 (O6 记跳过) 正在换的: 再要时从头来 (在同一路上换的 J6.1 没有跟着它的另找, 只能在这里去掉) */
internal fun SubjectMemory.withoutCancelledReplacing(subject: RecordedSubject): SubjectMemory {
    val kept = replacing.filterKeys { subject.episode(it).state != EpisodeState.SKIP }
    return if (kept.size == replacing.size) this else copy(replacing = kept)
}

/** 第几集在 [key] 那一路上没查到, 那次查询在 [fetchedAt] */
@Serializable
data class LookMiss(val key: String, val fetchedAt: Long)

/**
 * 正在选版本的那一次: 从 [startedAtMillis] 起, 为什么 ([kind]), 用户按的 ([userAsked]: 不计后台总量) 还是后台的, 照第 [episodeId] 集查,
 * 结果要晚于 [fetchedAfter], 查哪几个源 ([sources]). [requestedAtMillis] 是这一次办的请求 (R9 记的时刻; 后台自己的为 0).
 * [regroup]: 偏好变了、开关下载照查询中心存着的结果重挑 (J1.2 / J1.3, 存着的够新就不发请求); 档是 [me.him188.ani.app.domain.media.query.Urgency.Event],
 *   不越过站点冷却与刚连不上的记忆, 没存着的、存着的过期了的照常查.
 */
@Serializable
data class SelectionRun(
    val startedAtMillis: Long,
    val kind: SelectionKind,
    val userAsked: Boolean,
    val episodeId: Int,
    val fetchedAfter: Long,
    val sources: Set<String>,
    val regroup: Boolean = false,
    val requestedAtMillis: Long = 0,
)

/**
 * 控制台拨给规则的 (只在内存里, 重启后不再拨着): [lateNow] 这几集在用的那一路上当场算断更 (集 → 拨的时刻).
 */
data class SubjectDebug(
    val lateNow: Map<Int, Long> = emptyMap(),
)

/**
 * 顺着版本看一集上一次查到的: 在 [key] 那一路上, 对「要晚于 [fetchedAfter]」的那一次需要.
 */
data class LookAnswer(val key: String, val fetchedAfter: Long, val outcome: LookOutcome)

/** 顺着版本看一集查到的 */
sealed interface LookOutcome {
    /** 那一路上有这一集: [media] (排除了失效的), 交出它的那次查询在 [fetchedAt] */
    data class Found(val media: Media, val fetchedAt: Long) : LookOutcome

    /** 查完了, 那一路上还没有; 那次查询在 [fetchedAt] */
    data class NotFound(val fetchedAt: Long) : LookOutcome

    /**
     * 这次没查成 (连不上、被拦、要过验证码、不让后台查): 冷却中的带 [coolingUntil] (没真问, 不算没答上来); [blocked] = 没问到这个站, 不是这一路的事
     * (J3a: 被整机的事挡着, 或本机还没准备好: 选源器、这一集的查询资料); [hold] = 挡着的是整机的事, 界面照它写 (网盘没登录, J4.7);
     * [asking] = 平时问的那个站没答上来, 还在问这一路出现过的别的 BT 站 (J4.1, 等它们答)
     */
    data class Unanswered(
        val reason: String,
        val coolingUntil: Long? = null,
        val blocked: Boolean = false,
        val asking: Boolean = false,
        val hold: DeviceHold? = null,
    ) : LookOutcome

    /** 查回来的那次查询的时刻; 没查成为 null */
    fun fetchedAtOrNull(): Long? = when (this) {
        is Found -> fetchedAt
        is NotFound -> fetchedAt
        is Unanswered -> null
    }
}

/**
 * 一次对很多源的查询 (选版本) 到头了: 对「要晚于 [fetchedAfter]」的那一次需要, 交出的结果分成的版本 [versions]
 * (选源服务分的, 不选的已排除), 只按偏好挑出的 [chosen] (没有为 null); 问了 [asked] 个源、答上来 [answered] 个, 最早的结果查回来在 [fetchedAt].
 * 查不成的原因 [failures] (源 → 原因). [followedKey] 是这部作品在看的那一路 (自己的播放线索) 在 [versions] 里的那个版本的键 (没有线索、
 * 不在里面为 null): 挑版本时一样好的里优先它 (见 VersionRules.pick). [complete] = 外站都答了 (J3a; 本机缓存、设备上的文件夹不算); 有外站查不成、
 * 冷却着、额度用完、要登录, 或超时还没答上来为 false: 那样挑不出满足偏好的不算查完没有, 照没答上来隔一会儿再查 (J3.3).
 * [notReady] = 本机还没准备好 (J3a: 要查的这一集、要照它认版本的上一集的查询资料读不出, 选源器没准备好), 一个站都没问到: 不当查完,
 * 照存着的重挑的也不当没存着, 隔一会儿再来.
 * [failed] = 算这一部的时候出了错 (偏好写错、选源抛出; 写的是什么错): 同没答上来, 放开名额, 隔一会儿再来 (J3.3), 不卡住后面的作品.
 */
data class VersionsAnswer(
    val fetchedAfter: Long,
    val versions: List<Version>,
    val chosen: Version?,
    val asked: Int,
    val answered: Int,
    val fetchedAt: Long,
    val failures: Map<String, String> = emptyMap(),
    val followedKey: String? = null,
    val complete: Boolean = true,
    val notReady: Boolean = false,
    val failed: String? = null,
)

/**
 * 在所有来源里为一集挑 (先用的那一路、再照偏好在全部源里挑, 不满足偏好的不挑; 不要失效的与同一个种子的) 到头了: 对「要晚于 [fetchedAfter]」的那一次,
 * 挑到 [media] (没有为 null); 答上来 [answered] 个外站 (J3a: 没挑到而有外站查不成、没去问的为 0, 照没答上来 30 分钟后再来);
 * 没挑到而别的版本有、只是不满足偏好的 [outsidePreference] 为 true.
 * 后台查的各源 (要起网页内核的也查) 都到头了才有.
 */
data class SearchAnswer(val fetchedAfter: Long, val media: Media?, val answered: Int, val outsidePreference: Boolean = false)

/** 7.1b 取回当前请求那条 (你挑的、替你挑的) 到头了: 那一次的「要晚于」[fetchedAfter], 取回来了没有 [got] (没答上来、答了没有它都算没取回来) */
data class PickAnswer(val fetchedAfter: Long, val got: Boolean)

/**
 * 这部订阅照「播出后」通知、每集播出就提醒 (产品设计 11.1a; 基础订阅总是这样, 4a): 「不下载作品的新集通知」选了「播出后」([settings] 照这一档实际办的)、
 * 下载关着、没有你亲手要下的集 (有的整部照「找到资源后」). 同 [RuleInput.airedOnly] 且不 [RuleInput.askedAny], 也同 [SubjectStatus.airedOnly]
 */
internal fun everyEpisodeOf(settings: SubscriptionSettings, subject: RecordedSubject): Boolean =
    settings.noDownloadNotice == NoDownloadNotice.AIRED && !subject.download.on &&
        subject.episodes.values.none { it.state == EpisodeState.WANT || it.state == EpisodeState.REPLACE }
