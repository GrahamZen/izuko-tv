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
import kotlinx.datetime.TimeZone
import me.him188.ani.app.domain.subscription.subscriptionProgress
import me.him188.ani.app.domain.subscription.NewEpisodeMark
import me.him188.ani.app.domain.subscription.rules.NewEpisodeNotice
import me.him188.ani.app.domain.subscription.rules.WatchableEpisode
import me.him188.ani.app.domain.subscription.rules.newEpisodeMarkChanges
import me.him188.ani.app.domain.subscription.rules.newEpisodeNoticeOf
import me.him188.ani.app.domain.episode.AiringProgress
import me.him188.ani.app.ui.subject.collection.compact
import me.him188.ani.app.ui.subject.collection.isHiddenNsfw
import kotlin.time.Instant

/**
 * 一部作品的新剧集通知 (界面读的那一份): 规则给的那一条 ([NewEpisodeNotice]) 加上作品名 [title]. 这一批里能看而没看的集 [episodes]
 * (分集 id 与集号, 照集的先后; 按确定播第一集), 时间 [atMillis] 是这一批最早那一集能看的时刻, 留着期间不变. [mark] 是该为它记下的那一条.
 * [downloaded] = 这几集本机都确实下好了 ([TvSubscribed.downloaded], 不看下载开关; 挂载位置 8: 通知的说明写「已下载」); 没都下好而有一集订阅的那一份正在下载
 * ([downloading], [TvSubscribed.downloadStarted]) 写「正在下载」, 集号只写正在下的那几集 [downloadingSorts]; 都是照「播出后」通知算的 ([aired], [TvSubscribed.byAiring]) 标题写「已播出」、
 * 说明写可能还没有能播的资源; 别的是用的那一路上找到了资源, 写「已找到资源」.
 * [finished] = 已完结通知 (产品设计 11.2): [episodes] 是没看的全部正片, 标题写正片一共 [total] 集, 说明写本机下好了其中几集 [downloadedCount].
 */
@Immutable
internal data class TvSubscribeNewEpisodes(
    val subjectId: Int,
    val title: String,
    val episodes: List<Pair<Int, String>>,
    val atMillis: Long,
    val downloaded: Boolean = false,
    val downloading: Boolean = false,
    val aired: Boolean = false,
    val finished: Boolean = false,
    val total: Int = 0,
    val downloadedCount: Int = 0,
    val downloadingSorts: List<String> = emptyList(),
) {
    val mark: NewEpisodeMark get() = notice.mark

    /** 换回规则那一层的 (记录怎么改照它算, 见 [tvSubscribeNewEpisodeMarkChanges]) */
    val notice: NewEpisodeNotice get() = NewEpisodeNotice(subjectId, episodes, atMillis, downloaded, finished)
}

/**
 * 已完结通知看的完结时刻 (产品设计 11.2, 只看 Bangumi): 分集表里最后一集正片播出了 (同订阅页「已完结」的判法), 条目写了总集数、分集表列出的正片不少于它
 * (没写总集数的多半是长篇, 分集表只列到最新一集), 正片不止一集, 完结以前订上的. 不算为 null.
 */
internal fun tvSubscribeFinishedAt(subscribed: TvSubscribed, progress: AiringProgress): Long? {
    val info = subscribed.info ?: return null
    val total = info.subjectInfo.totalEpisodes
    if (progress.mains.size < 2 || !progress.allAired || total <= 0 || progress.mains.size < total) return null
    val at = progress.times.lastOrNull()?.releaseMillis ?: return null
    return at.takeIf { subscribed.subscribedAtMillis < it }
}

/**
 * [subscribed] 此刻的新剧集通知, 没有为 null. 判法在规则层 ([newEpisodeNoticeOf]: 留着的那一批、该盯的新剧集、追平没有); 这里只挑哪些作品给它判,
 * 交进去这部作品能看了的集 ([tvSubscribeWatchables], 每集带这个档看没看、本机下好了没有; [downloadStart] = 设置「新集通知时间」选了「开始下载时」,
 * 自动下载的作品已经下到数据的集也算) 与该盯的集 ([tvSubscribeTrackedIds]).
 * 没在盯新剧集、NSFW 设为隐藏、本地条目还没读出来的没有. 这个进程里还没从 Bangumi 对过看过进度的 ([TvSubscribed.progressSynced]) 不发新的
 * (别的设备上看了的新的一集还没对过来, 照本机的进度会当成没看), 记着的那一条照旧显示 (那一批照本机的进度还有没看的); 对过以后照常判,
 * 对到看过了的那一条自己消失. 完结了的 ([tvSubscribeFinishedAt]) 换成已完结通知, 同样对过进度才发新的. [title] 是作品名.
 */
