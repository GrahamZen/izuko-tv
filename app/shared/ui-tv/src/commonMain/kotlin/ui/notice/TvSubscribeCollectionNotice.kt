/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.runtime.Immutable
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.domain.subscription.SubscriptionBindingAction
import me.him188.ani.app.ui.downloads.TvSubscribeCollectionAskItem
import me.him188.ani.app.ui.downloads.TvSubscribeImportFromNotice
import me.him188.ani.app.ui.downloads.TvSubscribeLeavePickDialog
import me.him188.ani.app.ui.downloads.TvSubscribeNoticeSources
import me.him188.ani.app.ui.downloads.importTypeLabel
import me.him188.ani.app.ui.downloads.tvSubscribeDismissAsked
import me.him188.ani.app.ui.downloads.tvSubscribeSubscribeAsked
import me.him188.ani.app.ui.downloads.tvSubscribeUnsubscribeAsked
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.tv_notice_subscribe_collection
import me.him188.ani.app.ui.lang.tv_notice_subscribe_collection_dismiss
import me.him188.ani.app.ui.lang.tv_notice_subscribe_collection_mixed
import me.him188.ani.app.ui.lang.tv_notice_subscribe_collection_more_subscribe
import me.him188.ani.app.ui.lang.tv_notice_subscribe_collection_more_unsubscribe
import me.him188.ani.app.ui.lang.tv_notice_subscribe_collection_pick
import me.him188.ani.app.ui.lang.tv_notice_subscribe_collection_row
import me.him188.ani.app.ui.lang.tv_notice_subscribe_collection_subscribe
import me.him188.ani.app.ui.lang.tv_notice_subscribe_collection_subscribe_all
import me.him188.ani.app.ui.lang.tv_notice_subscribe_collection_subscribe_body
import me.him188.ani.app.ui.lang.tv_notice_subscribe_collection_uncollected
import me.him188.ani.app.ui.lang.tv_notice_subscribe_collection_unsubscribe
import me.him188.ani.app.ui.lang.tv_notice_subscribe_collection_unsubscribe_all
import me.him188.ani.app.ui.lang.tv_notice_subscribe_collection_unsubscribe_body
import me.him188.ani.app.ui.lang.tv_subscribe_collection_uncollected
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.jetbrains.compose.resources.StringResource

/**
 * 收藏通知 (跟着状态, 产品设计「通知」): 收藏改成收藏联动清单里的状态的几部 (在哪里改的都一样), 这个用户档合成一条 (一个进程只有一个档, 键就是种类);
 * 两侧: 照设置该订阅的、该取消订阅的 (见 TvSubscribeCollectionAsk.kt). 标题「N 部作品已标为在看」(几部改成的状态不一样时「N 部作品的收藏状态已更改」),
 * 摘要是这几部的名字; 时间是最晚改的那一部的时刻 (又多一部算新的).
 * 右栏一侧一段: 一句说明, 下面一部一行写改成了什么 (两侧合计至多 [MAX_ROWS] 行, 见 [tvCollectionAskPlanOf]). 操作 (有哪侧出哪侧): 「订阅这 N 部作品」(照导入收藏当场订上; 只有订阅那一侧时才有,
 * 两侧都有时一排放不下)、「订阅…」(导入收藏, 这几部预先勾好)、
 * 「取消订阅…」(勾选弹窗, 一打开全勾着)、「取消这 N 部作品的订阅」(当场做完, 保留下载; 只有取消那一侧时才有, 两侧都有时一排放不下)、
 * 「忽略」(列着的全部不处理, 排在最后).
 * 操作不止一个, 没有默认的 (不给 quick): 横幅上按确定键打开通知弹窗, 停在这一条. 两侧都空了时消失; 基础订阅、高级订阅都列. 控制台上没有这些弹窗, 在电视上打开.
 */
internal object TvSubscribeCollectionNotice : TvNoticeKind {
    override val id: String = "subscription.collection"

    override val category: TvNoticeCategory = TvNoticeCategory.Subscription

    override fun source(): Flow<List<Notice>> =
        TvSubscribeNoticeSources.state.filterNotNull().map { noticesOf(it.asks) }.distinctUntilChanged()

    override fun textChanges(): Flow<*>? = TvSubscribeNoticeSources.state.map { it?.asks }.distinctUntilChanged()

