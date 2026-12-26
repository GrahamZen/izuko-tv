/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.app.domain.subscription.schedule.VersionPreviewState
import me.him188.ani.app.ui.foundation.dialogs.AniDialogSwitch
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeButtonSpec
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChipRole
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeLanding
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeNote
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeNoteLook
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionItem
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanelContent
import me.him188.ani.app.ui.foundation.tv.nativeview.TvPagerDots
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.notice.LocalTvNoticeOverlayHost
import me.him188.ani.app.ui.lang.tv_subscribe_download_row
import me.him188.ani.app.ui.lang.tv_subscribe_review_dialog_auto_desc
import me.him188.ani.app.ui.lang.tv_subscribe_review_dialog_pinned_desc
import me.him188.ani.app.ui.lang.tv_subscribe_review_dialog_reading
import me.him188.ani.app.ui.lang.tv_subscribe_review_dialog_save
import me.him188.ani.app.ui.lang.tv_subscribe_review_dialog_title
import me.him188.ani.app.ui.lang.tv_subscribe_review_dialog_unpin
import me.him188.ani.app.ui.lang.tv_subscribe_review_dialog_version_row
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_failed
import me.him188.ani.app.ui.lang.tv_subscribe_review_dialog_save_changes
import me.him188.ani.app.ui.lang.tv_subscribe_review_dialog_saved
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe
import me.him188.ani.app.ui.lang.tv_subscribe_review_dialog_version_choosing
import me.him188.ani.app.ui.lang.tv_subscribe_version_unlisted
import me.him188.ani.app.ui.lang.tv_subscribe_works_chip
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.jetbrains.compose.resources.stringResource
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.tv_subscribe_review_has_downloads_count
import org.jetbrains.compose.resources.pluralStringResource

/*
 * 逐部查看弹窗 (产品设计「通知」N1): 「已查到版本」里的几部一部一页, 标题区是那一部的名字与播到哪, 右边一颗「N 部作品 ›」开这几部的列表
 * (TvSubscribeReviewList.kt); 底部那一排正中是翻页圆点 (几部里看的是哪一部, 存过的那几部主题色; 只指示, 不能选中; 多于 10 部接「第几 / 共几」);
 * 左右键在一行里到了头再按换作品 (存过的也换得回去, 照存下的样子); 触屏上点哪个点换到哪一部;
 * 「版本」一行「指定版本 ›」(版本列表) 与指定了的「改回自动」, 下面一行写用的那一路;
 * 「下载」一行「不下载 / 自动下载」与选着自动下载时下面「已全选（5 集）›」(开勾选弹窗; 一打开照这部现在的下载开关与要下的集);
 * 底部右边「取消订阅」与「保存」: 只存这一部 (算看过) 并转到下一部还没存过的, 都存过了关掉.
 * 版本列表、选集、作品列表 (与列表里长按开的简介) 各是一个窗口 (见 [TvSubscribeReviewWindow]), 关掉换回来照原样.
 * 数据只经 [TvSubscribeReviewSource] (见 TvSubscribeReviewSource.kt), 推算在 TvSubscribeReview.kt, 内容是原生选项框 (TvSubscribeReviewPanel.kt).
 *
 * 从哪开: 通知里「逐部查看」(`TvNoticeDestination.Dialog { onDismiss -> TvSubscribeReviewDialog(...) }`, 叠在通知弹窗上); 订阅详情最上面
 * 「已查到版本 · 查看」那一行与控制台调试接口经 [TvSubscribeReview.open], 由主界面这一层的 [TvSubscribeReviewHost] 画.
 */

/** 主界面这一层开着的逐部查看弹窗 ([TvSubscribeReview.open] 记的一次打开): [id] 认是哪一次 */
@Immutable
internal data class TvSubscribeReviewRequest(val id: Long, val subjectIds: List<Int>, val startSubjectId: Int?)

/** 主界面这一层的逐部查看弹窗开没开 (订阅详情「已查到版本 · 查看」那一行、控制台调试接口开它; [TvSubscribeReviewHost] 画) */
internal object TvSubscribeReview {
    /** 开着的那一次; 没开为 null */
    var request by mutableStateOf<TvSubscribeReviewRequest?>(null)
        private set

    private var nextId = 0L

    /**
     * 开逐部查看弹窗 (在主线程调): [subjectIds] 为空时是此刻「已查到版本」里的各部; 停在 [startSubjectId] 那一部 (null = 第一部).
     * 已经开着的换成这一次.
     */
    fun open(subjectIds: List<Int> = emptyList(), startSubjectId: Int? = null) {
        request = TvSubscribeReviewRequest(nextId++, subjectIds, startSubjectId)
    }

    /** [request] 那一次关了 (之后又开的一次不动) */
    fun close(request: TvSubscribeReviewRequest) {
        if (this.request == request) this.request = null
    }
}

/** 主界面这一层的逐部查看弹窗 (挂在订阅流程的弹窗里, 见 TvSubscribeDialogs): 开着 [TvSubscribeReview.request] 时画, 关了清掉 */
@Composable
internal fun TvSubscribeReviewHost(flow: TvSubscribeFlow) {
    val request = TvSubscribeReview.request ?: return
    key(request.id) {
        TvSubscribeReviewFlowDialog(flow, request.subjectIds, request.startSubjectId) { TvSubscribeReview.close(request) }
    }
}

/**
 * 逐部查看弹窗 (见文件头): 这几部 [subjectIds] (空 = 「已查到版本」里的各部, 见 [tvSubscribeReviewOrder]), 停在 [startSubjectId] 那一部
 * (null = 第一部). 关掉 (存完最后一部、按返回、这几部都不在「已查到版本」里了) 交给 [onDismiss]. 用主界面这一层的订阅流程 (通知弹窗里也是它); 流程不在时直接关掉.
 * 版本列表、选集、作品列表与它开的简介各是一个窗口, 换掉逐部查看弹窗 (换窗口不播动画, 见 [TvSubscribeReviewWindow]), 关掉换回来照原样.
 */
@Composable
internal fun TvSubscribeReviewDialog(subjectIds: List<Int>, startSubjectId: Int?, onDismiss: () -> Unit) {
    val flow = LocalTvSubscribeFlow.current
    if (flow == null) {
        val currentOnDismiss by rememberUpdatedState(onDismiss)
        LaunchedEffect(Unit) { currentOnDismiss() }
        return
    }
    TvSubscribeReviewFlowDialog(flow, subjectIds, startSubjectId, onDismiss)
}

