/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.ui.downloads.LocalTvSubscribeFlow
import me.him188.ani.app.ui.downloads.TvSubscribeFlow
import me.him188.ani.app.ui.foundation.navigation.BackHandlerWithGesture
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneBarInset
import me.him188.ani.app.ui.foundation.tv.TouchTopBarAction
import me.him188.ani.app.ui.foundation.tv.TouchTopBarActions
import me.him188.ani.app.ui.foundation.tv.TouchTopBarLeading
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.platformBackIcon
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.cache_management_enter_selection_mode
import me.him188.ani.app.ui.lang.playback_history_exit_selection
import me.him188.ani.app.ui.lang.playback_history_select_all
import me.him188.ani.app.ui.lang.touch_phone_card_no_episode
import me.him188.ani.app.ui.lang.touch_subscribe_feed_unwatched
import me.him188.ani.app.ui.lang.touch_subscribe_hint
import me.him188.ani.app.ui.lang.touch_subscribe_list_selected
import me.him188.ani.app.ui.lang.touch_subscribe_list_title
import me.him188.ani.app.ui.lang.touch_subscribe_section_airing
import me.him188.ani.app.ui.lang.touch_subscribe_section_finished
import me.him188.ani.app.ui.lang.tv_rail_back
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_ITEM
import me.him188.ani.app.ui.main.TOUCH_PHONE_TITLE_ROW_EDGE_FADE
import me.him188.ani.app.ui.main.TouchListPullRefreshIndicator
import me.him188.ani.app.ui.main.TouchPhoneGlassCircle
import me.him188.ani.app.ui.main.TouchPhoneHeaderEdgeBlur
import me.him188.ani.app.ui.main.TouchPhoneHeaderRow
import me.him188.ani.app.ui.main.rememberTouchListPullRefresh
import me.him188.ani.app.ui.main.touchListShortPull
import me.him188.ani.app.ui.main.touchPhoneHomeHeaderInset
import me.him188.ani.app.ui.main.touchPhoneTopInsets
import me.him188.ani.app.ui.subject.collection.playKeyEpisodeId
import org.jetbrains.compose.resources.stringResource

