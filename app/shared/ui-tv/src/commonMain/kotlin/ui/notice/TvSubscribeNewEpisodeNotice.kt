/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.domain.tvremote.TvReadyEpisodes
import me.him188.ani.app.ui.downloads.TvSubscribeNewEpisodes
import me.him188.ani.app.ui.downloads.TvSubscribeNoticeSources
import me.him188.ani.app.ui.downloads.tvSubscribeSortsText
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.tv_notice_subscribe_episode_intro
import me.him188.ani.app.ui.lang.tv_notice_subscribe_episode_intro_of
import me.him188.ani.app.ui.lang.tv_notice_subscribe_new_episode
import me.him188.ani.app.ui.lang.tv_notice_subscribe_new_episode_aired
import me.him188.ani.app.ui.lang.tv_notice_subscribe_new_episode_aired_title
import me.him188.ani.app.ui.lang.tv_notice_subscribe_new_episode_available
import me.him188.ani.app.ui.lang.tv_notice_subscribe_new_episode_clears
import me.him188.ani.app.ui.lang.tv_notice_subscribe_new_episode_downloaded
import me.him188.ani.app.ui.lang.tv_notice_subscribe_new_episode_downloading
import me.him188.ani.app.ui.lang.tv_subscribe_play
import me.him188.ani.app.ui.lang.video_player_play
import me.him188.ani.app.navigation.SubjectDetailPlaceholder
import me.him188.ani.app.ui.lang.tv_notice_subscribe_finished
import me.him188.ani.app.ui.lang.tv_notice_subscribe_finished_details
import me.him188.ani.app.ui.lang.tv_notice_subscribe_finished_downloaded
import me.him188.ani.app.ui.lang.tv_notice_subscribe_finished_unwatched

/**
 * 追平的订阅作品新出的剧集 (产品设计「新剧集通知」), 完结了的换成已完结通知 (11.2): 一部作品一条, 跟着状态 —— 这一批看完自己消失, 留着时这部作品不发新的
 * (判定与留着的那一条见 `tvSubscribeNewEpisodes`). 标题写出了哪几集, 摘要是作品名; 说明写这几集是自动下载好的还是找到了资源、这条什么时候消失,
 * 操作是播放这一批里最早没看的那一集 (横幅上短按就是它) 与那一集的介绍卡 (上面能进详情页). 控制台上没有播放页的入口, 在电视上打开 (通知弹窗停在这一条).
 */
internal object TvSubscribeNewEpisodeNotice : TvNoticeKind {
    override val id: String = "subscription.newEpisode"

    override val category: TvNoticeCategory = TvNoticeCategory.Subscription

    override fun source(): Flow<List<Notice>> =
        TvSubscribeNoticeSources.state.filterNotNull().map { noticesOf(it.newEpisodes) }.distinctUntilChanged()

    /** [subjectId] 那一条的键 */
    fun keyOf(subjectId: Int): String = "$id:$subjectId"

    /** 一部作品一条: 时间是这一批最早那一集能看的时刻; 参数记作品、名字、这一批没看的集 (分集 id 与集号, 照集的先后) */
    internal fun noticesOf(works: List<TvSubscribeNewEpisodes>): List<Notice> = works.map { work ->
        Notice(
            kind = id,
            key = keyOf(work.subjectId),
            atMillis = work.atMillis,
            args = mapOf(
                ARG_SUBJECT to work.subjectId.toString(),
                ARG_TITLE to work.title,
                ARG_EPISODES to work.episodes.joinToString(SEPARATOR) { it.first.toString() },
                ARG_SORTS to work.episodes.joinToString(SEPARATOR) { it.second },
            ) + when {
                work.finished -> mapOf(ARG_FINISHED to work.total.toString(), ARG_DOWNLOADED_COUNT to work.downloadedCount.toString()) +
                    if (work.downloaded) mapOf(ARG_DOWNLOADED to "1") else emptyMap()
                work.downloaded -> mapOf(ARG_DOWNLOADED to "1")
                work.downloading -> mapOf(ARG_DOWNLOADING to work.downloadingSorts.joinToString(SEPARATOR))
                work.aired -> mapOf(ARG_AIRED to "1")
                else -> emptyMap()
            },
        )
    }

    /** 这一批没看的集号, 照集的先后 */
    internal fun sortsOf(notice: Notice): List<String> = notice.args[ARG_SORTS]?.split(SEPARATOR)?.filter { it.isNotBlank() }.orEmpty()

