/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.him188.ani.app.tools.LocalTimeFormatter
import me.him188.ani.app.tools.TimeFormatter
import me.him188.ani.app.ui.comment.CommentContextMenu
import me.him188.ani.app.ui.comment.CommentItemDefaults
import me.him188.ani.app.ui.comment.CommentItemLayout
import me.him188.ani.app.ui.comment.UIComment
import me.him188.ani.app.ui.comment.withDefaultFontSize
import me.him188.ani.app.ui.foundation.AniSelectionContainer
import me.him188.ani.app.ui.foundation.LocalImageViewerHandler
import me.him188.ani.app.ui.foundation.avatar.AvatarImage
import me.him188.ani.app.ui.foundation.setClipEntryText
import me.him188.ani.app.ui.foundation.theme.glassContainerColor
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.comment_copied
import me.him188.ani.app.ui.lang.comment_reply_to
import me.him188.ani.app.ui.lang.tv_comment_replies_total
import me.him188.ani.app.ui.lang.video_player_tv_comment_deleted
import me.him188.ani.app.ui.richtext.RichText
import me.him188.ani.app.ui.subject.episode.tv.TV_COMMENT_PREVIEW_REPLIES
import me.him188.ani.app.ui.subject.episode.tv.commentMetaText
import me.him188.ani.app.ui.subject.episode.tv.displayAuthorName
import me.him188.ani.app.ui.subject.episode.tv.threadReplies
import me.him188.ani.app.ui.subject.episode.tv.toInlineText
import me.him188.ani.app.ui.subject.episode.tv.tvStickerInlineContent
import org.jetbrains.compose.resources.stringResource

/**
 * 平板播放页的一条评论, 评论列表与一整楼都用它, 写的东西同电视版的列表卡与整楼: 名字后面括号里是签名, 底行是楼层号与时间 ([commentMetaText]),
 * 删除了的写一句「删除了回复」. 排法是上游手机端评论项那一套 ([CommentItemLayout]): 左边头像, 右边名字、正文 (能划选, 链接与图能点)、回应、楼下的回复.
 *
 * 楼下的回复只在给了 [onOpenThread] 时摆 (评论列表): 同电视版列表卡, 前 [TV_COMMENT_PREVIEW_REPLIES] 条, 每条「回复 某人」(回复同层某条时)、
 * 名字与楼层时间、正文两行, 更多的写「共 N 条回复」; 点这一块看一整楼. 能发评论时 ([LocalTabletCommentComposer]) 点这一楼别处也看一整楼,
 * 好在底下回复 (删掉了的楼不行).
 * 长按或右键出菜单: 复制正文、去网页看原帖 ([onOpenOriginal] 非空时).
 *
 * @param replyToName 一整楼里的一条回复回的是同层某条回复时, 那条的作者; 正文上面多一行「回复 某人」.
 */
