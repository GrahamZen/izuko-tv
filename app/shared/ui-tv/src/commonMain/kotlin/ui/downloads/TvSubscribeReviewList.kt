/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.estimateAiring
import me.him188.ani.app.domain.subscription.workFormat
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCheckItemLook
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeLanding
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListItem
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListNav
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanelContent
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeNote
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.tv_subscribe_download_off
import me.him188.ani.app.ui.lang.tv_subscribe_download_on
import me.him188.ani.app.ui.lang.tv_subscribe_no_version_auto
import me.him188.ani.app.ui.lang.tv_subscribe_review_dialog_reading
import me.him188.ani.app.ui.lang.tv_subscribe_review_dialog_saved
import me.him188.ani.app.ui.lang.tv_subscribe_review_has_downloads_count
import me.him188.ani.app.ui.lang.tv_subscribe_review_line_skipped
import me.him188.ani.app.ui.lang.tv_subscribe_review_list_count
import me.him188.ani.app.ui.lang.tv_subscribe_review_list_hint
import me.him188.ani.app.ui.lang.tv_subscribe_review_list_hint_touch
import me.him188.ani.app.ui.lang.tv_subscribe_review_list_title
import me.him188.ani.app.ui.lang.tv_subscribe_version_auto
import me.him188.ani.app.ui.lang.tv_subscribe_version_miss
import me.him188.ani.app.ui.lang.tv_subscribe_version_pinned
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

/*
 * 逐部查看标题行右边「N 部作品 ›」开的作品列表 (产品设计 §11「逐部查看弹窗」, 自己一个窗口): 三列, 一部一格 (名字, 保存过的右边写「已保存」),
 * 看着的那一部铺浅主色; 定高 (照面板的高, 部数少时格子从上往下排、下面留空, 多了在里面按整行滚); 底下一行写焦点那一部订成了什么样
 * (版本 · 下载, 照弹窗里定的). 按确定换到那一部, 长按开它的简介 ([TvWorkIntroDialog], 同订阅弹窗里长按同系列的那个, 只有「查看详情」,
 * 翻页圆点是列表的几部), 返回回到列表; 列表那一页上返回回到这一部.
 */

/**
 * 作品列表里长按开的简介要的 (由逐部查看弹窗的宿主画, 见 [TvSubscribeReviewDialog] 的 workIntro): 看的是 [entry]; 第几部 / 共几部与
 * 上下键换成列表里相邻的那一部 (首尾循环, 按住接着换、到头停住) 在 [pager] 里; 按返回 [onDismiss] 回到列表.
 */
@Stable
internal class TvSubscribeReviewIntro(
    val entry: TvSeriesEntry,
    val pager: TvWorkIntroPager?,
    val onDismiss: () -> Unit,
)

/**
 * 主界面订阅流程 [flow] 接的作品简介 ([TvWorkIntroDialog]): 剧情简介与评分照订阅弹窗那一份取 ([TvSubscribeFlow.fetchIntroContent]),
 * 「查看详情」进那一部的详情页 ([TvSubscribeFlow.openWorkDetails]: 订阅流程这一层的弹窗先收起来, 退回来照原样回来).
 */
@Composable
internal fun TvSubscribeReviewWorkIntro(flow: TvSubscribeFlow, intro: TvSubscribeReviewIntro) {
    val subjectId = intro.entry.subjectId
    LaunchedEffect(subjectId) { flow.fetchIntroContent(subjectId) }
    TvWorkIntroDialog(
        intro.entry,
        pager = intro.pager,
        content = flow.introContents[subjectId],
        focusDetails = true,
        onDetails = { flow.openWorkDetails(subjectId) },
        pick = null,
        onDismiss = intro.onDismiss,
    )
}

/** 一部作品的 [TvSeriesEntry] (作品列表里开简介用), 照本地的条目 [info]: 类型、播到哪照它推算 ([today] 是哪一天) */
internal fun tvSeriesEntryOf(info: SubjectInfo, today: LocalDate): TvSeriesEntry = TvSeriesEntry(
    info.subjectId, info.displayName, info.workFormat, info.estimateAiring(today), info.airDate,
    info.totalEpisodes.takeIf { it > 0 }, info.name, info.imageLarge,
)

