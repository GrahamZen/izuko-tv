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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.subscription.NewWorksWatch
import me.him188.ani.app.domain.subscription.SeriesWorkKind
import me.him188.ani.app.domain.subscription.SeriesWorks
import me.him188.ani.app.domain.subscription.schedule.SubjectStatus
import me.him188.ani.app.ui.foundation.dialogs.AniDialogSwitch
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeButtonSpec
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCheck
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeConfirmPanel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeConfirmPanelContent
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeLanding
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_subscribe_list_unsubscribe_body
import me.him188.ani.app.ui.lang.touch_subscribe_unsubscribe_tv
import me.him188.ani.app.ui.lang.touch_subscribe_unsubscribe_tv_some
import me.him188.ani.app.ui.lang.tv_subscribe_cancel
import me.him188.ani.app.ui.lang.tv_subscribe_reading
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_failed
import me.him188.ani.app.ui.lang.tv_subscribe_toast_delete_failed
import me.him188.ani.app.ui.lang.tv_subscribe_toast_unsubscribed_deleted
import me.him188.ani.app.ui.lang.tv_subscribe_toast_unsubscribed_many
import me.him188.ani.app.ui.lang.tv_subscribe_toast_unsubscribed_many_deleted
import me.him188.ani.app.ui.lang.tv_subscribe_toast_unsubscribed_new_works_off
import me.him188.ani.app.ui.lang.tv_subscribe_toast_unsubscribed_plain
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_all_users
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_delete_check
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_delete_check_unsized
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_new_works_check
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_note_delete
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_note_keep
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_plain
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_series_check
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_series_new_works_check
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_stops
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_title
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_title_many
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_work
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_works_separator
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_works_more
import me.him188.ani.app.ui.subscription.touch.rememberSubscriptionsDownloadingOnTv
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import me.him188.ani.app.ui.lang.Res
import org.jetbrains.compose.resources.pluralStringResource
import me.him188.ani.app.ui.foundation.getPluralStringOffMain

/*
 * 取消订阅的确认 (产品设计「取消订阅」): 「取消订阅「名字」？」(订阅弹窗里一次去掉几部的勾、平板「全部订阅」里多选时「取消订阅这 N 部作品？」, 下面先写是哪几部,
 * 见 [tvUnsubscribeNamed]),
 * 下面写没下完的几集停下并删除, 这台设备上有几个用户档时多一句, 平板连过的电视上开着自动下载时写明电视会怎样; 再是两个勾选, 一打开都不勾:
 * - 同系列: 同系列里别的订阅着的作品一起取消、这个系列的新作通知一起关 (两样都没有时不出, [TvUnsubscribeSeries]; 平板选着「播出提醒」时
 *   只管同系列的作品, 新作通知在这个系列一部不剩时自己关);
 * - 删除下载: 要取消的几部本机下好的都删 (没有下好的不出); 想一集集挑的在订阅详情的「下载管理」里删.
 * 下面一句写下好的留着还是删了无法恢复; 底下一排靠右「取消」「取消订阅」. 按下去办什么由 [tvUnsubscribePlanOf] 算.
 */

/**
 * 一部作品本机下好的: 集 → 下好的那几份 [copies] (各自的完整身份; 一集有几份都算: 删的时候都删, 交给命令的就是这几份), 一共多大 [bytes]
 * (几份加起来; 有一份不知道多大为 null)
 */
@Immutable
internal data class TvUnsubscribeDownloaded(val copies: Map<Int, Set<MediaCacheKey>> = emptyMap(), val bytes: Long? = 0)

/** 这部作品本机的下载 [downloads] 里下好的, 照集分 */
internal fun tvUnsubscribeDownloadedOf(downloads: List<TvSubscribeDownload>): TvUnsubscribeDownloaded {
    val done = downloads.filter { it.completed && it.key != null }
    return TvUnsubscribeDownloaded(
        done.groupBy({ it.episodeId }, { it.key!! }).mapValues { (_, keys) -> keys.toSet() },
        if (done.any { it.totalBytes == null }) null else done.sumOf { it.totalBytes ?: 0 },
    )
}

/**
 * 取消订阅时「同系列」那个勾选管的: 同系列里别的订阅着的作品 [others], 这个系列开着的新作通知 [newWorks] (认系列的那一部; 没开为 null).
 * 两样都没有时不出这个勾选 ([offered]).
 */
