/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import me.him188.ani.app.domain.tvremote.TvRemoteConsole
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TvRemoteExcludeAllianceTest {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    /** 电视的设置: 排除的字幕组那张表单里已有两条 */
    private val settings = """
        {"forms":[
          {"key":"preferredAlliances","fields":[{"id":"lines","kind":"lines","value":"Kept"}]},
          {"key":"excludedAlliances","fields":[{"id":"lines","kind":"lines","value":"GroupA\nGroupB"}]}
        ],"front":{},"keep":{}}
    """.trimIndent()

    private class Tv(settings: String, headers: Headers) {
        val saved = mutableListOf<Parameters>()
        val engine = MockEngine { request ->
            when {
                request.url.encodedPath.endsWith("api/settings/form/save") -> {
                    saved += (request.body as FormDataContent).formData
                    respond("""{"ok":true,"message":"Saved"}""", headers = headers)
                }

                request.url.encodedPath.endsWith("api/settings") -> respond(settings, headers = headers)
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
        val console = TvRemoteConsole("http://192.168.1.5:41894/exclude/", HttpClient(engine) { install(HttpTimeout) })
    }

    @Test
    fun `excluding a group appends it to the form on the TV and keeps the rest`() = runTest {
        val tv = Tv(settings, jsonHeaders)
        val error = withContext(Dispatchers.Default) { excludeAllianceOnTv(tv.console, "GroupC") }
        assertNull(error)
        assertEquals(1, tv.saved.size)
        assertEquals("excludedAlliances", tv.saved.single()["form"])
        assertEquals("GroupA\nGroupB\nGroupC", tv.saved.single()["lines"])
    }

    @Test
    fun `a group already excluded is not saved again`() = runTest {
        val tv = Tv(settings, jsonHeaders)
        val error = withContext(Dispatchers.Default) { excludeAllianceOnTv(tv.console, "GroupB") }
        assertNull(error)
        assertEquals(0, tv.saved.size)
    }
}