/**
 * 照订阅流程 [flow] 的数据开的逐部查看弹窗: 存一部跑在流程的协程里 (弹窗关了也存完), 「指定版本」开订阅的版本列表, 作品列表里长按开的简介接流程
 * ([TvSubscribeReviewWorkIntro]). 简介里按了「查看详情」、在详情页上 ([TvSubscribeFlow.away]) 时撤掉窗口, 退回原来那一页照原样回来;
 * 从详情页去了别处 ([TvSubscribeFlow.chainCloses] 变了) 跟着关掉, 通知里开的连通知弹窗一起关掉 (不在别的页面上回到那一条).
 */
@Composable
private fun TvSubscribeReviewFlowDialog(flow: TvSubscribeFlow, subjectIds: List<Int>, startSubjectId: Int?, onDismiss: () -> Unit) {
    val model = flow.model
    val source = remember(model) { TvSubscribeModelReviewSource(model) }
    val notice = LocalTvNoticeOverlayHost.current
    val closesAtOpen = remember { flow.chainCloses }
    val left = flow.chainCloses != closesAtOpen
    TvSubscribeReviewDialog(
        source, subjectIds, startSubjectId, flow.scope,
        onDismiss = if (left && notice != null) notice.close else onDismiss,
        versionPicker = { pick -> TvSubscribeVersionChoiceDialog(pick.work, pick.current, pick.route, model, pick.onChoose, pick.onDismiss, kind = pick.kind) },
        workIntro = { intro -> TvSubscribeReviewWorkIntro(flow, intro) },
        unsubscribe = { u ->
            // 同别处的取消订阅确认; 关掉回到这一部, 确认了照常取消, 这一部离开逐部查看弹窗
            TvUnsubscribeConfirmDialog(flow, TvUnsubscribeRequest(u.subjectId, u.title, before = {}, after = u.onDone), onDismiss = u.onCancel)
        },
        hidden = flow.away,
        dismissed = left,
    )
}

/**
 * 「版本」那一颗开的版本列表要的: 给 [work] 定版本, 「版本」一行此刻的 [current] 与那一颗写的那一路 [route] (还没有、还在算为 null),
 * 照哪一套版本偏好 [kind] (弹窗上此刻选的下不下那一套, 切了还没保存的也照它); 选了交给 [onChoose] (最上面那一行是自动, 别的是指定), 按返回 [onDismiss].
 */
internal class TvSubscribeReviewVersionPick(
    val work: TvDownloadWork,
    val current: VersionChoice,
    val route: PickedVersion?,
    val kind: VersionPreferenceKind,
    val onChoose: (VersionChoice) -> Unit,
    val onDismiss: () -> Unit,
)

/**
 * 逐部查看弹窗本身 (数据经 [source]): 「已查到版本」读出来后定下这一次有哪几部 ([tvSubscribeReviewOrder]), 一部都没有时直接关掉; 读好第一部再弹
 * ([TvSubscribeWaiting]: 读得慢的先出一个转圈的框), 看着的那一部与左右相邻的两部先读上 (换过去不用等). 存一部跑在 [scope] 里.
 * 关掉时这一次存过的提示「已保存 N 部作品的设置」. 版本列表由 [versionPicker] 画, 作品列表里长按开的简介由 [workIntro] 画, 「取消订阅」的确认由
 * [unsubscribe] 画 (各是一个窗口, 见 [TvSubscribeReviewWindow]; 确认了这一部离开弹窗, 转到下一部, 一部都不剩了关掉). [hidden] 时撤掉窗口、状态都留着 (看着哪一部、改了没存的、开着的那一层), 不再 [hidden] 照原样回来;
 * [dismissed] 时照常关掉.
 */
