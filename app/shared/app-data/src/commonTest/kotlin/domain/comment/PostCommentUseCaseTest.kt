/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.comment

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.foundation.BangumiRoute
import me.him188.ani.app.domain.foundation.BangumiRouting
import me.him188.ani.app.domain.session.auth.BangumiWebCookies
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotSame

/** 发评论的结果交给编辑框: 要登录网站、没有线路、不支持的目标. */
class PostCommentUseCaseTest {
    private fun useCase(me: Int?, routes: List<BangumiRoute> = listOf(BangumiRoute.Origin)) = PostCommentUseCaseImpl(
        BangumiWebCommentPoster(
            newClient = { HttpClient(MockEngine) { engine { addHandler { respond("", HttpStatusCode.NotFound) } } } },
            routing = { BangumiRouting(routes) },
            webSessions = listOf<suspend () -> BangumiWebCookies?>({ BangumiWebCookies(mapOf("chii_auth" to "a"), "ua") }),
            selfUserId = { me },
        ),
    )

    @Test
    fun `asks to sign in to the website each time`() = runTest {
        val first = useCase(me = null)(CommentContext.Episode(1, 2), "c")
        val second = useCase(me = null)(CommentContext.EpisodeReply(1, 2, "3"), "c")
        assertIs<CommentSendResult.NeedWebLogin>(first)
        assertIs<CommentSendResult.NeedWebLogin>(second)
        // 每次新建一个, 界面据此认出又发了一次
        assertNotSame(first, second)
    }

    @Test
    fun `no route to the main site is a network error`() = runTest {
        val result = useCase(me = 1, routes = listOf(BangumiRoute.Mirror("mirror.example")))(CommentContext.Episode(1, 2), "c")
        assertIs<CommentSendResult.NetworkError>(result)
    }

    @Test
    fun `only episode comments are supported`() = runTest {
        assertIs<CommentSendResult.UnknownError>(useCase(me = 1)(CommentContext.SubjectReview(1), "c"))
        assertIs<CommentSendResult.UnknownError>(useCase(me = 1)(CommentContext.EpisodeReply(1, 2, "not-a-number"), "c"))
    }
}
