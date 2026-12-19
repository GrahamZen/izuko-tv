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
import me.him188.ani.app.domain.notice.Notices
import me.him188.ani.app.ui.downloads.TvSubscribeAttention
import me.him188.ani.app.ui.downloads.TvSubscribeNoticeSources
import me.him188.ani.app.ui.downloads.TvSubscribePendingReason
import me.him188.ani.app.ui.downloads.TvSubscribePendingWork
import me.him188.ani.app.ui.downloads.TvSubscribeStuckEpisode
import me.him188.ani.app.ui.downloads.tvSubscribeAttentionDetail
import me.him188.ani.app.ui.downloads.tvSubscribeAttentionLive
import me.him188.ani.app.ui.downloads.tvSubscribeAttentionTextChanges

/**
 * 订阅「出了问题」(跟着状态, 产品设计「出了问题」「通知」): 更新延迟、下载失败合成一种, 一部作品一条, 同订阅页卡上那一行的判定 (见 TvSubscribeStatus.kt 的
 * tvSubscribeAttention). 标题照最早那一集的原因写那几集 ([tvSubscribeAttentionTitle]), 摘要是作品名. 键是作品 ([keyOf]); 时间是这几集里最晚卡住的时刻,
 * 多了一集算新的 (不知道时用第一次看到的时刻). 右栏按集写怎么了、应用为它做了什么, 操作是播放 (不下载的)、这一集的资源列表、有这一集的版本列表
 * ([tvSubscribeAttentionDetail]); 每一集能看了、用的那一路先出了、用户换了就从这一条里去掉, 都去掉了这一条自己消失.
 * 控制台上没有这几个弹窗, 在电视上打开. 卡住的集 (分集、集号、原因) 与这一部开没开下载记在参数里.
 */
internal object TvSubscribeAttentionNotice : TvNoticeKind {
    override val id: String = "subscription.attention"

    override val category: TvNoticeCategory = TvNoticeCategory.Download

    override fun source(): Flow<List<Notice>> =
        TvSubscribeNoticeSources.state.filterNotNull().map { noticesOf(it.pending) }.distinctUntilChanged()

    override fun textChanges(): Flow<*>? = tvSubscribeAttentionTextChanges()

    /** [subjectId] 那一条的键 (订阅详情最上面那一行按确定时焦点落在它上面) */
    fun keyOf(subjectId: Int): String = "$id:$subjectId"

    /** 卡住了集的作品一部一条; 时间是这几集里最晚卡住的时刻 (不知道时用第一次看到的时刻) */
    internal fun noticesOf(works: List<TvSubscribePendingWork>): List<Notice> = works.map { work ->
        val attention = work.attention
        Notice(
            kind = id,
            key = keyOf(work.subjectId),
            atMillis = attention.sinceMillis.takeIf { it > 0 } ?: Notices.UNKNOWN_TIME,
            args = buildMap {
                put(ARG_SUBJECT, work.subjectId.toString())
                put(ARG_TITLE, work.title)
                put(ARG_EPISODES, attention.episodes.joinToString(EPISODE_SEPARATOR) { it.episodeId.toString() })
                put(ARG_SORTS, attention.episodes.joinToString(SORT_SEPARATOR) { it.sort })
                put(ARG_REASONS, attention.episodes.joinToString(EPISODE_SEPARATOR) { it.reason.name })
                put(ARG_HOLDING, attention.first.holding.toString())
                if (!attention.downloads) put(ARG_FOLLOW_ONLY, "true")
            },
        )
    }

    /** 参数里记的卡住的几集 (怎么下不成、另找到哪一步、别的版本已有不记: 右栏的正文与操作照调度此刻的补齐, 见 tvSubscribeAttentionNow); 认不出 (降级后读到新版本的) 为 null */
    internal fun attentionOf(notice: Notice): TvSubscribeAttention? {
        val ids = notice.args[ARG_EPISODES]?.split(EPISODE_SEPARATOR)?.map { it.toIntOrNull() ?: return null } ?: return null
        val sorts = notice.args[ARG_SORTS]?.split(SORT_SEPARATOR) ?: return null
        val reasons = notice.args[ARG_REASONS]?.split(EPISODE_SEPARATOR)?.map { name ->
            TvSubscribePendingReason.entries.firstOrNull { it.name == name } ?: return null
        } ?: return null
        if (ids.isEmpty() || ids.size != sorts.size || ids.size != reasons.size) return null
        val holding = notice.args[ARG_HOLDING]?.toBooleanStrictOrNull()
        return TvSubscribeAttention(
            ids.indices.map {
                val episode = TvSubscribeStuckEpisode(ids[it], sorts[it], reasons[it])
                if (it == 0 && holding != null) episode.copy(holding = holding) else episode
            },
            downloads = notice.args[ARG_FOLLOW_ONLY] != "true",
            sinceMillis = notice.atMillis,
        )
    }

    /** 照领域层此刻的补齐了再写 ([tvSubscribeAttentionLive]: 哪几集的那一份还在接着下, 标题写「下载停滞」), 同右栏 */
    override suspend fun title(notice: Notice): String? {
        val attention = attentionOf(notice) ?: return null
        if (notice.args[ARG_TITLE].isNullOrBlank()) return null
        val subjectId = notice.args[ARG_SUBJECT]?.toIntOrNull()
        return tvSubscribeAttentionTitle(subjectId?.let { tvSubscribeAttentionLive(it, attention) } ?: attention)
    }

    /** 作品名 */
    override suspend fun summary(notice: Notice): String? = notice.args[ARG_TITLE]?.ifBlank { null }

    override suspend fun cover(notice: Notice): TvNoticeCover? = tvSubscribeNoticeCover(notice, ARG_SUBJECT, ARG_TITLE)

    override suspend fun detail(notice: Notice): TvNoticeDetail? {
        val subjectId = notice.args[ARG_SUBJECT]?.toIntOrNull() ?: return null
        val attention = attentionOf(notice) ?: return null
        return tvSubscribeAttentionDetail(subjectId, notice.args[ARG_TITLE].orEmpty(), attention)
    }

    /** 操作都在说明里 ([detail]); 说明取不到时 (不再订阅、订阅还没读出来) 没有去处, 留在通知列表 */
    override fun destination(notice: Notice): TvNoticeDestination? = null

    private const val ARG_SUBJECT = "subject"
    private const val ARG_TITLE = "title"

    /** 卡住的几集: 分集 id、集号、原因, 各一串、先后对应 */
    private const val ARG_EPISODES = "episodes"
    private const val ARG_SORTS = "sorts"
    private const val ARG_REASONS = "reasons"

    /** 调度信息暂时读不到时，通知和横幅按最早那一集的记录显示「选择」或「更换」。 */
    private const val ARG_HOLDING = "holding"

    /** 这一部没开下载 */
    private const val ARG_FOLLOW_ONLY = "followOnly"

    private const val EPISODE_SEPARATOR = ","
    private const val SORT_SEPARATOR = "\n"
}
