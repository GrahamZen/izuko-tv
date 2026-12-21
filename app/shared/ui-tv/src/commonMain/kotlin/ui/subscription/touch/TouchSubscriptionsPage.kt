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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.network.TmdbEpisodeMedia
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.navigation.getText
import me.him188.ani.app.platform.LocalContext
import me.him188.ani.app.tools.WeekFormatter
import me.him188.ani.app.ui.exploration.TvEpisodeIntroDialog
import me.him188.ani.app.ui.foundation.AsyncImage
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneTab
import me.him188.ani.app.ui.foundation.tv.TouchPhoneStatusBarScrollToTop
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTabStacks
import me.him188.ani.app.ui.foundation.tv.getTvEpisodeMedia
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_subscribe_empty
import me.him188.ani.app.ui.lang.touch_subscribe_feed_all
import me.him188.ani.app.ui.lang.touch_subscribe_feed_empty_body
import me.him188.ani.app.ui.lang.touch_subscribe_feed_empty_title
import me.him188.ani.app.ui.lang.touch_subscribe_feed_episode
import me.him188.ani.app.ui.lang.touch_subscribe_feed_status
import me.him188.ani.app.ui.lang.touch_subscribe_feed_upcoming
import me.him188.ani.app.ui.lang.touch_subscribe_finished_count
import me.him188.ani.app.ui.lang.touch_subscribe_hint
import me.him188.ani.app.ui.lang.touch_subscribe_next
import me.him188.ani.app.ui.lang.touch_subscribe_next_unknown
import me.him188.ani.app.ui.lang.touch_subscribe_notifications_off
import me.him188.ani.app.ui.lang.touch_subscribe_notifications_off_body
import me.him188.ani.app.ui.lang.touch_subscribe_open_settings
import me.him188.ani.app.ui.main.TouchListPullRefreshIndicator
import me.him188.ani.app.ui.main.TouchPhoneCollectionScrollReport
import me.him188.ani.app.ui.main.rememberTouchListPullRefresh
import me.him188.ani.app.ui.main.tvRailInset
import me.him188.ani.app.ui.subject.collection.dayAndClock
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

/**
 * 手机与 iPad 的订阅页 (手机底栏「订阅」那一格), 照 B 站动态: 订着的作品已播、还没看的集, 一集一张 ([TouchFeedCard], 见 [touchFeedItems]),
 * 播得晚的在前; 点「看过」这一张就拿掉。最上面一排订着的作品的头像 (按更新时间排, 见 [TouchFeedSubjectsSection]),
 * 点一个升起只有这一部的面板 ([TouchFeedSubjectPanel]); 那一排右上角的「全部订阅 >」推进订着的全部作品那一页 ([TouchSubscriptionListPage])。
 * 都看完了 (或还没订阅) 时出说明, 下面列接下来要播的两集与「全部订阅」的入口。系统里这个应用的通知关着时, 最上面挂一条「通知已关闭」, 带「去设置打开」。
 * [contentPadding] 由外壳给 (顶上让开顶栏、底下让开底栏); [title] = 页面自己写的大标题 (iPad; 手机上标题在外壳画的顶栏里)。
 */
