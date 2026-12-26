/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Immutable
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.app.data.repository.subject.staticSubjectImageLargeUrl
import me.him188.ani.app.domain.episode.AiringProgress
import me.him188.ani.app.domain.episode.EpisodeAirTime
import me.him188.ani.app.domain.episode.premiereTimes
import me.him188.ani.app.domain.subscription.subscriptionProgress
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.NewWorksWatch
import me.him188.ani.app.domain.subscription.airing
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.batchFrom
import me.him188.ani.app.domain.subscription.schedule.trackedEpisodeIdsOf
import me.him188.ani.app.domain.subscription.view.SubjectPicking
import me.him188.ani.app.ui.subject.collection.compact
import me.him188.ani.app.ui.subject.collection.isHiddenNsfw

/*
 * 订阅页的卡 (产品设计「订阅页」): 订阅着的每部作品一张卡, 按播到哪只在一格里 ([TvSubscribeTab]), 格内的先后、卡上那一行 ([TvSubscribeCardLine])、
 * 封面角上的数字 (能看而没看的集数, [tvSubscribeWatchables]) 都在这里算, 纯函数.
 */

/** 订阅页的格, 按标签栏上的先后 (产品设计「订阅页」). 一部作品按播到哪只在一格. */
internal enum class TvSubscribeTab {
    /**
     * 连载中 (刚完结、还有没看的正片也在这里, 见 [TV_SUBSCRIBE_FINISHED_GRACE_MILLIS]): 有能看而没看的在前, 最近一集能看的时刻新的在前;
     * 能看的都看了的在后, 下一集播出早的在前, 不知道的在后. 本地条目还没读出来的也在这里 (排最后).
     */
    Airing,

    /** 未开播: 首播早的在前, 日期未定的在后 */
    Upcoming,

    /** 已完结: 进这一格晚的在前 (订阅的时刻、完结的时刻取晚的) */
    Finished,

    /** 新作通知: 开着的每一份新作通知一张卡 (不是作品, 见 [tvNewWorksCardOf]), 按开的先后 */
    NewWorks,
}

/** 卡上那一行写什么 (文案由页面按它取) */
@Immutable
internal sealed interface TvSubscribeCardLine {
    /**
     * 有要处理的事 ([reason], 见 [tvSubscribeAttention]): 写原因, 提醒色 (同通知标题: 最早那一集只有偏好外的版本有 ([outsidePreference], 见 [tvSubscribeOutsidePreference])
     * 写「暂无符合偏好的资源」, 判下不成的那一份还在接着下 ([stalled], 见 [tvSubscribeStuckWaits]) 写「下载停滞」)
     */
    data class Attention(val reason: TvSubscribePendingReason, val outsidePreference: Boolean = false, val stalled: Boolean = false) : TvSubscribeCardLine

    /** 没有用的那一路而在选版本 ([TvSubscribed.selection]): 「正在查找版本」「排队查找版本 · 第 3/9」, 停着的写原因; 不用提醒色 */
    data class Selecting(val picking: SubjectPicking) : TvSubscribeCardLine

    /**
     * 播出了而这一部没有用的那一路、告诉过没有版本 ([reason]: 查完了没有满足版本偏好的写「暂无符合版本偏好的版本」, 还没有能查的集的写为什么,
     * 见 [tvSubscribeUnlistedText]), 不用提醒色
     */
    data class NoVersion(val reason: MissReason = MissReason.NO_MATCH) : TvSubscribeCardLine

    /** 第 [sort] 集 (分集 [episodeId]) 下载中; 下到多少不在这里 (卡上另读, 见 [tvSubscribeProgressOf]) */
    data class Downloading(val sort: String, val episodeId: Int) : TvSubscribeCardLine

    /**
     * 播出了而用的那一路上还没有、没看的: 第 [sorts] 集等待更新 (按集的先后; 见 [tvSubscribeWaitingSorts]); 能看的、看过的、用的那一路上有的一集都没有时是第一集
     */
    data class Waiting(val sorts: List<String>) : TvSubscribeCardLine

