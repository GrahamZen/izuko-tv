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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Subscriptions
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.ui.foundation.LocalWindowDensity
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.rememberPlacedInWindow
import me.him188.ani.app.ui.foundation.trackPlacement
import me.him188.ani.app.ui.foundation.tv.TvPosterWallTheme
import me.him188.ani.app.ui.foundation.tv.tvPosterWallBackground
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior
import me.him188.ani.app.ui.foundation.tv.wall.CardPreview
import me.him188.ani.app.ui.foundation.tv.wall.CardPreviewTarget
import me.him188.ani.app.ui.foundation.tv.wall.rememberCoverCardPreview
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_subscribe_feed_everything
import me.him188.ani.app.ui.lang.touch_subscribe_feed_unwatched
import me.him188.ani.app.ui.lang.touch_subscribe_list_title
import me.him188.ani.app.ui.lang.touch_subscribe_summary
import me.him188.ani.app.ui.lang.touch_subscribe_summary_note
import me.him188.ani.app.ui.main.TouchGroupedTheme
import me.him188.ani.app.ui.main.TouchListPullRefreshIndicator
import me.him188.ani.app.ui.main.rememberTouchListPullRefresh
import me.him188.ani.app.ui.main.touchListShortPull
import me.him188.ani.app.ui.main.tvRailInset
import me.him188.ani.app.ui.main.tvRailInsetPending
import org.jetbrains.compose.resources.stringResource

/**
 * iPad 主页侧边栏「订阅」那一页 (见 SubscriptionsPageSlot), 照 B 站平板版的动态分两栏, 整块在整个屏幕上居中 (放不下时挨着侧边栏, 见 [padFeedStart]; 横屏上侧边栏展开收起时多半不用挪):
 * - 顶上一行: 一共订了几部、几部在连载, 下面一句这一页做什么; 右边「全部订阅 >」推进手机上也用的那一页 (系统的列表, 能搜索、批量取消, 见 [TouchSubscriptionListPage]);
 * - 左栏: 第一行「全部动态」, 下面订着的作品一部一行 (最近播出新集的在前), 头像上的点是有没看的集, 第二行写下一集什么时候;
 * - 右栏: 手机上那一页的动态, 一集一条 ([TouchFeedCard]), 点「看过」才拿掉; 点了左边一部只剩它的集, 顶上多一条它的名字 (点了进作品).
 * 字号、头像与栏宽照 B 站平板版的截图量 (单位 pt), 按窗口本身的 density 画, 不乘界面缩放 —— 底部面板与「全部订阅」那一页 (系统的字号) 也不乘.
 * 两栏各滚各的. 分屏窄到放不下两栏 (见 [padFeedColumns]) 时是手机那一页 ([TouchSubscriptionsPage]). 一部都没订时正中说怎么订.
 */
@Composable
internal fun TouchSubscriptionsPadPage(modifier: Modifier = Modifier) {
    val state by TouchSubscriptions.state.collectAsState()
    val notificationsOff by TouchSubscriptions.notificationsOff.collectAsState()
    // 侧边栏占的宽与展开 / 收起途中还差多少过渡完: 乘过界面缩放 (同侧边栏), 换成窗口本身的 density 再交进去
    val insetPx = with(LocalDensity.current) { tvRailInset().toPx() }
    val pendingPx = with(LocalDensity.current) { tvRailInsetPending().toPx() }
    Box(modifier.fillMaxSize()) {
        PadTheme {
            CompositionLocalProvider(
                LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                LocalDensity provides LocalWindowDensity.current,
            ) {
                with(LocalDensity.current) { PadContent(state, notificationsOff, inset = insetPx.toDp(), pending = pendingPx.toDp()) }
            }
        }
    }
}

/**
 * [TouchSubscriptionsPadPage] 的画面, 铺满整屏; [inset] 是侧边栏此刻占掉的宽, [pending] 是过渡完还要占掉多宽 (收起途中为负):
 * 分不分两栏照过渡完的宽定, 途中只跟着缩放, 不来回换
 */