@Immutable
internal data class TvUnsubscribeSeries(val others: List<Int> = emptyList(), val newWorks: Int? = null) {
    val offered: Boolean get() = others.isNotEmpty() || newWorks != null
}

/**
 * [subjectId] 的「同系列」那个勾选管的: 同系列作品 [series] (还没读到为 null; 同订阅弹窗的同系列那一排, 相同世界观的不算) 里此刻订阅着 ([subscribed]) 的,
 * 与这个系列开着的新作通知 (见 [tvNewWorksOfSeries]).
 */
internal fun tvUnsubscribeSeriesOf(subjectId: Int, series: SeriesWorks?, subscribed: Set<Int>, watches: List<NewWorksWatch>?): TvUnsubscribeSeries {
    val others = series?.works.orEmpty()
        .filter { it.kind != SeriesWorkKind.SAME_SETTING && it.node.id != subjectId && it.node.id in subscribed }
        .map { it.node.id }
        .distinct()
    return TvUnsubscribeSeries(others, tvNewWorksOfSeries(subjectId, series, watches)?.seriesId)
}

/** 确认上勾了的: 同系列一起 [series], 删除下载 [delete] */
@Immutable
internal data class TvUnsubscribeChoice(val series: Boolean = false, val delete: Boolean = false)

/**
 * 按「取消订阅」会怎样: 取消哪几部 [subjects] (这一部在前), 关掉哪个系列的新作通知 [turnOffNewWorks] (null = 不关); 要取消的几部本机下好的、订阅能删的 [deletable]
 * (作品 → 集 → 下好的那几份; 「删除下载」那个勾选写的就是它们, 空的时候不出), 一共 [deletableBytes]; 勾了删除 [delete] 时按下去只删这几份 ([deleting]:
 * 确认之后才下好的不删). 能删几集 [deletableCount] 按集数 (一集有几份算一集), 大小 [deletableBytes] 是这几份加起来.
 */
@Immutable
internal data class TvUnsubscribePlan(
    val subjects: List<Int>,
    val turnOffNewWorks: Int? = null,
    val deletable: Map<Int, Map<Int, Set<MediaCacheKey>>> = emptyMap(),
    val deletableBytes: Long? = 0,
    val delete: Boolean = false,
) {
    /** 「删除下载」能删几集 */
    val deletableCount: Int get() = deletable.values.sumOf { it.size }

    /** 按下去一起删的 (作品 → 集 → 那几份; 没勾删除为空) */
    val deleting: Map<Int, Map<Int, Set<MediaCacheKey>>> get() = if (delete) deletable else emptyMap()

    companion object {
        /** 只取消 [subjectId], 保留下载 (取消订阅的确认关着时) */
        fun only(subjectId: Int): TvUnsubscribePlan = TvUnsubscribePlan(listOf(subjectId))
    }
}

/**
 * 确认上勾了 [choice] 时按「取消订阅」会怎样: 取消 [subjectId] (订阅弹窗里去掉勾的是那几部 [batch]); 勾了同系列 (有得勾时, [TvUnsubscribeSeries.offered])
 * 连同系列里订阅着的几部一起取消、关这个系列的新作通知;
 * 要删的是要取消的几部本机下好的 ([downloaded]: 作品 → 下好的; 没读到的当没有), 一部都没有时删除不算勾着.
 */
internal fun tvUnsubscribePlanOf(
    subjectId: Int,
    series: TvUnsubscribeSeries,
    downloaded: Map<Int, TvUnsubscribeDownloaded>,
    choice: TvUnsubscribeChoice,
    batch: List<Int> = emptyList(),
): TvUnsubscribePlan {
    val withSeries = choice.series && series.offered
    val base = batch.ifEmpty { listOf(subjectId) }
    val subjects = base + if (withSeries) series.others.filter { it !in base } else emptyList()
    val deletable = subjects.mapNotNull { id -> downloaded[id]?.takeIf { it.copies.isNotEmpty() }?.let { id to it } }
    return TvUnsubscribePlan(
        subjects = subjects,
        turnOffNewWorks = series.newWorks.takeIf { withSeries },
        deletable = deletable.associate { (id, d) -> id to d.copies },
        deletableBytes = if (deletable.any { (_, d) -> d.bytes == null }) null else deletable.sumOf { (_, d) -> d.bytes ?: 0 },
        delete = choice.delete && deletable.isNotEmpty(),
    )
}

