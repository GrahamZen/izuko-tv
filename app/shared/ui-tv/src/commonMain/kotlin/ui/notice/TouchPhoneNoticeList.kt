/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneBarInset
import me.him188.ani.app.ui.foundation.tv.TouchPhoneStatusBarScrollToTop
import me.him188.ani.app.ui.foundation.tv.TouchRowHighlight
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.notification_title
import me.him188.ani.app.ui.lang.touch_phone_notice_mark_read
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_ITEM
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_VERTICAL_PADDING
import me.him188.ani.app.ui.main.TouchListPullRefreshIndicator
import me.him188.ani.app.ui.main.rememberTouchListPullRefresh
import me.him188.ani.app.ui.main.touchListShortPull
import me.him188.ani.app.ui.main.touchPhoneTopInset
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt
import kotlin.time.Clock

/**
 * 手机通知页的列表那一级 (见 [TouchPhoneNoticePage]): 顶上让出顶栏, 大标题「通知」, 有别的签时一条分段控件 ([TouchPhoneNoticeSegments]);
 * 下面这个签的行 [rows] (还在取为 null, 先空着) 按 [TvNoticeColumnItem.section] 分成几组圆角列表 (组名写在组上面, 没分段的一组不写),
 * 一行都没有时写 [emptyText]; 画成顶栏按钮的那几行 ([phoneCommand]) 不列, 它们的摘要写在列表下面。
 * 下拉刷新同电视上的刷新 ([rememberTvNoticeRefresh]: 冷却中弹提示)。点一行 [onOpen]; [onMarkRead] 非 null 时没读过的行左滑出「标为已读」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TouchPhoneNoticeList(
    labels: List<TvNoticeTabLabel>,
    selected: String,
    onSelectTab: (id: String) -> Unit,
    rows: List<TvNoticeColumnItem>?,
    emptyText: String,
    onOpen: (TvNoticeColumnItem) -> Unit,
    onMarkRead: ((TvNoticeColumnItem) -> Unit)?,
) {
    val listState = rememberLazyListState()
    TouchPhoneStatusBarScrollToTop(listState)
    val refresh = rememberTvNoticeRefresh()
    val refreshing = TvNoticeRefresh.state.collectAsState().value.busy
    // 往下拉刷新: 列表跟着往下走, 顶栏下面让出来的那一截出圈 (见 TouchListPullRefresh)
    val currentRefreshing by rememberUpdatedState(refreshing)
    val pullRefresh = rememberTouchListPullRefresh(onRefresh = refresh, busy = { currentRefreshing })
    val now = remember(rows) { Clock.System.now().toEpochMilliseconds() }
    val top = touchPhoneTopInset() + TOUCH_PHONE_HEADER_ITEM + TOUCH_PHONE_HEADER_VERTICAL_PADDING * 2
    // 底边让开底栏 (连同底下的系统区域), 没有底栏时让开系统区域
    val safeBottom = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
    val bottom = maxOf(safeBottom, LocalTouchPhoneBarInset.current) + 24.dp
    val listed = rows?.filter { it.phoneCommand() == null }
    val groups = listed?.let { touchPhoneNoticeGroups(it) }.orEmpty()
    val footers = rows.orEmpty().filter { it.phoneCommand() != null }.mapNotNull { it.summary }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().touchListShortPull(pullRefresh),
            state = listState,
            contentPadding = PaddingValues(top = top, bottom = bottom),
            overscrollEffect = pullRefresh?.overscroll ?: rememberOverscrollEffect(),
            flingBehavior = tvTouchFlingBehavior(),
        ) {
            item(key = "title") {
                Text(
                    stringResource(Lang.notification_title),
                    Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
                    fontSize = 34.sp,
                    lineHeight = 41.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            if (labels.size > 1) {
                item(key = "segments") {
                    TouchPhoneNoticeSegments(labels, selected, onSelectTab, Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp))
                }
            }
            if (listed != null && listed.isEmpty()) {
                item(key = "empty") {
                    Text(
                        emptyText,
                        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            groups.forEach { group ->
                item(key = "group:${group.rows.first().key}") {
                    Column(Modifier.padding(horizontal = 16.dp).padding(top = if (group.title != null) 16.dp else 12.dp)) {
                        group.title?.let {
                            Text(
                                it,
                                Modifier.padding(start = 16.dp, bottom = 6.dp),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(Modifier.fillMaxWidth().clip(TOUCH_PHONE_NOTICE_GROUP_SHAPE).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                            group.rows.forEachIndexed { index, row ->
                                key(row.key) {
                                    TouchPhoneNoticeRow(
                                        row,
                                        now = now,
                                        divider = index != group.rows.lastIndex,
                                        onClick = { onOpen(row) },
                                        onMarkRead = onMarkRead?.takeIf { row.fresh }?.let { mark -> { mark(row) } },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (footers.isNotEmpty()) {
                item(key = "footers") {
                    Column(Modifier.padding(horizontal = 32.dp).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        footers.forEach {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        TouchListPullRefreshIndicator(pullRefresh, top = top)
    }
}

/** 列表里的一组: 连着同一个 [TvNoticeColumnItem.section] 的几行, [title] 写在组上面 (null = 不写). */
internal class TouchPhoneNoticeGroup(val title: String?, val rows: List<TvNoticeColumnItem>)

