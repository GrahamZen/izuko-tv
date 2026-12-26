/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.navigation.SubjectDetailPlaceholder
import me.him188.ani.app.ui.downloads.TvSubscribeEditPrefsDialog
import me.him188.ani.app.ui.downloads.TvSubscribeMissingItem
import me.him188.ani.app.ui.downloads.TvSubscribeMissingVersionsDialog
import me.him188.ani.app.ui.downloads.TvSubscribeNoticeSources
import me.him188.ani.app.ui.downloads.tvSubscribeMissLine
import me.him188.ani.app.ui.downloads.tvSubscribeMissTextsOffMain
import me.him188.ani.app.ui.downloads.tvSubscribeUnlistedNoticeText
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.tv_notice_subscribe_missing
import me.him188.ani.app.ui.lang.tv_notice_subscribe_missing_body
import me.him188.ani.app.ui.lang.tv_notice_subscribe_missing_body_unlisted
import me.him188.ani.app.ui.lang.tv_notice_subscribe_missing_details
import me.him188.ani.app.ui.lang.tv_notice_subscribe_missing_details_first
import me.him188.ani.app.ui.lang.tv_notice_subscribe_missing_pick
import me.him188.ani.app.ui.lang.tv_notice_subscribe_missing_pick_quick
import me.him188.ani.app.ui.lang.tv_subscribe_versions_edit_prefs

/**
 * 「暂时没有版本」(跟着状态, 产品设计「通知」): 这台设备订着、告诉过没有版本的几部合成一条 (连载中、已完结不分; 键就是种类; 只有还没定下版本的,
 * 用着的版本某一集更新延迟在「出了问题」那一条里) —— 查完了也没有满足版本偏好的, 与首播满两天还没有能查的集的 (Bangumi 上还没有分集、分集没写播出日期、读不到; 见数据层 MissReason 与 rules.unlistedToldAtOf;
 * 订的时候已经首播过了、在这台电视上订的在订阅的提示里说, 不进这一条).
 * 首播后两天内查过还没有的也列着, 前面写「已开播，正在跟踪：」, 不弹横幅 ([TvSubscribeMissingItem.tracking]); 满两天还没有的改成告诉过的, 弹一次.
 * 标题「N 部动画暂时没有版本」, 摘要是这几部的名字; 时间见 [noticesOf] (告诉过的有新的一部加进来才算新的、再弹横幅).
 * 右栏一句写怎么了、能做什么, 下面一部一行写清楚是哪一种 ([tvSubscribeMissLine]: 满足偏好的版本还没出这一集已经晚了、
 * 有这一集的都不符合版本偏好 (差在哪)、都被排除 (为什么)、这一集还没有版本发布、没有找到任何版本), 没有能查的集的写为什么
 * (「已开播，Bangumi 上还没有分集信息」, [tvSubscribeUnlistedNoticeText]); 至多 [MAX_ROWS] 部. 操作 (按钮只写动作、不带作品名, 两颗一排放得下):
 * - 「选择版本…」(横幅上短按做的): 查完了没有满足偏好的那几部一部一页的版本列表 ([TvSubscribeMissingVersionsDialog]: 同订阅详情的「订阅版本」,
 *   标题下翻页圆点, 左右到头换部), 停在其中第一部; 选了就是指定、算确认了它, 它离开这一条、圆点少一个, 转到下一部;
 * - 「更改版本偏好」;
 * - 只有没有能查的集的几部时 (挑版本、改偏好都没用) 只有「查看详情」: 开右栏第一部的详情页 (看 Bangumi 上的条目; 打开时也照常刷新它的分集).
 * 看过不去掉; 一部有了用的那一路 (后台之后查到、用户指定了一个) 时从这里拿掉、进「已查到版本」, 都拿掉了这一条消失; 取消订阅的拿掉.
 * 基础订阅里不列 (来源给空的). 控制台上没有这几个弹窗, 在电视上打开.
 */
internal object TvSubscribeMissingNotice : TvNoticeKind {
    override val id: String = "subscription.missing"

    override val category: TvNoticeCategory = TvNoticeCategory.Subscription

    override fun source(): Flow<List<Notice>> =
        TvSubscribeNoticeSources.state.filterNotNull().map { noticesOf(it.missing) }.distinctUntilChanged()

    override fun textChanges(): Flow<*>? = TvSubscribeNoticeSources.state.map { it?.missing }.distinctUntilChanged()