/** 取消订阅时会停下并删掉的没下完的集: 这一部订阅下的、调度记着在下的 ([state] 里订阅下的那份没下完的集; 用户要停、要删的, 播放器与下载页里开的缓存不算) */
internal fun tvUnsubscribeStoppingOf(state: SubjectStatus?): Int =
    state?.episodes.orEmpty().count { episode -> episode.download?.finished == false }

/** 确认上的一句: 文案 [resource] 与它的参数 [args] */
@Immutable
internal data class TvUnsubscribeLine(val resource: StringResource, val args: List<Int> = emptyList())

/**
 * 确认上说明的几句: 要取消的几部有没下完的 ([stopping] 集) 写「未完成的 M 集将停止下载并删除」, 没有时写取消后会怎样 (只提醒的
 * [remindersOnly], 即平板选着「播出提醒」: 同 iPad 写不再提醒新集播出); 下好的删不删由勾选与下面那一句说.
 * 这台设备上有几个用户档 ([severalProfiles]) 时多一句「取消订阅会影响此设备上的所有用户」(订阅整台一份).
 * 平板连过的电视上, 要取消的 [works] 部里有 [onTv] 部开着自动下载时再多一句电视会怎样 (取消会同步过去, 见 TouchSubscriptionTvCancel).
 */
internal fun tvUnsubscribeMessages(
    stopping: Int,
    severalProfiles: Boolean,
    onTv: Int = 0,
    works: Int = 1,
    remindersOnly: Boolean = false,
): List<TvUnsubscribeLine> =
    buildList {
        add(
            when {
                stopping > 0 -> TvUnsubscribeLine(Lang.tv_subscribe_unsubscribe_stops, listOf(stopping))
                remindersOnly -> TvUnsubscribeLine(Lang.touch_subscribe_list_unsubscribe_body)
                else -> TvUnsubscribeLine(Lang.tv_subscribe_unsubscribe_plain)
            },
        )
        if (severalProfiles) add(TvUnsubscribeLine(Lang.tv_subscribe_unsubscribe_all_users))
        if (onTv > 0) add(if (works == 1) TvUnsubscribeLine(Lang.touch_subscribe_unsubscribe_tv) else TvUnsubscribeLine(Lang.touch_subscribe_unsubscribe_tv_some, listOf(onTv)))
    }

/** 一次取消 [titles] 这几部时确认上列名字的 (先后照给的) 与没列的有几部: 平板「全部订阅」能一次选上几百部, 全列出来会把下面的按钮挤出屏幕 */
internal fun tvUnsubscribeNamed(titles: List<String>): Pair<List<String>, Int> =
    titles.take(TV_UNSUBSCRIBE_NAMES).let { it to titles.size - it.size }

/** 一次取消几部时确认上至多列几部的名字 */
internal const val TV_UNSUBSCRIBE_NAMES = 10

@Composable
private fun tvUnsubscribeLineText(line: TvUnsubscribeLine): String =
    if (line.args.isEmpty()) stringResource(line.resource) else stringResource(line.resource, *line.args.toTypedArray())

/**
 * 取消订阅办完的提示: 取消了几部 [works] (一部只写已取消订阅; 一部都没取消成说暂时无法保存), 删了几集 [deleted] (null = 没删; 交给下载那边删,
 * 办不成它自己再办), 关了新作通知 [newWorksOff] (接在后面).
 */
internal suspend fun tvUnsubscribeToast(works: Int, deleted: Int?, newWorksOff: Boolean, notDeleted: Int = 0): String {
    if (works == 0) return getStringOffMain(Lang.tv_subscribe_review_toast_failed)
    val base = when {
        works <= 1 && deleted == null -> getStringOffMain(Lang.tv_subscribe_toast_unsubscribed_plain)
        works <= 1 -> getPluralStringOffMain(Res.plurals.tv_subscribe_toast_unsubscribed_deleted, deleted!!, deleted)
        deleted == null -> getStringOffMain(Lang.tv_subscribe_toast_unsubscribed_many, works)
        else -> getPluralStringOffMain(Res.plurals.tv_subscribe_toast_unsubscribed_many_deleted, deleted, works, deleted)
    }
    val text = if (newWorksOff) getStringOffMain(Lang.tv_subscribe_toast_unsubscribed_new_works_off, base) else base
    return if (notDeleted > 0) tvJoinedToast(text, tvDeleteFailedText(notDeleted)) else text
}

