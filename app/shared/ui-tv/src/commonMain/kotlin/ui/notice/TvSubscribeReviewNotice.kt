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
import kotlinx.coroutines.flow.scan
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.downloads.TvSubscribeNoticeSources
import me.him188.ani.app.ui.downloads.TvSubscribeReviewDialog
import me.him188.ani.app.ui.downloads.TvSubscribeReviewItem
import me.him188.ani.app.ui.downloads.tvSubscribeReviewLine
import me.him188.ani.app.ui.downloads.tvSubscribeReviewNoticeTime
import me.him188.ani.app.ui.downloads.tvSubscribeReviewOrdered
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.widgets.Toaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.tv_notice_subscribe_review
import me.him188.ani.app.ui.lang.tv_notice_subscribe_review_each
import me.him188.ani.app.ui.lang.tv_notice_subscribe_review_more
import me.him188.ani.app.ui.lang.tv_notice_subscribe_review_seen_all
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_failed
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.coroutines.cancellation.CancellationException

/**
 * 「N 部作品已有版本」(跟着状态, 产品设计 §11 N1): 这台设备订着的作品有了用的那一路 (后台定下了版本、没有之后又查到) 而还没看过的, 连载中、已完结合成一条.
 * 查完了也没有的在「暂时没有版本」那一条 ([TvSubscribeMissingNotice]).
 * 标题「N 部作品已有版本」, 摘要是这几部的名字. 时间是最晚有了版本的那一部的时刻, 一次订上好几部时这一批还在查就停在上次的时刻
 * ([tvSubscribeReviewNoticeTime]: 查完再弹一次横幅). 右栏一部一行写订成了什么样 ([tvSubscribeReviewLine]). 操作:
 * - 「逐部查看」(第一个, 横幅上短按就是它): 逐部查看弹窗 (一部一页改版本与下载, 保存算看过);
 * - 「全部标为已读」: 列着的几部都算看过、去掉, 下不下照各自的开关; 存不进时提示一句.
 * 每一部看过才去掉 (逐部查看里保存、全部标为已读、在订阅详情里改了版本或下载), 都去掉了才消失. 基础订阅里不列 (来源给空的).
 * 控制台上没有逐部查看弹窗, 在电视上打开.
 */
internal object TvSubscribeReviewNotice : TvNoticeKind {
    override val id: String = "subscription.review"

    override val category: TvNoticeCategory = TvNoticeCategory.Subscription

    private val logger = logger("TvSubscribeReviewNotice")

    override fun source(): Flow<List<Notice>> =
        TvSubscribeNoticeSources.state.filterNotNull()
            .scan(emptyList<Notice>() to null as Long?) { (_, previous), state ->
                val time = tvSubscribeReviewNoticeTime(state.reviews, state.reviewHeld, previous)
                noticesOf(state.reviews, time) to time
            }
            .map { it.first }
            .distinctUntilChanged()

    override fun textChanges(): Flow<*>? = TvSubscribeNoticeSources.state.map { it?.reviews }.distinctUntilChanged()

    /** 一条, 时间照 [time] (见 [tvSubscribeReviewNoticeTime]); 没有时间 (一部都没有、头一批还在查) 不列. 记着几部 */
    internal fun noticesOf(items: List<TvSubscribeReviewItem>, time: Long?): List<Notice> {
        if (items.isEmpty() || time == null) return emptyList()
        return listOf(Notice(kind = id, key = id, atMillis = time, args = mapOf(ARG_COUNT to items.size.toString())))
    }

    /** 此刻的几部 (照右栏的先后) */
    private fun items(): List<TvSubscribeReviewItem> = tvSubscribeReviewOrdered(TvSubscribeNoticeSources.state.value?.reviews.orEmpty())

    override suspend fun title(notice: Notice): String? {
        val count = notice.args[ARG_COUNT]?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        return getStringOffMain(Lang.tv_notice_subscribe_review, count)
    }

    /** 这几部的名字 (「、」连, 放不下的列表里截掉) */
    override suspend fun summary(notice: Notice): String? = items().joinToString(getStringOffMain(Lang.list_separator)) { it.title }.ifEmpty { null }

    override suspend fun detail(notice: Notice): TvNoticeDetail? {
        val items = items()
        if (items.isEmpty()) return null
        val body = buildList {
            for (item in items.take(MAX_ROWS)) add(TvNoticeParagraph(tvSubscribeReviewLine(item), title = item.title, maxLines = 2))
            if (items.size > MAX_ROWS) add(TvNoticeParagraph(getStringOffMain(Lang.tv_notice_subscribe_review_more, items.size - MAX_ROWS)))
        }
        val ids = items.map { it.subjectId }
        val each = getStringOffMain(Lang.tv_notice_subscribe_review_each)
        val actions = listOf(
            TvNoticeAction(each, TvNoticeDestination.Dialog { onDismiss -> TvSubscribeReviewDialog(ids, startSubjectId = null, onDismiss) }, quick = each),
            // 「全部标为已读」: 看过的就是此刻列着的这几部 (右栏写不下的也算)
            TvNoticeAction(
                getStringOffMain(Lang.tv_notice_subscribe_review_seen_all),
                TvNoticeDestination.Run { toaster -> markSeen(ids.toSet(), toaster) },
                paired = TvNoticePairedAction.RunOnTv,
            ),
        )
        return TvNoticeDetail(body, actions)
    }

    /** 操作都在说明里 ([detail]); 说明取不到时 (这几部还没读出来) 没有去处 */
    override fun destination(notice: Notice): TvNoticeDestination? = null

    /** 「全部标为已读」: [subjectIds] 都算看过 (之后又有了版本的不在里面, 照常留在通知里); 存不进时提示一句, 存上了不提示 (那一条自己消失) */
    private suspend fun markSeen(subjectIds: Set<Int>, toaster: Toaster) {
        val commands = GlobalKoin.getOrNull<SubscriptionCommands>() ?: return
        val saved = try {
            commands.markSeen(subjectIds, SubscriptionOrigin.User)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Failed to mark reviews seen" }
            false
        }
        if (!saved) toaster.toast(getStringOffMain(Lang.tv_subscribe_review_toast_failed))
    }

    private const val ARG_COUNT = "count"

    /** 右栏至多写几部 (多的写「另有 N 部」, 在逐部查看里看) */
    private const val MAX_ROWS = 8
}