/**
 * 「全部订阅」(页面导航里的 `NavRoutes.SubscriptionList`; 订阅页「全部订阅 >」与空状态的按钮进来). iPhone、iPad 上由 Swift 画 ([TouchSubscriptionListNative]), 下面画的是安卓手机上的:
 * - 顶上一行左边返回、中间一直写「全部订阅」、右边「选择」; 列表从它下面排起, 内容滚到它后面时垫一层渐隐的模糊 (同追番页顶上)。
 *   部数、没看的集数不在这一页写 (没看的集数标在底栏「订阅」上);
 * - 不做卡片, 分「连载中 / 已完结」两组, 一部一行 ([TouchSubscriptionRow]): 点了进详情, ⋯ 里查看作品 / 取消订阅, 右滑播放 (播哪一集同追番页卡片上的播放键), 左滑取消订阅;
 *   最后一段说明怎么添加。系统里这个应用的通知关着时, 最上面挂一条「通知已关闭」; 下拉刷新 (同订阅页)。
 *
 * 多选 (同播放记录): 点右上「选择」进去, 左上换成退出、中间写已选几部、右上全选与取消订阅; 取消订阅先问一句 (电视上开着自动下载的写明电视会怎样, 见 TouchSubscriptionTvCancel), 确定后所选的一起取消。
 * 返回键先退出多选。底部让开底栏。
 *
 * 选着「播出提醒」的安卓平板上也是这一页: 列表居中, 至多 [LIST_MAX_WIDTH] 宽; 取消一部或几部都照设置「操作前确认 · 取消订阅」([TvSubscribeFlow.unsubscribeAll])。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TouchSubscriptionListPage(navigator: AniNavigator, modifier: Modifier = Modifier) {
    // iPhone、iPad 上这一页由 Swift 画 (系统的列表)
    if (TouchSubscriptionListNative(navigator, modifier)) return
    val state by TouchSubscriptions.state.collectAsState()
    val notificationsOff by TouchSubscriptions.notificationsOff.collectAsState()
    val refreshing by TouchSubscriptions.refreshing.collectAsState()
    val toaster = LocalToaster.current
    val noEpisode = stringResource(Lang.touch_phone_card_no_episode)
    val background = AniThemeDefaults.pageContentBackgroundColor
    val bottom = LocalTouchPhoneBarInset.current
    val listState = rememberLazyListState()
    val haze = rememberHazeState()
    val density = LocalDensity.current
    val headerInset = touchPhoneHomeHeaderInset()
    val fadePx = with(density) { HEADER_BLUR_FADE.toPx() }
    val scrolled by remember { derivedStateOf { if (listState.firstVisibleItemIndex > 0) Float.MAX_VALUE else listState.firstVisibleItemScrollOffset.toFloat() } }

    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(emptySet<Int>()) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<TouchSubscriptionLine?>(null) }
    val subscribed = state?.subscribed.orEmpty()
    // 取消订阅了的 (别处取消、这里批量取消) 从所选里拿掉
    LaunchedEffect(subscribed) { selected = selected.filterTo(HashSet()) { it in subscribed } }
    fun exitSelection() {
        selecting = false
        selected = emptySet()
    }
    BackHandlerWithGesture(enabled = selecting) { exitSelection() }
    val downloadingOnTv = rememberSubscriptionsDownloadingOnTv().orEmpty()
    if (confirming) {
        TouchUnsubscribeSelectedDialog(
            titles = state?.lines.orEmpty().filter { it.subjectId in selected }.map { it.title },
            downloadingOnTv = selected.count { it in downloadingOnTv },
            onConfirm = {
                TouchSubscriptions.unsubscribeAll(selected, toaster)
                confirming = false
                exitSelection()
            },
            onDismiss = { confirming = false },
        )
    }
    val unsubscribe = rememberTouchUnsubscribe()
    val tabletFlow = LocalTvSubscribeFlow.current
    actionsFor?.let { line ->
        TouchFeedActionsSheet(
            line.title,
            onOpenSubject = { navigator.navigateSubjectDetails(line.subjectId, placeholder = null) },
            onUnsubscribe = { unsubscribe(line.subjectId, line.title) },
            onDismiss = { actionsFor = null },
        )
    }
    val selection = ListSelection(
        active = selecting,
        selected = selected,
        onToggle = { id -> selected = if (id in selected) selected - id else selected + id },
    )
    // 往下拉刷新: 列表跟着往下走, 让出来的那一截出圈 (见 TouchListPullRefresh)
    val pullRefresh = rememberTouchListPullRefresh(onRefresh = { TouchSubscriptions.refresh(toaster) }, busy = { refreshing })

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Box(modifier.fillMaxSize().background(background)) {
            Box(Modifier.fillMaxSize().hazeSource(haze)) {
                val current = state
                if (current == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val side = ((maxWidth - LIST_MAX_WIDTH) / 2).coerceAtLeast(0.dp)
                        LazyColumn(
                            Modifier.fillMaxSize().touchListShortPull(pullRefresh),
                            state = listState,
                            // 从顶上一行下面排起 (标题一直写在那一行中间)
                            contentPadding = PaddingValues(start = side, top = headerInset, end = side, bottom = bottom + 24.dp),
                            overscrollEffect = pullRefresh?.overscroll ?: rememberOverscrollEffect(),
                            flingBehavior = tvTouchFlingBehavior(),
                        ) {
                            listContent(
                                current, notificationsOff, background, selection,
                                onOpen = { line -> navigator.navigateSubjectDetails(line.subjectId, placeholder = null) },
                                onMore = { line -> actionsFor = line },
                                onPlay = { line ->
                                    val episodeId = current.infos[line.subjectId]?.playKeyEpisodeId()
                                    if (episodeId == null) toaster.toast(noEpisode) else navigator.navigateEpisodeDetails(line.subjectId, episodeId)
                                },
                                onUnsubscribe = { line -> unsubscribe(line.subjectId, line.title) },
                            )
                        }
                    }
                }
                // 圈画在顶上那一行下面
                TouchListPullRefreshIndicator(pullRefresh, top = headerInset)
            }
            if (selecting) {
                SelectionHeader(
                    count = selected.size,
                    allSelected = subscribed.isNotEmpty() && selected.size == subscribed.size,
                    background = background,
                    haze = haze,
                    onExit = { exitSelection() },
                    onToggleAll = { selected = if (selected.size == subscribed.size) emptySet() else subscribed.toSet() },
                    onUnsubscribe = {
                        if (tabletFlow == null) {
                            confirming = true
                        } else {
                            val titles = state?.lines.orEmpty().associate { it.subjectId to it.title }
                            tabletFlow.unsubscribeAll(selected.associateWith { titles[it].orEmpty() }, toaster) { exitSelection() }
                        }
                    },
                )
            } else {
                HeaderFrame(
                    // 内容滚到顶上一行后面时模糊出来
                    blur = { (scrolled / fadePx).coerceIn(0f, 1f) },
                    background = background,
                    haze = haze,
                    leading = TouchTopBarAction(
                        "back", platformBackIcon(Icons.AutoMirrored.Rounded.ArrowBack), stringResource(Lang.tv_rail_back),
                        onClick = { navigator.popBackStack() },
                    ),
                    actions = listOf(
                        TouchTopBarAction(
                            "select", Icons.Default.Checklist, stringResource(Lang.cache_management_enter_selection_mode),
                            enabled = subscribed.isNotEmpty(), onClick = { selecting = true },
                        ),
                    ),
                    title = stringResource(Lang.touch_subscribe_list_title),
                )
            }
        }
    }
}

/** 列表的多选状态: [active] 在多选里, [selected] 选上的作品; [onToggle] 选上 / 取消一部 */
private class ListSelection(
    val active: Boolean,
    val selected: Set<Int>,
    val onToggle: (Int) -> Unit,
)