    /**
     * 连载中: 更新到第 [latestSort] 集 (能看的最新一集, 见 [tvSubscribeWatchables]; 自动下载的作品还没有下好的时, 是看到的、用的那一路上已经有的最后一集;
     * 都没有为 null), 下一集什么时候 ([next], 不知道为 null)
     */
    data class Airing(val latestSort: String?, val next: EpisodeAirTime?) : TvSubscribeCardLine

    /** 未开播: 首播 [premiere] (未定为 null) */
    data class Premiere(val premiere: EpisodeAirTime?) : TvSubscribeCardLine

    /** 已完结: 共 [total] 集 (不知道为 null), 本机下好了 [downloaded] 集 */
    data class Finished(val total: Int?, val downloaded: Int) : TvSubscribeCardLine

    /** 新作通知: 通知过 [found] 部新作 (没有为 0) */
    data class NewWorks(val found: Int) : TvSubscribeCardLine

    /** 本地条目还没读出来: 不写 */
    data object Unknown : TvSubscribeCardLine
}

/**
 * 订阅页的一张卡: 订阅着的一部作品, 或开着的一份新作通知 ([newWorks]).
 *
 * @property subjectId 认这张卡用的: 作品的条目 id; 新作通知的卡是 [tvNewWorksCardId] (负数, 不会和作品撞)
 * @property title 作品名; 新作通知的卡是系列的名字 (卡上写成「「X」系列新作通知」)
 * @property tab 在哪一格
 * @property line 卡上那一行
 * @property newCount 能看而没看的集数 (封面角上的数字)
 * @property orderMillis 格内排先后的时刻 (见 [TvSubscribeTab]; 不知道为 null)
 * @property subscribedAtMillis 按下订阅 (新作通知是开) 的时刻 (同一时刻的先后; 从别的设备同步来的照在那台上按的)
 * @property heroSubjectId hero 背景图取哪部作品的: 作品自己; 新作通知取系列里最新那一部的
 * @property newWorks 是这一份新作通知的卡
 */
@Immutable
internal data class TvSubscribeCard(
    val subjectId: Int,
    val title: String,
    val imageUrl: String?,
    val tab: TvSubscribeTab = TvSubscribeTab.Airing,
    val line: TvSubscribeCardLine = TvSubscribeCardLine.Unknown,
    val newCount: Int = 0,
    val orderMillis: Long? = null,
    val subscribedAtMillis: Long = 0,
    val heroSubjectId: Int = subjectId,
    val newWorks: NewWorksWatch? = null,
) {
    /** 封面右上角的数字: 能看而没看的集数; 没有不画 */
    val badgeCount: Int? get() = newCount.takeIf { it > 0 }
}

/**
 * 本机这部作品的下载, 按集: [completed] 下好了的集, [downloading] 在下的集, 其中 [started] 有一份已经下到字节的. 不带下到多少: 进度一变卡片不用整张重算
 * (卡上「下载中 X%」另读, 见 [tvSubscribeProgressOf]); 下好了、多一份、少一份、一份开始有字节才变.
 */
@Immutable
internal data class TvSubscribeLocal(
    val completed: Set<Int> = emptySet(),
    val downloading: Set<Int> = emptySet(),
    val started: Set<Int> = emptySet(),
)

/** 这部作品本机的下载 ([downloads], 一集可能有几份) 按集合起来: 有一份下好了算下好了, 否则有一份就算在下 (有一份进度大于 0 的另记开始有字节了) */
internal fun tvSubscribeLocalOf(downloads: List<TvSubscribeDownload>): TvSubscribeLocal {
    val completed = downloads.filter { it.completed }.mapTo(HashSet()) { it.episodeId }
    val downloading = downloads.map { it.episodeId }.filterTo(HashSet()) { it !in completed }
    val started = downloads.filter { it.episodeId in downloading && (it.progress ?: 0f) > 0f }.mapTo(HashSet()) { it.episodeId }
    return TvSubscribeLocal(completed, downloading, started)
}

