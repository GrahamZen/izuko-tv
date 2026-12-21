/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import me.him188.ani.app.ui.foundation.AsyncImage
import me.him188.ani.app.ui.foundation.dialogs.AniDialog
import me.him188.ani.app.ui.foundation.dialogs.DialogWindowDimAmount
import me.him188.ani.app.ui.foundation.dialogs.PlatformDialogProperties
import me.him188.ani.app.ui.foundation.effects.DialogSystemBarsAppearance
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.tv.tvPosterWallBackground
import me.him188.ani.app.ui.foundation.tv.wall.CardPreview
import me.him188.ani.app.ui.foundation.tv.wall.CardPreviewTarget
import me.him188.ani.app.ui.foundation.tv.wall.rememberCoverCardPreview
import me.him188.ani.app.ui.foundation.widgets.windowSizeCap
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_subscribe_feed_open_subject
import me.him188.ani.app.ui.lang.touch_subscribe_feed_recent
import me.him188.ani.app.ui.lang.touch_subscribe_feed_subject_done
import me.him188.ani.app.ui.lang.touch_subscribe_feed_subject_not_aired
import me.him188.ani.app.ui.lang.touch_subscribe_feed_unwatched
import me.him188.ani.app.ui.lang.touch_subscribe_list_close
import me.him188.ani.app.ui.lang.touch_subscribe_list_title
import org.jetbrains.compose.resources.stringResource

/**
 * 动态最上面的一段 (照 B 站动态的「最常访问」): 标题「最近更新」, 右边「全部订阅 >」([onOpenAll]); 下面一排头像 ([TouchFeedSubjectRow]),
 * 点一个从底下升起这一部的面板 ([onOpen], 见 [TouchFeedSubjectPanel]); 长按出这部的预览, 点预览进详情页 ([onOpenSubject]).
 */
@Composable
internal fun TouchFeedSubjectsSection(
    subjects: List<TouchFeedSubject>,
    onOpen: (Int) -> Unit,
    onOpenSubject: (Int) -> Unit,
    onOpenAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(top = 10.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = FEED_SIDE_PADDING, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Lang.touch_subscribe_feed_recent), Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpenAll).padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(Lang.touch_subscribe_list_title), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null,
                    Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        TouchFeedSubjectRow(subjects, selected = null, onSelect = onOpen, onOpenSubject = onOpenSubject, Modifier.padding(top = 6.dp))
    }
}

/**
 * 一排头像, 左右滑: 一部一个圆头像 (封面), 下面番名 (至多两行); 有没看的集 ([TouchFeedSubject.unwatched]) 的右下角一个主题色的点。
 * [selected] 是面板里正看着的那部 (页面上的那一排为 null): 头像放大一点, 下面一个小三角 (颜色 [notch]) 指着面板, 换了就滚到正中。
 * [background] 是这一排底下的颜色 (点外面那一圈照它, 跟头像隔开)。
 * 平台接了系统菜单时 (iPhone、iPad) 长按头像出这部的预览与菜单 (同海报卡), 点预览进详情页 ([onOpenSubject])。
 */
@Composable
internal fun TouchFeedSubjectRow(
    subjects: List<TouchFeedSubject>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    onOpenSubject: (Int) -> Unit,
    modifier: Modifier = Modifier,
    notch: Color? = null,
    background: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    state: LazyListState = rememberLazyListState(),
) {
    val nsfw = rememberNsfwPolicy()
    val itemWidth = with(LocalDensity.current) { AVATAR_ITEM_WIDTH.roundToPx() }
    var centered by remember { mutableStateOf(false) }
    LaunchedEffect(selected) {
        val index = subjects.indexOfFirst { it.subjectId == selected }
        if (index < 0) return@LaunchedEffect
        // 第一次 (面板刚打开) 等量出宽度再直接摆正; 之后换一部滑过去
        val viewport = snapshotFlow { state.layoutInfo.viewportSize.width }.first { it > 0 }
        val offset = -(viewport - itemWidth) / 2
        if (centered) state.animateScrollToItem(index, offset) else state.scrollToItem(index, offset)
        centered = true
    }
    LazyRow(
        modifier.fillMaxWidth(),
        state = state,
        contentPadding = PaddingValues(horizontal = 6.dp),
    ) {
        items(subjects, key = { it.subjectId }) { subject ->
            SubjectAvatar(
                subject,
                selected = subject.subjectId == selected,
                obscured = subject.nsfw && nsfw.obscuresOwned(subject.subjectId),
                notch = notch,
                background = background,
                onClick = { onSelect(subject.subjectId) },
                onOpen = { onOpenSubject(subject.subjectId) },
            )
        }
    }
}

