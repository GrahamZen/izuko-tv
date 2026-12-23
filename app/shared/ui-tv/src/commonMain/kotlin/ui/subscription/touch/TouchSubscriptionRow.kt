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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.foundation.theme.AppleSystemColor
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_card_play
import me.him188.ani.app.ui.lang.touch_subscribe_feed_more
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/**
 * 「全部订阅」页的一行, 照 Apple Music 播放列表里的一首: 左边方形封面 (竖版封面取上部, 小圆角、细边), 右边两行 —— 番名 ([title])、
 * 下一集什么时候 ([subtitle]; 有没看的集时前面先用主题色写「● N 集未看」([unwatched])); 最右一颗 ⋯ ([onMore], 查看作品 / 取消订阅)。
 * 不做成卡片, 行与行之间一道细分隔线, 从字的左边起、到右边留白止 ([divider] 为 false 的那行不画, 即一组的最后一行)。按住时整行垫一层浅灰。
 *
 * - 平常: 点一行进详情 ([onOpen]); 往左滑露出右边红色的「取消订阅」([onUnsubscribe], 点了当场取消), 往右滑露出左边蓝色的「播放」([onPlay]),
 *   露出来时点这一行先收回去;
 * - 多选 ([selecting]): 封面左边多一个圆 (选上 [selected] 时实心带勾, 同 Apple Music 编辑播放列表), 点一行选上 / 取消 ([onToggle]),
 *   不能滑, 没有 ⋯。
 *
 * [obscured] = 这部要打码 (NSFW 设成模糊): 封面糊掉。[background] 是页面底色 (滑开时行要盖住后面的两颗按钮)。
 */
@Composable
internal fun TouchSubscriptionRow(
    title: String,
    subtitle: String,
    cover: String,
    obscured: Boolean,
    unwatched: String?,
    divider: Boolean,
    background: Color,
    selecting: Boolean,
    selected: Boolean,
    onOpen: () -> Unit,
    onMore: () -> Unit,
    onToggle: () -> Unit,
    onPlay: () -> Unit,
    onUnsubscribe: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val actionWidthPx = with(density) { ROW_ACTION_WIDTH.toPx() }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val open = offset.targetValue != 0f
    fun close() = scope.launch { offset.animateTo(0f) }

    /** 松手: 露出过半的那颗停在露出来的位置, 不到一半收回去 */
    fun settle() = scope.launch {
        offset.animateTo(
            when {
                offset.value < -actionWidthPx / 2 -> -actionWidthPx
                offset.value > actionWidthPx / 2 -> actionWidthPx
                else -> 0f
            },
        )
    }
    // 进多选时滑开的那行收回去
    LaunchedEffect(selecting) { if (selecting) offset.animateTo(0f) }
    val unsubscribeLabel = stringResource(Lang.tv_subscribe_unsubscribe)
    val playLabel = stringResource(Lang.touch_phone_card_play)
    Box(
        modifier
            .fillMaxWidth()
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(playLabel) { onPlay(); true },
                    CustomAccessibilityAction(unsubscribeLabel) { onUnsubscribe(); true },
                )
            },
    ) {
        // 滑开后露出的两颗, 垫在行的后面: 左半边是「播放」(iOS 的系统蓝), 右半边是「取消订阅」(系统红)
        Row(Modifier.matchParentSize()) {
            Box(Modifier.weight(1f).fillMaxHeight().background(AppleSystemColor.Blue.current), contentAlignment = Alignment.CenterStart) {
                SwipeAction(playLabel) {
                    close()
                    onPlay()
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight().background(AppleSystemColor.Red.current), contentAlignment = Alignment.CenterEnd) {
                SwipeAction(unsubscribeLabel) {
                    close()
                    onUnsubscribe()
                }
            }
        }
        RowContent(
            title, subtitle, cover, obscured, unwatched, divider, background, selecting, selected,
            onClick = {
                when {
                    selecting -> onToggle()
                    open -> close()
                    else -> onOpen()
                }
            },
            onLongPress = if (selecting) onToggle else null,
            onMore = { if (open) close() else onMore() },
            modifier = Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .pointerInput(actionWidthPx, selecting) {
                    if (selecting) return@pointerInput
                    // 一次拖动只管一边: 已经露着一颗时拖回去停在原位, 不接着露出另一颗
                    var min = -actionWidthPx
                    var max = actionWidthPx
                    detectHorizontalDragGestures(
                        onDragStart = {
                            min = if (offset.value > 0f) 0f else -actionWidthPx
                            max = if (offset.value < 0f) 0f else actionWidthPx
                        },
                        onDragEnd = { settle() },
                        onDragCancel = { settle() },
                    ) { change, dragAmount ->
                        change.consume()
                        scope.launch { offset.snapTo((offset.value + dragAmount).coerceIn(min, max)) }
                    }
                },
        )
    }
}