@Composable
internal fun TvSubscribeReviewDialog(
    source: TvSubscribeReviewSource,
    subjectIds: List<Int>,
    startSubjectId: Int?,
    scope: CoroutineScope,
    onDismiss: () -> Unit,
    versionPicker: @Composable (TvSubscribeReviewVersionPick) -> Unit,
    workIntro: @Composable (TvSubscribeReviewIntro) -> Unit = {},
    unsubscribe: @Composable (TvSubscribeReviewUnsubscribe) -> Unit = {},
    hidden: Boolean = false,
    dismissed: Boolean = false,
) {
    val toaster = LocalToaster.current
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val asked = remember { subjectIds to startSubjectId }
    var state by remember { mutableStateOf<TvSubscribeReviewState?>(null) }
    var closed by remember { mutableStateOf(false) }

    fun close() {
        if (closed) return
        closed = true
        tvSubscribeReviewClosingToast(saved = state?.queue?.saved?.size ?: 0)?.let { toast ->
            scope.launch { toaster.toast(getStringOffMain(toast.resource, *toast.args.toTypedArray())) }
        }
        currentOnDismiss()
    }

    LaunchedEffect(source) {
        source.works.filterNotNull().collect { works ->
            val current = state
            if (current != null) return@collect current.onWorks(works)
            val order = tvSubscribeReviewOrder(works, asked.first, asked.second)
            if (order.isEmpty()) return@collect close()
            state = TvSubscribeReviewState(order, asked.second?.takeIf { it in order } ?: order.first()).also { it.onWorks(works) }
        }
    }
    val s = state
    LaunchedEffect(s, source) { s?.followDownloads(source) }
    LaunchedEffect(s, source) { s?.followVersions(source) }
    LaunchedEffect(s?.finished) { if (s?.finished == true) close() }
    LaunchedEffect(dismissed) { if (dismissed) close() }
    // 看着的那一部与左右相邻的: 读好以后在后台照另一套算好会挑的 (切下载 / 不下载时直接换上; 照列版本存着的结果, 不联网; 一部要几秒).
    // 每一部各自收, 换一部时留下的不重算 (见 TvSubscribeReviewPreviewJobs); 看着的那一部先算
    val previewTargets = s?.let { target ->
        listOfNotNull(target.queue.current, target.queue.neighbor(true), target.queue.neighbor(false)).distinct()
            .flatMap { id ->
                val details = target.details[id] ?: return@flatMap emptyList()
                // 另一套 (切下载 / 不下载时用); 主动选了「自动」还没存的连此刻弹窗里那一套也算 (存了照它重挑)
                val repick = tvSubscribeReviewPreviewKind(target.edits[id], details, repick = id in target.repicks)
                listOfNotNull(tvSubscribeReviewOtherKind(details), repick).distinct().map { id to it }
            }
    }.orEmpty()
    val previewScope = rememberCoroutineScope()
    val previewJobs = remember(s, source) { s?.let { target -> TvSubscribeReviewPreviewJobs(previewScope, target.previews, source::versionPreview) } }
    LaunchedEffect(previewJobs, previewTargets) { previewJobs?.update(previewTargets) }
    // 弹窗里改了一套偏好 (版本列表里开偏好弹窗改了回来): 那一套照旧的算好的作废, 回来照新的再算
    LaunchedEffect(previewJobs) {
        val jobs = previewJobs ?: return@LaunchedEffect
        for (kind in VersionPreferenceKind.entries) {
            launch { source.preferences(kind).drop(1).collect { jobs.invalidate(kind) } }
        }
    }
    DisposableEffect(previewJobs) { onDispose { previewJobs?.cancel() } }
    // 看着的那一部与左右相邻的先读上; 开着作品列表时几部都读上. 开读了的一部读完为止, 换一部、开一层不从头再读 (见 TvSubscribeReviewReads)
    val readScope = rememberCoroutineScope()
    val reads = remember(s, source) {
        TvSubscribeReviewReads(readScope, onFailed = { id, e -> logger.warn(e) { "Review: failed to read $id" } }, read = source::detailsOf)
    }
    LaunchedEffect(reads, s?.queue?.current, s?.layer) {
        val target = s ?: return@LaunchedEffect
        reads.readIn(target.wanted(), has = { it in target.details }, put = target::put)
    }
    if (closed) return
    val title = stringResource(Lang.tv_subscribe_review_dialog_title)
    val readingText = stringResource(Lang.tv_subscribe_review_dialog_reading)
    val reading = s == null || !s.shown && s.details[s.queue.current] == null
    // 读得慢才出转圈的窗口 (读得快的不闪); 没到时不开窗口, 换走的 (如通知弹窗) 留着直到确认弹窗画出来
    val slow = rememberTvSubscribeSlowReading(reading)
    // 弹过一次以后换到还没读好的那一部不再收回去转圈: 那一部的几行先写在读
    if (s != null && !reading) s.shown = true
    // 列表里长按开的简介 (开着时换掉列表)
    val intro = s?.intro?.takeIf { s.layer == TvSubscribeReviewLayer.LIST }?.let { rememberTvSubscribeReviewIntro(s, it) }
    val window = when {
        hidden -> null
        s == null || reading -> if (slow) TvSubscribeReviewWindow.READING else null
        s.layer == TvSubscribeReviewLayer.VERSIONS -> TvSubscribeReviewWindow.VERSIONS
        s.layer == TvSubscribeReviewLayer.EPISODES -> TvSubscribeReviewWindow.EPISODES
        s.layer == TvSubscribeReviewLayer.LIST -> if (intro != null) TvSubscribeReviewWindow.INTRO else TvSubscribeReviewWindow.LIST
        s.layer == TvSubscribeReviewLayer.UNSUBSCRIBE -> TvSubscribeReviewWindow.UNSUBSCRIBE
        else -> TvSubscribeReviewWindow.REVIEW
    }
    AniDialogSwitch(window) { shown ->
        if (s == null || shown == TvSubscribeReviewWindow.READING) {
            // 与读出来的那一页同宽: 换过去时只长高, 不变宽
            TvSubscribeWaitingDialog(title, readingText, TV_SUBSCRIBE_DIALOG_NARROW, onDismiss = ::close)
            return@AniDialogSwitch
        }
        val current = s.queue.current
        val details = s.details[current]
        val edit = s.edits[current]
        when (shown) {
            TvSubscribeReviewWindow.VERSIONS -> if (details != null) {
                // 版本列表照弹窗上此刻选的下不下那一套, 当前版本标「版本」那一颗写的那一路 (照另一套预览出的也是)
                val line = tvSubscribeReviewVersionLineOf(current, edit, details, s.previews, repick = current in s.repicks)
                versionPicker(
                    TvSubscribeReviewVersionPick(
                        TvDownloadWork(current, details.title),
                        tvSubscribeReviewVersionChoiceOf(edit, details),
                        route = tvSubscribeReviewPickRoute(line),
                        kind = tvSubscribeReviewDraftKind(edit, details),
                        onChoose = s::chooseVersion,
                        onDismiss = s::back,
                    ),
                )
            }

            TvSubscribeReviewWindow.EPISODES -> if (details != null) {
                TvSubscribeEpisodePickDialog(
                    TvDownloadWork(current, details.title), s.optionsOf(current) ?: details.options, tvSubscribeReviewDownloadOf(edit, details),
                    onPick = s::pick,
                    onDismiss = s::back,
                    info = details.info,
                )
            }

            TvSubscribeReviewWindow.LIST -> AniCenteredPanelDialog(
                onDismissRequest = s::back,
                // 标题行在原生内容里
                title = null,
                maxWidth = TV_SUBSCRIBE_DIALOG_WIDE,
                dismissOnClickOutside = false,
            ) {
                // 列表照最大高定高
                Box(Modifier.fillMaxHeight()) { TvSubscribeReviewListBody(s) }
            }

            // 关掉简介换回列表时, 撤窗口前的几帧照最后的样子画
            TvSubscribeReviewWindow.INTRO -> rememberLastOf(intro)?.let { workIntro(it) }

            // 照打开这一层时定下的那一部 (确认后队列已经转到下一部, 撤窗口前的几帧照最后的样子画, 不换成下一部)
            TvSubscribeReviewWindow.UNSUBSCRIBE -> rememberLastOf(s.unsubscribing)?.let { target ->
                unsubscribe(TvSubscribeReviewUnsubscribe(target.subjectId, target.title, onDone = { s.unsubscribed(target.subjectId) }, onCancel = s::back))
            }

            TvSubscribeReviewWindow.REVIEW, TvSubscribeReviewWindow.READING -> AniCenteredPanelDialog(
                onDismissRequest = ::close,
                // 标题行在原生内容里
                title = null,
                // 同订阅弹窗 (同样的几行选项)
                maxWidth = TV_SUBSCRIBE_DIALOG_NARROW,
                // 平板上碰到外面不关: 改了没存的会丢
                dismissOnClickOutside = false,
            ) {
                // 照这几部里最高的那部定高 (换部不跳)
                TvSubscribeReviewBody(
                    s, source, scope,
                    onSaveFailed = { scope.launch { toaster.toast(getStringOffMain(Lang.tv_subscribe_review_toast_failed)) } },
                )
            }
        }
    }
}

