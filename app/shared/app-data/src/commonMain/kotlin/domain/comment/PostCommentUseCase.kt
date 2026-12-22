/*
 * Copyright (C) 2024-2025 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.comment

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.him188.ani.app.data.repository.RepositoryException
import me.him188.ani.app.data.repository.RepositoryUnknownException
import me.him188.ani.app.domain.session.auth.BangumiWebLogin
import me.him188.ani.app.domain.usecase.UseCase
import me.him188.ani.utils.logging.error
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.coroutines.CoroutineContext

interface PostCommentUseCase : UseCase {
    suspend operator fun invoke(context: CommentContext, content: String): CommentSendResult
}

/**
 * 发评论. 单集吐槽与回复走 Bangumi 网站自己的评论框 ([BangumiWebCommentPoster]: 新接口要验证码, 网站的评论框不要);
 * 别的 (条目吐槽箱、人物评论) 不支持.
 */
class PostCommentUseCaseImpl(
    private val poster: BangumiWebCommentPoster,
    private val context: CoroutineContext = Dispatchers.Default,
) : PostCommentUseCase {
    private val logger = logger<PostCommentUseCase>()

    override suspend operator fun invoke(context: CommentContext, content: String): CommentSendResult {
        val (episodeId, replyTo) = when (context) {
            is CommentContext.Episode -> context.episodeId to null
            is CommentContext.EpisodeReply -> context.episodeId to (
                    context.commentId.toLongOrNull() ?: return CommentSendResult.UnknownError("Invalid comment id: ${context.commentId}")
                    )

            else -> {
                logger.info { "Posting comments to $context is not supported" }
                return CommentSendResult.UnknownError("Unsupported comment target")
            }
        }
        return try {
            when (val result = withContext(this.context) { poster.post(episodeId, content, replyTo) }) {
                is BangumiWebCommentPoster.Result.Posted -> {
                    EpisodeCommentsRefresh.invalidate(episodeId)
                    CommentSendResult.Ok
                }
                BangumiWebCommentPoster.Result.NeedWebLogin -> CommentSendResult.NeedWebLogin()
                is BangumiWebCommentPoster.Result.Rejected -> CommentSendResult.Rejected(result.message)
            }
        } catch (e: BangumiWebLogin.NoRouteException) {
            logger.info { "No route reaches the Bangumi main site, cannot post comment" }
            CommentSendResult.NetworkError
        } catch (e: Exception) {
            val delegateEx = RepositoryException.wrapOrThrowCancellation(e)

            logger.error(delegateEx) { "Failed to post comment, see exception" }
            if (delegateEx is RepositoryUnknownException) {
                CommentSendResult.UnknownError(e.toString())
            } else {
                CommentSendResult.NetworkError
            }
        }
    }
}

@Immutable
sealed interface CommentSendResult {
    sealed class Error : CommentSendResult

    data object NetworkError : Error()

    class UnknownError(val message: String) : Error()

    /** Bangumi 网站拒绝了 (发得太快、被禁言…). [message] 是网站的原话, 没取到时为 `null`. */
    class Rejected(val message: String?) : Error()

    /**
     * 要先登录一次 Bangumi 网站才发得出去 (没有登着当前账号的网页登录, 见 [BangumiWebCommentPoster]).
     * 不算出错: 编辑框请用户登录网站, 登录后再发. 每次发送新建一个, 界面据此分得清是不是又发了一次.
     */
    class NeedWebLogin : CommentSendResult

    data object Ok : CommentSendResult
}
