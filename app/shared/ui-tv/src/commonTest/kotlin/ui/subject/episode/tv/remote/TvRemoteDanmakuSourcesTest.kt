/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.him188.ani.danmaku.api.DanmakuServiceId
import me.him188.ani.danmaku.api.provider.DanmakuMatchMethod
import me.him188.ani.danmaku.api.provider.DanmakuProviderId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvRemoteDanmakuSourcesTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `sources keep their switch shift count match and provider`() {
        val state = TvDanmakuState.parse(
            json(
                """{"danmaku":{"enabled":true,"loading":true,"sources":[
                {"service":"Dandanplay","name":"DDP","count":120,"on":true,"shift":-1500,"provider":"dandanplay","kind":"exact"},
                {"service":"server-a","name":"Server A","count":3,"on":false,"shift":0,"provider":"server-a","kind":"fuzzy"},
                {"service":"Bilibili","name":"B","count":0,"on":true,"shift":0,"provider":"dandanplay","kind":"none"}]}}""",
            ),
        )!!
        assertTrue(state.loading)
        val (first, second, third) = state.sources
        assertEquals(DanmakuServiceId("Dandanplay"), first.item.serviceId)
        assertEquals(-1500, first.item.shiftMillis)
        assertEquals(120, first.item.count)
        assertTrue(first.item.enabled)
        assertTrue(first.item.isExactMatch)
        assertEquals("Server A", second.name)
        assertEquals(DanmakuProviderId("server-a"), second.provider)
        assertFalse(second.item.enabled)
        assertFalse(second.item.isExactMatch)
        assertIs<DanmakuMatchMethod.NoMatch>(third.item.matchMethod)
    }

    @Test
    fun `a TV without the match kind and provider falls back`() {
        val state = TvDanmakuState.parse(
            json(
                """{"danmaku":{"sources":[{"service":"Dandanplay","count":9,"on":true},{"service":"Baha","count":0,"on":true}]}}""",
            ),
        )!!
        assertTrue(state.sources[0].item.isExactMatch)
        assertEquals("Dandanplay", state.sources[0].name)
        assertEquals(DanmakuProviderId.Dandanplay, state.sources[0].provider)
        assertFalse(state.sources[1].item.isExactMatch)
    }

    @Test
    fun `a TV that is not on the player has no danmaku`() {
        assertNull(TvDanmakuState.parse(json("""{"available":false}""")))
        assertNull(TvDanmakuState.parse(null))
    }

    @Test
    fun `player stats come from the playback part`() {
        assertEquals(
            listOf("Resolution" to "1920x1080", "Frame rate" to "23.98 fps"),
            tvPlayerStatsRows(json("""{"same":true,"playback":{"stats":[{"k":"Resolution","v":"1920x1080"},{"k":"Frame rate","v":"23.98 fps"}]}}""")),
        )
        assertEquals(emptyList(), tvPlayerStatsRows(json("""{"available":false}""")))
    }
}