/**
 * 逐部查看弹窗此刻开着的那个窗口: 读第一部读得慢时的转圈、看这一部、点开的那一层 ([TvSubscribeReviewLayer]) 与作品列表里长按开的简介. 各页大小不一
 * (这一部的那一页与转圈是窄档宽、照这几部里最高的定高, 列表类的是宽档宽、照最大高, 简介定高), 各是一个窗口; 换的时候经 [AniDialogSwitch] 两边都不播动画、不空一下.
 * 状态 (看着哪一部、改了没存的、焦点落回哪一颗) 都在 [TvSubscribeReviewState] 里, 换回来照原样.
 */
private enum class TvSubscribeReviewWindow { READING, REVIEW, VERSIONS, EPISODES, LIST, INTRO, UNSUBSCRIBE }

/** 「取消订阅」开的确认要的: 取消 [subjectId] (名字 [title]); 确认了 (取消了订阅) 报 [onDone], 关掉 (不取消) 报 [onCancel] */
internal class TvSubscribeReviewUnsubscribe(val subjectId: Int, val title: String, val onDone: () -> Unit, val onCancel: () -> Unit)

/** 「取消订阅」那一层要取消的那一部: 打开时定下 ([TvSubscribeReviewState.unsubscribing]), 确认后队列转到下一部也不跟着变 */
@Immutable
internal data class TvSubscribeReviewUnsubscribeTarget(val subjectId: Int, val title: String)

/** 逐部查看弹窗上点开的那一层 (各是一个窗口, 换掉这一页; 返回照原样回到这一部) */
internal enum class TvSubscribeReviewLayer {
    /** 「换一个」开的版本列表 */
    VERSIONS,

    /** 「下载」一行下面「已全选（N 集）›」开的勾选弹窗 */
    EPISODES,

    /** 标题行右边「N 部作品 ›」开的这几部的列表 */
    LIST,

    /** 底部「取消订阅」开的取消订阅确认 */
    UNSUBSCRIBE,
}

/**
 * 逐部查看弹窗开着时的状态 (盖上版本列表、选集、作品列表再回来都还在): 有哪几部、看着哪一部 ([queue])、
 * 读好的各部 ([details])、各部改了的与存下的 ([edits])、在存哪一部 ([saving])、盖在上面的那一层 ([layer]) 与作品列表里开着简介的那一部 ([intro]),
 * 弹窗里焦点在哪一颗 ([focused]: 「下载」一行下面那句照它写). 这几部都不在「已查到版本」里了、都存过了时 [finished].
 */
@Stable
internal class TvSubscribeReviewState(order: List<Int>, start: Int) {
    var queue by mutableStateOf(TvSubscribeReviewQueue(order, start))
        private set

    private var downloaded by mutableStateOf(emptyMap<Int, Int>())

    /** 各部此刻的版本 ([TvSubscribeReviewSource.versions]) */
    private var versions = emptyMap<Int, TvSubscribeReviewVersions>()

    suspend fun followDownloads(source: TvSubscribeReviewSource) {
        source.downloaded.collect { downloaded = it }
    }

    /** 版本变了的 (别处改了、存过的那部自动重挑完了): 读好的几部原地换上, 弹窗里改过的照留 */
    suspend fun followVersions(source: TvSubscribeReviewSource) {
        source.versions.collect {
            versions = it
            for ((subjectId, read) in details.toMap()) put(subjectId, read)
        }
    }

    /** [text] 后面接「已有下载 N 集」([label] 照集数挑写法再填): 本机没有这部下好的正片时只写 [text] */
    fun withDownloads(subjectId: Int, text: String, label: TvCountText): String {
        val count = downloaded[subjectId]?.takeIf { it > 0 } ?: return text
        val tag = tvFill(label.of(count), count)
        return if (text.isEmpty()) tag else "$text · $tag"
    }

    val details = mutableStateMapOf<Int, TvSubscribeReviewDetails>()

    val edits = mutableStateMapOf<Int, TvSubscribeReviewEdit>()

    /** 这一次存下的各部当时的样子 (只在弹窗开着时记; 「保存」那颗照它写「已保存」「保存修改」, 见 [tvSubscribeReviewSaveStateOf]) */
    val savedAs = mutableStateMapOf<Int, TvSubscribeReviewSaved>()

    /**
     * 在弹窗里主动选了「自动」(版本列表里「按偏好自动选择」、「改回自动」) 还没存的那几部: 存的时候交一次「自动」(已是自动的照此刻的偏好重挑, R9),
     * 存成了消费掉 (之后再存只改下载的不再带一次重挑); 「版本」一行照弹窗里那一套的预览写. 选了指定的去掉.
     */
    val repicks = mutableStateSetOf<Int>()

    /** 看着的那一部「保存」那颗此刻写什么 */
    fun saveStateOf(subjectId: Int): TvSubscribeReviewSaveState =
        details[subjectId]?.let { tvSubscribeReviewSaveStateOf(savedAs[subjectId], edits[subjectId], it, repick = subjectId in repicks) }
            ?: TvSubscribeReviewSaveState.UNSAVED

    /**
     * 各部照它此刻用的以外的那一套算到哪了 (作品 → 那一套 → [VersionPreviewState]; 没有这一项 = 还没开始算): 读好一部时就在后台算
     * ([tvSubscribeReviewOtherKind]), 弹窗里切下载 / 不下载换了一套时「版本」一行照它写 ([tvSubscribeReviewVersionLineOf])
     */
    val previews = mutableStateMapOf<Pair<Int, VersionPreferenceKind>, VersionPreviewState>()

    /** [subjectId] 「下载」一行要的, 照「版本」那一颗此刻写的那一路认本机下好的是不是别的版本的 ([TvSubscribeOptions.forRoute]); 还没读好为 null */
    fun optionsOf(subjectId: Int): TvSubscribeOptions? = details[subjectId]?.let { read ->
        val line = tvSubscribeReviewVersionLineOf(subjectId, edits[subjectId], read, previews, repick = subjectId in repicks)
        read.options.forRoute(tvSubscribeReviewPickRoute(line))
    }

    var saving by mutableStateOf<Int?>(null)
        private set

    var layer by mutableStateOf<TvSubscribeReviewLayer?>(null)
        private set