private fun LazyListScope.listContent(
    state: TouchSubscriptionsState,
    notificationsOff: Boolean,
    background: Color,
    selection: ListSelection,
    onOpen: (TouchSubscriptionLine) -> Unit,
    onMore: (TouchSubscriptionLine) -> Unit,
    onPlay: (TouchSubscriptionLine) -> Unit,
    onUnsubscribe: (TouchSubscriptionLine) -> Unit,
) {
    if (notificationsOff) {
        item(key = "off") { NotificationsOffBanner(Modifier.padding(horizontal = ROW_SIDE_PADDING, vertical = 8.dp)) }
    }
    if (state.subscribed.isEmpty()) {
        item(key = "empty") { EmptyHint(Modifier.padding(horizontal = ROW_SIDE_PADDING, vertical = 48.dp)) }
        return
    }
    val unwatched = state.subjects.associate { it.subjectId to it.unwatched }
    val (finished, airing) = state.lines.partition { it.finished }
    val row: @Composable (TouchSubscriptionLine, Boolean) -> Unit = { line, divider ->
        val nsfw = rememberNsfwPolicy()
        val count = unwatched[line.subjectId] ?: 0
        TouchSubscriptionRow(
            title = line.title,
            subtitle = subtitleOf(line),
            cover = line.cover,
            obscured = line.nsfw && nsfw.obscuresOwned(line.subjectId),
            unwatched = if (count > 0) stringResource(Lang.touch_subscribe_feed_unwatched, count) else null,
            divider = divider,
            background = background,
            selecting = selection.active,
            selected = line.subjectId in selection.selected,
            onOpen = { onOpen(line) },
            onMore = { onMore(line) },
            onToggle = { selection.onToggle(line.subjectId) },
            onPlay = { onPlay(line) },
            onUnsubscribe = { onUnsubscribe(line) },
        )
    }
    section("airing", { stringResource(Lang.touch_subscribe_section_airing) }, airing, row)
    section("finished", { stringResource(Lang.touch_subscribe_section_finished) }, finished, row)
    item(key = "hint") {
        Text(
            stringResource(Lang.touch_subscribe_hint),
            Modifier.fillMaxWidth().padding(start = ROW_SIDE_PADDING, end = ROW_SIDE_PADDING, top = 20.dp),
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 一组: 组名 ([title]) 与这一组的行; 一组的最后一行不画分隔线 */
private fun LazyListScope.section(
    key: String,
    title: @Composable () -> String,
    lines: List<TouchSubscriptionLine>,
    row: @Composable (TouchSubscriptionLine, Boolean) -> Unit,
) {
    if (lines.isEmpty()) return
    item(key = key) {
        Text(
            title(),
            Modifier.fillMaxWidth().padding(start = ROW_SIDE_PADDING, end = ROW_SIDE_PADDING, top = 20.dp, bottom = 4.dp),
            fontSize = 20.sp,
            lineHeight = 25.sp,
            fontWeight = FontWeight.Bold,
        )
    }
    itemsIndexed(lines, key = { _, line -> line.subjectId }) { index, line -> row(line, index < lines.lastIndex) }
}

/** 多选时顶上一行: 左边退出, 中间「已选择 N 部」, 右边全选 (全选上了换成全不选) 与取消订阅 (一部没选时灰着); 后面的模糊一直垫满 */
@Composable
private fun SelectionHeader(
    count: Int,
    allSelected: Boolean,
    background: Color,
    haze: HazeState,
    onExit: () -> Unit,
    onToggleAll: () -> Unit,
    onUnsubscribe: () -> Unit,
) {
    HeaderFrame(
        blur = { 1f },
        background = background,
        haze = haze,
        leading = TouchTopBarAction("exit-selection", Icons.Rounded.Close, stringResource(Lang.playback_history_exit_selection), onClick = onExit),
        actions = listOf(
            TouchTopBarAction(
                "select-all", if (allSelected) Icons.Default.Deselect else Icons.Default.SelectAll,
                stringResource(Lang.playback_history_select_all), onClick = onToggleAll,
            ),
            TouchTopBarAction(
                "unsubscribe", Icons.Rounded.NotificationsOff, stringResource(Lang.tv_subscribe_unsubscribe),
                enabled = count > 0, onClick = onUnsubscribe,
            ),
        ),
        title = stringResource(Lang.touch_subscribe_list_selected, count),
    )
}

/**
 * 顶上一行的架子: 后面一层渐隐模糊 (同追番页顶上, 糊列表那一层 [haze]、垫 [background], 照 [blur] 0~1 出来), 左边 [leading]、右边 [actions]
 * (手机上照 iOS 画, iOS 26 起交给系统; 别处画同底栏的玻璃圆钮), 中间 [title]。[blur] 在绘制前读。
 */
@Composable
private fun HeaderFrame(
    blur: () -> Float,
    background: Color,
    haze: HazeState,
    leading: TouchTopBarAction,
    actions: List<TouchTopBarAction>,
    title: String,
) {
    Box(Modifier.fillMaxWidth()) {
        TouchPhoneHeaderEdgeBlur(
            Modifier.fillMaxWidth().height(touchPhoneHomeHeaderInset() + HEADER_BLUR_EXTRA),
            blur, background, haze, TOUCH_PHONE_TITLE_ROW_EDGE_FADE,
        )
        TouchPhoneHeaderRow(Modifier.windowInsetsPadding(touchPhoneTopInsets)) {
            Box(Modifier.widthIn(min = TOUCH_PHONE_HEADER_ITEM), contentAlignment = Alignment.CenterStart) {
                TouchTopBarLeading(leading) { GlassButton(leading) }
            }
            Text(
                title,
                Modifier.weight(1f),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.widthIn(min = TOUCH_PHONE_HEADER_ITEM), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TouchTopBarActions(actions) { actions.forEach { GlassButton(it) } }
            }
        }
    }
}

/** 不是交给系统画时顶上的一颗按钮 (安卓): 同手机上的玻璃圆钮 */
@Composable
private fun GlassButton(action: TouchTopBarAction) {
    TouchPhoneGlassCircle(onClick = { if (action.enabled) action.onClick() }, onClickLabel = action.label) {
        Icon(
            action.icon,
            contentDescription = action.label,
            tint = LocalContentColor.current.copy(alpha = if (action.enabled) 1f else 0.38f),
        )
    }
}

/** 列表至多这么宽, 屏幕更宽时居中 (平板) */
private val LIST_MAX_WIDTH = 720.dp

/** 内容滚到顶上一行后面多少时模糊全出来 */
private val HEADER_BLUR_FADE = 24.dp

/** 模糊比顶上一行多往下伸的那一截 (在这里淡没) */
private val HEADER_BLUR_EXTRA = 16.dp