    /**
     * 有这样的作品就一条: 时间是告诉过的里最晚变成这样的那一部的时刻 (满两天还没有的加进来才算新的、弹横幅); 只有正在跟踪的时是最晚开始跟踪的那一部的
     * (不弹横幅, 见 [bubbles]). 记着一共几部与告诉过的几部.
     */
    internal fun noticesOf(items: List<TvSubscribeMissingItem>): List<Notice> {
        if (items.isEmpty()) return emptyList()
        val told = items.filter { !it.tracking }
        val at = (told.ifEmpty { items }).maxOf { it.atMillis }
        return listOf(Notice(kind = id, key = id, atMillis = at, args = mapOf(ARG_COUNT to items.size.toString(), ARG_TOLD to told.size.toString())))
    }

    /** 有告诉过的 (满两天还没有、没有能查的集) 才弹横幅; 只有正在跟踪的只列着 */
    override fun bubbles(notice: Notice): Boolean = (notice.args[ARG_TOLD]?.toIntOrNull() ?: 0) > 0

    private fun items(): List<TvSubscribeMissingItem> = TvSubscribeNoticeSources.state.value?.missing.orEmpty()

    override suspend fun title(notice: Notice): String? {
        val count = notice.args[ARG_COUNT]?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        return getStringOffMain(Lang.tv_notice_subscribe_missing, count)
    }

    /** 这几部的名字 (「、」连, 放不下的列表里截掉) */
    override suspend fun summary(notice: Notice): String? = items().joinToString(getStringOffMain(Lang.list_separator)) { it.title }.ifEmpty { null }

    override suspend fun detail(notice: Notice): TvNoticeDetail? {
        val items = items()
        if (items.isEmpty()) return null
        val texts = tvSubscribeMissTextsOffMain()
        val first = items.firstOrNull { it.reason == MissReason.NO_MATCH }
        val body = buildList {
            // 只有没有能查的集的: 分集信息补全后自己查, 不是选定版本后移出
            add(TvNoticeParagraph(getStringOffMain(if (first == null) Lang.tv_notice_subscribe_missing_body_unlisted else Lang.tv_notice_subscribe_missing_body)))
            for (item in items.take(MAX_ROWS)) {
                val line = tvSubscribeUnlistedNoticeText(item.reason)?.let { getStringOffMain(it) }
                    ?: tvSubscribeMissLine(texts, item.miss ?: VersionMiss(item.atMillis, waiting = item.tracking))
                add(TvNoticeParagraph(line, title = item.title))
            }
        }
        // 只有没有能查的集的: 挑版本、改偏好都没用, 去详情页看 Bangumi 上的条目
        first ?: return TvNoticeDetail(body, listOf(detailsOf(items.first(), several = items.size > 1)))
        // 按钮只写动作 (不带作品名: 名字长的会把「更改版本偏好」挤出这一排); 从查完了没有满足偏好的第一部开始, 一部一页
        val pick = TvNoticeAction(
            getStringOffMain(Lang.tv_notice_subscribe_missing_pick),
            TvNoticeDestination.Dialog { onDismiss -> TvSubscribeMissingVersionsDialog(first.subjectId, onDismiss) },
            quick = getStringOffMain(Lang.tv_notice_subscribe_missing_pick_quick),
        )
        // 版本偏好停在右栏第一部那一套 (已完结的停在已完结那栏), 底下写它有几个版本满足
        val prefs = TvNoticeAction(
            getStringOffMain(Lang.tv_subscribe_versions_edit_prefs),
            TvNoticeDestination.Dialog { onDismiss ->
                TvSubscribeEditPrefsDialog(subjectId = first.subjectId, TvSubscribeNoticeSources.model, rememberCoroutineScope(), onDismiss)
            },
        )
        return TvNoticeDetail(body, listOf(pick, prefs))
    }

    /** 「查看详情」: [item] 的详情页; 有几部 ([several]) 时开的是第一部, 写「查看首部作品」 */
    private suspend fun detailsOf(item: TvSubscribeMissingItem, several: Boolean): TvNoticeAction {
        val subjectId = item.subjectId
        val title = item.title
        return TvNoticeAction(
            getStringOffMain(if (several) Lang.tv_notice_subscribe_missing_details_first else Lang.tv_notice_subscribe_missing_details),
            TvNoticeDestination.Page { it.navigateSubjectDetails(subjectId, SubjectDetailPlaceholder(subjectId, name = title)) },
            paired = TvNoticePairedAction.Details(subjectId),
        )
    }

    /** 操作都在说明里 ([detail]); 说明取不到时 (几部还没读出来) 没有去处 */
    override fun destination(notice: Notice): TvNoticeDestination? = null

    private const val ARG_COUNT = "count"
    private const val ARG_TOLD = "told"

    /** 右栏至多写几部 (几部都在「选择版本…」的翻页里) */
    private const val MAX_ROWS = 8
}