    /** 收藏通知里有作品就一条: 时间是最晚改的那一部的时刻; 几部都改成同一个状态时记下它 (标题写) */
    internal fun noticesOf(items: List<TvSubscribeCollectionAskItem>): List<Notice> {
        if (items.isEmpty()) return emptyList()
        val state = items.map { it.state }.distinct().singleOrNull()
        return listOf(
            Notice(
                kind = id,
                key = id,
                atMillis = items.maxOf { it.atMillis },
                args = buildMap {
                    put(ARG_COUNT, items.size.toString())
                    if (state != null) put(ARG_STATE, state.name)
                },
            ),
        )
    }

    private fun items(): List<TvSubscribeCollectionAskItem> = TvSubscribeNoticeSources.state.value?.asks.orEmpty()

    override suspend fun title(notice: Notice): String? {
        val count = notice.args[ARG_COUNT]?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val state = notice.args[ARG_STATE]?.let { name -> UnifiedCollectionType.entries.firstOrNull { it.name == name } }
        return when (state) {
            null -> getStringOffMain(Lang.tv_notice_subscribe_collection_mixed, count)
            // 取消收藏不是「标为」某个状态
            UnifiedCollectionType.NOT_COLLECTED -> getStringOffMain(Lang.tv_notice_subscribe_collection_uncollected, count)
            else -> getStringOffMain(Lang.tv_notice_subscribe_collection, count, getStringOffMain(importTypeLabel(state)))
        }
    }

    /** 这几部的名字 (「、」连, 放不下的列表里截掉) */
    override suspend fun summary(notice: Notice): String? = items().joinToString(getStringOffMain(Lang.list_separator)) { it.title }.ifEmpty { null }

    override suspend fun detail(notice: Notice): TvNoticeDetail? {
        val items = items()
        if (items.isEmpty()) return null
        // 列着的几部在这一刻记下: 操作只办这几部, 之后才进来的不算
        val plan = tvCollectionAskPlanOf(items)
        val body = buildList {
            // 一侧一段: 说明 [intro], 一部一行, 写不下的接一句 [more]
            suspend fun side(side: List<TvSubscribeCollectionAskItem>, rows: Int, intro: StringResource, more: StringResource) {
                if (side.isEmpty()) return
                add(TvNoticeParagraph(getStringOffMain(intro)))
                for (item in side.take(rows)) {
                    val row = if (item.state == UnifiedCollectionType.NOT_COLLECTED) {
                        getStringOffMain(Lang.tv_subscribe_collection_uncollected)
                    } else {
                        getStringOffMain(Lang.tv_notice_subscribe_collection_row, getStringOffMain(importTypeLabel(item.state)))
                    }
                    add(TvNoticeParagraph(row, title = item.title))
                }
                if (side.size > rows) add(TvNoticeParagraph(getStringOffMain(more, side.size - rows)))
            }
            side(plan.subscribing, plan.subscribingRows, Lang.tv_notice_subscribe_collection_subscribe_body, Lang.tv_notice_subscribe_collection_more_subscribe)
            side(plan.leaving, plan.leavingRows, Lang.tv_notice_subscribe_collection_unsubscribe_body, Lang.tv_notice_subscribe_collection_more_unsubscribe)
        }
        val model = TvSubscribeNoticeSources.model
        val subscribing = plan.subscribing.associate { it.subjectId to it.title }
        val leavingIds = plan.leaving.map { it.subjectId }
        val actions = plan.actions.map { action ->
            when (action) {
                TvCollectionAskAction.SUBSCRIBE_ALL -> TvNoticeAction(
                    getStringOffMain(Lang.tv_notice_subscribe_collection_subscribe_all, subscribing.size),
                    TvNoticeDestination.Run { toaster -> tvSubscribeSubscribeAsked(model, subscribing, toaster) },
                    paired = TvNoticePairedAction.RunOnTv,
                )

                // 旁边有「订阅这 N 部作品」时这一颗是挑几部的: 写「选择作品…」, 两侧都有时照旧写动作
                TvCollectionAskAction.SUBSCRIBE -> TvNoticeAction(
                    getStringOffMain(
                        if (TvCollectionAskAction.SUBSCRIBE_ALL in plan.actions) Lang.tv_notice_subscribe_collection_pick else Lang.tv_notice_subscribe_collection_subscribe,
                    ),
                    TvNoticeDestination.Dialog { onDismiss -> TvSubscribeImportFromNotice(plan.subscribing, onDismiss) },
                )

                TvCollectionAskAction.UNSUBSCRIBE -> TvNoticeAction(
                    getStringOffMain(
                        if (TvCollectionAskAction.UNSUBSCRIBE_ALL in plan.actions) Lang.tv_notice_subscribe_collection_pick else Lang.tv_notice_subscribe_collection_unsubscribe,
                    ),
                    TvNoticeDestination.Dialog { onDismiss -> TvSubscribeLeavePickDialog(plan.leaving, onDismiss) },
                )

                TvCollectionAskAction.UNSUBSCRIBE_ALL -> TvNoticeAction(
                    getStringOffMain(Lang.tv_notice_subscribe_collection_unsubscribe_all, leavingIds.size),
                    TvNoticeDestination.Run { toaster -> tvSubscribeUnsubscribeAsked(model, leavingIds, toaster) },
                    paired = TvNoticePairedAction.RunOnTv,
                )

                TvCollectionAskAction.DISMISS -> TvNoticeAction(
                    getStringOffMain(Lang.tv_notice_subscribe_collection_dismiss),
                    TvNoticeDestination.Run { toaster -> tvSubscribeDismissAsked(model, plan.dismissing, toaster) },
                    paired = TvNoticePairedAction.RunOnTv,
                )
            }
        }
        return TvNoticeDetail(body, actions)
    }