@Composable
private fun SubjectAvatar(
    subject: TouchFeedSubject,
    selected: Boolean,
    obscured: Boolean,
    notch: Color?,
    background: Color,
    onClick: () -> Unit,
    onOpen: () -> Unit,
) {
    val scale by animateFloatAsState(if (selected) SELECTED_SCALE else 1f)
    val unwatched = if (subject.unwatched > 0) stringResource(Lang.touch_subscribe_feed_unwatched, subject.unwatched) else null
    // 长按出系统的预览 (从圆头像抬起); 点头像等系统的结果再算点 (见 rememberCoverCardPreview)
    val cardPreview = rememberCoverCardPreview(
        CardPreview(CardPreviewTarget.Subject(subject.subjectId), subject.title, unwatched.orEmpty(), subject.cover, obscured),
        CircleShape,
        onClick = onClick,
        onOpen = onOpen,
    )
    Column(
        Modifier
            .width(AVATAR_ITEM_WIDTH)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = cardPreview?.onClick ?: onClick)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                unwatched?.let { contentDescription = it }
            }
            .padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(AVATAR_SIZE).graphicsLayer { scaleX = scale; scaleY = scale }) {
            AsyncImage(
                subject.cover, contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .then(cardPreview?.imageModifier ?: Modifier)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .then(if (obscured) Modifier.blur(8.dp) else Modifier),
                alignment = BiasAlignment(0f, -0.6f),
                contentScale = ContentScale.Crop,
            )
            if (subject.unwatched > 0) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 2.dp, bottom = 2.dp)
                        .size(11.dp)
                        .background(background, CircleShape)
                        .padding(2.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                )
            }
        }
        Text(
            subject.title,
            Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp),
            fontSize = 12.sp,
            lineHeight = 15.sp,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (notch != null) {
            // 小三角: 选中的那个指着下面的面板, 别的留出同样的高度
            Canvas(Modifier.padding(top = 4.dp).size(16.dp, 8.dp)) {
                if (!selected) return@Canvas
                val path = Path().apply {
                    moveTo(0f, size.height)
                    lineTo(size.width / 2, 0f)
                    lineTo(size.width, size.height)
                    close()
                }
                drawPath(path, notch)
            }
        }
    }
}

/**
 * 点了头像升起的那一部的面板 (照 B 站动态点头像): 整屏盖住页面与底栏, 上面还是那一排头像 (点别的换一部), 下面从底下升起的面板,
 * 顶上番名、下一集什么时候 ([subtitle]) 与关闭, 里面是这部已播、没看的集 ([items], 每一张用页面那套 [card])。
 * 都看完了写一句 (还没开播的 [notAired] 写「尚未开播」), 给「查看作品」([onOpenSubject])。关闭 (右上角、返回键) 时面板往下收、背景淡出, 收完 [onDismiss];
 * 要去别的页时由调用方直接 [onDismiss] (不等动画)。
 */