    /** 这几集本机都确实下好了 (说明写「已下载」; 不然看 [downloadingOf], 都不是写「已找到资源」) */
    internal fun downloadedOf(notice: Notice): Boolean = notice.args[ARG_DOWNLOADED] != null

    /** 没都下好, 有一集订阅的那一份正在下载 (说明写「正在下载」) */
    internal fun downloadingOf(notice: Notice): Boolean = notice.args[ARG_DOWNLOADING] != null

    /** 正在下载时这一批里还没下好的集号 (说明「第 N 集正在下载」只写它们); 没记的照这一批全部 */
    internal fun downloadingSortsOf(notice: Notice): List<String> =
        notice.args[ARG_DOWNLOADING]?.split(SEPARATOR)?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() } ?: sortsOf(notice)

    /** 这几集是照「播出后」通知算的 (标题写「已播出」, 说明写可能还没有能播的资源) */
    internal fun airedOf(notice: Notice): Boolean = notice.args[ARG_AIRED] != null

    /** 已完结通知 (产品设计 11.2) 写的正片总集数; 不是已完结通知为 null */
    internal fun finishedTotalOf(notice: Notice): Int? = notice.args[ARG_FINISHED]?.toIntOrNull()

    /** 按确定播的那一集: 这一批里最早没看的 */
    internal fun firstEpisodeOf(notice: Notice): Int? = notice.args[ARG_EPISODES]?.split(SEPARATOR)?.firstOrNull()?.toIntOrNull()

    /** 作品与这一批没看的集 (分集 id, 照集的先后) */
    internal fun episodesOf(notice: Notice): Pair<Int, List<Int>>? {
        val subjectId = notice.args[ARG_SUBJECT]?.toIntOrNull() ?: return null
        val episodes = notice.args[ARG_EPISODES]?.split(SEPARATOR)?.mapNotNull { it.toIntOrNull() }.orEmpty().ifEmpty { return null }
        return subjectId to episodes
    }

    /** 这一条说的几集本机都下好了的 (已完结通知也算): 配对的手机与平板发「可以在电视上播放」照它 (见 [TvReadyNotices]); 没都下好为 null */
    internal fun readyOf(notice: Notice): TvReadyEpisodes? {
        val (subjectId, episodes) = episodesOf(notice) ?: return null
        return if (downloadedOf(notice)) TvReadyEpisodes(subjectId, episodes, sortsOf(notice)) else null
    }

    override suspend fun title(notice: Notice): String? {
        val sorts = sortsOf(notice).ifEmpty { return null }
        finishedTotalOf(notice)?.let { return getStringOffMain(Lang.tv_notice_subscribe_finished, it) }
        val title = if (airedOf(notice)) Lang.tv_notice_subscribe_new_episode_aired_title else Lang.tv_notice_subscribe_new_episode
        return getStringOffMain(title, tvSubscribeSortsText(sorts, getStringOffMain(Lang.list_separator)))
    }

    override suspend fun summary(notice: Notice): String? = tvSubscribeNoticeName(notice, ARG_TITLE, ARG_SUBJECT)

    override suspend fun cover(notice: Notice): TvNoticeCover? = tvSubscribeNoticeCover(notice, ARG_SUBJECT, ARG_TITLE)

    override fun destination(notice: Notice): TvNoticeDestination? {
        val subjectId = notice.args[ARG_SUBJECT]?.toIntOrNull() ?: return null
        val episodeId = firstEpisodeOf(notice) ?: return null
        return TvNoticeDestination.Page { it.navigateEpisodeDetails(subjectId, episodeId) }
    }

    /**
     * 右栏: 作品名; 说明两段 —— 这几集本机下好了、正在下载、用的那一路上找到了资源还是照「播出后」通知的, 这条通知什么时候消失;
     * 操作「播放第 N 集」(横幅上短按做它, 写「按确定键播放」) 与「本集介绍」(同继续观看长按的介绍卡, 见 [TvNoticeEpisodeIntro]).
     */
    override suspend fun detail(notice: Notice): TvNoticeDetail? {
        val play = destination(notice) ?: return null
        val subjectId = notice.args[ARG_SUBJECT]?.toIntOrNull() ?: return null
        val episodeId = firstEpisodeOf(notice) ?: return null
        val sorts = sortsOf(notice)
        val sort = sorts.firstOrNull() ?: return null
        val title = notice.args[ARG_TITLE].orEmpty()
        if (finishedTotalOf(notice) != null) return finishedDetail(notice, play, subjectId, episodeId, sort, sorts.size, title)
        val (state, stated) = when {
            downloadedOf(notice) -> Lang.tv_notice_subscribe_new_episode_downloaded to sorts
            downloadingOf(notice) -> Lang.tv_notice_subscribe_new_episode_downloading to downloadingSortsOf(notice)
            airedOf(notice) -> Lang.tv_notice_subscribe_new_episode_aired to sorts
            else -> Lang.tv_notice_subscribe_new_episode_available to sorts
        }
        return TvNoticeDetail(
            body = listOf(
                TvNoticeParagraph(getStringOffMain(state, tvSubscribeSortsText(stated, getStringOffMain(Lang.list_separator)))),
                TvNoticeParagraph(getStringOffMain(Lang.tv_notice_subscribe_new_episode_clears)),
            ),
            actions = listOf(
                TvNoticeAction(
                    getStringOffMain(Lang.tv_subscribe_play, sort), play, quick = getStringOffMain(Lang.video_player_play),
                    paired = TvNoticePairedAction.Play(subjectId, episodeId),
                ),
                TvNoticeAction(
                    // 一批有几集时写明是哪一集的 (同「播放第 N 集」)
                    if (sorts.size > 1) getStringOffMain(Lang.tv_notice_subscribe_episode_intro_of, sort) else getStringOffMain(Lang.tv_notice_subscribe_episode_intro),
                    TvNoticeDestination.Dialog { onDismiss -> TvNoticeEpisodeIntro(subjectId, episodeId, title, onDismiss) },
                    paired = TvNoticePairedAction.EpisodeIntro(subjectId, episodeId),
                ),
            ),
            subject = summary(notice),
        )
    }

    /**
     * 已完结通知的右栏: 还有几集没看、本机下好了几集、看完消失; 操作「播放第 N 集」(最早没看的一集, 横幅上短按做它) 与「查看详情」(这部作品的详情页)
     */
    private suspend fun finishedDetail(
        notice: Notice, play: TvNoticeDestination, subjectId: Int, episodeId: Int, sort: String, unwatched: Int, title: String,
    ): TvNoticeDetail {
        val downloadedCount = notice.args[ARG_DOWNLOADED_COUNT]?.toIntOrNull() ?: 0
        return TvNoticeDetail(
            body = listOfNotNull(
                TvNoticeParagraph(getStringOffMain(Lang.tv_notice_subscribe_finished_unwatched, unwatched)),
                if (downloadedCount > 0) TvNoticeParagraph(getStringOffMain(Lang.tv_notice_subscribe_finished_downloaded, downloadedCount)) else null,
                TvNoticeParagraph(getStringOffMain(Lang.tv_notice_subscribe_new_episode_clears)),
            ),
            actions = listOf(
                TvNoticeAction(
                    getStringOffMain(Lang.tv_subscribe_play, sort), play, quick = getStringOffMain(Lang.video_player_play),
                    paired = TvNoticePairedAction.Play(subjectId, episodeId),
                ),
                TvNoticeAction(
                    getStringOffMain(Lang.tv_notice_subscribe_finished_details),
                    TvNoticeDestination.Page { it.navigateSubjectDetails(subjectId, SubjectDetailPlaceholder(subjectId, name = title)) },
                    paired = TvNoticePairedAction.Details(subjectId),
                ),
            ),
            subject = summary(notice),
        )
    }

    private const val ARG_SUBJECT = "subject"
    private const val ARG_TITLE = "title"
    private const val ARG_EPISODES = "episodes"
    private const val ARG_SORTS = "sorts"

    /** 这几集本机都确实下好了 (有这一项就是) */
    private const val ARG_DOWNLOADED = "downloaded"

    /** 没都下好, 有一集正在下载 (有这一项就是); 值是还没下好的集号 */
    private const val ARG_DOWNLOADING = "downloading"

    /** 这几集都是照「播出后」通知算的 (有这一项就是) */
    private const val ARG_AIRED = "aired"

    /** 已完结通知: 正片总集数 (有这一项就是已完结通知) */
    private const val ARG_FINISHED = "finished"

    /** 已完结通知: 本机下好了几集 */
    private const val ARG_DOWNLOADED_COUNT = "downloadedCount"

    private const val SEPARATOR = ","
}
