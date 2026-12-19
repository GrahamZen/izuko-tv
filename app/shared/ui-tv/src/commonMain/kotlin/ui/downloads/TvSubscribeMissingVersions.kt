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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.ui.foundation.dialogs.AniDialogSwitch
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCheckItemLook
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeLanding
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListItem
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListNav
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanelContent
import me.him188.ani.app.ui.foundation.tv.nativeview.TvPagerDots
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_change
import me.him188.ani.app.ui.lang.tv_subscribe_choose_version
import me.him188.ani.app.ui.lang.tv_subscribe_missing_list_hint
import me.him188.ani.app.ui.lang.tv_subscribe_missing_list_hint_touch
import me.him188.ani.app.ui.lang.tv_subscribe_review_list_title
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_failed
import org.jetbrains.compose.resources.stringResource

/**
 * 版本列表 ([TvSubscribeVersionListDialog]) 几部一部一页时给的: 列表下面正中的翻页圆点 [dots]; 左右键在一排里到头再按 [onStep] (forward = 下一部, held = 按住的连发);
 * 触屏点了第几个点 [onPage]; 标题行右边「N 部作品 ›」[onList] (开这几部的列表); 一打开焦点落在「N 部作品 ›」上 [landOnList] (从这几部的列表回来).
 */
@Immutable
internal class TvSubscribeVersionPager(
    val dots: TvPagerDots,
    val onStep: (forward: Boolean, held: Boolean) -> Unit,
    val onPage: (index: Int) -> Unit,
    val onList: () -> Unit,
    val landOnList: Boolean = false,
)

/**
 * 「暂时没有版本」里「选择版本…」开的版本列表 (产品设计「通知」): 这一条里查完了没有满足偏好的几部一部一页 ([TvSubscribeVersionPicker], 同订阅详情的「订阅版本」),
 * 列表下面正中一排翻页圆点 (几部里看的是哪一部, 当前那部长条; 只指示, 多于 10 部接「第几 / 共几」); 左右到头换部, 标题行右边「N 部作品 ›」开这几部的列表
 * ([TvSubscribeMissingListBody]), 触屏点哪个点换到哪一部.
 * - 选了一个版本就是指定 (算确认了它, 同订阅详情里选): 它离开这一条、圆点少一个, 转到它后面那一部 (到底从头找), 一部都不剩了关掉;
 *   只剩一部时不翻页 (没有圆点与「N 部作品 ›」).
 *   「自动（照版本偏好）」那一行: 指定过的改回自动 (还是没有满足偏好的, 留在这一条里), 本来就是自动的不改.
 * - 「更改版本偏好」开这一部那一套的偏好 (关掉回到版本列表); 后台查到了版本的、别处指定了的、不再订阅的也离开这一条.
 * 一打开停在 [startSubjectId] (右栏第一部; 不在这一条里了从第一部开始). 用主界面这一层的订阅流程; 流程不在时直接关掉. 按返回 [onDismiss].
 */
@Composable
internal fun TvSubscribeMissingVersionsDialog(startSubjectId: Int, onDismiss: () -> Unit) {
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val flow = LocalTvSubscribeFlow.current
    if (flow == null) {
        LaunchedEffect(Unit) { currentOnDismiss() }
        return
    }
    val model = flow.model
    val scope = flow.scope
    val toaster = LocalToaster.current
    val noticeState by TvSubscribeNoticeSources.state.collectAsState()
    val snapshot by model.snapshot.collectAsState()
    // 只翻查完了没有满足偏好的那几部 (没有能查的集的挑不了版本)
    val items = noticeState?.missing?.filter { it.reason == MissReason.NO_MATCH }
    val state = remember { TvSubscribeMissingPages(startSubjectId) }
    LaunchedEffect(items) { if (items != null) state.onItems(items) }
    LaunchedEffect(state.finished) { if (state.finished) currentOnDismiss() }
    val subjectId = state.current ?: return
    val item = state.items.firstOrNull { it.subjectId == subjectId } ?: return
    val subscribed = snapshot?.of(subjectId)?.takeIf { it.follow } ?: return
    val version = subscribed.subscription.version

    // 点开的那一层与版本列表各是一个窗口 (去做另一件事、大小不一): 换的时候经 AniDialogSwitch 两边都不播动画、不空一下
    AniDialogSwitch(state.layer ?: TvSubscribeMissingVersionsWindow) { shown ->
        when (shown) {
            TvSubscribeMissingLayer.PREFS -> TvSubscribeEditPrefsDialog(subjectId, model, scope, onDismiss = state::back)
            TvSubscribeMissingLayer.LIST -> TvSubscribeMissingListDialog(state)
            else -> {
                val pinned = version.tvSubscribeChoice() is VersionChoice.Pinned
                TvSubscribeVersionPicker(
                    subjectId, item.title,
                    TvVersionCurrent(version.tvSubscribeChoice(), version.inUse),
                    model,
                    heading = stringResource(if (version.decided) Lang.tv_subscribe_change else Lang.tv_subscribe_choose_version),
                    hint = tvSubscribeVersionsHintText(subscribed.subscription),
                    onPick = { picked ->
                        // 选的就是已经指定的 (null): 不用改, 照样算选过
                        if (picked == null) state.picked(subjectId)
                        else scope.launch {
                            // 存上了才算选过 (换到下一部); 没存上 (写不进、这一部已经不订了) 停在这一部, 照实说
                            if (model.setVersion(subjectId, picked)) {
                                state.picked(subjectId)
                                toaster.toast(getStringOffMain(tvSubscribeVersionSetToast(version.mode == VersionMode.PINNED, subscribed.autoDownload), picked.label))
                            } else {
                                toaster.toast(getStringOffMain(Lang.tv_subscribe_review_toast_failed))
                            }
                        }
                    },
                    onAuto = {
                        // 同订阅详情的版本列表 (见 tvSubscribeAutoAgain): 指定的改回自动; 已经是自动的照此刻的偏好重挑 (这里的多半还没有版本)
                        scope.launch { toaster.toast(tvSubscribeAutoAgain(subjectId, item.title, pinned, model).message) }
                    },
                    onDismiss = onDismiss,
                    onEditPrefs = { state.layer = TvSubscribeMissingLayer.PREFS },
                    // 只剩一部时不翻页: 没有圆点、「N 部作品 ›」, 左右不换部
                    pager = if (state.items.size < 2) null else TvSubscribeVersionPager(
                        state.dots(),
                        onStep = state::step,
                        onPage = state::stepTo,
                        onList = state::openList,
                        landOnList = state.fromList,
                    ),
                )
            }
        }
    }
}