@Composable
internal fun TabletCommentItem(
    comment: UIComment,
    modifier: Modifier = Modifier,
    avatarSize: Dp = TABLET_COMMENT_AVATAR_SIZE,
    replyToName: String? = null,
    reactionsClipped: Boolean = true,
    onOpenThread: ((UIComment) -> Unit)? = null,
    onOpenOriginal: (() -> Unit)? = null,
) {
    val timeFormatter = LocalTimeFormatter.current
    val uriHandler = LocalUriHandler.current
    val imageViewer = LocalImageViewerHandler.current
    val toaster = LocalToaster.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val copiedText = stringResource(Lang.comment_copied)
    var showMenu by remember(comment.stableId) { mutableStateOf(false) }
    val replies = if (onOpenThread != null) comment.threadReplies else emptyList()
    // 能回复时点一楼进一整楼 (底下有回复条)
    val openOnTap by rememberUpdatedState(onOpenThread.takeIf { LocalTabletCommentComposer.current != null && !comment.deleted })

    Box(modifier) {
        CommentItemLayout(
            avatar = { AvatarImage(comment.author?.avatarUrl, Modifier.size(avatarSize)) },
            title = {
                Text(
                    buildAnnotatedString {
                        append(comment.displayAuthorName())
                        comment.author?.sign?.let { sign ->
                            withStyle(SpanStyle(color = MaterialTheme.colorScheme.outline, fontWeight = FontWeight.Normal)) {
                                append("  ($sign)")
                            }
                        }
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            content = {
                Column {
                    replyToName?.let { name -> TabletReplyToLine(name, Modifier.padding(bottom = 4.dp)) }
                    if (comment.deleted) {
                        Text(
                            stringResource(Lang.video_player_tv_comment_deleted),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val content = remember(comment.content) { comment.content.withDefaultFontSize(CommentItemDefaults.ContentFontSize) }
                        // 能划选复制正文: 长按正文是划选, 菜单在正文以外的地方长按或右键
                        AniSelectionContainer {
                            RichText(
                                elements = content.elements,
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                                onClickUrl = { uriHandler.openUri(it) },
                                onClickImage = { imageViewer.viewImage(it) },
                            )
                        }
                    }
                }
            },
            reactions = if (comment.reactions.isNotEmpty()) {
                {
                    CommentItemDefaults.ReactionsRow(
                        reactions = comment.reactions,
                        source = comment.source,
                        onClickItem = null,
                        clipped = reactionsClipped,
                    )
                }
            } else null,
            replies = if (replies.isNotEmpty() && onOpenThread != null) {
                { TabletCommentRepliesPreview(replies, timeFormatter, onClick = { onOpenThread(comment) }) }
            } else null,
            timestamp = {
                Text(
                    comment.commentMetaText(timeFormatter),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(comment.stableId) {
                    detectTapGestures(
                        onLongPress = { showMenu = true },
                        onTap = { openOnTap?.invoke(comment) },
                    )
                }
                .pointerInput(comment.stableId) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) showMenu = true
                        }
                    }
                }
                .padding(CommentItemDefaults.ContentPadding),
        )
        // 菜单挂在头像右边
        Box(Modifier.align(Alignment.TopStart).padding(start = avatarSize + 12.dp)) {
            CommentContextMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false },
                onCopyContent = {
                    val text = comment.rawContent ?: comment.content.toInlineText().text.text
                    scope.launch {
                        clipboard.setClipEntryText(text)
                        toaster.toast(copiedText)
                    }
                },
                onOpenOriginal = onOpenOriginal,
                offset = DpOffset(0.dp, (-24).dp),
            )
        }
    }
}

/** 楼下的前几条回复 + 「共 N 条回复」, 玻璃底一块, 点了看一整楼. */
@Composable
private fun TabletCommentRepliesPreview(
    replies: List<UIComment>,
    timeFormatter: TimeFormatter,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = glassContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            replies.take(TV_COMMENT_PREVIEW_REPLIES).forEach { reply ->
                TabletCommentReplyPreviewRow(reply, timeFormatter)
            }
            if (replies.size > TV_COMMENT_PREVIEW_REPLIES) {
                Text(
                    stringResource(Lang.tv_comment_replies_total, replies.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = tabletAccent,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 楼下的一条回复: (「回复 某人」) / 名字 + 楼层时间 / 正文两行 (表情照画, 图写「[图片]」). */
@Composable
private fun TabletCommentReplyPreviewRow(reply: UIComment, timeFormatter: TimeFormatter) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        reply.replyTo?.authorName?.let { name -> TabletReplyToLine(name) }
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(reply.displayAuthorName()) }
                val meta = reply.commentMetaText(timeFormatter)
                if (meta.isNotEmpty()) {
                    withStyle(SpanStyle(color = secondary)) { append("  $meta") }
                }
            },
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (reply.deleted) {
            Text(
                stringResource(Lang.video_player_tv_comment_deleted),
                style = MaterialTheme.typography.bodySmall,
                color = secondary,
            )
        } else {
            val body = remember(reply.content) { reply.content.toInlineText() }
            val style = MaterialTheme.typography.bodySmall
            Text(
                body.text,
                style = style,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                inlineContent = tvStickerInlineContent(body.stickers, style.fontSize),
            )
        }
    }
}

/** 「↩ 回复 某人」一行. */
@Composable
private fun TabletReplyToLine(name: String, modifier: Modifier = Modifier) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Rounded.Reply, null, Modifier.size(14.dp), tint = secondary)
        Spacer(Modifier.width(4.dp))
        Text(
            stringResource(Lang.comment_reply_to, name),
            style = MaterialTheme.typography.labelSmall,
            color = secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val TABLET_COMMENT_AVATAR_SIZE = 36.dp