/**
 * 作品列表 (见文件头), 状态在 [state]: 三列跳转格 ([TvNativeListItem.Cell], 勾选网格的按键 [TvNativeListNav.PICK]) 列
 * [TvSubscribeReviewQueue.present] (照打开时的先后), 看着的那一部铺浅主色、焦点落在它上面; 还没读好的一部写在读. 标题行右边写已保存几部;
 * 底下一行写焦点那一部 (焦点不在格子上时是看着的那一部) 订成了什么样 ([tvSubscribeReviewLineOf]); 定高 ([TvNativeListPanelContent.fullHeight]). 按确定 [TvSubscribeReviewState.jump],
 * 长按开它的简介 ([TvSubscribeReviewState.intro], 条目读出来了才开); 返回回到逐部查看的那一部.
 */
@Composable
internal fun TvSubscribeReviewListBody(state: TvSubscribeReviewState) {
    val reading = stringResource(Lang.tv_subscribe_review_dialog_reading)
    val savedTag = stringResource(Lang.tv_subscribe_review_dialog_saved)
    val downloadedTag = tvCountText(Res.plurals.tv_subscribe_review_has_downloads_count, "%1\$d")
    val queue = state.queue
    val works = queue.present
    var focused by remember(state) { mutableStateOf<Int?>(null) }
    val items = works.map { subjectId ->
        TvNativeListItem.Cell(
            key = tvSubscribeReviewListKey(subjectId),
            label = state.details[subjectId]?.title?.ifBlank { null } ?: reading,
            tag = state.withDownloads(subjectId, if (subjectId in queue.saved) savedTag else "", downloadedTag),
            highlighted = subjectId == queue.current,
            longClickable = true,
        )
    }
    val lineOf = focused?.takeIf { it in works } ?: queue.current
    val summary = state.details[lineOf]?.let { details -> "${details.title} · ${tvSubscribeReviewLineOf(state.edits[lineOf], details)}" }
    val savedCount = stringResource(Lang.tv_subscribe_review_list_count, works.count { it in queue.saved }, works.size)
    val content = TvNativeListPanelContent(
        header = TvNativeDialogHeader(
            stringResource(Lang.tv_subscribe_review_list_title),
            stringResource(if (LocalTvTouchInputEnabled.current) Lang.tv_subscribe_review_list_hint_touch else Lang.tv_subscribe_review_list_hint),
            trailing = listOf(TvNativeNote(TV_SUBSCRIBE_REVIEW_LIST_COUNT, savedCount)),
        ),
        items = items,
        landing = TvNativeLanding(target = tvSubscribeReviewListKey(state.listLanding ?: queue.current), token = state.listToken),
        nav = TvNativeListNav.PICK,
        columns = TV_SUBSCRIBE_REVIEW_LIST_COLUMNS,
        look = TvNativeCheckItemLook.DENSE,
        // 几部都一样高 (照部数多时能长到的最高), 部数少时下面留空
        fullHeight = true,
        summary = summary,
    )
    val listener = remember(state) {
        object : TvNativeDialogListener {
            override fun onClick(id: String) {
                subjectOf(id)?.let(state::jump)
            }

            override fun onLongClick(id: String) {
                subjectOf(id)?.let(state::openIntro)
            }

            override fun onFocused(id: String?) {
                focused = id?.let(::subjectOf)
            }
        }
    }
    TvNativeListPanel(content, listener)
}

/** 作品列表里一部开的简介 ([TvSubscribeReviewState.intro]) 要的: 条目读出来了才有; 翻页圆点是列表的几部 (换到还没读出条目的那部不动) */
@Composable
internal fun rememberTvSubscribeReviewIntro(state: TvSubscribeReviewState, subjectId: Int): TvSubscribeReviewIntro? {
    val today = remember { Clock.System.todayIn(TimeZone.currentSystemDefault()) }
    val info = state.details[subjectId]?.info?.subjectInfo ?: return null
    val works = state.queue.present
    val index = works.indexOf(subjectId)
    return TvSubscribeReviewIntro(
        tvSeriesEntryOf(info, today),
        pager = index.takeIf { works.size > 1 && it >= 0 }?.let {
            TvWorkIntroPager(
                works.size, index,
                onStep = { by, held ->
                    tvCarouselTarget(index, works.size, by, held)?.let(works::get)?.takeIf { state.details[it]?.info != null }?.let(state::openIntro)
                },
            )
        },
        onDismiss = state::closeIntro,
    )
}

