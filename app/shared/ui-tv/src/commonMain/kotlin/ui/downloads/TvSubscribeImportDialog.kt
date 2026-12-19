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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import me.him188.ani.app.domain.subscription.CollectedSubject
import me.him188.ani.app.domain.subscription.CollectionImportResult
import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.IMPORT_TYPE_ORDER
import me.him188.ani.app.domain.subscription.SequelCandidate
import me.him188.ani.app.domain.subscription.SeriesWorkFormat
import me.him188.ani.app.domain.subscription.SubscribeDefaults
import me.him188.ani.app.ui.foundation.dialogs.AniDialogSwitch
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.subject_collection_doing
import me.him188.ani.app.ui.lang.subject_collection_done
import me.him188.ani.app.ui.lang.subject_collection_dropped
import me.him188.ani.app.ui.lang.subject_collection_on_hold
import me.him188.ani.app.ui.lang.subject_collection_wish
import me.him188.ani.app.ui.lang.tv_subscribe_import_confirm
import me.him188.ani.app.ui.lang.tv_subscribe_import_description
import me.him188.ani.app.ui.lang.tv_subscribe_import_empty
import me.him188.ani.app.ui.lang.tv_subscribe_import_footer
import me.him188.ani.app.ui.lang.tv_subscribe_import_footer_follow
import me.him188.ani.app.ui.lang.tv_subscribe_import_footer_none
import me.him188.ani.app.ui.lang.tv_subscribe_import_footer_start
import me.him188.ani.app.ui.lang.tv_subscribe_import_sequel_detail
import me.him188.ani.app.ui.lang.tv_subscribe_import_syncing
import me.him188.ani.app.ui.lang.tv_subscribe_import_title
import me.him188.ani.app.ui.lang.tv_subscribe_import_toast
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_check
import me.him188.ani.app.ui.lang.tv_subscribe_sentence_pair
import me.him188.ani.app.ui.lang.tv_subscribe_tab_all
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.tv_subscribe_import_sub_collected
import me.him188.ani.app.ui.lang.tv_subscribe_import_sub_sequels
import me.him188.ani.app.ui.lang.tv_subscribe_import_tab_all
import me.him188.ani.app.ui.lang.tv_subscribe_import_toast_aired
import me.him188.ani.app.ui.lang.tv_subscribe_import_toast_plain
import org.jetbrains.compose.resources.pluralStringResource

/**
 * 导入收藏里勾了哪些: [defaultTypes] 这几种收藏状态的默认勾上 (列表后到的也是, 打开时还在从 Bangumi 取), 用户点过的记在 [picked] / [unpicked].
 */
@Immutable
internal data class TvImportPicks(
    val defaultTypes: Set<UnifiedCollectionType>,
    val picked: Set<Int> = emptySet(),
    val unpicked: Set<Int> = emptySet(),
) {
    fun isPicked(item: CollectedSubject): Boolean =
        item.subjectId in picked || (item.type in defaultTypes && item.subjectId !in unpicked)

    fun toggled(item: CollectedSubject): TvImportPicks = if (isPicked(item)) {
        copy(picked = picked - item.subjectId, unpicked = unpicked + item.subjectId)
    } else {
        copy(picked = picked + item.subjectId, unpicked = unpicked - item.subjectId)
    }

    /** [items] 都勾上 ([pick]) 或都去掉 */
    fun withAll(items: List<CollectedSubject>, pick: Boolean): TvImportPicks =
        items.fold(this) { picks, item -> if (picks.isPicked(item) == pick) picks else picks.toggled(item) }

    fun pickedIn(items: List<CollectedSubject>): Set<Int> = items.filter(::isPicked).mapTo(LinkedHashSet()) { it.subjectId }
}

/**
 * 导入收藏里的一行: 收藏里的一部 ([Collected]) 或「续作」里的一部 ([Sequel]: 收藏里在跟的系列主线上还没收藏、也没订阅的, 见 [SequelCandidate]).
 */
@Immutable
internal sealed interface TvImportRow {
    val subjectId: Int
    val title: String

    data class Collected(val item: CollectedSubject) : TvImportRow {
        override val subjectId: Int get() = item.subjectId
        override val title: String get() = item.title
    }