internal fun tvSubscribeNewEpisodesOf(
    subscribed: TvSubscribed,
    title: String,
    now: Instant,
    timeZone: TimeZone,
    downloadStart: Boolean = false,
): TvSubscribeNewEpisodes? = tvSubscribeNewEpisodesDecision(subscribed, title, now, timeZone, downloadStart).notice

/** 一部作品此刻的新剧集通知 [notice] (没有为 null) 与为什么是这样 [why] (写进日志, 见 [tvSubscribeNewEpisodesDecision]) */
internal class TvSubscribeNewEpisodesDecision(val notice: TvSubscribeNewEpisodes?, val why: String)

/**
 * 同 [tvSubscribeNewEpisodesOf], 多给一句为什么 (英文, 写进日志): 出了是哪几集、为什么没有 (没盯新剧集、还没对过进度、本地条目没读出来、NSFW 隐藏,
 * 或规则判了没有: 写能看的各集 (看没看、下好没有)、该盯的集、看到第几集、记着的那一条, 照这些能对着规则层看出缘由).
 */
internal fun tvSubscribeNewEpisodesDecision(
    subscribed: TvSubscribed,
    title: String,
    now: Instant,
    timeZone: TimeZone,
    downloadStart: Boolean = false,
): TvSubscribeNewEpisodesDecision {
    fun none(why: String) = TvSubscribeNewEpisodesDecision(null, "none: $why")
    if (!subscribed.follow) return none("not following new episodes")
    if (!subscribed.progressSynced && subscribed.newEpisodeMark == null) return none("watched progress not synced from Bangumi in this process yet")
    val info = subscribed.info ?: return none("local subject not read yet")
    if (info.isHiddenNsfw()) return none("hidden as NSFW")
    val progress = info.subscriptionProgress(now) ?: return none("no airing progress")
    val watchables = tvSubscribeWatchables(subscribed, null, now, timeZone, downloadStart).orEmpty().map {
        WatchableEpisode(it.episodeId, it.sort, it.atMillis, it.watched, downloaded = subscribed.downloaded(it.episodeId))
    }
    // 没对过进度的只认记着的那一批 (不交该盯的集, 规则层就不发新的)
    val tracked = if (subscribed.progressSynced) tvSubscribeTrackedIds(subscribed, now, timeZone) else emptySet()
    // 留着的那一批里此刻还不能播的 (在下的) 集号照卡上的写法 (同 [tvSubscribeWatchables])
    // 已完结通知: 没对过进度的不发新的 (同上), 记着的那一条照旧
    val finishedAt = if (subscribed.progressSynced) tvSubscribeFinishedAt(subscribed, progress) else null
    val notice = newEpisodeNoticeOf(
        subscribed.subjectId, progress, watchables, tracked, subscribed.newEpisodeMark, sortText = { it.compact() }, finishedAtMillis = finishedAt,
        // 照「播出后」通知的 (基础订阅总是): 每集播出就提醒, 不要求追平 (11.1a)
        everyEpisode = subscribed.airedOnly,
    )
    if (notice == null) {
        val sortOf = progress.mains.associate { it.episodeInfo.episodeId to it.episodeInfo.sort.compact() }
        val facts = "watchable " + watchables.joinToString(prefix = "[", postfix = "]") { it.sort + (if (it.watched) " watched" else "") + (if (it.downloaded) " downloaded" else "") } +
            ", tracked " + tracked.map { sortOf[it] ?: it.toString() } +
            ", watched up to ${progress.watchedIndex + 1} of ${progress.mains.size}" +
            ", mark " + (subscribed.newEpisodeMark?.let { mark -> mark.episodeIds.map { sortOf[it] ?: it.toString() }.toString() + if (mark.finished) " finished" else "" } ?: "none") +
            (if (finishedAt != null) ", finished at $finishedAt" else "") +
            (if (!subscribed.progressSynced) ", progress not synced" else "")
        return none("by the rules ($facts)")
    }
    val result = if (notice.finished) {
        val downloadedCount = progress.mains.count { subscribed.downloaded(it.episodeInfo.episodeId) }
        val downloaded = notice.episodes.all { subscribed.downloaded(it.first) }
        TvSubscribeNewEpisodes(
            notice.subjectId, title, notice.episodes, notice.atMillis, downloaded, finished = true, total = progress.mains.size, downloadedCount = downloadedCount,
        )
    } else {
        val downloading = !notice.downloaded && notice.episodes.any { subscribed.downloadStarted(it.first) }
        val aired = !notice.downloaded && !downloading && notice.episodes.all { subscribed.byAiring(it.first) }
        // 正在下的集号: 下到数据、没停着的 (下好的、暂停的、排着队的不算)
        val downloadingSorts = if (downloading) notice.episodes.filter { subscribed.downloadStarted(it.first) }.map { it.second } else emptyList()
        TvSubscribeNewEpisodes(notice.subjectId, title, notice.episodes, notice.atMillis, notice.downloaded, downloading, aired, downloadingSorts = downloadingSorts)
    }
    val kind = when {
        result.finished -> "finished"
        result.downloaded -> "downloaded"
        result.downloading -> "downloading"
        result.aired -> "aired (notify after airing: by the schedule or the site-wide feed, no source looked up)"
        else -> "found"
    }
    return TvSubscribeNewEpisodesDecision(result, "notice: episodes ${result.episodes.map { it.second }} $kind since ${result.atMillis}")
}