@Composable
internal fun TouchSubscriptionsPage(contentPadding: PaddingValues, modifier: Modifier = Modifier, title: String? = null) {
    // 这一页直接画在页面底色上 (外面没有 Surface 给字色): 没写颜色的字、图标照 onSurface, 不然深色底上是深色字
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        SubscriptionsFeed(contentPadding, modifier, title)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SubscriptionsFeed(contentPadding: PaddingValues, modifier: Modifier, title: String?) {
    val state by TouchSubscriptions.state.collectAsState()
    val notificationsOff by TouchSubscriptions.notificationsOff.collectAsState()
    val current = state
    if (current == null) {
        Box(modifier.fillMaxSize().padding(contentPadding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val navigator = LocalNavigator.current
    val toaster = LocalToaster.current
    val nsfw = rememberNsfwPolicy()
    val scope = rememberCoroutineScope()
    // 每分钟重算一次 (见 TouchSubscriptions.state), 「几分钟前」跟着走
    val now = remember(current) { Clock.System.now().toEpochMilliseconds() }
    val media = rememberFeedMedia(current.feed, current.infos)
    // 点了头像打开的那一部 (面板); 要去别的页时先收起
    var panel by remember { mutableStateOf<Int?>(null) }
    var actions by remember { mutableStateOf<TouchFeedItem?>(null) }
    actions?.let { item ->
        TouchFeedActionsSheet(
            "${item.subjectTitle} · ${stringResource(Lang.touch_subscribe_feed_episode, item.sort)}",
            onOpenSubject = {
                panel = null
                navigator.navigateSubjectDetails(item.subjectId, placeholder = null)
            },
            onUnsubscribe = { TouchSubscriptions.setSubscribed(item.subjectId, subscribe = false, toaster) },
            onDismiss = { actions = null },
        )
    }
    var comments by remember { mutableStateOf<TouchFeedItem?>(null) }
    comments?.let { item -> TouchEpisodeCommentsSheet(item.episodeId, onDismiss = { comments = null }) }
    var intro by remember { mutableStateOf<TouchFeedItem?>(null) }
    intro?.let { item ->
        current.infos[item.subjectId]?.let { info ->
            TvEpisodeIntroDialog(
                info, item.episodeId, scope,
                onOpenDetails = {
                    intro = null
                    panel = null
                    navigator.navigateSubjectDetails(item.subjectId, placeholder = null)
                },
                onDismiss = { intro = null },
            )
        }
    }
    // 动态里的一张, 页面上与面板里共用
    val card: @Composable (TouchFeedItem, Modifier) -> Unit = { item, cardModifier ->
        TouchFeedCard(
            item = item,
            media = media[item.episodeId],
            obscured = item.nsfw && nsfw.obscuresOwned(item.subjectId),
            nowMillis = now,
            onPlay = {
                panel = null
                navigator.navigateEpisodeDetails(item.subjectId, item.episodeId)
            },
            onMarkWatched = { TouchSubscriptions.markWatched(item.subjectId, item.episodeId, toaster) },
            onOpenComments = { comments = item },
            onOpenIntro = { intro = item },
            onOpenSubject = {
                panel = null
                navigator.navigateSubjectDetails(item.subjectId, placeholder = null)
            },
            onMore = { actions = item },
            modifier = cardModifier,
        )
    }
    panel?.let { subjectId ->
        val subject = current.subjects.firstOrNull { it.subjectId == subjectId }
        if (subject == null) {
            // 面板开着时取消了这一部
            LaunchedEffect(subjectId) { panel = null }
        } else {
            TouchFeedSubjectPanel(
                subjects = current.subjects,
                selected = subjectId,
                title = subject.title,
                subtitle = current.lines.firstOrNull { it.subjectId == subjectId }?.let { subtitleOf(it) },
                notAired = subject.latestAiredMillis == null,
                items = current.feed.filter { it.subjectId == subjectId },
                onSelect = { panel = it },
                onOpenSubject = { id ->
                    panel = null
                    navigator.navigateSubjectDetails(id, placeholder = null)
                },
                onDismiss = { panel = null },
                card = card,
            )
        }
    }
    val listState = rememberLazyListState()
    // 往下拉刷新: 列表跟着往下走, 顶栏下面让出来的那一截出圈 (见 TouchListPullRefresh)
    val refreshing by TouchSubscriptions.refreshing.collectAsState()
    val pullRefresh = rememberTouchListPullRefresh(onRefresh = { TouchSubscriptions.refresh(toaster) }, busy = { refreshing })
    // 点状态栏: 滚回顶上
    TouchPhoneStatusBarScrollToTop(listState)
    // 往上滚了多少报给外壳: 顶上那一行后面的模糊照它淡入 (同追番页)
    TouchPhoneCollectionScrollReport {
        if (listState.firstVisibleItemIndex > 0) Int.MAX_VALUE else listState.firstVisibleItemScrollOffset
    }
    // 已在这一页时再点一下底栏的「订阅」: 不在顶上先滚回顶上, 已在顶上就刷新 (同 B 站动态)
    val tab = LocalTouchPhoneTab.current
    LaunchedEffect(tab, listState) {
        if (tab == null) return@LaunchedEffect
        TouchPhoneTabStacks.scrollToTop.collect { tapped ->
            if (tapped != tab) return@collect
            if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) TouchSubscriptions.refresh(toaster)
            else listState.animateScrollToItem(0)
        }
    }
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = contentPadding,
            overscrollEffect = pullRefresh?.overscroll ?: rememberOverscrollEffect(),
            // 同 B 站动态: 一条一条通栏铺满, 条与条之间露一道页面底色
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (title != null) item(key = "title") { PadHeader(title) }
            if (notificationsOff) item(key = "off") { NotificationsOffBanner(Modifier.padding(horizontal = FEED_SIDE_PADDING)) }
            if (current.subjects.isNotEmpty()) {
                item(key = "subjects") {
                    TouchFeedSubjectsSection(
                        current.subjects,
                        onOpen = { panel = it },
                        onOpenSubject = { navigator.navigateSubjectDetails(it, placeholder = null) },
                        onOpenAll = { navigator.navigate(NavRoutes.SubscriptionList) },
                    )
                }
            }
            if (current.feed.isEmpty()) {
                item(key = "empty") { FeedEmpty(current, now, Modifier.padding(horizontal = FEED_SIDE_PADDING)) }
                return@LazyColumn
            }
            item(key = "status") {
                Text(
                    stringResource(Lang.touch_subscribe_feed_status, current.feed.size),
                    Modifier.padding(horizontal = FEED_SIDE_PADDING),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(current.feed, key = { it.episodeId }) { item -> card(item, Modifier.animateItem()) }
        }
        // 圈画在外壳的顶栏下面 (列表顶上让出了顶栏那一截)
        TouchListPullRefreshIndicator(pullRefresh, top = contentPadding.calculateTopPadding())
    }
}

/**
 * 动态里各集的剧照、片长、TMDB 简介: 每部作品取一次 (同详情页选集卡, 取过的永久缓存, 再取当场就有), 按分集 id 合在一起。
 * 取不到的那部没有剧照 (卡片铺虚化的封面)。动态刷新完 ([TouchSubscriptions.refreshed]) 时, 没取到的那部、有集还没剧照的那部再取一次。
 */
@Composable
private fun rememberFeedMedia(feed: List<TouchFeedItem>, infos: Map<Int, SubjectCollectionInfo>): Map<Int, TmdbEpisodeMedia> {
    val tmdb = remember { GlobalKoin.getOrNull<TmdbImageService>() }
    val settings = remember { GlobalKoin.getOrNull<SettingsRepository>() }
    val bySubject = remember { mutableStateMapOf<Int, Map<Int, TmdbEpisodeMedia>>() }
    if (tmdb == null || settings == null) return emptyMap()
    val refreshed by TouchSubscriptions.refreshed.collectAsState()
    val subjects = remember(feed) { feed.groupBy({ it.subjectId }, { it.episodeId }) }
    for ((subjectId, episodeIds) in subjects) {
        val info = infos[subjectId] ?: continue
        key(subjectId) {
            // 分集数也算: 刷新完计数先到、新分集稍后才从本地库流过来
            LaunchedEffect(subjectId, refreshed, info.episodes.size) {
                val have = bySubject[subjectId]
                if (have != null && episodeIds.all { it in have }) return@LaunchedEffect
                val result = try {
                    tmdb.getTvEpisodeMedia(subjectId, info.subjectInfo, info.episodes, settings)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (result != null) bySubject[subjectId] = result
            }
        }
    }
    return remember(bySubject.toMap()) { buildMap { bySubject.values.forEach { putAll(it) } } }
}

/** iPad 上页面自己写的标题行: 大标题 (手机上标题在外壳画的顶栏里) */
@Composable
private fun PadHeader(title: String) {
    Text(
        title,
        Modifier.fillMaxWidth().padding(start = FEED_SIDE_PADDING + 4.dp, end = FEED_SIDE_PADDING, bottom = 4.dp),
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
    )
}

/**
 * 动态是空的: 还没订阅时说怎么订; 订着但新出的都看完了时说明这里放什么, 下面列接下来最早要播的两集 (点了进详情), 再给「全部订阅」的入口。
 */
@Composable
private fun FeedEmpty(state: TouchSubscriptionsState, now: Long, modifier: Modifier = Modifier) {
    if (state.subscribed.isEmpty()) {
        EmptyHint(modifier.padding(vertical = 48.dp))
        return
    }
    val navigator = LocalNavigator.current
    val nsfw = rememberNsfwPolicy()
    val upcoming = remember(state, now) {
        state.lines
            .filter { !it.finished }
            .mapNotNull { line -> line.next?.airTime?.takeIf { it.instant.toEpochMilliseconds() > now }?.let { line to it.instant } }
            .sortedBy { it.second }
            .take(FEED_UPCOMING_COUNT)
            .map { it.first }
    }
    Column(modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(top = 40.dp, bottom = 28.dp, start = 12.dp, end = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(64.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
            }
            Text(stringResource(Lang.touch_subscribe_feed_empty_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                stringResource(Lang.touch_subscribe_feed_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (upcoming.isNotEmpty()) {
            Text(
                stringResource(Lang.touch_subscribe_feed_upcoming),
                Modifier.padding(start = 8.dp, bottom = 8.dp),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                upcoming.forEachIndexed { index, line ->
                    if (index > 0) HorizontalDivider(Modifier.padding(start = 62.dp))
                    UpcomingRow(
                        line,
                        obscured = line.nsfw && nsfw.obscuresOwned(line.subjectId),
                        onClick = { navigator.navigateSubjectDetails(line.subjectId, placeholder = null) },
                    )
                }
            }
        }
        FilledTonalButton(
            onClick = { navigator.navigate(NavRoutes.SubscriptionList) },
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp).height(48.dp),
        ) {
            Text(stringResource(Lang.touch_subscribe_feed_all, state.subscribed.size))
        }
    }
}

@Composable
private fun UpcomingRow(line: TouchSubscriptionLine, obscured: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(68.dp).clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AsyncImage(
            line.cover, contentDescription = null,
            modifier = Modifier
                .width(34.dp)
                .height(46.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .then(if (obscured) Modifier.blur(8.dp) else Modifier),
            alignment = BiasAlignment(0f, -0.5f),
            contentScale = ContentScale.Crop,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(line.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitleOf(line), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 一行的第二行字: 下一集什么时候 (只知道日期的不写钟点), 播出时刻还不知道, 或已经播完 */
@Composable
internal fun subtitleOf(line: TouchSubscriptionLine): String {
    if (line.finished) return stringResource(Lang.touch_subscribe_finished_count, line.mainCount)
    val next = line.next ?: return stringResource(Lang.touch_subscribe_next_unknown)
    val time = next.airTime?.dayAndClock(TimeZone.currentSystemDefault()) { WeekFormatter.System.format(it) }
        ?: stringResource(Lang.touch_subscribe_next_unknown)
    return stringResource(Lang.touch_subscribe_next, next.sort, time)
}

/** 通知关着: 订阅的作品播出时不会提醒; 「去设置打开」进系统设置里这个应用那一页 */
@Composable
internal fun NotificationsOffBanner(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Row(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.NotificationsOff, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(Lang.touch_subscribe_notifications_off),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                stringResource(Lang.touch_subscribe_notifications_off_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
        Button(
            onClick = { openAppNotificationSettings(context) },
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
        ) {
            Text(stringResource(Lang.touch_subscribe_open_settings))
        }
    }
}

@Composable
internal fun EmptyHint(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Lang.touch_subscribe_empty), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            stringResource(Lang.touch_subscribe_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}


/** 动态空了时列接下来要播的几集 */
private const val FEED_UPCOMING_COUNT = 2

/**
 * iPad 主页侧边栏「订阅」那一页 (见 SubscriptionsPageSlot): 同手机那一页 ([TouchSubscriptionsPage]), 页面自己写大标题;
 * 左边让开侧边栏, 内容限宽居中 (宽屏上一张拉满太大)。
 */
@Composable
internal fun TouchSubscriptionsPadPage(modifier: Modifier = Modifier) {
    val top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    Box(modifier.fillMaxSize().padding(start = tvRailInset()), contentAlignment = Alignment.TopCenter) {
        TouchSubscriptionsPage(
            contentPadding = PaddingValues(top = top + 24.dp, bottom = 32.dp),
            title = MainScreenPage.Subscriptions.getText(),
            modifier = Modifier.widthIn(max = PAD_MAX_WIDTH),
        )
    }
}

internal val PAD_MAX_WIDTH: Dp = 640.dp
