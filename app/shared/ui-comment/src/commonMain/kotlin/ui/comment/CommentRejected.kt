/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.comment

import androidx.compose.runtime.Composable
import me.him188.ani.app.domain.comment.CommentSendResult
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.episode_comment_web_rejected
import me.him188.ani.app.ui.lang.episode_comment_web_rejected_unknown
import org.jetbrains.compose.resources.stringResource

/** Bangumi 网站拒绝了这条评论 ([CommentSendResult.Rejected]): 带网站的原话, 没取到时只说被拒绝. 编辑框与电视的回复框共用. */
@Composable
fun renderCommentRejected(result: CommentSendResult.Rejected): String =
    result.message?.let { stringResource(Lang.episode_comment_web_rejected, it) }
        ?: stringResource(Lang.episode_comment_web_rejected_unknown)