/** 「选择版本…」的版本列表本身那个窗口 (见 [TvSubscribeMissingVersionsDialog]; 点开的那一层是 [TvSubscribeMissingLayer]) */
private object TvSubscribeMissingVersionsWindow

/** 「选择版本…」那一层上点开的 (换掉版本列表, 各是一个窗口; 关掉换回来照原样) */
internal enum class TvSubscribeMissingLayer {
    /** 「更改版本偏好」 */
    PREFS,

    /** 标题行右边「N 部作品 ›」开的这几部的列表 */
    LIST,
}

/**
 * 「选择版本…」那一层的状态: 这一次的几部 [items] (一打开时这一条里的, 照右栏的先后; 之后新进来的接在后面; 离开这一条的、这一次选过的不再列)、
 * 看着的那一部 [current]、盖在上面的那一层 [layer]; 一部都不剩了 [finished].
 */
@Stable
internal class TvSubscribeMissingPages(private val start: Int) {
    /** 照先后的几部 (见类注释); 还没读到这一条时为空 */
    var items by mutableStateOf<List<TvSubscribeMissingItem>>(emptyList())
        private set

    var current by mutableStateOf<Int?>(null)
        private set

    var layer by mutableStateOf<TvSubscribeMissingLayer?>(null)

    /** 从这几部的列表回来的 (版本列表一打开焦点落回「N 部作品 ›」, 同确认弹窗); 换了一部就不算 */
    var fromList by mutableStateOf(false)
        private set

    var finished by mutableStateOf(false)
        private set

    /** 作品列表的落点的令牌: 开一次换一次 */
    var listToken by mutableIntStateOf(0)
        private set

    /** 打开以来见过的先后 (离开了的位置还记着: 选过的那一部之后转到它原来后面那一部) */
    private var order: List<Int> = emptyList()

    /** 这一次选过的 (数据层还没把它们拿出这一条时也不再列) */
    private var done: Set<Int> = emptySet()

    /** 这一条此刻是 [list]: 记下, 看着的那一部离开了转到它后面那一部, 一部都不剩了 [finished] */
    fun onItems(list: List<TvSubscribeMissingItem>) {
        order = (order + list.map { it.subjectId }).distinct()
        items = order.mapNotNull { id -> list.firstOrNull { it.subjectId == id }?.takeIf { id !in done } }
        settle(current ?: start)
    }

    /** 落在 [wanted] 上, 它不在了落它后面那一部 (到底从头找); 一部都不剩了 [finished] */
    private fun settle(wanted: Int) {
        val ids = items.map { it.subjectId }
        if (ids.isEmpty()) {
            if (order.isNotEmpty()) finished = true
            return
        }
        if (wanted in ids) {
            current = wanted
            return
        }
        val index = order.indexOf(wanted)
        current = (order.drop(index + 1) + order.take(index.coerceAtLeast(0))).firstOrNull { it in ids } ?: ids.first()
    }

    /** 翻页圆点: 这几部, 当前那部长条 */
    fun dots(): TvPagerDots = TvPagerDots(
        TV_SUBSCRIBE_MISSING_DOTS,
        count = items.size,
        current = items.indexOfFirst { it.subjectId == current }.coerceAtLeast(0),
    )