    /**
     * 焦点落到哪一颗 (id): 一打开「保存」; 关掉上面那一层落回点开它的那一颗; 换了一部落回换之前那一颗 (新一部没有它时先落「版本」一行, 读好有了再落过去)
     */
    var landingTarget by mutableStateOf(TV_SUBSCRIBE_REVIEW_SAVE)
        private set

    /** 落点的令牌: 关掉上面那一层、换一部时换一个 */
    var landing by mutableIntStateOf(0)
        private set

    var focused by mutableStateOf<String?>(null)

    /** 作品列表里开着简介的那一部; 没开为 null */
    var intro by mutableStateOf<Int?>(null)
        private set

    /** 「取消订阅」那一层开着时要取消的那一部 (打开时照看着的那一部定下; 关掉、确认后为 null) */
    var unsubscribing by mutableStateOf<TvSubscribeReviewUnsubscribeTarget?>(null)
        private set

    /** 作品列表的落点 (简介关掉回来落回看的那一部; null = 看着的那一部) 与它的令牌 */
    var listLanding by mutableStateOf<Int?>(null)
        private set
    var listToken by mutableIntStateOf(0)
        private set

    var finished by mutableStateOf(false)
        private set

    /** 弹过了 (之后换到还没读好的那一部不再收回去转圈) */
    var shown = false

    /** 要读上的: 几部都要 (弹窗照内容最多的那部定高; 作品列表写各部订成了什么样), 看着的那一部与左右相邻的两部先读 */
    fun wanted(): List<Int> = (listOfNotNull(queue.current, queue.neighbor(true), queue.neighbor(false)) + queue.present).distinct()

    /**
     * 「已查到版本」变了 (别处看过了、在订阅详情里改了版本或下载、取消了订阅): 不在了的换不过去, 都没了 [finished]
     */
    fun onWorks(list: List<TvSubscribeReviewWork>) {
        val next = queue.withPresent(list.mapTo(HashSet()) { it.subjectId }, saving)
        if (next == null) finished = true else queue = next
    }

    /** 读好了 [subjectId]: 记下, 版本照此刻的 (读的时候版本又变了的不留旧的) */
    fun put(subjectId: Int, read: TvSubscribeReviewDetails) {
        val current = versions[subjectId]
        val next = if (current == null || current == read.versions) read else read.copy(versions = current)
        if (details[subjectId] != next) details[subjectId] = next
    }

    /**
     * 左右键在一行里到了头再按: 换到那一边最近的一部 (存过的也算), 首尾循环, 按住的连发 ([held]) 接着换、到头停住;
     * 焦点落回换之前那一颗 (新一部同一行的同一颗)
     */
    fun step(forward: Boolean, held: Boolean = false) {
        val next = queue.stepped(forward, held)
        if (next == queue) return
        queue = next
        landingTarget = focused ?: TV_SUBSCRIBE_REVIEW_SAVE
        landing++
    }

    /** 触屏点了翻页圆点的第 [index] 个: 换到那一部 (还在这几部里的) */
    fun stepTo(index: Int) {
        val subjectId = queue.present.getOrNull(index) ?: return
        if (subjectId == queue.current) return
        queue = queue.jumped(subjectId)
        landingTarget = focused ?: TV_SUBSCRIBE_REVIEW_SAVE
        landing++
    }

    /** 作品列表里按了 [subjectId]: 换到它, 关掉列表回到那一部的那一页 */
    fun jump(subjectId: Int) {
        queue = queue.jumped(subjectId)
        back()
    }

    /** 作品列表里长按了 [subjectId]: 开它的简介 (条目读出来了才开, 见 [rememberTvSubscribeReviewIntro]) */
    fun openIntro(subjectId: Int) {
        if (details[subjectId]?.info != null) intro = subjectId
    }

    /** 简介按返回: 回到作品列表, 焦点落回看的那一部 */
    fun closeIntro() {
        listLanding = intro
        intro = null
        listToken++
    }

    private fun edit(transform: (TvSubscribeReviewEdit) -> TvSubscribeReviewEdit) {
        val subjectId = queue.current
        edits[subjectId] = transform(edits[subjectId] ?: TvSubscribeReviewEdit())
    }

    /** 「下载」一行按了「不下载」/「自动下载」([on]): 勾的集留着 (换回自动下载照旧) */
    fun chooseDownload(on: Boolean) {
        val details = details[queue.current] ?: return
        edit { it.copy(download = tvSubscribeReviewDownloadOf(it, details).copy(on = on)) }
    }

    fun open(layer: TvSubscribeReviewLayer) {
        val current = details[queue.current] ?: return
        if (layer == TvSubscribeReviewLayer.LIST) {
            listLanding = null
            listToken++
        }
        if (layer == TvSubscribeReviewLayer.UNSUBSCRIBE) unsubscribing = TvSubscribeReviewUnsubscribeTarget(queue.current, current.title)
        this.layer = layer
    }

    /** 关掉上面那一层, 回到这一部的那一页, 焦点落回点开它的那一颗 */
    fun back() {
        landingTarget = when (layer) {
            TvSubscribeReviewLayer.VERSIONS -> TV_SUBSCRIBE_REVIEW_PIN
            TvSubscribeReviewLayer.EPISODES -> TV_SUBSCRIBE_CHIP_PICK
            TvSubscribeReviewLayer.LIST -> TV_SUBSCRIBE_REVIEW_LIST
            TvSubscribeReviewLayer.UNSUBSCRIBE -> TV_SUBSCRIBE_REVIEW_UNSUBSCRIBE
            null -> TV_SUBSCRIBE_REVIEW_SAVE
        }
        layer = null
        intro = null
        unsubscribing = null
        landing++
    }

    /**
     * 「取消订阅」不用确认时 (设置「操作前确认 · 取消订阅」关着) 直接取消这一部 ([source]: 没下完的停下, 下好的保留), 办完交给 [onDone] (成没成, 弹提示);
     * 取消成了同确认了 ([unsubscribed]), 没成说暂时无法保存、留在这一部. 在办的时候再按不重复办.
     */
    fun unsubscribeNow(scope: CoroutineScope, source: TvSubscribeReviewSource, onDone: suspend (Boolean) -> Unit) {
        if (unsubscribing != null) return
        val current = details[queue.current] ?: return
        val target = TvSubscribeReviewUnsubscribeTarget(queue.current, current.title)
        unsubscribing = target
        scope.launch {
            val done = source.unsubscribe(target.subjectId)
            onDone(done)
            if (done) unsubscribed(target.subjectId) else if (unsubscribing == target) unsubscribing = null
        }
    }