/** 把 [rows] 照先后切成几组: 分段 ([TvNoticeColumnItem.section]) 换了就另起一组. */
internal fun touchPhoneNoticeGroups(rows: List<TvNoticeColumnItem>): List<TouchPhoneNoticeGroup> {
    val groups = ArrayList<TouchPhoneNoticeGroup>()
    var current = ArrayList<TvNoticeColumnItem>()
    rows.forEachIndexed { index, row ->
        if (index > 0 && row.section != rows[index - 1].section) {
            groups += TouchPhoneNoticeGroup(current.first().section, current)
            current = ArrayList()
        }
        current += row
    }
    if (current.isNotEmpty()) groups += TouchPhoneNoticeGroup(current.first().section, current)
    return groups
}

/**
 * 分段控件 (同 iOS 的 UISegmentedControl): 一条灰底胶囊, 选中的那一段浮起一块; 没选中的签有没读过的时字后面一个红点.
 */
@Composable
private fun TouchPhoneNoticeSegments(
    labels: List<TvNoticeTabLabel>,
    selected: String,
    onSelect: (id: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .height(TOUCH_PHONE_NOTICE_SEGMENT_HEIGHT)
            .background(scheme.onSurface.copy(alpha = 0.08f), CircleShape)
            .padding(3.dp),
    ) {
        labels.forEach { label ->
            val isSelected = label.id == selected
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(if (isSelected) Modifier.shadow(2.dp, CircleShape).background(scheme.surfaceContainerLow, CircleShape) else Modifier)
                    .clip(CircleShape)
                    // 同 iOS 的分段控件: 点了直接换, 不画水波纹
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Tab) { onSelect(label.id) },
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        label.text,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (label.fresh && !isSelected) Box(Modifier.size(7.dp).background(scheme.error, CircleShape))
                }
            }
        }
    }
}

/**
 * 列表里的一行: 左边没读过的点、类别方块 (白色图标压在 [TvNoticeColumnItem.tint] 上; 说的是哪一部作品的画封面), 标题 (没读过的加粗) 与时间、›,
 * 主色的签 (状态, 如「处理中」) 一排, 摘要至多两行; 不是最后一行时底下一条细线 (从字那一栏起). [onMarkRead] 非 null 时左滑露出「标为已读」,
 * 松手过一半停在露出来的位置, 不然弹回去; 露着时点这一行先收回去. [background] 是它所在那一组的底色.
 */