    data class Sequel(val item: SequelCandidate) : TvImportRow {
        override val subjectId: Int get() = item.subjectId
        override val title: String get() = item.title
    }
}

/**
 * 导入收藏 (引导的「导入收藏」、设置里「导入收藏」、收藏通知的「订阅…」), 用批量勾选弹窗 ([TvSubscribeBatchPickDialog]): 标题与说明 (写明各收藏状态里还能选续作);
 * 标签「全部收藏」与各收藏状态 (在看 / 想看…, 带部数, 有的才列). 收藏状态的标签下面一排第二层分类 ([TvBatchPickTab.subTabs]): 「收藏 N」(这个状态的作品,
 * 进来先选它) 与这个状态的作品的续作按类型分开的「续作 · TV N」「续作 · 剧场版 N」… ([TvSubscribeModel.importableSequels]: 系列主线上还没收藏也没订阅的,
 * 归到它接着的那一部的状态, 见 [SequelCandidate.source]; 有的类型才列); 「全部收藏」只列收藏的作品, 没有第二层. 分隔线下「全选本分类」与这一类勾了几部;
 * 一部一行三列 (聚焦描边, 名字放不下截断, 聚焦的那部名字走马灯; 续作下面一行写系列、类型与首播年份, 见 [tvImportSequelDetail]);
 * 一部上长按开它的简介 ([TvImportIntroDialog]: 上下键在那一格的几部里换, 「选择 / 取消选择」同在网格里按); 分隔线下底部: 左边一句写订上以后怎样 (几部自动下载、都不下载, 见 [tvImportFooterText]),
 * 右边 [confirmLabel], 它左边一个勾选框「有新作时通知我」(一打开不勾; 勾了按确认时为勾着的作品所在的系列开新作通知, 已经开着的、你关过的不动).
 * 网格边上的导航同批量勾选弹窗: 左边、上边出去到「全选本分类」, 右边、下边出去到 [confirmLabel], 回来落刚才那部.
 * 打开时从 Bangumi 取一遍全部收藏 (取的时候说明那行转圈, 取到的接着进列表). [initial] 给了时勾上的就是这些 (引导里改一下、收藏通知里列着的),
 * 否则 [defaultTypes] (提示订阅的收藏状态) 的默认勾上; 续作一部都不预先勾. 少的时候弹窗跟着收.
 * 按 [confirmLabel] 交出勾着的 (收藏与续作)、收藏列表里有的、勾没勾「有新作时通知我」与勾着的各部的名字 ([onConfirm]).
 * 本机的收藏读出来再弹 ([TvSubscribeWaiting]); 还在跟 Bangumi 取时再等一会儿 ([TV_SUBSCRIBE_IMPORT_SYNC_WAIT]: 取到的新收藏会进列表, 弹窗跟着长),
 * 本机一部都没有时等取完.
 */