/** 用的那一路上还没有的阶段 (还没播、没有版本、等更新; 断更另看问题, 见 [tvSubscribeRouteMissing]): 不算能看 */
private val TV_SUBSCRIBE_ROUTE_MISSING_STAGES = setOf(EpisodeStage.NOT_AIRED, EpisodeStage.NO_VERSION, EpisodeStage.WAITING)

/** [state] 这一集用的那一路上还没有: 还没播、没有版本、等更新, 或断更了 (出了问题的那一种是断更) */
private fun tvSubscribeRouteMissing(state: EpisodeStatus): Boolean =
    state.stage in TV_SUBSCRIBE_ROUTE_MISSING_STAGES || state.stage == EpisodeStage.PROBLEM && state.problem?.kind == TroubleKind.LATE

/** 能看的一集: 分集 [episodeId]、集号 [sort]、从哪一刻算能看 [atMillis]、看过没有 [watched] */
@Immutable
internal data class TvSubscribeWatchable(val episodeId: Int, val sort: String, val atMillis: Long, val watched: Boolean)

/**
 * 一部作品 ([subscribed]) 能看的正片 (产品设计「概念 · 能看」: 用的那一路上有了; 这部作品在下载时, 这一集下好了才算).
 * 已经播出的照下面几条算; 放送表上还没播出的, 只有紧接着的下一批 ([batchFrom]) 里调度给了能看的时刻的算 (资源比放送表早出), 从那一刻算.
 * 调度给了状态的集 ([TvSubscribed.tracked] 是不下的那几集, 「下」的那一份是在下的) 照它算的能看的时刻
 * ([me.him188.ani.app.domain.subscription.schedule.EpisodeStatus.watchableAtMillis]: 下载的要本机有下好的一份, 建了下载、在下的不算;
 * 不下的要用的那一路上找到了) 与播出时刻取晚的, 不能看的不算; 不下载的作品用的那一路上有了 ([EpisodeStage.AVAILABLE]) 没给时刻的照播出时刻算;
 * 自动下载的作品没勾的集 (单集行上写「可播放」) 只照调度给的时刻与本机下好的, 不因为用的那一路上有了就算能看 (不算追平、不发新剧集通知).
 * 调度没给状态的: 照规矩该盯的新剧集 ([tvSubscribeTrackedIds]) 不算 (等它看过用的那一路), 别的照播出时刻算.
 * 本机下好了的 ([local]) 总算能看. 看过没有照收藏进度 (看到第几集, 前面的都算看过). 本地条目还没读出来为 null.
 * [downloadStart] 是新剧集通知照设置「新集通知时间」交进来的: 选「开始下载时」时自动下载的作品这一集订阅的那一份已经下到数据 ([TvSubscribed.downloadStarted])
 * 也算, 从用的那一路上查到它的时刻算; 卡片与订阅详情不交, 照 T13.
 */
internal fun tvSubscribeWatchables(
    subscribed: TvSubscribed,
    local: TvSubscribeLocal?,
    now: Instant,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    downloadStart: Boolean = false,
): List<TvSubscribeWatchable>? {
    val info = subscribed.info ?: return null
    val progress = info.subscriptionProgress(now) ?: return emptyList()
    val tracking = tvSubscribeTrackedIds(subscribed, now, timeZone)
    val states = subscribed.tracked + subscribed.download.episodes
    val aired = (0..progress.airedIndex).mapNotNull { index ->
        val main = progress.mains[index]
        val id = main.episodeInfo.episodeId
        val airMillis = progress.times[index]?.releaseMillis ?: 0L
        val done = local?.completed?.contains(id) == true
        val watched = index <= progress.watchedIndex
        fun at(millis: Long) = TvSubscribeWatchable(id, main.episodeInfo.sort.compact(), maxOf(airMillis, millis), watched)
        val state = states[id]
        when {
            state == null -> if (done || id !in tracking) at(0) else null
            // 自动下载的作品没勾的集在单集行上写「可播放」, 照 T13 不算能看 (下好了才算)
            // 照播出算的 (「播出后」通知) 没给时刻 = 资源大概还没出, 还不算
            state.stage == EpisodeStage.AVAILABLE && !subscribed.autoDownload && !(state.byAiring && !done) -> at(state.watchableAtMillis ?: 0)
            state.watchableAtMillis == null && !done && downloadStart && subscribed.downloadStarted(id) -> at(state.availableAtMillis ?: 0)
            else -> state.watchableAtMillis?.let(::at) ?: if (done) at(0) else null
        }
    }
    return aired + tvSubscribeEarlyWatchables(subscribed, progress, downloadStart)
}