    /** 操作都在说明里 ([detail]); 说明取不到时 (几部还没读出来) 没有去处 */
    override fun destination(notice: Notice): TvNoticeDestination? = null

    private const val ARG_COUNT = "count"
    private const val ARG_STATE = "state"
}

/** 收藏通知右栏两侧合计至多写几部 (多的写「另有 N 部」, 在那一侧的弹窗里看) */
private const val MAX_ROWS = 8

/** 收藏通知的操作 (见 [TvSubscribeCollectionNotice]) */
internal enum class TvCollectionAskAction {
    /** 「订阅这 N 部作品」: 照导入收藏当场订上 */
    SUBSCRIBE_ALL,

    /** 「订阅…」: 导入收藏, 订阅那一侧预先勾好 */
    SUBSCRIBE,

    /** 「取消订阅…」: 勾选弹窗 */
    UNSUBSCRIBE,

    /** 「取消这 N 部作品的订阅」: 当场做完 */
    UNSUBSCRIBE_ALL,

    /** 「忽略」: 列着的全部不处理 */
    DISMISS,
}

/**
 * 收藏通知的说明那一刻定下的: 两侧 [subscribing] / [leaving] (改得晚的在前), 右栏各写几部 [subscribingRows] / [leavingRows], 操作 [actions]
 * (有哪侧出哪侧, 「取消这 N 部作品的订阅」只在只有取消那一侧时出, 「忽略」排在最后), 「忽略」交出的 [dismissing] (列着的两侧全部, 右栏写不下的也算).
 */
@Immutable
internal data class TvCollectionAskPlan(
    val subscribing: List<TvSubscribeCollectionAskItem>,
    val leaving: List<TvSubscribeCollectionAskItem>,
    val subscribingRows: Int,
    val leavingRows: Int,
    val actions: List<TvCollectionAskAction>,
    val dismissing: List<Int>,
)

/**
 * 照收藏通知列着的 [items] 定说明与操作 (见 [TvCollectionAskPlan]). 右栏两侧合计至多 [maxRows] 部: 一侧写不满一半时另一侧多写, 都多时各写一半.
 */
internal fun tvCollectionAskPlanOf(items: List<TvSubscribeCollectionAskItem>, maxRows: Int = MAX_ROWS): TvCollectionAskPlan {
    val subscribing = items.filter { it.action == SubscriptionBindingAction.SUBSCRIBE }
    val leaving = items.filter { it.action == SubscriptionBindingAction.UNSUBSCRIBE }
    val subscribingRows = min(subscribing.size, max(maxRows - leaving.size, maxRows / 2))
    val leavingRows = min(leaving.size, maxRows - subscribingRows)
    val actions = buildList {
        if (subscribing.isNotEmpty()) {
            // 两侧都有时一排放不下: 全部订上就是「订阅…」(预先勾好) 里按确定
            if (leaving.isEmpty()) add(TvCollectionAskAction.SUBSCRIBE_ALL)
            add(TvCollectionAskAction.SUBSCRIBE)
        }
        if (leaving.isNotEmpty()) {
            add(TvCollectionAskAction.UNSUBSCRIBE)
            // 两侧都有时四颗一排放不下: 全部取消就是勾选弹窗 (一打开全勾着) 里按确定
            if (subscribing.isEmpty()) add(TvCollectionAskAction.UNSUBSCRIBE_ALL)
        }
        if (isNotEmpty()) add(TvCollectionAskAction.DISMISS)
    }
    return TvCollectionAskPlan(
        subscribing = subscribing,
        leaving = leaving,
        subscribingRows = subscribingRows,
        leavingRows = leavingRows,
        actions = actions,
        dismissing = (subscribing + leaving).map { it.subjectId },
    )
}
