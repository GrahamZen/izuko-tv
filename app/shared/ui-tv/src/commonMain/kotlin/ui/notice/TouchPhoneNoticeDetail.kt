/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.him188.ani.app.ui.foundation.AniSelectionContainer
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneBarInset
import me.him188.ani.app.ui.foundation.tv.TouchPhoneStatusBarScrollToTop
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_ITEM
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_VERTICAL_PADDING
import me.him188.ani.app.ui.main.touchPhoneTopInset
import kotlin.time.Clock

/**
 * 手机通知页的说明那一级 (见 [TouchPhoneNoticePage]): 顶上让出顶栏, 签 (类别、状态) 与时间 (或 [TvNoticeColumnItem.meta]) 一行、大标题、
 * [TvNoticeColumnItem.subject]、正文 ([TouchPhoneNoticeBlocks]), 再是操作 ([TouchPhoneNoticeActions]).
 * [startsAtEnd] (来往记录这类最新的在最下面): 一打开停在末尾, 操作钉在底下 (同聊天的输入条那个位置); 别的操作跟在正文后面.
 */
@Composable
internal fun TouchPhoneNoticeDetail(
    item: TvNoticeColumnItem,
    startsAtEnd: Boolean,
    onAction: (TvNoticeAction) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    // 停在末尾的: 从最大值起, 第一次量出正文高时就落在末尾 (ScrollState 量出最大值时把超出的收回去), 第一帧就到位
    val scroll = rememberScrollState(if (startsAtEnd) Int.MAX_VALUE else 0)
    TouchPhoneStatusBarScrollToTop(scroll)
    val now = remember(item.key) { Clock.System.now().toEpochMilliseconds() }
    val top = touchPhoneTopInset() + TOUCH_PHONE_HEADER_ITEM + TOUCH_PHONE_HEADER_VERTICAL_PADDING * 2
    val safeBottom = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
    val bottom = maxOf(safeBottom, LocalTouchPhoneBarInset.current) + 16.dp
    val pinned = startsAtEnd && item.actions.isNotEmpty()
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .padding(horizontal = 20.dp)
                .padding(top = top, bottom = if (pinned) 16.dp else bottom),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val time = item.meta ?: item.atMillis?.let { noticeTimeText(it, now) }
            if (item.chips.isNotEmpty() || time != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item.chips.forEach { TouchPhoneNoticeChip(it) }
                    time?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1) }
                }
            }
            AniSelectionContainer { Text(item.title, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold) }
            item.subject?.let {
                AniSelectionContainer { Text(it, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            TouchPhoneNoticeBlocks(item.blocks)
            if (!pinned && item.actions.isNotEmpty()) {
                TouchPhoneNoticeActions(item.actions, onAction, Modifier.padding(top = 8.dp))
            }
        }
        if (pinned) {
            TouchPhoneNoticeActions(item.actions, onAction, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottom))
        }
    }
}

/**
 * 说明的正文 ([TvNoticeBlock], 同电视右栏的那一份): 来往记录 ([TvNoticeMessage]) 画成 iOS「信息」那样的气泡, 别的块 (一段话、卡片、码或链接,
 * 以后加的) 照通知弹窗的 Compose 画法 ([TvNoticeBlocks], 触屏那一版).
 */
@Composable
internal fun TouchPhoneNoticeBlocks(blocks: List<TvNoticeBlock>) {
    blocks.forEach { block ->
        when (block) {
            is TvNoticeMessage -> TouchPhoneNoticeBubble(block)
            else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { TvNoticeBlocks(listOf(block), touch = true) }
        }
    }
}

/**
 * 来往记录里的一条: 气泡上面一行小字 (谁、什么时候; 没看过的新回复后面一个红点), 下面气泡 —— 自己的靠右、主题色底白字, 别人的靠左、浅底;
 * 最宽占 [TOUCH_PHONE_NOTICE_BUBBLE_MAX_FRACTION].
 */
@Composable
private fun TouchPhoneNoticeBubble(message: TvNoticeMessage) {
    val scheme = MaterialTheme.colorScheme
    val alignment = if (message.mine) Alignment.End else Alignment.Start
    Column(Modifier.fillMaxWidth(), horizontalAlignment = alignment, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(message.meta, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (message.fresh) Box(Modifier.size(7.dp).background(scheme.error, CircleShape))
        }
        message.text?.let {
            AniSelectionContainer(
                Modifier
                    .fillMaxWidth(TOUCH_PHONE_NOTICE_BUBBLE_MAX_FRACTION)
                    .wrapContentWidth(alignment)
                    .background(if (message.mine) scheme.primary else scheme.surfaceContainerLow, RoundedCornerShape(20.dp))
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (message.mine) scheme.onPrimary else scheme.onSurface,
                )
            }
        }
    }
}

/** 操作: 一颗一行、铺满宽; 第一颗是主操作 (实心主题色), 别的浅底. */
@Composable
private fun TouchPhoneNoticeActions(actions: List<TvNoticeAction>, onAction: (TvNoticeAction) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        actions.forEachIndexed { index, action ->
            Button(
                onClick = { onAction(action) },
                modifier = Modifier.fillMaxWidth().heightIn(min = TOUCH_PHONE_NOTICE_ACTION_HEIGHT).testTag(TV_NOTICE_ACTION_TAG),
                shape = CircleShape,
                colors = if (index == 0) {
                    ButtonDefaults.buttonColors()
                } else {
                    ButtonDefaults.buttonColors(containerColor = scheme.surfaceContainerLow, contentColor = scheme.onSurface)
                },
            ) {
                Text(action.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** 气泡最宽占这一栏的几成 (同「信息」: 两边各留出一截, 看得出是谁说的) */
private const val TOUCH_PHONE_NOTICE_BUBBLE_MAX_FRACTION = 0.8f

/** 操作按钮的高 (同 iOS 的大按钮) */
private val TOUCH_PHONE_NOTICE_ACTION_HEIGHT = 50.dp