@Composable
internal fun PadContent(state: TouchSubscriptionsState?, notificationsOff: Boolean, inset: Dp, pending: Dp) {
    val top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    // 自己铺底 (外壳那一层是卡片墙页的底), 一直铺到侧边栏底下
    BoxWithConstraints(Modifier.fillMaxSize().background(tvPosterWallBackground())) {
        val columns = padFeedColumns(maxWidth - inset)
        // 那一整块 (两栏; 没有两栏时是侧边栏右边剩下的) 的位置
        val total = columns?.total ?: (maxWidth - inset - PAD_SIDE_MARGIN * 2)
        val block = Modifier.padding(start = padFeedStart(maxWidth, inset, total)).width(total)
        when {
            state == null -> Box(block.fillMaxHeight(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            state.subscribed.isEmpty() -> Box(block.fillMaxHeight(), contentAlignment = Alignment.Center) { EmptyHint(Modifier.padding(horizontal = 12.dp)) }
            padFeedColumns(maxWidth - inset - pending) == null -> TouchSubscriptionsPage(
                contentPadding = PaddingValues(top = top + PAD_TOP, bottom = bottom + PAD_BOTTOM),
                modifier = Modifier.padding(start = inset),
                header = {
                    // 「全部订阅」在下面头像那一排上
                    PadSummary(state, onOpenAll = null, Modifier.padding(start = FEED_SIDE_PADDING + 4.dp, end = FEED_SIDE_PADDING))
                },
            )

            else -> {
                val navigator = LocalNavigator.current
                val now = rememberFeedNow(state)
                TouchSubscriptionsPadColumns(
                    state = state,
                    now = now,
                    notificationsOff = notificationsOff,
                    columns = columns ?: PadFeedColumns(PAD_LEFT_MIN, PAD_RIGHT_MIN),
                    card = rememberTouchFeedCard(state, now),
                    onOpenSubject = { navigator.navigateSubjectDetails(it, placeholder = null) },
                    onOpenAll = { navigator.navigate(NavRoutes.SubscriptionList) },
                    contentBottom = bottom + PAD_BOTTOM,
                    modifier = block.padding(top = top + PAD_TOP),
                )
            }
        }
    }
}

/**
 * 这一页的配色: 分组列表那一类 (同手机上的订阅页, 浅色 #F2F2F7 底加白色的卡片, 见 [TouchGroupedTheme]);
 * 次要的字与图标 (时间、说明、卡片底下那一排) 是正文色六成 (同 Apple 的 LabelSecondary)
 */
@Composable
internal fun PadTheme(content: @Composable () -> Unit) {
    TvPosterWallTheme {
        TouchGroupedTheme {
            val base = MaterialTheme.colorScheme
            val scheme = remember(base) { base.copy(onSurfaceVariant = base.onSurface.copy(alpha = 0.6f)) }
            MaterialTheme(colorScheme = scheme, content = content)
        }
    }
}

/** 两栏的宽 ([left] 订着的作品, [right] 动态) */
internal data class PadFeedColumns(val left: Dp, val right: Dp) {
    val total: Dp get() = left + right
}

/**
 * [available] (侧边栏右边的宽) 里两栏各多宽: 合起来至多 [PAD_TOTAL_MAX], 两边至少留 [PAD_SIDE_MARGIN]; 左栏约占四分之一, 不窄于 [PAD_LEFT_MIN].
 * 右栏放不下 [PAD_RIGHT_MIN] 时为 null (分屏很窄: 换成手机那一页). 随 [available] 连续变化, 侧边栏展开 / 收起途中不跳.
 */
internal fun padFeedColumns(available: Dp): PadFeedColumns? {
    val total = min(PAD_TOTAL_MAX, available - PAD_SIDE_MARGIN * 2)
    val left = maxOf(PAD_LEFT_MIN, total * PAD_LEFT_FRACTION)
    return PadFeedColumns(left, total - left).takeIf { it.right >= PAD_RIGHT_MIN }
}

/** 宽 [total] 的那一块左边从哪里起: 在整个屏幕 ([width]) 上居中, 会压到侧边栏 ([inset]) 时挨着它 (留 [PAD_SIDE_MARGIN]) */
internal fun padFeedStart(width: Dp, inset: Dp, total: Dp): Dp = max(inset + PAD_SIDE_MARGIN, (width - total) / 2)

/** [TouchSubscriptionsPadPage] 两栏的画面 ([state] 里至少订着一部); [card] 画动态里的一条 */
@Composable
internal fun TouchSubscriptionsPadColumns(
    state: TouchSubscriptionsState,
    now: Long,
    notificationsOff: Boolean,
    columns: PadFeedColumns,
    card: @Composable (TouchFeedItem, Modifier) -> Unit,
    onOpenSubject: (Int) -> Unit,
    onOpenAll: () -> Unit,
    contentBottom: Dp,
    modifier: Modifier = Modifier,
) {
    // 左栏选着哪一部, null = 全部动态; 选着的取消了订阅就回到全部
    var chosen by rememberSaveable { mutableStateOf<Int?>(null) }
    val selected = chosen?.takeIf { id -> state.subjects.any { it.subjectId == id } }
    LaunchedEffect(selected) { if (chosen != selected) chosen = selected }
    val page = tvPosterWallBackground()
    val cardColor = MaterialTheme.colorScheme.surfaceContainerLow
    Column(modifier.width(columns.total).fillMaxHeight()) {
        PadSummary(state, onOpenAll, Modifier.padding(start = 4.dp))
        Row(Modifier.fillMaxWidth().weight(1f).padding(top = 12.dp)) {
            PadSubjects(
                state, selected, onSelect = { chosen = it }, onOpenSubject = onOpenSubject,
                // 左栏的底在页面与卡片之间, 选着的那一行同右栏的卡片一色, 两边连成一片
                background = lerp(page, cardColor, 0.5f),
                selectedBackground = cardColor,
                contentBottom = contentBottom,
                modifier = Modifier.width(columns.left),
            )
            CompositionLocalProvider(LocalFeedTextSize provides FeedTextSize.Pad) {
                PadFeed(state, selected, now, notificationsOff, card, onOpenSubject, contentBottom, Modifier.width(columns.right))
            }
        }
    }
}

/** 顶上一行: 订了几部、几部在连载 (同「全部订阅」里「连载中」那一组: 没完结的都算), 下面一句说明; 右边「全部订阅 >」([onOpenAll], null = 不给) */
@Composable
private fun PadSummary(state: TouchSubscriptionsState, onOpenAll: (() -> Unit)?, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(Lang.touch_subscribe_summary, state.subscribed.size, state.lines.count { !it.finished }),
                fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(Lang.touch_subscribe_summary_note),
                fontSize = 13.sp, lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (onOpenAll != null) {
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpenAll).heightIn(min = 44.dp).padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(Lang.touch_subscribe_list_title), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null,
                    Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 左栏: 「全部动态」与订着的作品, 一行一个 */
@Composable
private fun PadSubjects(
    state: TouchSubscriptionsState,
    selected: Int?,
    onSelect: (Int?) -> Unit,
    onOpenSubject: (Int) -> Unit,
    background: Color,
    selectedBackground: Color,
    contentBottom: Dp,
    modifier: Modifier = Modifier,
) {
    val lines = remember(state.lines) { state.lines.associateBy { it.subjectId } }
    val nsfw = rememberNsfwPolicy()
    LazyColumn(
        modifier.fillMaxHeight().clip(RoundedCornerShape(topStart = PAD_CORNER)).background(background),
        contentPadding = PaddingValues(bottom = contentBottom),
        flingBehavior = tvTouchFlingBehavior(),
    ) {
        item(key = "all") {
            PadSubjectRow(
                title = stringResource(Lang.touch_subscribe_feed_everything),
                subtitle = stringResource(Lang.touch_subscribe_feed_unwatched, state.feed.size),
                background = if (selected == null) selectedBackground else background,
                selected = selected == null,
                onClick = { onSelect(null) },
            ) {
                Box(Modifier.size(PAD_AVATAR).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Subscriptions, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
        items(state.subjects, key = { it.subjectId }) { subject ->
            val obscured = subject.nsfw && nsfw.obscuresOwned(subject.subjectId)
            val unwatched = if (subject.unwatched > 0) stringResource(Lang.touch_subscribe_feed_unwatched, subject.unwatched) else null
            val onClick = { onSelect(subject.subjectId) }
            // 整行长按出这部的系统预览与菜单 (从头像抬起, 同长按海报卡); 点预览进详情页
            val strip = rememberPlacedInWindow()
            val preview = rememberCoverCardPreview(
                CardPreview(CardPreviewTarget.Subject(subject.subjectId), subject.title, unwatched.orEmpty(), subject.cover, obscured),
                CircleShape,
                onClick = onClick,
                onOpen = { onOpenSubject(subject.subjectId) },
                hitArea = strip,
            )
            val rowColor = if (selected == subject.subjectId) selectedBackground else background
            PadSubjectRow(
                title = subject.title,
                subtitle = lines[subject.subjectId]?.let { subtitleOf(it) },
                background = rowColor,
                selected = selected == subject.subjectId,
                onClick = preview?.onClick ?: onClick,
                description = unwatched,
                modifier = Modifier.animateItem().trackPlacement(strip),
            ) {
                Box(Modifier.size(PAD_AVATAR)) {
                    TouchSubscriptionCover(subject.cover, obscured, CircleShape, Modifier.fillMaxSize().then(preview?.imageModifier ?: Modifier))
                    if (subject.unwatched > 0) {
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .size(13.dp)
                                .background(rowColor, CircleShape)
                                .padding(2.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PadSubjectRow(
    title: String,
    subtitle: String?,
    background: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    avatar: @Composable () -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(PAD_ROW_HEIGHT)
            .background(background)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                description?.let { contentDescription = it }
            }
            .padding(start = 12.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        avatar()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title, fontSize = 12.sp, lineHeight = 17.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    subtitle, fontSize = 11.sp, lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 右栏: 全部动态 ([selected] 为 null) 或选着的那一部的集; 下拉刷新, 点状态栏或侧边栏的「订阅」滚回顶上 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PadFeed(
    state: TouchSubscriptionsState,
    selected: Int?,
    now: Long,
    notificationsOff: Boolean,
    card: @Composable (TouchFeedItem, Modifier) -> Unit,
    onOpenSubject: (Int) -> Unit,
    contentBottom: Dp,
    modifier: Modifier = Modifier,
) {
    val toaster = LocalToaster.current
    val refreshing by TouchSubscriptions.refreshing.collectAsState()
    // 看了一部再回到全部动态时停在原来的地方; 换一部从它最上面看起
    val everything = rememberLazyListState()
    key(selected) {
        val listState = if (selected == null) everything else rememberLazyListState()
        val pullRefresh = rememberTouchListPullRefresh(onRefresh = { TouchSubscriptions.refresh(toaster) }, busy = { refreshing })
        TouchSubscriptionsScrollToTopEffect(listState) { pullRefresh?.refreshWithIndicator() ?: TouchSubscriptions.refresh(toaster) }
        val subject = selected?.let { id -> state.subjects.firstOrNull { it.subjectId == id } }
        val feed = if (selected == null) state.feed else state.feed.filter { it.subjectId == selected }
        Box(modifier.fillMaxHeight().clip(RoundedCornerShape(topEnd = PAD_CORNER))) {
            LazyColumn(
                Modifier.fillMaxSize().touchListShortPull(pullRefresh),
                state = listState,
                contentPadding = PaddingValues(bottom = contentBottom),
                overscrollEffect = pullRefresh?.overscroll ?: rememberOverscrollEffect(),
                flingBehavior = tvTouchFlingBehavior(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (notificationsOff) item(key = "off") { NotificationsOffBanner(Modifier.padding(start = 8.dp)) }
                if (subject != null) {
                    item(key = "subject") {
                        PadSubjectHeader(subject.title, state.lines.firstOrNull { it.subjectId == subject.subjectId }) { onOpenSubject(subject.subjectId) }
                    }
                }
                if (feed.isEmpty()) {
                    item(key = "empty") {
                        if (subject == null) {
                            FeedEmpty(state, now, Modifier.padding(horizontal = 40.dp, vertical = 48.dp), brief = true)
                        } else {
                            FeedSubjectDone(
                                notAired = subject.latestAiredMillis == null,
                                onOpenSubject = { onOpenSubject(subject.subjectId) },
                                Modifier.padding(horizontal = FEED_SIDE_PADDING, vertical = 72.dp),
                            )
                        }
                    }
                }
                items(feed, key = { it.episodeId }) { item -> card(item, Modifier.animateItem()) }
            }
            TouchListPullRefreshIndicator(pullRefresh, top = 0.dp)
        }
    }
}

/** 右栏只看一部时顶上的一条: 番名与下一集什么时候 ([line]), 点了进作品 ([onOpen]) */
@Composable
private fun PadSubjectHeader(title: String, line: TouchSubscriptionLine?, onOpen: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onOpen)
            .padding(horizontal = FEED_SIDE_PADDING, vertical = 10.dp),
    ) {
        Text(title, fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (line != null) {
            Text(
                subtitleOf(line), fontSize = 12.sp, lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val PAD_TOTAL_MAX = 912.dp
private const val PAD_LEFT_FRACTION = 228f / 912f
private val PAD_LEFT_MIN = 200.dp
private val PAD_RIGHT_MIN = 340.dp
private val PAD_SIDE_MARGIN = 12.dp
private val PAD_CORNER = 12.dp

/** 内容离安全区上下各多远 */
private val PAD_TOP = 12.dp
private val PAD_BOTTOM = 32.dp

private val PAD_ROW_HEIGHT = 64.dp
private val PAD_AVATAR = 40.dp