    /**
     * 「取消订阅」确认了 (取消了 [subjectId] 的订阅): 它离开这一次 (存过的也是), 关掉确认, 转到下一部 (焦点落「保存」); 一部都不剩了 [finished].
     * 只认打开那一层时定下的那一部 ([unsubscribing]): 撤窗口的那几帧里再按一下确定不算 (不碰下一部).
     */
    fun unsubscribed(subjectId: Int) {
        if (unsubscribing?.subjectId != subjectId) return
        unsubscribing = null
        layer = null
        edits.remove(subjectId)
        savedAs.remove(subjectId)
        repicks -= subjectId
        val next = queue.unsubscribedOf(subjectId)
        if (next == null) {
            finished = true
            return
        }
        queue = next
        landingTarget = TV_SUBSCRIBE_REVIEW_SAVE
        landing++
    }

    /** 「版本」一行点了「改回自动」, 或版本列表里定了 [version] (保存时才生效) */
    fun setVersion(version: VersionChoice) {
        if (version is VersionChoice.Auto) repicks += queue.current else repicks -= queue.current
        edit { it.copy(version = version) }
    }

    /** 版本列表里选了 (保存时才生效) */
    fun chooseVersion(version: VersionChoice) {
        setVersion(version)
        back()
    }

    /** 勾选弹窗里勾好了 [picked] (记下勾着的; 保存时只交跟上一次存下的比改了的那几集, 见 [TvSubscribeOptions.choiceOf]) */
    fun pick(picked: Set<Int>) {
        val details = details[queue.current] ?: return back()
        edit { it.copy(download = details.options.withPicked(picked)) }
        back()
    }

    /**
     * 存看着的这一部 (照它改了的, 没改的照一打开的, 见 [tvSubscribeReviewChoiceOf]; 存过的再存就是改它; 存了算看过).
     * 存在 [scope] 里 (弹窗关了也存完); 存好记下存下的样子 (换回来照它显示; [savedAs]), 转到下一部还没存过的,
     * 都存过了 [finished]; 存不成留在这一部, 报 [onFailed]. 存过、之后没改的 (「已保存」) 不写, 直接转到下一部还没存的.
     */
    fun save(scope: CoroutineScope, source: TvSubscribeReviewSource, onFailed: () -> Unit) {
        if (saving != null) return
        val subjectId = queue.current
        val details = details[subjectId] ?: return
        if (saveStateOf(subjectId) == TvSubscribeReviewSaveState.SAVED) {
            markSaved(subjectId)
            return
        }
        // 存下的样子: 版本照定过的 (没动过的照旧不动), 下载照此刻的
        val stored = TvSubscribeReviewEdit(edits[subjectId]?.version, tvSubscribeReviewDownloadOf(edits[subjectId], details))
        val (version, download) = tvSubscribeReviewChoiceOf(stored, details)
        // 下载只交跟上一次存下的 (没存过是一打开的) 比改了的, 没改不交 (见 TvSubscribeOptions.choiceOf)
        val options = optionsOf(subjectId) ?: details.options
        val choice = options.choiceOf(download, savedAs[subjectId]?.download ?: details.initialDownload)
        saving = subjectId
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val saved = try {
                withContext(NonCancellable) { source.save(subjectId, version, choice) }
                true
            } catch (e: Exception) {
                logger.warn(e) { "Review: failed to save $subjectId" }
                false
            }
            saving = null
            if (!saved) return@launch onFailed()
            // 主动选的「自动」交过一次了: 消费掉, 之后再存 (只改下载) 版本照「不动」交, 不再带一次重挑
            repicks -= subjectId
            edits[subjectId] = if (stored.version is VersionChoice.Auto) stored.copy(version = null) else stored
            savedAs[subjectId] = tvSubscribeReviewSavedOf(stored, this@TvSubscribeReviewState.details[subjectId] ?: details)
            markSaved(subjectId)
            reread(subjectId, source)
        }
    }

    /**
     * 存好以后重读 [subjectId] 要写的: 选集表照存下的样子重算 (关着的是一打开勾的、开着的是此刻会下的), 再改再存跟新的比
     * (见 [TvSubscribeOptions.choiceOf]). 读不出来的照旧.
     */
    private suspend fun reread(subjectId: Int, source: TvSubscribeReviewSource) {
        val read = try {
            source.detailsOf(subjectId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Review: failed to read $subjectId again after saving" }
            return
        }
        put(subjectId, read)
    }

    /** [subjectId] 这一次存好了: 记下, 转到下一部还没存过的; 都存过了 [finished] */
    private fun markSaved(subjectId: Int) {
        val next = queue.saved(subjectId)
        if (next == null) {
            queue = queue.copy(saved = queue.saved + subjectId)
            finished = true
        } else {
            queue = next
        }
    }
}

/**
 * 逐部查看弹窗里的内容 (原生选项框, 见 [TvSubscribeReviewPanel]), 状态在 [state]:
 * - 标题区: 作品名 (弹窗标题的样子, 不能聚焦), 下面一行写播到哪 (同订阅弹窗标题下那一行); 右边一颗「N 部作品 ›」(第一行按上到它) 开这几部的列表;
 * - 「版本」: 「指定版本 ›」(开版本列表) 与指定了的「改回自动」, 下面一行写用的那一路 ([tvSubscribeReviewRouteText]: 「自动 · BT · …」「指定 · …」);
 *   「说明」的对比卡写两颗各是什么意思;
 * - 「下载」: 「不下载 / 自动下载」与选着自动下载时下面「已全选（N 集）›」([tvSubscribeDownloadRows]), 「下载」下面一行写聚焦 (焦点不在这一行时是选着) 的那一颗的意思;
 * - 底部: 右边「取消订阅」(开取消订阅的确认, 另一个窗口; 确认了这一部离开弹窗) 与「保存」(没存过「保存」, 存过没改「已保存」: 按了不写、转到下一部还没存的, 存过又改了「保存修改」; 照三种字里最长的留宽), 正中一排翻页圆点
 *   ([TvPagerDots]: 这几部, 当前那部长条, 存过的主题色; 只指示, 不能选中; 多于 10 部接「第几 / 共几」; 触屏点哪个点换到哪一部).
 * 换作品: 左右键在哪一行都先在那一行里走, 到了头再按换到那一边的一部 (见 [TvNativeEdgeStepView]), 焦点落回新一部同一颗.
 * 一打开焦点在「保存」上 (照默认的连着按确定一部部存下去); 从版本列表、勾选弹窗、列表回来落回点开它的那一颗 (列表落回「N 部作品 ›」). 还没读好的那一部几行先写在读,
 * 读好原地换上, 行不变高.
 * 高照这几部里最高的那部定 (还没读好的那几部不算), 矮的那部多出来的高留在各行下面、底部贴底: 换部不跳, 也不空一大块.
 */