@Composable
internal fun TouchFeedSubjectPanel(
    subjects: List<TouchFeedSubject>,
    selected: Int,
    title: String,
    subtitle: String?,
    notAired: Boolean,
    items: List<TouchFeedItem>,
    onSelect: (Int) -> Unit,
    onOpenSubject: (Int) -> Unit,
    onDismiss: () -> Unit,
    card: @Composable (TouchFeedItem, Modifier) -> Unit,
) {
    val visible = remember { MutableTransitionState(false) }
    var closing by remember { mutableStateOf(false) }
    visible.targetState = !closing
    LaunchedEffect(visible.isIdle, visible.currentState) {
        if (closing && visible.isIdle && !visible.currentState) onDismiss()
    }
    AniDialog(
        onDismissRequest = { closing = true },
        properties = PlatformDialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            usePlatformInsets = false,
            scrimColor = Color.Transparent,
            animateTransition = false,
        ),
    ) {
        DialogWindowDimAmount(0f)
        val scheme = MaterialTheme.colorScheme
        // 底色同订阅页 (条与条之间露的那一道), 面板顶上一截与每条一样是 surfaceContainerLow, 小三角照它
        val page = tvPosterWallBackground()
        DialogSystemBarsAppearance(lightBars = page.luminance() > 0.5f)
        val transition = rememberTransition(visible, label = "TouchFeedSubjectPanel")
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
            Box(Modifier.windowSizeCap().fillMaxSize()) {
                transition.AnimatedVisibility({ it }, enter = fadeIn(tween(PANEL_MOTION_MS)), exit = fadeOut(tween(PANEL_MOTION_MS))) {
                    Box(Modifier.fillMaxSize().background(page))
                }
                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                    transition.AnimatedVisibility({ it }, enter = fadeIn(tween(PANEL_MOTION_MS)), exit = fadeOut(tween(PANEL_MOTION_MS))) {
                        TouchFeedSubjectRow(
                            subjects, selected, onSelect, onOpenSubject,
                            Modifier.padding(top = 8.dp), notch = scheme.surfaceContainerLow, background = page,
                        )
                    }
                    transition.AnimatedVisibility(
                        { it },
                        Modifier.weight(1f),
                        enter = slideInVertically(tween(PANEL_MOTION_MS, easing = FastOutSlowInEasing)) { it },
                        exit = slideOutVertically(tween(PANEL_MOTION_MS, easing = FastOutLinearInEasing)) { it },
                    ) {
                        // 换一部从这一部的最上面看起
                        key(selected) { PanelBody(title, subtitle, notAired, items, page, onClose = { closing = true }, { onOpenSubject(selected) }, card) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PanelBody(
    title: String,
    subtitle: String?,
    notAired: Boolean,
    items: List<TouchFeedItem>,
    background: Color,
    onClose: () -> Unit,
    onOpenSubject: () -> Unit,
    card: @Composable (TouchFeedItem, Modifier) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).background(background)) {
        Row(
            Modifier.fillMaxWidth().background(scheme.surfaceContainerLow).padding(start = FEED_SIDE_PADDING + 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                subtitle?.let { Text(it, fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(Lang.touch_subscribe_list_close))
            }
        }
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
        val bottom = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = bottom + 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (items.isEmpty()) {
                item(key = "done") {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = FEED_SIDE_PADDING, vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        // 还没开播的: 不是「都看完了」
                        Text(
                            stringResource(if (notAired) Lang.touch_subscribe_feed_subject_not_aired else Lang.touch_subscribe_feed_subject_done),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        FilledTonalButton(onClick = onOpenSubject) { Text(stringResource(Lang.touch_subscribe_feed_open_subject)) }
                    }
                }
            }
            items(items, key = { it.episodeId }) { item -> card(item, Modifier.animateItem()) }
        }
    }
}

private val AVATAR_SIZE = 52.dp
private val AVATAR_ITEM_WIDTH = 74.dp

/** 面板里正看着的那部的头像放大这么多 */
private const val SELECTED_SCALE = 1.1f

/** 面板升起 / 收下与背景、头像那排的淡入淡出用一样长的时间 (毫秒): 一起收完再关掉窗口 */
private const val PANEL_MOTION_MS = 280