/** 勾了删除的 [deleting] (作品 → 集 → 那几份) 里取消成了的那几部 [removed] 删得怎样 (见 [tvUnsubscribeDeletedOf]) */
@Immutable
internal data class TvUnsubscribeDeleted(val deleted: Int, val notDeleted: Int)

/**
 * 取消成了的那几部 [removed] 勾了删除的 [deleting] 删得怎样: 删成了几集 (这一集的几份都删成了才算)、没删成几集 (有一份在 [notDeleted] 里, 删除是当场的,
 * 没删成的照缓存页那样当场说)
 */
internal fun tvUnsubscribeDeletedOf(deleting: Map<Int, Map<Int, Set<MediaCacheKey>>>, removed: Collection<Int>, notDeleted: Set<MediaCacheKey>): TvUnsubscribeDeleted {
    val episodes = removed.flatMap { deleting[it].orEmpty().values }
    val failed = episodes.count { copies -> copies.any { it in notDeleted } }
    return TvUnsubscribeDeleted(episodes.size - failed, failed)
}

/** 没删成 [count] 集时提示里接的那一句 (取消订阅、订阅详情与下载管理里的删除都用它) */
internal suspend fun tvDeleteFailedText(count: Int): String = getPluralStringOffMain(Res.plurals.tv_subscribe_toast_delete_failed, count, count)

/** 这几部 [subjectIds] 本机下好的 (作品 → 下好的, 见 [tvUnsubscribeDownloadedIn]); 有一部还没读出来时为 null */
private fun tvUnsubscribeDownloadedFlow(model: TvSubscribeModel, subjectIds: List<Int>): Flow<Map<Int, TvUnsubscribeDownloaded>?> =
    combine(subjectIds.map { model.steadyDownloadsOf(it) }) { lists -> tvUnsubscribeDownloadedIn(subjectIds, lists.toList()) }

/** [tvUnsubscribeDownloadedFlow] 此刻的值, 当场答 (订着的番的下载一直收着, 一般都已经读出来了: 确认框一打开就画) */
private fun tvUnsubscribeDownloadedNow(model: TvSubscribeModel, subjectIds: List<Int>): Map<Int, TvUnsubscribeDownloaded>? =
    tvUnsubscribeDownloadedIn(subjectIds, subjectIds.map { model.steadyDownloadsOf(it).value })

/** 这几部 [subjectIds] 各自本机的下载 [lists] (同一个先后) 里下好的 (作品 → 下好的); 有一部还没读出来 (null) 时为 null */
internal fun tvUnsubscribeDownloadedIn(subjectIds: List<Int>, lists: List<List<TvSubscribeDownload>?>): Map<Int, TvUnsubscribeDownloaded>? =
    if (lists.any { it == null }) null
    else subjectIds.zip(lists).associate { (id, list) -> id to tvUnsubscribeDownloadedOf(list.orEmpty()) }

/**
 * 取消订阅的确认 (设置「操作前确认 · 取消订阅」开着时, 见 [TvSubscribeFlow.unsubscribe]; 确认弹窗里按「取消订阅」不论这一项都开它, 关掉交给 [onDismiss]): 外框是面板弹窗 (窄的那档宽), 内容是原生的确认框
 * ([TvNativeConfirmPanel]; 这里取字、拼好数据交过去, 按了哪一颗由 id 认回来), 同下载管理里删除的确认一个样子: 标题「取消订阅「名字」？」靠左,
 * 下面几句 ([tvUnsubscribeMessages]); 两个勾选 (见文件头; 一打开都不勾, 按一下换勾、焦点不动) 与下面一句; 底下一排靠右「取消」「取消订阅」
 * (字不换; 勾了删除时用错误色, 删不删由勾选与下面那一句说). 一打开焦点在「取消订阅」上 (打开就是为了取消订阅;
 * 删不回来的删除是勾选, 默认不勾), 左右在两颗之间走, 按上到勾选, 最后一个勾选按下回「取消订阅」; 按返回同「取消」. 触屏上点了就做.
 * 同系列作品打开前读过 (至多等一秒, 见 [TvSubscribeFlow.unsubscribe]), 之后读出来的照读到的补上. 本机的下载读得慢时先出转圈的窗口
 * ([TvSubscribeWaitingDialog], 标题同在左上; 见 [rememberTvSubscribeSlowReading]), 读出来换成确认 (换的时候经 [AniDialogSwitch] 不播动画、不空一下):
 * 勾选与那几句一出来就在, 不晚一下才冒出来.
 */
