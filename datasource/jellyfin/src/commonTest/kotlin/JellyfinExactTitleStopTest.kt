/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.datasources.jellyfin

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceConfig
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.utils.ktor.asScopedHttpClient
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 媒体库没有 Bangumi 编号时, 某个名字搜出名字完全一致的季、里面有当前这一集, 就不再换别的名字搜 (名字多的番逐个搜要好几秒).
 */
class JellyfinExactTitleStopTest {
    @Test
    fun `an exact title season with the current episode ends the search without provider ids`() = runTest {
        val searchedNames = mutableListOf<String>()
        val source = createSource { request ->
            when {
                request.url.parameters["searchTerm"] != null -> {
                    val name = checkNotNull(request.url.parameters["searchTerm"])
                    searchedNames += name
                    respondJson("""{ "Items": [ { "Name": "$name", "Id": "season-${searchedNames.size}", "Type": "Season" } ] }""")
                }

                request.url.parameters["parentId"] == "season-1" -> respondJson(
                    """{ "Items": [ { "Name": "Episode one", "SeriesName": "Series", "SeasonName": "Series title", "Id": "episode-1", "IndexNumber": 1, "Type": "Episode" } ] }""",
                )

                request.url.parameters["ids"] == "episode-1" -> respondJson(
                    """{ "Items": [ { "Name": "Episode one", "SeriesName": "Series", "SeasonName": "Series title", "Id": "episode-1", "IndexNumber": 1, "Type": "Episode", "MediaStreams": [] } ] }""",
                )

                else -> error("Unexpected request: ${request.url}")
            }
        }

        val result = source.fetch(request(listOf("Series title", "Japanese title", "English title"))).results.toList()

        assertEquals(listOf("Series title"), searchedNames)
        assertEquals("episode-1", result.single().media.mediaId)
    }

    @Test
    fun `media servers are on the home network`() {
        assertEquals(MediaSourceLocation.Lan, createSource { error("no requests") }.location)
    }

    private fun request(subjectNames: List<String>) = MediaFetchRequest(
        subjectId = "123",
        episodeId = "456",
        subjectNameCN = subjectNames.first(),
        subjectNames = subjectNames,
        episodeSort = EpisodeSort(1),
        episodeName = "Expected episode",
        episodeEp = EpisodeSort(1),
    )

    private fun createSource(handler: MockRequestHandleScope.(request: HttpRequestData) -> HttpResponseData): JellyfinMediaSource {
        val client = HttpClient(MockEngine { request -> handler(request) }) {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true })
            }
        }
        return JellyfinMediaSource(
            config = MediaSourceConfig(arguments = mapOf("baseUrl" to "https://jellyfin.example", "userId" to "user-id", "apikey" to "api-key")),
            client = client.asScopedHttpClient(),
        )
    }

    private fun MockRequestHandleScope.respondJson(content: String) = respond(
        content = content,
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
    )
}