/**
 * 放送表上还没播出而已经能看的正片 (资源比放送表早出, 产品设计 B24): 紧接着的下一批 ([batchFrom]) 里调度给了能看的时刻的
 * ([EpisodeStatus.watchableAtMillis]: 不下的用的那一路上找到了, 下载的下好了), 从那一刻算; 更后面的等它那一批. 本机别处下好的
 * (能看的时刻为 0) 等播出. 卡上的数字 ([tvSubscribeWatchables]) 与订阅详情里能不能播 ([tvSubscribeCanPlay]) 都照它.
 * [downloadStart] 同 [tvSubscribeWatchables]: 开着时已经下到数据的也算, 从查到它的时刻算.
 */
internal fun tvSubscribeEarlyWatchables(subscribed: TvSubscribed, progress: AiringProgress, downloadStart: Boolean = false): List<TvSubscribeWatchable> {
    val states = subscribed.tracked + subscribed.download.episodes
    return progress.batchFrom(progress.airedIndex + 1).mapNotNull { index ->
        val main = progress.mains[index]
        val id = main.episodeInfo.episodeId
        val started = states[id]?.availableAtMillis?.takeIf { downloadStart && subscribed.downloadStarted(id) }
        val atMillis = states[id]?.watchableAtMillis?.takeIf { it > 0 } ?: started?.takeIf { it > 0 } ?: return@mapNotNull null
        TvSubscribeWatchable(id, main.episodeInfo.sort.compact(), atMillis, watched = index <= progress.watchedIndex)
    }
}

/**
 * 播出了、没看、用的那一路上还没有的 (集号, 按集的先后): 卡上写它们「等待更新」. 领域层算着用的那一路上还没有的 ([tvSubscribeRouteMissing]:
 * 等待更新、断更、还没有版本), 与照规矩该盯而调度还没给状态的新剧集 ([tvSubscribeTrackedIds]; 同 [tvSubscribeWatchables] 不算它们能看).
 * 自动下载的作品要下的集照它此刻的阶段算: 用的那一路上还没有的 (还没建下载) 照样在这里; 建了下载的 (在下、等待下载、下好了、下不成)
 * 不是这几种阶段, 不在这里 (卡上写下载进度). 用的那一路已经出到后面、唯独没找到的 ([EpisodeStatus.missingOnRoute]) 不算在等.
 * 本地条目还没读出来时为空.
 */
internal fun tvSubscribeWaitingSorts(subscribed: TvSubscribed, now: Instant, timeZone: TimeZone): List<String> {
    val progress = subscribed.info?.subscriptionProgress(now) ?: return emptyList()
    val tracking = tvSubscribeTrackedIds(subscribed, now, timeZone)
    return (progress.watchedIndex + 1..progress.airedIndex).mapNotNull { index ->
        val episode = progress.mains[index].episodeInfo
        val id = episode.episodeId
        val state = subscribed.tracked[id] ?: subscribed.download.episodes[id]
        val waiting = if (state == null) id in tracking else tvSubscribeRouteMissing(state) && !state.missingOnRoute
        episode.sort.compact().takeIf { waiting }
    }
}

