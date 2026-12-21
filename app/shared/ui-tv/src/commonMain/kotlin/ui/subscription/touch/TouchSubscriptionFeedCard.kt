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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.him188.ani.app.data.network.TmdbEpisodeMedia
import me.him188.ani.app.ui.foundation.AsyncImage
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.episode_comments
import me.him188.ani.app.ui.lang.touch_subscribe_feed_aired
import me.him188.ani.app.ui.lang.touch_subscribe_feed_collapse
import me.him188.ani.app.ui.lang.touch_subscribe_feed_episode
import me.him188.ani.app.ui.lang.touch_subscribe_feed_episode_named
import me.him188.ani.app.ui.lang.touch_subscribe_feed_expand
import me.him188.ani.app.ui.lang.touch_subscribe_feed_final
import me.him188.ani.app.ui.lang.touch_subscribe_feed_play
import me.him188.ani.app.ui.lang.touch_subscribe_feed_watched
import me.him188.ani.app.ui.notice.noticeTimeText
import org.jetbrains.compose.resources.stringResource

/**
 * 订阅动态的一条 (一集一条, 见 [touchFeedItems]), 版式照 B 站 App 的动态: 通栏铺满屏宽, 不做成圆角卡片 (条与条之间露一道页面底色, 见页面),
 * 内容左右留 [FEED_SIDE_PADDING]:
 * - 头部: 圆头像 (点了进作品, [onOpenSubject])、番名, 下面一行灰字「几小时前 · 第 N 集已播出」(最终话加标记); 右上灰色 ⋯ 开操作面板 ([onMore], 见 [TouchFeedActionsSheet]);
 * - 剧照 (16:9, 小圆角, TMDB 的这一集 [media]; 没有就铺虚化的封面), 底部一道暗渐变、右下角白字片长, 点图就播 ([onPlay]);
 * - 集号与集名; 简介 (先照 TMDB 按界面语言给的, 没有用 Bangumi 的; 都没有不出这一块), 排法见 [FeedSummary], 点正文开单集介绍 ([onOpenIntro]);
 * - 最底下一排灰色的「播放」「评论」「看过」, 均分整行 (同 B 站的转发 / 评论 / 点赞). 点「评论」开这一集的评论 ([onOpenComments]);
 *   点「看过」把这一集标成看过 ([onMarkWatched]), 这一条随即从动态里拿掉.
 * [obscured] = 这部要打码 (NSFW 设成模糊): 头像与图都糊掉.
 */
@Composable
internal fun TouchFeedCard(
    item: TouchFeedItem,
    media: TmdbEpisodeMedia?,
    obscured: Boolean,
    nowMillis: Long,
    onPlay: () -> Unit,
    onMarkWatched: () -> Unit,
    onOpenComments: () -> Unit,
    onOpenIntro: () -> Unit,
    onOpenSubject: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(top = 12.dp),
    ) {
        FeedHeader(item, obscured, nowMillis, onOpenSubject, onMore)
        Column(
            Modifier.padding(start = FEED_SIDE_PADDING, end = FEED_SIDE_PADDING, top = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FeedStill(item, media, obscured, onPlay)
            // 集名与简介先照 TMDB 按界面语言给的 (同单集介绍; 集名只在非中文界面有), 没有再用 Bangumi 的 (常是日文原文)
            val name = media?.name?.trim()?.takeIf { it.isNotEmpty() } ?: item.episodeName
            Text(
                if (name.isEmpty()) stringResource(Lang.touch_subscribe_feed_episode, item.sort)
                else stringResource(Lang.touch_subscribe_feed_episode_named, item.sort, name),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val summary = media?.overview?.trim()?.takeIf { it.isNotEmpty() } ?: item.summary
            if (summary.isNotEmpty()) FeedSummary(summary, onOpenIntro)
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp).height(44.dp)) {
            FeedAction(Icons.Rounded.PlayArrow, stringResource(Lang.touch_subscribe_feed_play), onPlay)
            FeedAction(Icons.Outlined.ChatBubbleOutline, stringResource(Lang.episode_comments), onOpenComments)
            FeedAction(Icons.Outlined.CheckCircle, stringResource(Lang.touch_subscribe_feed_watched), onMarkWatched)
        }
    }
}

/**
 * 简介照 B 站动态的正文排: 不铺底色, 正文色直接接在集名下面; 超过 [FEED_SUMMARY_LINES] 行折起来,
 * 下面一行「展开」就地展开 (展开后换成「收起」). 点正文本身开单集介绍 ([onOpenIntro]).
 */