/** 滑开后露出的一颗: 白字居中, 高同这一行 */
@Composable
private fun SwipeAction(label: String, onClick: () -> Unit) {
    Box(Modifier.width(ROW_ACTION_WIDTH).fillMaxHeight().clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun RowContent(
    title: String,
    subtitle: String,
    cover: String,
    obscured: Boolean,
    unwatched: String?,
    divider: Boolean,
    background: Color,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?,
    onMore: () -> Unit,
    modifier: Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scheme = MaterialTheme.colorScheme
    val dividerColor = scheme.outlineVariant.copy(alpha = 0.6f)
    Row(
        modifier
            .fillMaxWidth()
            .background(background)
            .background(if (pressed) scheme.onSurface.copy(alpha = 0.08f) else Color.Transparent)
            .combinedClickable(interactionSource = interaction, indication = null, onLongClick = onLongPress, onClick = onClick)
            .semantics { if (selecting) this.selected = selected }
            .drawBehind {
                if (!divider) return@drawBehind
                val check = if (selecting) (ROW_CHECK_SIZE + ROW_CHECK_GAP).toPx() else 0f
                val start = (ROW_SIDE_PADDING + ROW_ART_SIZE + ROW_GAP).toPx() + check
                val y = size.height - 0.5.dp.toPx() / 2
                drawLine(dividerColor, Offset(start, y), Offset(size.width - ROW_SIDE_PADDING.toPx(), y), strokeWidth = 0.5.dp.toPx())
            }
            .padding(start = ROW_SIDE_PADDING, end = ROW_TRAILING_PADDING, top = ROW_VERTICAL_PADDING, bottom = ROW_VERTICAL_PADDING),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedVisibility(selecting, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
            SelectionCircle(selected, Modifier.padding(end = ROW_CHECK_GAP))
        }
        TouchSubscriptionCover(
            cover, obscured, ROW_ART_SHAPE,
            Modifier.size(ROW_ART_SIZE).border(0.5.dp, scheme.outlineVariant.copy(alpha = 0.5f), ROW_ART_SHAPE),
        )
        Column(Modifier.weight(1f).padding(start = ROW_GAP), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, fontSize = 17.sp, lineHeight = 22.sp, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                buildAnnotatedString {
                    if (unwatched != null) {
                        withStyle(SpanStyle(color = scheme.primary)) { append("● $unwatched") }
                        append(" · ")
                    }
                    append(subtitle)
                },
                fontSize = 15.sp,
                lineHeight = 20.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!selecting) {
            IconButton(onClick = onMore) {
                Icon(Icons.Rounded.MoreHoriz, contentDescription = stringResource(Lang.touch_subscribe_feed_more), tint = scheme.onSurfaceVariant)
            }
        }
    }
}

/** 多选时一行左边的圆: 没选上是一圈细线, 选上是主题色实心带白勾 (同 Apple Music 编辑播放列表) */
@Composable
private fun SelectionCircle(selected: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .size(ROW_CHECK_SIZE)
            .then(
                if (selected) Modifier.background(scheme.primary, CircleShape)
                else Modifier.border(1.5.dp, scheme.onSurfaceVariant.copy(alpha = 0.6f), CircleShape),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(16.dp))
    }
}

/** 一行左右留的空 (同 Apple Music 播放列表的 20pt) */
internal val ROW_SIDE_PADDING = 20.dp

/** 右边 ⋯ 那颗自带 12 的点按留白, 行右边只再留这么多 */
private val ROW_TRAILING_PADDING = 8.dp
private val ROW_VERTICAL_PADDING = 4.dp
private val ROW_GAP = 12.dp
private val ROW_CHECK_SIZE = 22.dp
private val ROW_CHECK_GAP = 16.dp
private val ROW_ART_SIZE = 48.dp
private val ROW_ART_SHAPE = RoundedCornerShape(5.dp)
private val ROW_ACTION_WIDTH = 104.dp