/**
 * 这部作品照规矩该盯的新剧集 (分集 id; 同调度给每集定「盯着」的判法, 见 [trackedEpisodeIdsOf]): 订阅着、追平了时, 最早没看的那一批里
 * 订阅那天 0 点 ([timeZone]) 起播出的. 全站列表里先出了的调度提前开始盯 (界面不知道), 调度标了盯着的集
 * ([me.him188.ani.app.domain.subscription.schedule.EpisodeStatus.tracked]) 也算. 没订阅、没追平、本地条目还没读出来时为空.
 */
internal fun tvSubscribeTrackedIds(subscribed: TvSubscribed, now: Instant, timeZone: TimeZone): Set<Int> {
    val info = subscribed.info?.takeIf { subscribed.follow } ?: return emptySet()
    val engine = (subscribed.tracked + subscribed.download.episodes).filterValues { it.tracked }.keys
    return trackedEpisodeIdsOf(info, subscribed.subscribedAtMillis, now, timeZone, everyEpisode = subscribed.airedOnly) + engine
}

/**
 * 订阅页的卡: 订阅着的每部作品 ([input]) 一张, 照 [now] 分进各格 ([tvSubscribeCardOf]), 按标签栏的先后、格内的先后排好 (页面按格取).
 * [locals] 是各部本机的下载. NSFW 设为隐藏的不列 (同收藏页). [timeZone] 决定「今天」是哪一天.
 */
internal fun tvSubscribeCards(
    input: TvSubscribeSnapshot,
    locals: Map<Int, TvSubscribeLocal>,
    now: Instant,
    timeZone: TimeZone,
    newWorks: List<TvNewWorksCardInput> = emptyList(),
): List<TvSubscribeCard> {
    val cards = input.all.filter { it.follow }.mapNotNull { subscribed ->
        tvSubscribeCardOf(subscribed, input.subjects[subscribed.subjectId], locals[subscribed.subjectId], now, timeZone)
    }
    return TvSubscribeTab.entries.flatMap { tab ->
        // 新作通知的卡单独一格, 按开的先后
        if (tab == TvSubscribeTab.NewWorks) newWorks.map(::tvNewWorksCardOf) else cards.filter { it.tab == tab }.sortedWith(tvSubscribeOrder(tab))
    }
}

/** 新作通知的卡认哪个 id: 负数, 不会和作品的条目 id 撞 (见 [TvSubscribeCard.subjectId]) */
internal fun tvNewWorksCardId(seriesId: Int): Int = -seriesId

/**
 * 一份新作通知 ([watch]) 的卡要的: 封面取系列里最新那一部的 ([coverSubjectId] 与它的 [imageUrl]; 系列关系表答不了时没有封面, 背景照认系列的那一部).
 */
@Immutable
internal data class TvNewWorksCardInput(val watch: NewWorksWatch, val coverSubjectId: Int?, val imageUrl: String?)

/**
 * 一份新作通知 ([watch]) 的卡要的: 封面与 hero 背景取它认得的作品 (开的时候系列里已有的、之后发现的, 加认系列的那一部) 里最新的、
 * 有封面图的那一部 —— 首播最晚的, 首播日期还没定的 (刚公布) 算最新; 刚公布的常常还没有封面图, 往前找有图的. 都没有图时 (系列关系表不存封面)
 * 取最新的那一部, 封面走 bangumi 按编号给封面的地址 ([staticSubjectImageLargeUrl]);
 * [nodeOf] 是系列关系表里的作品, 一部都答不了时 (只有一季的作品常常不在表里) 封面是认系列的那一部的.
 * [hideNsfw] (设置里隐藏 NSFW) 时 NSFW 的作品不拿来当封面 (后台记着它们只是为了不再算新作), 往前找能显示的.
 */