/**
 * 一部在逐部查看里此刻订成了什么样 (作品列表里那一行): 用的那一路 ([tvSubscribeReviewRouteText]) · 下不下 (「不下载」「自动下载」, 没勾全已播出的写
 * 「自动下载 · 跳过 2 集」).
 */
@Composable
internal fun tvSubscribeReviewLineOf(edit: TvSubscribeReviewEdit?, details: TvSubscribeReviewDetails): String {
    val route = tvSubscribeReviewRouteText(tvSubscribeReviewRouteOf(tvSubscribeReviewVersionChoiceOf(edit, details), details.versions), details.titles)
    val download = tvSubscribeReviewDownloadOf(edit, details)
    val skipped = details.options.skippedCount(download)
    val text = when {
        !download.on -> stringResource(Lang.tv_subscribe_download_off)
        skipped > 0 -> stringResource(Lang.tv_subscribe_review_line_skipped, skipped)
        else -> stringResource(Lang.tv_subscribe_download_on)
    }
    return "$route · $text"
}

/**
 * 用的那一路怎么写 (逐部查看「版本」一行下面那一行、作品列表、下载管理标题那一颗): 「自动 · BT · ANi 1080P」「指定 · …」(本机有没有下好的不写);
 * 类别的位置写「已下载」(「自动 · 已下载 · girigiri愛動漫 · 简中」); 自动而没有能用的写原因 (见 [tvSubscribeVersionMissText])
 */
@Composable
internal fun tvSubscribeReviewRouteText(route: TvSubscribeReviewRoute, titles: List<String>): String {
    val texts = rememberTvSubscribeTexts()
    return when (route) {
        is TvSubscribeReviewRoute.Using -> listOf(
            stringResource(if (route.pinned) Lang.tv_subscribe_version_pinned else Lang.tv_subscribe_version_auto),
            tvSubscribeReviewVersionName(route.version.kind, route.version.label, titles, texts::kind),
        ).joinToString(" · ")

        // 还没首播的: 找到后自动选择; 查完了也没有的写原因
        is TvSubscribeReviewRoute.Missing ->
            if (route.miss == null || route.miss.waiting && route.miss.reason == MissReason.NO_MATCH) stringResource(Lang.tv_subscribe_no_version_auto) else tvSubscribeVersionMissText(route.miss)
    }
}

/**
 * 逐部查看「版本」那一颗写的 (按下开版本列表): 同 [tvSubscribeReviewRouteText], 查完了没有符合偏好的 ([tvSubscribeReviewMissIsShort]) 只写
 * 「暂无符合偏好的版本」—— 找到几个、各个哪一项不符合在版本列表里各个版本旁边写着.
 */
@Composable
internal fun tvSubscribeReviewRouteChipText(route: TvSubscribeReviewRoute, titles: List<String>): String =
    if (route is TvSubscribeReviewRoute.Missing && tvSubscribeReviewMissIsShort(route.miss)) {
        stringResource(Lang.tv_subscribe_version_miss)
    } else {
        tvSubscribeReviewRouteText(route, titles)
    }

/**
 * 自动而定不下的 [miss] 在「版本」那一颗上简写: 照版本偏好查完了、没有符合的 (不在等首播). 还没首播的「尚未选择版本 · 找到后自动选择」、
 * 暂时查不了的「暂时无法查找版本 · 为什么」(版本列表里看不到为什么) 照写全.
 */
internal fun tvSubscribeReviewMissIsShort(miss: VersionMiss?): Boolean = miss != null && miss.reason == MissReason.NO_MATCH && !miss.waiting

/** 作品列表里一部那一行的 id */
private fun tvSubscribeReviewListKey(subjectId: Int): String = "$TV_SUBSCRIBE_REVIEW_LIST_PREFIX$subjectId"

/** 作品列表里一行的 id 是哪一部; 不是作品那一行为 null */
private fun subjectOf(id: String): Int? = id.removePrefix(TV_SUBSCRIBE_REVIEW_LIST_PREFIX).takeIf { it != id }?.toIntOrNull()

private const val TV_SUBSCRIBE_REVIEW_LIST_PREFIX = "review-list-"

/** 标题行右边「已保存 N / M 部」的 id */
private const val TV_SUBSCRIBE_REVIEW_LIST_COUNT = "review-list-count"

/** 作品列表几列 (同导入收藏) */
private const val TV_SUBSCRIBE_REVIEW_LIST_COLUMNS = 3