@Composable
private fun FeedSummary(summary: String, onOpenIntro: () -> Unit) {
    var expanded by remember(summary) { mutableStateOf(false) }
    var overflows by remember(summary) { mutableStateOf(false) }
    Column {
        Text(
            summary,
            Modifier.fillMaxWidth().clickable(interactionSource = null, indication = null, onClick = onOpenIntro),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = if (expanded) Int.MAX_VALUE else FEED_SUMMARY_LINES,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
        )
        if (overflows || expanded) {
            Text(
                stringResource(if (expanded) Lang.touch_subscribe_feed_collapse else Lang.touch_subscribe_feed_expand),
                Modifier
                    .clickable(interactionSource = null, indication = null) { expanded = !expanded }
                    .padding(top = 4.dp, bottom = 2.dp, end = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private const val FEED_SUMMARY_LINES = 3

@Composable
private fun FeedHeader(item: TouchFeedItem, obscured: Boolean, nowMillis: Long, onOpenSubject: () -> Unit, onMore: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = FEED_SIDE_PADDING, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AsyncImage(
            item.cover,
            contentDescription = null,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .clickable(onClick = onOpenSubject)
                .then(if (obscured) Modifier.blur(8.dp) else Modifier),
            alignment = BiasAlignment(0f, -0.6f),
            contentScale = ContentScale.Crop,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.subjectTitle, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(Lang.touch_subscribe_feed_aired, noticeTimeText(item.airedAtMillis, nowMillis), item.sort),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.final) {
                    Text(
                        stringResource(Lang.touch_subscribe_feed_final),
                        Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        // iPhone、iPad 上点了是系统的菜单 (同长按卡片), 安卓上是底部的操作面板
        TouchSubjectMoreButton(
            item.subjectId, item.subjectTitle, stringResource(Lang.touch_subscribe_feed_episode, item.sort), item.cover, obscured,
            iconSize = 20.dp,
            onClick = onMore,
        )
    }
}

@Composable
private fun FeedStill(item: TouchFeedItem, media: TmdbEpisodeMedia?, obscured: Boolean, onPlay: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(FEED_STILL_SHAPE)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onPlay),
    ) {
        val still = media?.stillUrl
        if (still != null) {
            AsyncImage(
                still, contentDescription = null,
                modifier = Modifier.matchParentSize().then(if (obscured) Modifier.blur(20.dp) else Modifier),
                contentScale = ContentScale.Crop,
            )
        } else if (item.cover.isNotEmpty()) {
            // 没有这一集的剧照: 铺虚化的封面 (竖版封面裁成横的只剩一截脸, 糊掉当底色)
            AsyncImage(
                item.cover, contentDescription = null,
                modifier = Modifier.matchParentSize().graphicsLayer { scaleX = 1.2f; scaleY = 1.2f }.blur(24.dp),
                contentScale = ContentScale.Crop,
            )
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.25f)))
        }
        feedDuration(item.durationSeconds, media?.runtimeMinutes)?.let { duration ->
            // 同 B 站封面: 底部一道暗渐变, 右下角白字片长
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))),
            )
            Text(
                duration,
                Modifier.align(Alignment.BottomEnd).padding(horizontal = 8.dp, vertical = 6.dp),
                color = Color.White,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun RowScope.FeedAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.weight(1f).fillMaxHeight().clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = color)
        Text(label, fontSize = 13.sp, color = color)
    }
}

/** 片长: Bangumi 记的秒数优先 (写「24:00」), 没有用 TMDB 的分钟数; 都没有为 null */
internal fun feedDuration(durationSeconds: Int?, runtimeMinutes: Int?): String? {
    val seconds = durationSeconds?.takeIf { it > 0 } ?: runtimeMinutes?.takeIf { it > 0 }?.times(60) ?: return null
    val minutes = seconds / 60
    val rest = seconds % 60
    return "$minutes:${rest.toString().padStart(2, '0')}"
}

/** 一条的内容离屏幕左右边的距离 (同 B 站动态); 动态页里状态行、提示条、空状态也照它对齐. */
internal val FEED_SIDE_PADDING = 12.dp

/** 剧照的圆角: 同 B 站动态里视频封面 (6). */
private val FEED_STILL_SHAPE = RoundedCornerShape(6.dp)