@Composable
internal fun TouchPhoneNoticeRow(
    item: TvNoticeColumnItem,
    now: Long,
    divider: Boolean,
    onClick: () -> Unit,
    onMarkRead: (() -> Unit)?,
    background: Color = MaterialTheme.colorScheme.surfaceContainerLow,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val offset = remember(item.key) { Animatable(0f) }
    val revealPx = with(LocalDensity.current) { TOUCH_PHONE_NOTICE_SWIPE_ACTION_WIDTH.toPx() }
    Box(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        if (onMarkRead != null) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .width(TOUCH_PHONE_NOTICE_SWIPE_ACTION_WIDTH)
                    .fillMaxHeight()
                    .background(scheme.primary)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = TouchRowHighlight, role = Role.Button) {
                        onMarkRead()
                        scope.launch { offset.animateTo(0f, spring()) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(Lang.touch_phone_notice_mark_read),
                    Modifier.padding(horizontal = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onPrimary,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .background(background)
                .then(
                    if (onMarkRead == null) {
                        Modifier
                    } else {
                        Modifier.draggable(
                            orientation = Orientation.Horizontal,
                            state = rememberDraggableState { delta -> scope.launch { offset.snapTo((offset.value + delta).coerceIn(-revealPx, 0f)) } },
                            onDragStopped = { velocity ->
                                val open = offset.value < -revealPx / 2 || velocity < -TOUCH_PHONE_NOTICE_SWIPE_FLING
                                offset.animateTo(if (open && velocity <= TOUCH_PHONE_NOTICE_SWIPE_FLING) -revealPx else 0f, spring())
                            },
                        )
                    },
                )
                // 按下去整行垫灰、松手淡掉 (同 iOS 的列表), 不画水波纹
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = TouchRowHighlight) {
                    if (offset.value != 0f) scope.launch { offset.animateTo(0f, spring()) } else onClick()
                }
                .heightIn(min = 64.dp)
                .padding(start = 8.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(if (item.fresh) scheme.primary else Color.Transparent, CircleShape))
            Box(Modifier.padding(start = 8.dp, end = 12.dp)) { TouchPhoneNoticeIcon(item) }
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        item.title,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (item.fresh) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    item.atMillis?.let {
                        Text(noticeTimeText(it, now), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, Modifier.size(18.dp), tint = scheme.outline)
                }
                val states = item.chips.filter { it.accent }
                if (states.isNotEmpty()) {
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        states.forEach { TouchPhoneNoticeChip(it) }
                    }
                }
                item.summary?.let {
                    Text(
                        it,
                        Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (divider) {
            HorizontalDivider(
                Modifier.align(Alignment.BottomEnd).padding(start = TOUCH_PHONE_NOTICE_TEXT_START),
                thickness = 0.5.dp,
                color = scheme.onSurface.copy(alpha = 0.14f),
            )
        }
    }
}

/** 行左边的方块: 说的是哪一部作品的画它的封面 (竖的), 别的画类别图标压在 [TvNoticeColumnItem.tint] (没给用主题色) 的圆角方块上. */
@Composable
private fun TouchPhoneNoticeIcon(item: TvNoticeColumnItem) {
    val square: @Composable () -> Unit = {
        Box(
            Modifier.size(TOUCH_PHONE_NOTICE_ICON).background(item.tint ?: MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(item.icon, contentDescription = item.iconLabel, Modifier.size(19.dp), tint = Color.White)
        }
    }
    val cover = item.cover
    if (cover == null) {
        square()
    } else {
        TvNoticeCoverBox(cover, Modifier.size(TOUCH_PHONE_NOTICE_ICON, TOUCH_PHONE_NOTICE_ICON * 1.5f), RoundedCornerShape(6.dp), fallback = square)
    }
}

/** 一个签 (状态、类别): 主色的淡底主色字, 别的淡灰底淡字; 同 iOS 列表里的小胶囊. */
@Composable
internal fun TouchPhoneNoticeChip(chip: TvNoticeChip) {
    val scheme = MaterialTheme.colorScheme
    Text(
        chip.text,
        Modifier
            .background(if (chip.accent) scheme.primary.copy(alpha = 0.14f) else scheme.onSurface.copy(alpha = 0.07f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = if (chip.accent) scheme.primary else scheme.onSurfaceVariant,
        maxLines = 1,
    )
}

private val TOUCH_PHONE_NOTICE_GROUP_SHAPE = RoundedCornerShape(22.dp)
private val TOUCH_PHONE_NOTICE_SEGMENT_HEIGHT = 36.dp
private val TOUCH_PHONE_NOTICE_ICON = 32.dp

/** 行里字那一栏离行左边多远 (点 8 + 留白 8 + 方块 32 + 留白 12 + 行的左留白 8): 分隔线从这里起 */
private val TOUCH_PHONE_NOTICE_TEXT_START = 68.dp

/** 左滑露出来的那颗「标为已读」的宽 */
private val TOUCH_PHONE_NOTICE_SWIPE_ACTION_WIDTH = 96.dp

/** 左滑松手时甩得比这快 (px/s) 就停在露出来的位置; 往右甩这么快就收回去 */
private const val TOUCH_PHONE_NOTICE_SWIPE_FLING = 600f