@Composable
internal fun TvUnsubscribeConfirmDialog(flow: TvSubscribeFlow, request: TvUnsubscribeRequest, onDismiss: () -> Unit = { flow.unsubscribing = null }) {
    val model = flow.model
    val batch = request.batch
    val title = if (batch.size > 1) stringResource(Lang.tv_subscribe_unsubscribe_title_many, batch.size) else stringResource(Lang.tv_subscribe_unsubscribe_title, request.title)
    val seriesWorks = rememberTvSeriesWorks(request.subjectId, model)
    val watches by model.newWorks.collectAsState()
    val subscriptions by model.subscriptions.collectAsState()
    // 订阅弹窗里去掉勾的: 同系列已在弹窗里选过, 不出「同系列」那个勾选
    val series = if (batch.isNotEmpty()) TvUnsubscribeSeries() else tvUnsubscribeSeriesOf(
        request.subjectId, seriesWorks, subscriptions?.keys.orEmpty(), watches.takeUnless { request.followsSeries },
    )
    val ids = batch.ifEmpty { listOf(request.subjectId) + series.others }
    // 一打开照手上此刻的画; 同系列那几部读出来了 (ids 变了) 照新的那几部收, 新的第一份到之前留着上一份
    val downloaded by remember(ids) { tvUnsubscribeDownloadedFlow(model, ids) }.collectAsState(remember { tvUnsubscribeDownloadedNow(model, ids) })
    // 平板连过的电视上开着自动下载的 (电视上没有连过别的电视, 一直是空的)
    val downloadingOnTv = rememberSubscriptionsDownloadingOnTv()
    var choice by remember(request.subjectId) { mutableStateOf(TvUnsubscribeChoice()) }
    val read = downloaded
    val ready = read != null && downloadingOnTv != null
    // 读得慢才出转圈的窗口; 没到时不开窗口, 换走的 (订阅弹窗) 留着直到确认画出来
    val slow = rememberTvSubscribeSlowReading(!ready)
    val window = when {
        ready -> TvUnsubscribeWindow.CONFIRM
        slow -> TvUnsubscribeWindow.READING
        else -> null
    }
    AniDialogSwitch(window) { shown ->
        when (shown) {
            TvUnsubscribeWindow.READING ->
                TvSubscribeWaitingDialog(title, stringResource(Lang.tv_subscribe_reading), TV_SUBSCRIBE_DIALOG_NARROW, onDismiss = onDismiss)

            TvUnsubscribeWindow.CONFIRM -> if (read != null && downloadingOnTv != null) {
                TvUnsubscribeConfirmWindow(flow, request, title, tvUnsubscribePlanOf(request.subjectId, series, read, choice, batch), series, choice, downloadingOnTv, onDismiss) { choice = it }
            }
        }
    }
}

/** 取消订阅那两个窗口 (见 [TvUnsubscribeConfirmDialog]): 读本机下载读得慢时的转圈、确认 */
private enum class TvUnsubscribeWindow { READING, CONFIRM }