@Composable
internal fun TvSubscribeReviewBody(
    state: TvSubscribeReviewState,
    source: TvSubscribeReviewSource,
    scope: CoroutineScope,
    onSaveFailed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val toaster = LocalToaster.current
    val content = tvSubscribeReviewContent(state, state.queue.current)
    // 定高照的几页: 读好了的那几部各自的内容 (不带焦点改写的小字、在存的样子与落点: 这些不改高, 照它们变不重量)
    val pages = state.queue.present.filter { it in state.details }.map { id -> key(id) { tvSubscribeReviewContent(state, id, sizing = true) } }
    val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            when (id) {
                TV_SUBSCRIBE_REVIEW_SAVE -> state.save(scope, source, onSaveFailed)
                TV_SUBSCRIBE_REVIEW_PIN -> state.open(TvSubscribeReviewLayer.VERSIONS)
                TV_SUBSCRIBE_REVIEW_UNPIN -> state.setVersion(VersionChoice.Auto)
                TV_SUBSCRIBE_CHIP_PICK -> state.open(TvSubscribeReviewLayer.EPISODES)
                TV_SUBSCRIBE_CHIP_DOWNLOAD_OFF -> state.chooseDownload(false)
                TV_SUBSCRIBE_CHIP_DOWNLOAD_ON -> state.chooseDownload(true)
                TV_SUBSCRIBE_REVIEW_LIST -> state.open(TvSubscribeReviewLayer.LIST)
                // 取消订阅照设置「操作前确认 · 取消订阅」(产品设计 §14): 开着弹确认, 关着直接取消这一部、保留下载
                TV_SUBSCRIBE_REVIEW_UNSUBSCRIBE -> if (source.confirmsUnsubscribe()) {
                    state.open(TvSubscribeReviewLayer.UNSUBSCRIBE)
                } else {
                    state.unsubscribeNow(scope, source) { done -> toaster.toast(tvUnsubscribeToast(if (done) 1 else 0, deleted = null, newWorksOff = false)) }
                }
            }
        }

        override fun onPage(id: String, index: Int) {
            if (id == TV_SUBSCRIBE_REVIEW_DOTS) state.stepTo(index)
        }

        override fun onFocused(id: String?) {
            state.focused = id
        }
    }
    TvSubscribeReviewPanel(content, pages, listener, onStep = state::step, modifier)
}