internal fun tvNewWorksCardInputOf(watch: NewWorksWatch, nodeOf: (Int) -> SeriesNode?, hideNsfw: Boolean = false): TvNewWorksCardInput {
    val nodes = (watch.known.orEmpty() + watch.found.map { it.subjectId } + watch.seriesId).mapNotNull(nodeOf).filterNot { hideNsfw && it.nsfw }
    val sorted = nodes.sortedWith(compareBy<SeriesNode>({ it.airDate.isInvalid }, { it.airDate }))
    val newest = sorted.lastOrNull { it.imageLarge.isNotEmpty() } ?: sorted.lastOrNull()
    // 系列关系表一部都答不了 (只有一季的作品常常不在表里): 封面是认系列的那一部的
    return TvNewWorksCardInput(watch, newest?.id, newest?.let { it.imageLarge.ifEmpty { staticSubjectImageLargeUrl(it.id) } } ?: staticSubjectImageLargeUrl(watch.seriesId))
}

/** 新作通知的卡: 在「新作通知」那一格, 卡上写通知过几部新作 (产品设计「订阅页」) */
internal fun tvNewWorksCardOf(input: TvNewWorksCardInput): TvSubscribeCard = TvSubscribeCard(
    subjectId = tvNewWorksCardId(input.watch.seriesId),
    title = input.watch.name,
    imageUrl = input.imageUrl,
    tab = TvSubscribeTab.NewWorks,
    line = TvSubscribeCardLine.NewWorks(input.watch.found.size),
    subscribedAtMillis = input.watch.sinceMillis,
    heroSubjectId = input.coverSubjectId ?: input.watch.seriesId,
    newWorks = input.watch,
)

/**
 * 一部订阅着的作品 ([subscribed]; 名字封面 [subject], 本机的下载 [local]) 的卡; NSFW 设为隐藏的为 null. 在哪一格看播到哪
 * (本地条目的分集, 没有分集的照首播日期推算, 同订阅弹窗): 未开播 → 等待开播; 连载中 → 连载中; 已完结 → 已完结, 只是刚完结
 * (最后一集播出不到 [TV_SUBSCRIBE_FINISHED_GRACE_MILLIS])、正片不止一集、还有能看而没看的仍在连载中;
 * 本地条目还没读出来的在连载中 (卡上那一行只写要处理的事). 卡上那一行: 有要处理的事写原因; 未开播写首播; 没有用的那一路而在查版本的队里的
 * 写「正在查找版本」或排第几; 播出了而没有用的那一路的写「暂无符合版本偏好的版本」; 已完结写共几集、本机下好了几集; 连载中应用在换资源的写它正在更换资源 (有问题的盖过进度), 有集在下的写那一集
 * 下到哪了, 播出了、用的那一路上还没有的写它等待更新, 能看的一集都还没有的写第一集等待更新, 别的写更新到第几集 (能看的最新一集, 不照放送表)、
 * 下一集什么时候.
 */
