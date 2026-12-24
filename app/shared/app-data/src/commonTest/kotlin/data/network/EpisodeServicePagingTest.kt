/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.session.InvalidSessionReason
import me.him188.ani.app.domain.session.SessionEvent
import me.him188.ani.app.domain.session.SessionState
import me.him188.ani.app.domain.session.SessionStateProvider
import me.him188.ani.datasources.bangumi.apis.DefaultApi
import me.him188.ani.datasources.bangumi.infrastructure.ApiClient
import me.him188.ani.utils.ktor.ApiInvoker
import me.him188.ani.utils.ktor.asScopedHttpClient
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 按 Bangumi 服务端的分页规则应答: `limit` 与 `offset` 都不能超过 1000, 超过回 400.
 */
class EpisodeServicePagingTest {
    private val requests = mutableListOf<Pair<Int, Int>>() // offset to limit
    private var total = 0

    /** 服务端每页最多给几条; 比请求的 limit 小时按它截. */
    private var serverPageCap = MAX_LIMIT
    private var loggedIn = false

    private val client = HttpClient(
        MockEngine { request ->
            val offset = request.url.parameters["offset"]!!.toInt()
            val limit = request.url.parameters["limit"]!!.toInt()
            requests += offset to limit
            if (offset > MAX_OFFSET || limit > MAX_LIMIT) {
                return@MockEngine respond("""{"title":"Bad Request"}""", HttpStatusCode.BadRequest, JSON_HEADERS)
            }
            val withSelfStatus = request.url.encodedPath.contains("/collections/")
            val data = (offset until minOf(total, offset + minOf(limit, serverPageCap)))
                .joinToString(",") { if (withSelfStatus) collectionJson(it + 1) else episodeJson(it + 1) }
            respond(
                """{"total":$total,"limit":$limit,"offset":$offset,"data":[$data]}""",
                HttpStatusCode.OK, JSON_HEADERS,
            )
        },
    ) {
        expectSuccess = true
        install(ContentNegotiation) { json(ApiClient.JSON_DEFAULT) }
    }

    @AfterTest
    fun cleanup() {
        client.close()
        stopKoin()
    }

    private suspend fun fetchEpisodeIds(): List<Int> {
        startKoin {
            modules(module { single<SessionStateProvider> { TestSession(loggedIn) } })
        }
        val service = EpisodeServiceImpl(
            ApiInvoker(client.asScopedHttpClient()) { DefaultApi("https://api.bgm.tv", it) },
        )
        return service.getEpisodeCollectionEntities(1, lastFetched = 1).map { it.episodeId }
    }

    @Test
    fun `short subject takes one request`() = runTest {
        total = 12
        assertEquals((1..12).toList(), fetchEpisodeIds())
        assertEquals(listOf(0 to 1000), requests)
    }

    @Test
    fun `subject with over 1100 episodes is complete`() = runTest {
        total = 1350
        assertEquals((1..1350).toList(), fetchEpisodeIds())
        assertEquals(listOf(0 to 1000, 1000 to 1000), requests)
    }

    @Test
    fun `subject with over 1100 episodes is complete when logged in`() = runTest {
        loggedIn = true
        total = 1350
        assertEquals((1..1350).toList(), fetchEpisodeIds())
        assertEquals(listOf(0 to 1000, 1000 to 1000), requests)
    }

    @Test
    fun `page starting exactly at the maximum offset is requested`() = runTest {
        total = 1001
        assertEquals((1..1001).toList(), fetchEpisodeIds())
    }

    @Test
    fun `no extra request when the first page is exactly full`() = runTest {
        total = 1000
        assertEquals((1..1000).toList(), fetchEpisodeIds())
        assertEquals(listOf(0 to 1000), requests)
    }

    @Test
    fun `episodes beyond the reachable range do not fail the subject`() = runTest {
        total = 2369
        assertEquals((1..2000).toList(), fetchEpisodeIds())
    }

    @Test
    fun `smaller server pages stay within the maximum offset`() = runTest {
        serverPageCap = 100
        total = 1350
        assertEquals((1..1100).toList(), fetchEpisodeIds())
    }

    private class TestSession(loggedIn: Boolean) : SessionStateProvider {
        override val stateFlow: Flow<SessionState> = flowOf(
            if (loggedIn) SessionState.Valid(bangumiConnected = true)
            else SessionState.Invalid(InvalidSessionReason.NO_TOKEN),
        )
        override val eventFlow: Flow<SessionEvent> = emptyFlow()
    }

    private companion object {
        const val MAX_LIMIT = 1000
        const val MAX_OFFSET = 1000
        val JSON_HEADERS = headersOf(HttpHeaders.ContentType, "application/json")

        fun episodeJson(n: Int) =
            """{"id":$n,"type":0,"name":"","name_cn":"","sort":$n,"ep":$n,"airdate":"2020-01-01",""" +
                    """"comment":0,"duration":"","desc":"","disc":0,"duration_seconds":0}"""

        fun collectionJson(n: Int) = """{"episode":${episodeJson(n)},"type":2,"updated_at":0}"""
    }
}