    /** 左右到头: 换到那一边相邻的一部, 首尾循环; 按住的连发 ([held]) 接着换、到头停住 (见 [tvCarouselTarget]) */
    fun step(forward: Boolean, held: Boolean = false) {
        val index = items.indexOfFirst { it.subjectId == current }
        val target = tvCarouselTarget(index, items.size, if (forward) 1 else -1, held) ?: return
        current = items[target].subjectId
        fromList = false
    }

    /** 触屏点了第 [index] 个点、作品列表里按了第 [index] 部: 换到它 */
    fun stepTo(index: Int) {
        items.getOrNull(index)?.let {
            current = it.subjectId
            fromList = false
        }
    }

    /** 给 [subjectId] 选好了版本: 它离开这几部, 转到它后面那一部 */
    fun picked(subjectId: Int) {
        done = done + subjectId
        items = items.filter { it.subjectId != subjectId }
        settle(subjectId)
    }

    /** 关掉上面那一层, 回到版本列表 */
    fun back() {
        fromList = layer == TvSubscribeMissingLayer.LIST
        layer = null
    }

    /** 开这几部的列表 */
    fun openList() {
        listToken++
        layer = TvSubscribeMissingLayer.LIST
    }
}

/**
 * 「选择版本…」翻页里的作品列表 (标题行右边「N 部作品 ›」开的, 同确认弹窗的作品列表): 三列跳转格, 看着的那一部铺浅主色、焦点落在它上面; 底下一行写焦点那一部
 * 为什么没有版本 ([tvSubscribeMissLine]). 弹窗定高 (照部数多时能长到的最高). 按确定换到那一部、回到版本列表; 按返回回到版本列表.
 */
@Composable
private fun TvSubscribeMissingListDialog(state: TvSubscribeMissingPages) {
    AniCenteredPanelDialog(onDismissRequest = state::back, title = null, maxWidth = TV_SUBSCRIBE_DIALOG_WIDE) {
        TvSubscribeMissingListBody(state)
    }
}

/** 作品列表弹窗里的内容 (原生列表框, 见 [TvSubscribeMissingListDialog]) */
@Composable
internal fun TvSubscribeMissingListBody(state: TvSubscribeMissingPages) {
    val texts = rememberTvSubscribeMissTexts()
    var focused by remember(state) { mutableStateOf<Int?>(null) }
    val items = state.items
    val lineOf = items.firstOrNull { it.subjectId == (focused ?: state.current) }
    val summary = lineOf?.let { item ->
        "${item.title} · ${tvSubscribeMissLine(texts, item.miss ?: VersionMiss(item.atMillis))}"
    }
    val content = TvNativeListPanelContent(
        header = TvNativeDialogHeader(
            stringResource(Lang.tv_subscribe_review_list_title),
            stringResource(if (LocalTvTouchInputEnabled.current) Lang.tv_subscribe_missing_list_hint_touch else Lang.tv_subscribe_missing_list_hint),
        ),
        items = items.map { item ->
            TvNativeListItem.Cell(key = tvSubscribeMissingListKey(item.subjectId), label = item.title, highlighted = item.subjectId == state.current)
        },
        landing = TvNativeLanding(target = state.current?.let(::tvSubscribeMissingListKey), token = state.listToken),
        nav = TvNativeListNav.PICK,
        columns = TV_SUBSCRIBE_MISSING_LIST_COLUMNS,
        look = TvNativeCheckItemLook.DENSE,
        fullHeight = true,
        summary = summary,
    )
    val listener = remember(state) {
        object : TvNativeDialogListener {
            override fun onClick(id: String) {
                val subjectId = missingSubjectOf(id) ?: return
                state.stepTo(state.items.indexOfFirst { it.subjectId == subjectId })
                state.back()
            }

            override fun onFocused(id: String?) {
                focused = id?.let(::missingSubjectOf)
            }
        }
    }
    TvNativeListPanel(content, listener)
}

/** 「选择版本…」翻页里标题下那一排翻页圆点的 id */
internal const val TV_SUBSCRIBE_MISSING_DOTS = "missing-dots"

private const val TV_SUBSCRIBE_MISSING_LIST_PREFIX = "missing-list-"

/** 作品列表里一部那一格的 id */
private fun tvSubscribeMissingListKey(subjectId: Int): String = "$TV_SUBSCRIBE_MISSING_LIST_PREFIX$subjectId"

/** 作品列表里一格的 id 是哪一部; 不是作品那一格为 null */
private fun missingSubjectOf(id: String): Int? = id.removePrefix(TV_SUBSCRIBE_MISSING_LIST_PREFIX).takeIf { it != id }?.toIntOrNull()

/** 作品列表几列 (同确认弹窗的作品列表) */
private const val TV_SUBSCRIBE_MISSING_LIST_COLUMNS = 3
