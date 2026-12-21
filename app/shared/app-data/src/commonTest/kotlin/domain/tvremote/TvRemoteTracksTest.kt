/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 遥控播放器的字幕轨与音轨 ([TvRemoteTracks]): 照电视的 `tracks`, 选了发给电视, 电视拒了退回. */
class TvRemoteTracksTest {
    private fun tracks(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    private val twoSubs = tracks(
        """{"subs":{"sel":"s1","items":[{"id":"s1","name":"简体"},{"id":"s2","name":"繁體"}]},
            "audio":{"sel":null,"items":[{"id":"a1","name":"日语"}]}}""",
    )

    private class Sent(val kind: String, val id: String, val onRejected: () -> Unit)

    private fun TestScope.setUp(initial: JsonObject?): Triple<TvRemoteTracks, MutableStateFlow<JsonObject?>, MutableList<Sent>> {
        val source = MutableStateFlow(initial)
        val sent = mutableListOf<Sent>()
        val tracks = TvRemoteTracks(backgroundScope, source) { kind, id, onRejected -> sent += Sent(kind, id, onRejected) }
        runCurrent()
        return Triple(tracks, source, sent)
    }

    @Test
    fun `candidates and selection follow the TV`() = runTest {
        val (tracks, source, _) = setUp(twoSubs)
        assertEquals(listOf("简体", "繁體"), tracks.subtitleTracks.candidates.first().map { it.language })
        assertEquals("s1", tracks.subtitleTracks.selected.value?.id)
        assertNull(tracks.audioTracks.selected.value)
        assertEquals("日语", tracks.audioTracks.candidates.first().single().name)

        // 电视上换了字幕
        source.value = tracks(twoSubs.toString().replace("\"sel\":\"s1\"", "\"sel\":\"s2\""))
        runCurrent()
        assertEquals("s2", tracks.subtitleTracks.selected.value?.id)
    }

    @Test
    fun `nothing is offered while the TV plays another episode`() = runTest {
        val (tracks, _, _) = setUp(null)
        assertTrue(tracks.subtitleTracks.candidates.first().isEmpty())
        assertNull(tracks.subtitleTracks.selected.value)
    }

    @Test
    fun `selecting sends to the TV and shows the choice at once`() = runTest {
        val (tracks, _, sent) = setUp(twoSubs)
        val second = tracks.subtitleTracks.candidates.first()[1]
        assertTrue(tracks.subtitleTracks.select(second))
        assertEquals("s2", tracks.subtitleTracks.selected.value?.id)
        assertEquals("sub", sent.single().kind)
        assertEquals("s2", sent.single().id)

        // 关字幕发空 id
        assertTrue(tracks.subtitleTracks.select(null))
        assertEquals("", sent.last().id)
    }

    @Test
    fun `a rejected choice goes back to the TV one and is not sent again right away`() = runTest {
        val (tracks, _, sent) = setUp(twoSubs)
        val second = tracks.subtitleTracks.candidates.first()[1]
        tracks.subtitleTracks.select(second)
        sent.single().onRejected()
        assertEquals("s1", tracks.subtitleTracks.selected.value?.id)

        // 字幕控件马上又要选回用户选的那条: 不再发
        assertFalse(tracks.subtitleTracks.select(second))
        assertEquals(1, sent.size)
    }
}