/** 取消订阅的确认那一个窗口 (见 [TvUnsubscribeConfirmDialog]): 按下去会怎样 [plan], 同系列那个勾选管的 [series], 勾了的 [choice] (换勾交给 [onChoice]), 电视上开着自动下载的 [downloadingOnTv] */
@Composable
private fun TvUnsubscribeConfirmWindow(
    flow: TvSubscribeFlow,
    request: TvUnsubscribeRequest,
    title: String,
    plan: TvUnsubscribePlan,
    series: TvUnsubscribeSeries,
    choice: TvUnsubscribeChoice,
    downloadingOnTv: Set<Int>,
    onDismiss: () -> Unit,
    onChoice: (TvUnsubscribeChoice) -> Unit,
) {
    val model = flow.model
    val toaster = LocalToaster.current
    val status by model.status.collectAsState()
    // 订阅整台一份: 有几个用户档时说一句会影响所有用户
    val severalProfiles = remember { model.severalProfiles() }
    val stopping = plan.subjects.sumOf { id -> tvUnsubscribeStoppingOf(status?.subjects?.get(id)) }
    // 一次取消几部: 先写是哪几部
    val work = stringResource(Lang.tv_subscribe_unsubscribe_work, "%1\$s")
    val separator = stringResource(Lang.tv_subscribe_unsubscribe_works_separator)
    val works = request.titles.takeIf { request.batch.size > 1 }?.let { titles ->
        val (named, more) = tvUnsubscribeNamed(titles)
        val names = named.joinToString(separator) { tvFill(work, it) }
        if (more > 0) stringResource(Lang.tv_subscribe_unsubscribe_works_more, names, more) else names
    }
    val messages = listOfNotNull(works) + tvUnsubscribeMessages(
        stopping, severalProfiles,
        onTv = plan.subjects.count { it in downloadingOnTv },
        works = plan.subjects.size,
        remindersOnly = request.followsSeries,
    ).map { tvUnsubscribeLineText(it) }
    val seriesLabel = when {
        series.others.isNotEmpty() && series.newWorks != null -> stringResource(Lang.tv_subscribe_unsubscribe_series_new_works_check, series.others.size)
        series.others.isNotEmpty() -> stringResource(Lang.tv_subscribe_unsubscribe_series_check, series.others.size)
        else -> stringResource(Lang.tv_subscribe_unsubscribe_new_works_check)
    }
    val checks = buildList {
        if (series.offered) add(TvNativeCheck(TV_UNSUBSCRIBE_SERIES, seriesLabel, checked = choice.series))
        if (plan.deletableCount > 0) {
            // 有一份不知道多大 (在没接上的盘上) 时不写大小
            val label = plan.deletableBytes?.let { bytes -> pluralStringResource(Res.plurals.tv_subscribe_unsubscribe_delete_check, plan.deletableCount, plan.deletableCount, bytes.bytes.toString()) }
                ?: pluralStringResource(Res.plurals.tv_subscribe_unsubscribe_delete_check_unsized, plan.deletableCount, plan.deletableCount)
            add(TvNativeCheck(TV_UNSUBSCRIBE_DELETE, label, checked = plan.delete))
        }
    }
    val note = when {
        // 没有下好的: 不出勾选, 不写
        plan.deletableCount == 0 -> ""
        plan.delete -> stringResource(Lang.tv_subscribe_unsubscribe_note_delete)
        else -> stringResource(Lang.tv_subscribe_unsubscribe_note_keep)
    }
    val unsubscribeLabel = stringResource(Lang.tv_subscribe_unsubscribe)
    val content = TvNativeConfirmPanelContent(
        header = TvNativeDialogHeader(title),
        lines = messages,
        checks = checks,
        note = note,
        buttons = listOf(
            TvNativeButtonSpec(TV_UNSUBSCRIBE_CANCEL, stringResource(Lang.tv_subscribe_cancel)),
            TvNativeButtonSpec(
                TV_UNSUBSCRIBE_CONFIRM,
                unsubscribeLabel,
                // 取消订阅是用户自己选的, 不标错误色; 勾了删除 (删不回来) 才标. 字不跟着勾选换: 按钮宽不变
                danger = plan.delete,
            ),
        ),
        // 只落一次: 换勾时焦点留在那个勾选上
        landing = TvNativeLanding(TV_UNSUBSCRIBE_CONFIRM, token = Unit),
    )
    val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            when (id) {
                TV_UNSUBSCRIBE_SERIES -> onChoice(choice.copy(series = !choice.series))
                TV_UNSUBSCRIBE_DELETE -> onChoice(choice.copy(delete = !plan.delete))
                TV_UNSUBSCRIBE_CONFIRM -> request.onConfirm?.invoke(plan) ?: flow.unsubscribeNow(request.subjectId, toaster, request.before, request.after, plan)
                TV_UNSUBSCRIBE_CANCEL -> onDismiss()
            }
        }
    }
    AniCenteredPanelDialog(
        onDismissRequest = onDismiss,
        // 标题行在原生内容里
        title = null,
        heightFraction = null,
        maxWidth = TV_SUBSCRIBE_DIALOG_NARROW,
        // 盖在别的面板上时照自己的大小 (规矩见 AniPanelStack.kt)
        confirm = true,
    ) {
        TvNativeConfirmPanel(content, listener)
    }
}

/** 取消订阅确认里两个勾选与两颗按钮的 id */
internal const val TV_UNSUBSCRIBE_SERIES = "unsubscribe-series"
internal const val TV_UNSUBSCRIBE_DELETE = "unsubscribe-delete"
internal const val TV_UNSUBSCRIBE_CONFIRM = "unsubscribe-confirm"
private const val TV_UNSUBSCRIBE_CANCEL = "unsubscribe-cancel"