/** 几集的集号用 [separator] 写成一段 (「8」「8、9」): 至多写 [TV_SUBSCRIBE_SORTS_SHOWN] 集, 多的用省略号. 通知标题与卡上那一行都照它 */
internal fun tvSubscribeSortsText(sorts: List<String>, separator: String): String {
    val shown = sorts.take(TV_SUBSCRIBE_SORTS_SHOWN).joinToString(separator)
    return if (sorts.size > TV_SUBSCRIBE_SORTS_SHOWN) "$shown…" else shown
}

private const val TV_SUBSCRIBE_SORTS_SHOWN = 4

/**
 * 这个用户档此刻的新剧集通知, 照订阅着的先后 (一部作品至多一条). 作品名照卡上的 ([titleOf], 本地条目的); 还没读到的先不列.
 * [downloadStart] = 设置「新集通知时间」选了「开始下载时」 (见 [tvSubscribeNewEpisodesOf]).
 */
internal fun tvSubscribeNewEpisodes(
    snapshot: TvSubscribeSnapshot,
    now: Instant,
    timeZone: TimeZone,
    downloadStart: Boolean = false,
): List<TvSubscribeNewEpisodes> = tvSubscribeNewEpisodeDecisions(snapshot, now, timeZone, downloadStart).values.mapNotNull { it.notice }

/** 每部订阅着的作品此刻的新剧集通知与为什么 (照订阅着的先后; 见 [tvSubscribeNewEpisodesDecision]); 作品名还没读到的先不判 */
internal fun tvSubscribeNewEpisodeDecisions(
    snapshot: TvSubscribeSnapshot,
    now: Instant,
    timeZone: TimeZone,
    downloadStart: Boolean = false,
): Map<Int, TvSubscribeNewEpisodesDecision> =
    snapshot.all.associate { subscribed ->
        val title = snapshot.titleOf(subscribed.subjectId)
        subscribed.subjectId to (
            if (title == null) TvSubscribeNewEpisodesDecision(null, "none: title not read yet")
            else tvSubscribeNewEpisodesDecision(subscribed, title, now, timeZone, downloadStart)
            )
    }

/**
 * 照此刻的通知 [notices] 该改的记录 (作品 → 新的那一条, null = 清掉; 交给命令 `setNewEpisodeMarks`). 判法在规则层 ([newEpisodeMarkChanges]);
 * 交进去的只有在盯新剧集、本地条目读得出来、作品名有了 ([titleOf])、这个进程里从 Bangumi 对过看过进度 ([TvSubscribed.progressSynced]) 的作品.
 * 别的判不了, 不动 (冷启动还没对过进度时不发新的、记着的那一条照旧显示; 名字还没读到时不列; 记着的那一条都照旧留着, 都有了以后照常判).
 */
internal fun tvSubscribeNewEpisodeMarkChanges(snapshot: TvSubscribeSnapshot, notices: List<TvSubscribeNewEpisodes>): Map<Int, NewEpisodeMark?> =
    newEpisodeMarkChanges(
        stored = snapshot.all.filter { it.follow && it.progressSynced && it.info != null && snapshot.titleOf(it.subjectId) != null }
            .associate { it.subjectId to it.newEpisodeMark },
        notices = notices.associate { it.subjectId to it.notice },
    )