@Composable
internal fun TvSubscribeImportDialog(
    model: TvSubscribeModel,
    defaults: SubscribeDefaults,
    defaultTypes: Set<UnifiedCollectionType>,
    initial: Set<Int>?,
    confirmLabel: @Composable (count: Int) -> String,
    busy: Boolean = false,
    onConfirm: (picked: Set<Int>, shown: Set<Int>, newWorks: Boolean, names: Map<Int, String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val itemsFlow = remember { model.importableCollections }
    val items by itemsFlow.collectAsState(null)
    val sequelsFlow = remember { model.importableSequels }
    val sequels by sequelsFlow.collectAsState(emptyList())
    var picks by remember { mutableStateOf(if (initial != null) TvImportPicks(emptySet(), picked = initial) else TvImportPicks(defaultTypes)) }
    var sequelPicks by remember { mutableStateOf(emptySet<Int>()) }
    var newWorks by remember { mutableStateOf(false) }
    var syncing by remember { mutableStateOf(true) }
    // 长按开的简介; 换部的范围是那一刻网格列着的那几部
    val introScope = rememberCoroutineScope()
    val intro = remember(model) { TvImportIntroState(model, introScope) }
    val today = remember { Clock.System.todayIn(TimeZone.currentSystemDefault()) }
    LaunchedEffect(Unit) {
        model.syncCollections()
        syncing = false
    }
    val syncWaited by produceState(false) {
        delay(TV_SUBSCRIBE_IMPORT_SYNC_WAIT)
        value = true
    }
    val local = items
    val waiting = local == null || syncing && (!syncWaited || local.isEmpty())
    // 等得久才出转圈的窗口 (见 rememberTvSubscribeSlowReading), 等完换成勾选: 换窗口不播动画、不空一下 (见 AniDialogSwitch)
    val slow = rememberTvSubscribeSlowReading(waiting)
    val window = when {
        !waiting -> TvImportWindow.LIST
        slow -> TvImportWindow.WAITING
        else -> null
    }
    AniDialogSwitch(window) { page ->
        if (page == TvImportWindow.WAITING || local == null) {
            TvSubscribeWaitingDialog(stringResource(Lang.tv_subscribe_import_title), stringResource(Lang.tv_subscribe_import_syncing), TV_SUBSCRIBE_IMPORT_WIDTH, onDismiss)
            return@AniDialogSwitch
        }
        val list = local
        val sequelRows = sequels.map { TvImportRow.Sequel(it) }
        fun isPicked(row: TvImportRow): Boolean = when (row) {
            is TvImportRow.Collected -> picks.isPicked(row.item)
            is TvImportRow.Sequel -> row.subjectId in sequelPicks
        }
        fun toggle(row: TvImportRow) {
            when (row) {
                is TvImportRow.Collected -> picks = picks.toggled(row.item)
                is TvImportRow.Sequel -> sequelPicks = if (row.subjectId in sequelPicks) sequelPicks - row.subjectId else sequelPicks + row.subjectId
            }
        }
        // 勾着的续作只算还列着的 (订上、收藏了的不再列)
        val pickedSequels = sequelRows.filter { it.subjectId in sequelPicks }
        val picked = picks.pickedIn(list) + pickedSequels.map { it.subjectId }
        // 勾着的几部哪些是已完结的 (同订上时的分法): 底下那句写其中几部会开始下载; 读出来之前只写订几部
        val finished by produceState<Set<Int>?>(null, picked) { value = model.finishedAmong(picked) }
        val collected = list.map { TvImportRow.Collected(it) }
        // 标签: 全部收藏 (没有第二层), 再按收藏状态 (有的才列); 收藏状态下面第二层: 收藏的作品, 再是它们的续作按类型分开 (有的才列)
        val formats = tvWorkFormatLabels()
        val collectedLabel = stringResource(Lang.tv_subscribe_import_sub_collected)
        val sequelLabel = stringResource(Lang.tv_subscribe_import_sub_sequels, "%1\$s")
        val tabs = listOf(TvBatchPickTab<TvImportRow>("all", stringResource(Lang.tv_subscribe_import_tab_all), collected)) +
                IMPORT_TYPE_ORDER.mapNotNull { type ->
                    val ofType = collected.filter { it.item.type == type }
                    if (ofType.isEmpty()) return@mapNotNull null
                    val ownSequels = sequelRows.filter { it.item.source == type }
                    val sequelTabs = SeriesWorkFormat.entries.mapNotNull { format ->
                        val ofFormat = ownSequels.filter { it.item.format == format }
                        if (ofFormat.isEmpty()) null else TvBatchPickSubTab<TvImportRow>(format, tvFill(sequelLabel, formats[format] ?: format.name), ofFormat)
                    }
                    TvBatchPickTab(
                        type, stringResource(importTypeLabel(type)), ofType,
                        subTabs = listOf(TvBatchPickSubTab<TvImportRow>(IMPORT_COLLECTED_SUB, collectedLabel, ofType)) + sequelTabs,
                    )
                }
        val sequelDetail = stringResource(Lang.tv_subscribe_import_sequel_detail)

        TvSubscribeBatchPickDialog(
            title = stringResource(Lang.tv_subscribe_import_title),
            description = stringResource(if (syncing) Lang.tv_subscribe_import_syncing else Lang.tv_subscribe_import_description),
            loading = syncing,
            tabs = tabs,
            key = { it.subjectId },
            isPicked = ::isPicked,
            onToggle = ::toggle,
            onPickAll = { shown, pick ->
                picks = picks.withAll(shown.filterIsInstance<TvImportRow.Collected>().map { it.item }, pick)
                val ids = shown.filterIsInstance<TvImportRow.Sequel>().map { it.subjectId }
                sequelPicks = if (pick) sequelPicks + ids else sequelPicks - ids.toSet()
            },
            label = { it.title },
            detail = { row -> if (row is TvImportRow.Sequel) tvImportSequelDetail(row.item, formats, sequelDetail) else "" },
            empty = stringResource(Lang.tv_subscribe_import_empty),
            confirmLabel = confirmLabel(picked.size),
            confirmEnabled = picked.isNotEmpty(),
            onConfirm = {
                val names = (list.filter { picks.isPicked(it) }.map { it.subjectId to it.title } + pickedSequels.map { it.subjectId to it.title }).toMap()
                onConfirm(picked, list.mapTo(HashSet()) { it.subjectId }, newWorks, names)
            },
            onDismiss = onDismiss,
            columns = TV_SUBSCRIBE_IMPORT_COLUMNS,
            maxWidth = TV_SUBSCRIBE_IMPORT_WIDTH,
            dense = true,
            busy = busy,
            footer = tvImportFooterText(tvImportFooterOf(picked, finished, defaults)),
            options = listOf(TvBatchPickOption(IMPORT_NEW_WORKS_OPTION, stringResource(Lang.tv_subscribe_new_works_check), newWorks) { newWorks = !newWorks }),
            onLongClick = { row, shown -> intro.open(row.subjectId, shown.map { it.subjectId }) },
        )
        val rows = (collected + sequelRows).associateBy { it.subjectId }
        TvImportIntroDialog(intro, rows::get, ::isPicked, ::toggle, today)
    }
}

/**
 * 「续作」一部下面那一行: 系列名、类型与首播年份 (没写日期的不写年份), 照 [template] (「%1$s」系列 · %2$s) 拼; [formats] 是各类型的字
 * (同同系列列表, 见 [tvWorkFormatLabels]).
 */
internal fun tvImportSequelDetail(item: SequelCandidate, formats: Map<SeriesWorkFormat, String>, template: String): String {
    val facts = listOfNotNull(formats[item.format], item.airDate.takeIf { it.isValid }?.year?.toString()).joinToString(" · ")
    return template.replace("%1\$s", item.seriesName).replace("%2\$s", facts)
}

/** 导入收藏收藏状态下第二层「收藏」那一类的键 (续作各类用 [SeriesWorkFormat]) */
private const val IMPORT_COLLECTED_SUB = "collected"

/** 导入收藏底部「有新作时通知我」的 id */
private const val IMPORT_NEW_WORKS_OPTION = "new-works"

/** 导入收藏那两个窗口: 等得久时的转圈、勾选 */
private enum class TvImportWindow { WAITING, LIST }

/**
 * 导入收藏底下那句要的 (产品设计 §15「导入收藏」: 写会订几部、其中几部会开始下载): 订几部 [total], 其中照默认设置自动下载的 [starting];
 * 还不知道哪些是已完结的时为 null.
 */
@Immutable
internal data class TvImportFooter(val total: Int, val starting: Int?)

/** 勾着的 [picked] 照默认设置 [defaults] 会怎样; [finished] 是其中已完结的 (还没读出来为 null) */
internal fun tvImportFooterOf(picked: Set<Int>, finished: Set<Int>?, defaults: SubscribeDefaults): TvImportFooter {
    finished ?: return TvImportFooter(picked.size, null)
    return TvImportFooter(picked.size, picked.count { defaults.of(it in finished) == DownloadMode.AUTO })
}

/** 底下那句: 「将订阅 3 部作品，其中 2 部自动下载。」, 都不下载的「将订阅 3 部作品，均不下载。」 */
@Composable
private fun tvImportFooterText(footer: TvImportFooter): String {
    val starting = footer.starting
    return when {
        footer.total == 0 -> stringResource(Lang.tv_subscribe_import_footer_none)
        starting == null -> stringResource(Lang.tv_subscribe_import_footer, footer.total)
        starting == 0 -> stringResource(Lang.tv_subscribe_import_footer_follow, footer.total)
        else -> pluralStringResource(Res.plurals.tv_subscribe_import_footer_start, starting, footer.total, starting)
    }
}

/** 导入收藏打开时本机已有收藏的, 至多再等跟 Bangumi 取这么久再弹 (见 [TvSubscribeImportDialog]) */
private val TV_SUBSCRIBE_IMPORT_SYNC_WAIT = 1.seconds

/**
 * 导入收藏订完的提示: 订上了几部, 查到版本后在通知里告知 (要确认的在那里确认); 其中还没有能查的集的 ([nothingToLookFor], 见 [nothingToLookForAmong])
 * 接「其中 N 部尚未开播，开播后查找版本。」「其中 N 部的分集信息不完整，补全后会自动查找版本。」([tvSubscribeOthersLaterText]).
 * 订上的里有照「播出后」通知的 ([aired] 部, 见 [TvSubscribeModel.airedOnlyCount]): 都是的写「新集播出后会通知你。」, 有一部分的只写订上了几部 (不写查版本).
 */
internal suspend fun tvSubscribeImportToast(
    result: CollectionImportResult,
    nothingToLookFor: TvNothingToLookForCounts = TvNothingToLookForCounts(),
    aired: Int = 0,
): String {
    if (aired > 0 && aired >= result.subscribed) return getStringOffMain(Lang.tv_subscribe_import_toast_aired, result.subscribed)
    if (aired > 0) return getStringOffMain(Lang.tv_subscribe_import_toast_plain, result.subscribed)
    val base = getStringOffMain(Lang.tv_subscribe_import_toast, result.subscribed)
    return tvSubscribeOthersLaterText(nothingToLookFor)?.let { getStringOffMain(Lang.tv_subscribe_sentence_pair, base, it) } ?: base
}

/**
 * 设置里「导入收藏」: 勾的默认是「提示订阅的收藏状态」里的; 按「订阅 N 部」当场订上 (见 [TvSubscribeModel.importCollections]: 照规则 2 订上,
 * 下载照这一类的默认设置; 勾了「有新作时通知我」时再为勾着的作品所在的系列开新作通知),
 * 订完提示一条 ([tvSubscribeImportToast]: 订上了几部), 再回设置. 订的途中关掉弹窗也订完 (在订阅流程那一层跑).
 */
@Composable
fun TvSubscribeImportFromSettings(onDismiss: () -> Unit) {
    val flow = LocalTvSubscribeFlow.current
    if (flow == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val model = flow.model
    val bindingsFlow = remember { model.bindings }
    val bindings by bindingsFlow.collectAsState(null)
    val toaster = LocalToaster.current
    var busy by remember { mutableStateOf(false) }
    val subscribeOn = bindings?.subscribeOn?.keys ?: return
    val defaults by model.subscribeDefaults.collectAsState()
    TvSubscribeImportDialog(
        model,
        defaults = defaults ?: return,
        defaultTypes = subscribeOn,
        initial = null,
        confirmLabel = { stringResource(Lang.tv_subscribe_import_confirm, it) },
        busy = busy,
        onConfirm = { ids, _, newWorks, names ->
            busy = true
            flow.scope.launch {
                val result = model.importCollections(ids, newWorks, names)
                toaster.toast(tvSubscribeImportToast(result, model.nothingToLookForAmong(result.subjectIds), model.airedOnlyCount(result.subjectIds)))
                onDismiss()
            }
        },
        onDismiss = onDismiss,
    )
}

internal fun importTypeLabel(type: UnifiedCollectionType): StringResource = when (type) {
    UnifiedCollectionType.WISH -> Lang.subject_collection_wish
    UnifiedCollectionType.DOING -> Lang.subject_collection_doing
    UnifiedCollectionType.ON_HOLD -> Lang.subject_collection_on_hold
    UnifiedCollectionType.DROPPED -> Lang.subject_collection_dropped
    else -> Lang.subject_collection_done
}

/** 导入收藏一行几部 (番名放得下十来个字) */
private const val TV_SUBSCRIBE_IMPORT_COLUMNS = 3

/** 导入收藏多宽 (差不多占满屏宽) */
private val TV_SUBSCRIBE_IMPORT_WIDTH = TV_SUBSCRIBE_DIALOG_WIDE