/** 逐部查看弹窗里 [subjectId] 那一部的内容 (见 [TvSubscribeReviewBody]); [sizing] 时是定高用的那份: 不照焦点改写小字、不带在存的样子与落点 */
@Composable
private fun tvSubscribeReviewContent(state: TvSubscribeReviewState, subjectId: Int, sizing: Boolean = false): TvNativeOptionPanelContent {
    val queue = state.queue
    val details = state.details[subjectId]
    val edit = state.edits[subjectId]
    val download = details?.let { tvSubscribeReviewDownloadOf(edit, it) }
    val reading = stringResource(Lang.tv_subscribe_review_dialog_reading)

    // 标题区: 作品名与播到哪 (读不出播到哪的也占着那一行: 换作品时弹窗不变高)
    val name = details?.title?.ifBlank { null } ?: reading
    val headline = state.withDownloads(
        subjectId, details?.let { tvSubscribeHeadlineText(it.headline) }.orEmpty(), tvCountText(Res.plurals.tv_subscribe_review_has_downloads_count, "%1\$d"),
    )
    // 标题行右边「N 部作品 ›」(开这几部的列表); 底部正中的翻页圆点: 这几部, 存过的主题色
    val works = queue.present
    val listChip = TvNativeChip(TV_SUBSCRIBE_REVIEW_LIST, pluralStringResource(Res.plurals.tv_subscribe_works_chip, works.size, works.size), role = TvNativeChipRole.OPENS)
    val dots = TvPagerDots(
        TV_SUBSCRIBE_REVIEW_DOTS,
        count = works.size,
        current = works.indexOf(subjectId).coerceAtLeast(0),
        marked = works.indices.filterTo(HashSet()) { works[it] in queue.saved },
    )

    // 「版本」: 一颗按钮写此刻用的那一路 (「自动 · BT · ANi 1080P 繁中 ›」「指定 · … ›」, 定不下的写简短的一句), 按下开版本列表 (为什么在那里看); 指定了的多「改回自动」
    val choice = details?.let { tvSubscribeReviewVersionChoiceOf(edit, it) }
    // 选的下载换了一套: 照那一套算好的写, 还没算好写「正在选择版本」并转圈 (定高的那份照记着的写)
    val line = details?.let {
        if (sizing) {
            TvSubscribeReviewVersionLine.Showing(tvSubscribeReviewRouteOf(choice ?: VersionChoice.Auto, it.versions))
        } else {
            tvSubscribeReviewVersionLineOf(subjectId, edit, it, state.previews, repick = subjectId in state.repicks)
        }
    }
    val route = when (line) {
        null -> reading
        TvSubscribeReviewVersionLine.Choosing -> stringResource(Lang.tv_subscribe_review_dialog_version_choosing)
        TvSubscribeReviewVersionLine.Unavailable -> stringResource(Lang.tv_subscribe_version_unlisted)
        is TvSubscribeReviewVersionLine.Showing -> tvSubscribeReviewRouteChipText(line.route, details?.titles.orEmpty())
    }
    val unpin = stringResource(Lang.tv_subscribe_review_dialog_unpin)
    val pinned = choice is VersionChoice.Pinned
    val lateNotifyOnly = details?.lateNotifyOnly == true
    val versionMaxWidth = with(LocalDensity.current) { (if (pinned) TV_SUBSCRIBE_REVIEW_VERSION_MAX_PINNED else TV_SUBSCRIBE_REVIEW_VERSION_MAX).roundToPx() }
    val versionRow = TvNativeOptionItem.Row(
        id = TV_SUBSCRIBE_REVIEW_ROW_VERSION,
        label = stringResource(Lang.tv_subscribe_review_dialog_version_row),
        controls = listOfNotNull(
            TvNativeChip(
                TV_SUBSCRIBE_REVIEW_PIN, route, role = TvNativeChipRole.OPENS,
                loading = line == null || line == TvSubscribeReviewVersionLine.Choosing, maxWidthPx = versionMaxWidth,
            ),
            TvNativeChip(TV_SUBSCRIBE_REVIEW_UNPIN, unpin, role = TvNativeChipRole.ACTION).takeIf { pinned },
        ),
        anchor = TV_SUBSCRIBE_REVIEW_PIN,
        info = TvOptionInfo(
            listOfNotNull(
                TvOptionInfoItem(route, tvSubscribeVersionDesc(stringResource(if (pinned) Lang.tv_subscribe_review_dialog_pinned_desc else Lang.tv_subscribe_review_dialog_auto_desc), download?.on, lateNotifyOnly = lateNotifyOnly)),
                TvOptionInfoItem(unpin, tvSubscribeVersionDesc(stringResource(Lang.tv_subscribe_review_dialog_auto_desc), download?.on, lateNotifyOnly = lateNotifyOnly)).takeIf { pinned },
            ),
        ),
    )

    // 「下载」与下面「已全选（N 集）›」
    val downloadRows = if (details == null || download == null) {
        listOf(
            TvNativeOptionItem.Row(
                TV_SUBSCRIBE_ROW_DOWNLOAD, stringResource(Lang.tv_subscribe_download_row),
                listOf(TvNativeNote(TV_SUBSCRIBE_REVIEW_DOWNLOAD_NOTE, reading, look = TvNativeNoteLook.CHIP)),
                caption = " ",
            ),
        )
    } else {
        val focused = state.focused.takeUnless { sizing }
        // 定高的那份照选着自动下载排 (多「已全选（N 集）›」那一行): 换成不下载时那一行收起, 弹窗不变矮
        val rowsFor = if (sizing) download.copy(on = true) else download
        // 本机下好的照此刻写的那一路认; 定高的那份在还没算好时照记着的那一路 (没有能下的少一行), 算好了弹窗不变高
        val shown = state.optionsOf(subjectId) ?: details.options
        val options = if (!sizing || !shown.allLocal) shown else details.options.forRoute(line?.let(::tvSubscribeReviewPickRoute))
        tvSubscribeDownloadRows(options, rowsFor).map { row ->
            if (row.id == TV_SUBSCRIBE_ROW_DOWNLOAD) row.copy(caption = tvSubscribeReviewDownloadCaption(row, focused).ifEmpty { " " }) else row
        }
    }
    // 底部右边「保存」: 没存过「保存」, 存过没改「已保存」, 存过又改了「保存修改」
    val saveLabels = mapOf(
        TvSubscribeReviewSaveState.UNSAVED to stringResource(Lang.tv_subscribe_review_dialog_save),
        TvSubscribeReviewSaveState.SAVED to stringResource(Lang.tv_subscribe_review_dialog_saved),
        TvSubscribeReviewSaveState.CHANGED to stringResource(Lang.tv_subscribe_review_dialog_save_changes),
    )
    val saveState = state.saveStateOf(subjectId).takeUnless { sizing } ?: TvSubscribeReviewSaveState.UNSAVED
    val saveLabel = saveLabels.getValue(saveState)
    return TvNativeOptionPanelContent(
        header = TvNativeDialogHeader(name, subtitle = headline.ifEmpty { " " }, trailing = listOf(listChip).takeIf { works.size > 1 }.orEmpty()),
        dots = dots,
        rows = listOf(versionRow) + downloadRows,
        // 一排靠右: 「取消订阅」在「保存」左边, 每一部都有、位置不变
        buttons = listOf(
            TvNativeButtonSpec(TV_SUBSCRIBE_REVIEW_UNSUBSCRIBE, stringResource(Lang.tv_subscribe_unsubscribe), actionEnabled = sizing || details != null && state.saving == null),
            TvNativeButtonSpec(
                TV_SUBSCRIBE_REVIEW_SAVE, saveLabel,
                actionEnabled = sizing || details != null && state.saving == null,
                loading = !sizing && state.saving == subjectId,
                // 照几种字里最长的留宽: 换部、存了以后整排不挪
                widthLabels = saveLabels.values.toList(),
            ),
        ),
        landing = if (sizing) null else TvNativeLanding(
            target = state.landingTarget,
            // 换了一部、新一部没有换之前那一颗 (还没读好、少了「改回自动」之类): 先落「版本」一行
            fallback = listOf(TV_SUBSCRIBE_REVIEW_PIN, TV_SUBSCRIBE_REVIEW_SAVE),
            token = state.landing,
        ),
    )
}

/*
 * 逐部查看弹窗里各行与各颗的 id (原生选项框按 id 报回按了哪一颗); 「下载」一行与「已全选（N 集）›」的见 TvSubscribeDownloadOptions.kt.
 */
private const val TV_SUBSCRIBE_REVIEW_ROW_VERSION = "review-row-version"

/** 「版本」那一颗最宽多少 (长的聚焦时走马灯); 指定了的右边还有「改回自动」 */
private val TV_SUBSCRIBE_REVIEW_VERSION_MAX = 440.dp
private val TV_SUBSCRIBE_REVIEW_VERSION_MAX_PINNED = 320.dp

/** 底部正中那一排翻页圆点 */
internal const val TV_SUBSCRIBE_REVIEW_DOTS = "review-dots"

/** 标题行右边「N 部作品 ›」(开这几部的列表) */
internal const val TV_SUBSCRIBE_REVIEW_LIST = "review-works"
private const val TV_SUBSCRIBE_REVIEW_DOWNLOAD_NOTE = "review-download-reading"

/** 「版本」一行的「指定版本 ›」「改回自动」 */
internal const val TV_SUBSCRIBE_REVIEW_PIN = "review-pin"
internal const val TV_SUBSCRIBE_REVIEW_UNPIN = "review-unpin"

/** 底部「保存」左边的「取消订阅」 */
internal const val TV_SUBSCRIBE_REVIEW_UNSUBSCRIBE = "review-unsubscribe"

/** 「保存」 */
internal const val TV_SUBSCRIBE_REVIEW_SAVE = "review-save"

private val logger = logger<TvSubscribeReviewState>()