internal fun tvSubscribeCardOf(
    subscribed: TvSubscribed,
    subject: TvSubscribeSubject?,
    local: TvSubscribeLocal?,
    now: Instant,
    timeZone: TimeZone,
): TvSubscribeCard? {
    val info = subscribed.info
    if (info?.isHiddenNsfw() == true) return null
    val title = subject?.title.orEmpty()
    val base = TvSubscribeCard(subscribed.subjectId, title, subject?.imageUrl, subscribedAtMillis = subscribed.actedAt)
    if (info == null) return base.copy(line = tvSubscribeAttention(subscribed)?.let(::tvSubscribeAttentionLine) ?: TvSubscribeCardLine.Unknown)
    val progress = info.subscriptionProgress(now)
    val state = info.airing(now, now.toLocalDateTime(timeZone).date).state
    val watchables = tvSubscribeWatchables(subscribed, local, now, timeZone).orEmpty()
    val unwatched = watchables.filter { !it.watched }
    val waiting = tvSubscribeWaitingSorts(subscribed, now, timeZone)
    val mains = progress?.mains.orEmpty()
    val finishedAt = progress?.times?.lastOrNull()?.releaseMillis ?: 0L
    val tab = when (state) {
        AiringState.NOT_AIRED -> TvSubscribeTab.Upcoming
        AiringState.AIRING -> TvSubscribeTab.Airing
        // 刚完结、还有没看的 (订阅的版本上还没有的大结局也算): 照旧在连载中, 看完或过了两周进已完结
        AiringState.FINISHED -> if ((unwatched.isNotEmpty() || waiting.isNotEmpty()) && mains.size > 1 && now.toEpochMilliseconds() - finishedAt < TV_SUBSCRIBE_FINISHED_GRACE_MILLIS) {
            TvSubscribeTab.Airing
        } else {
            TvSubscribeTab.Finished
        }
    }
    val airedIndex = progress?.airedIndex ?: -1
    // 下一集: 能看的最后一集之后的那一集 (资源比放送表早出时不写已经能看的那一集)
    val latestIndex = watchables.lastOrNull()?.let { latest -> mains.indexOfFirst { it.episodeInfo.episodeId == latest.episodeId } } ?: -1
    val next = progress?.airTimes?.getOrNull(maxOf(airedIndex, latestIndex) + 1)
    // 能看的一集都没有 (自动下载的作品下好了才算能看, 订上时追平的、没勾的集都不下) 时写更新到哪: 看到的、用的那一路上已经有的最后一集
    val states = subscribed.tracked + subscribed.download.episodes
    val releasedIndex = if (watchables.isNotEmpty()) latestIndex else maxOf(
        minOf(progress?.watchedIndex ?: -1, airedIndex),
        (0..airedIndex).lastOrNull { i -> states[mains[i].episodeInfo.episodeId]?.let { it.stage == EpisodeStage.AVAILABLE && !it.byAiring } == true } ?: -1,
    )
    val premiere = progress?.airTimes?.firstOrNull() ?: info.premiereTimes()?.tvAir
    val attention = tvSubscribeAttention(subscribed)
    // 本机的下载 (挂载位置 7, 见 TvSubscribeDownloadCards.kt)
    val downloading = tvSubscribeDownloadingLine(mains, local, states)
    val line = when {
        attention != null -> tvSubscribeAttentionLine(attention)
        tab == TvSubscribeTab.Upcoming -> TvSubscribeCardLine.Premiere(premiere)
        subscribed.subscription.version.inUse == null && subscribed.selection != null -> TvSubscribeCardLine.Selecting(subscribed.selection)
        // 刚开播还在等资源的 (VersionMiss.waiting) 不算查不到, 照下面写哪一集在等; 没有能查的集的不论告诉没告诉都写为什么
        subscribed.subscription.version.inUse == null && subscribed.subscription.version.miss.let { it != null && (!it.waiting || it.reason != MissReason.NO_MATCH) } ->
            TvSubscribeCardLine.NoVersion(subscribed.subscription.version.miss?.reason ?: MissReason.NO_MATCH)
        // 已下载几集只算正片 (同「共 N 集」)
        tab == TvSubscribeTab.Finished && waiting.isEmpty() -> TvSubscribeCardLine.Finished(
            mains.size.takeIf { it > 0 }, mains.count { local?.completed?.contains(it.episodeInfo.episodeId) == true },
        )
        downloading != null -> downloading
        waiting.isNotEmpty() -> TvSubscribeCardLine.Waiting(waiting)
        releasedIndex < 0 && airedIndex >= 0 -> TvSubscribeCardLine.Waiting(listOf(mains[0].episodeInfo.sort.compact()))
        else -> TvSubscribeCardLine.Airing(mains.getOrNull(releasedIndex)?.episodeInfo?.sort?.compact(), next)
    }
    val order = when (tab) {
        // 有没看的按最近一集能看的时刻, 看完的按下一集播出的时刻
        TvSubscribeTab.Airing -> unwatched.maxOfOrNull { it.atMillis } ?: next?.instant?.toEpochMilliseconds()
        TvSubscribeTab.Upcoming -> premiere?.instant?.toEpochMilliseconds()
        TvSubscribeTab.Finished -> maxOf(finishedAt, subscribed.actedAt)
        // 作品不进这一格
        TvSubscribeTab.NewWorks -> null
    }
    return base.copy(tab = tab, line = line, newCount = unwatched.size, orderMillis = order)
}

