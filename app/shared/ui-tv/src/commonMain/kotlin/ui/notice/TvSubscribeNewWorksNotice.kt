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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.data.models.preference.NsfwMode
import me.him188.ani.app.data.network.SeriesGraphTableRepository
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.data.repository.subject.SubjectNsfw
import me.him188.ani.app.data.repository.subject.staticSubjectImageLargeUrl
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.SubscriptionNotices
import me.him188.ani.app.domain.subscription.estimateAiring
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.downloads.TvSubscribeFromNotice
import me.him188.ani.app.ui.downloads.TvSubscribeHeadline
import me.him188.ani.app.ui.downloads.tvSubscribeHeadlineTextOffMain
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_notice_subscribe_new_works
import me.him188.ani.app.ui.lang.tv_notice_subscribe_new_works_body
import me.him188.ani.app.ui.lang.tv_notice_subscribe_new_works_many
import me.him188.ani.app.ui.lang.tv_notice_subscribe_new_works_subscribe
import me.him188.ani.app.ui.lang.tv_notice_subscribe_new_works_subscribe_quick
import me.him188.ani.datasources.api.toLocalDateOrNull
import kotlin.time.Clock

/**
 * 「「X」系列有新作」(消息, 数据层 [SubscriptionNotices.newWorksNotices] 发; 产品设计「通知」「新作通知」): 开着新作通知的系列主线上发现了新作,
 * 一个系列一条 ([SubscriptionNotices.newWorksKey]). 标题写系列名 (几部时写几部), 摘要是这几部的名字; 时间是最晚发现的那一部的时刻.
 * 右栏每部一行写播到哪 (照系列关系表里的类型与首播推算; 表里没有的只写名字), 再写一句不会自动订阅; 操作「订阅「B」」(每部一个, 至多
 * [MAX_ACTIONS] 部; 第一个是横幅上短按做的): 开 B 的订阅弹窗, 关了回到列表. 列的是发现以后一个月内、此刻没订阅着的几部 (订上了的、过了时候的、
 * 关了通知的由来源去掉). 「订阅」总开关关着时不列; 设置为隐藏 NSFW 时此刻算 NSFW 的那几部不列, 都不剩就不列. 控制台上在电视上打开.
 */
internal object TvSubscribeNewWorksNotice : TvNoticeKind {
    override val id: String = SubscriptionNotices.KIND_NEW_WORKS

    override val category: TvNoticeCategory = TvNoticeCategory.Subscription

    /** 「订阅」总开关, 与隐藏 NSFW 时登记为 NSFW 的作品 ([SubjectNsfw]; 不隐藏时不看登记表) */
    override fun textChanges(): Flow<*> = combine(
        tvSubscribeNoticeTextChanges() ?: flowOf(null),
        combine(SubjectNsfw.mode, SubjectNsfw.ids) { mode, ids -> ids.takeIf { mode == NsfwMode.HIDE } }.distinctUntilChanged(),
    ) { enabled, hidden -> enabled to hidden }

    override suspend fun title(notice: Notice): String? {
        if (tvSubscriptionsOff()) return null
        val works = tvSubscribeNewWorksShown(notice).ifEmpty { return null }
        val series = notice.args[SubscriptionNotices.ARG_SERIES_TITLE].orEmpty()
        return if (works.size == 1) getStringOffMain(Lang.tv_notice_subscribe_new_works, series)
        else getStringOffMain(Lang.tv_notice_subscribe_new_works_many, series, works.size)
    }

    /** 这几部的名字 (「、」连) */
    override suspend fun summary(notice: Notice): String? = tvSubscribeNewWorksShown(notice).joinToString("、") { it.second }.ifEmpty { null }

    /** 最晚发现的那一部的封面 (刚公布的常常还没有图: 照条目编号取) */
    override suspend fun cover(notice: Notice): TvNoticeCover? {
        val (subjectId, name) = tvSubscribeNewWorksShown(notice).lastOrNull() ?: return null
        val local = GlobalKoin.getOrNull<SubjectCollectionRepository>()?.subjectCollectionOffline(subjectId)?.subjectInfo?.imageLarge
        return TvNoticeCover(subjectId, local?.ifBlank { null } ?: staticSubjectImageLargeUrl(subjectId), name)
    }

    override suspend fun detail(notice: Notice): TvNoticeDetail? {
        val works = tvSubscribeNewWorksShown(notice).ifEmpty { return null }
        val graph = GlobalKoin.getOrNull<SeriesGraphTableRepository>()?.loaded()
        val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
        val body = buildList {
            for ((subjectId, name) in works) {
                val node = graph?.nodeOf(subjectId)
                val headline = when (node?.estimateAiring(today)) {
                    null -> null
                    AiringState.NOT_AIRED -> TvSubscribeHeadline.NotAired(node.airDate.toLocalDateOrNull())
                    AiringState.AIRING -> TvSubscribeHeadline.Airing(aired = 0, total = node.episodes)
                    AiringState.FINISHED -> TvSubscribeHeadline.Finished(node.episodes)
                }
                add(if (headline == null) TvNoticeParagraph(name) else TvNoticeParagraph(tvSubscribeHeadlineTextOffMain(headline), title = name))
            }
            add(TvNoticeParagraph(getStringOffMain(Lang.tv_notice_subscribe_new_works_body), tone = TvNoticeTone.Secondary))
        }
        val quick = getStringOffMain(Lang.tv_notice_subscribe_new_works_subscribe_quick)
        val actions = works.take(MAX_ACTIONS).mapIndexed { index, (subjectId, name) ->
            TvNoticeAction(
                getStringOffMain(Lang.tv_notice_subscribe_new_works_subscribe, name),
                TvNoticeDestination.Dialog { onDismiss -> TvSubscribeFromNotice(subjectId, name, onDismiss) },
                quick = if (index == 0) quick else null,
            )
        }
        return TvNoticeDetail(body, actions)
    }

    /** 操作都在说明里 ([detail]) */
    override fun destination(notice: Notice): TvNoticeDestination? = null

    /** 至多给几部各一个「订阅」 */
    private const val MAX_ACTIONS = 3
}

/**
 * 新作通知 [notice] 此刻列的几部 (作品 id 与名字, 先发现的在前): 照此刻的设置与登记表 ([modeOf], 见 [SubjectNsfw.modeOf]) 是隐藏的不列;
 * 设置改回来、登记表里不再是 NSFW 的照常列.
 */
internal fun tvSubscribeNewWorksShown(notice: Notice, modeOf: (Int) -> NsfwMode = SubjectNsfw::modeOf): List<Pair<Int, String>> =
    SubscriptionNotices.worksOf(notice).filter { (subjectId, _) -> modeOf(subjectId) != NsfwMode.HIDE }