/** 格内的先后 (见 [TvSubscribeTab]); 同一时刻的后订的在前 */
private fun tvSubscribeOrder(tab: TvSubscribeTab): Comparator<TvSubscribeCard> {
    val newestFirst = compareByDescending<TvSubscribeCard, Long?>(nullsFirst()) { it.orderMillis }
    val soonestFirst = compareBy<TvSubscribeCard, Long?>(nullsLast()) { it.orderMillis }
    val byTime = when (tab) {
        // 有没看的在前 (新到旧), 看完的在后 (早到晚): 以此刻为界, 前面是能看的, 后面是快要出的
        TvSubscribeTab.Airing -> compareByDescending<TvSubscribeCard> { it.newCount > 0 }
            .then(Comparator { a, b -> if (a.newCount > 0) newestFirst.compare(a, b) else soonestFirst.compare(a, b) })

        TvSubscribeTab.Finished -> newestFirst
        TvSubscribeTab.Upcoming, TvSubscribeTab.NewWorks -> soonestFirst
    }
    return byTime.thenByDescending { it.subscribedAtMillis }
}

/** 刚完结、还有没看的正片的作品在连载中那一格多留这么久 (从最后一集播出算), 看完或过了这么久进已完结 */
internal val TV_SUBSCRIBE_FINISHED_GRACE_MILLIS: Long = 14.days.inWholeMilliseconds


/**
 * 在订阅详情里改了订阅, 回到卡片墙、墙换上了最新的卡 ([cards]) 之后焦点落在第几张: [subjectId] 那部还在就跟过去 (它挪了位置); 不在了
 * (取消了订阅) 落在原来那个位置 [index] (越过末尾落最后一张); 一张都不剩为 null (回标签栏).
 */
internal fun tvSubscribeLanding(cards: List<TvSubscribeCard>, subjectId: Int, index: Int): Int? {
    val at = cards.indexOfFirst { it.subjectId == subjectId }
    if (at >= 0) return at
    if (cards.isEmpty()) return null
    return index.coerceIn(0, cards.lastIndex)
}

/**
 * 订阅页这一格空着时写「暂无订阅」(或这一格没有): 都读出来了、这一格一张卡都没有, 且不在订阅详情里 (订阅详情里墙冻着, 在里面取消了最后一部
 * 时详情还开着, 空页的字不能叠在详情上).
 */
internal fun tvSubscribeShowsEmpty(loaded: Boolean, tabCards: List<TvSubscribeCard>?, heroActive: Boolean): Boolean =
    loaded && tabCards.isNullOrEmpty() && !heroActive

/**
 * 订阅详情开着的那部 ([heroSubject]) 已经不在订阅里了 (在详情里取消了订阅; 墙冻着, 详情还开着它, 播放键、进度都对不上了): 该回卡片墙,
 * 焦点落在原来那个位置附近 (一张都不剩回标签栏). 还没读出来 ([allCards] 为 null) 时不算.
 */
internal fun tvSubscribeHeroGone(heroActive: Boolean, heroSubject: Int?, allCards: List<TvSubscribeCard>?): Boolean =
    heroActive && heroSubject != null && allCards != null && allCards.none { it.subjectId == heroSubject }

/** 有要处理的事时卡上那一行 ([TvSubscribeCardLine.Attention]): 照最早那一集的原因 */
internal fun tvSubscribeAttentionLine(attention: TvSubscribeAttention): TvSubscribeCardLine.Attention =
    TvSubscribeCardLine.Attention(attention.reason, tvSubscribeOutsidePreference(attention.first), tvSubscribeStuckWaits(attention.first))
