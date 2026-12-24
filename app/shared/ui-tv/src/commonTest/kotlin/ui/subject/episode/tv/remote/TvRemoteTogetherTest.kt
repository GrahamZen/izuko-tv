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
import kotlinx.serialization.json.jsonObject
import me.him188.ani.app.domain.together.TogetherMemberActivity
import me.him188.ani.app.domain.together.TogetherSituation
import me.him188.ani.app.domain.together.activity
import me.him188.ani.app.domain.together.togetherSituation
import me.him188.ani.app.ui.together.TogetherRoomUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TvRemoteTogetherTest {
    private fun parse(text: String) = parseTvTogether(Json.parseToJsonElement(text).jsonObject)

    @Test
    fun `outside a room`() {
        assertEquals(TogetherRoomUiState.Outside(), parse("""{"ok":true,"state":"idle","recent":[]}"""))
        assertEquals(TogetherRoomUiState.Outside("12345678"), parse("""{"state":"joining","number":"12345678","handoff":false}"""))
        assertEquals(TogetherRoomUiState.Handoff, parse("""{"state":"joining","number":"12345678","handoff":true}"""))
    }

    @Test
    fun `a member following the host`() {
        val room = assertIs<TogetherRoomUiState.Inside>(
            parse(
                """{"state":"in_room","number":"12345678","password":"654321","host":false,"owner":false,"self":"tv","following":true,
                "connection":"reconnecting","version":7,
                "members":[
                  {"id":"h","nickname":"Host","host":true,"following":true,"state":"watching",
                   "watching":{"subjectId":1,"episodeId":2,"subject":"Show","sort":"3","positionNow":5000,"duration":9000,"paused":true,"speed":1.5}},
                  {"id":"tv","nickname":"","host":false,"following":true,"state":"idle"},
                  {"id":"x","nickname":"Gone","host":false,"following":true,"state":"disconnected"}],
                "playback":{"subjectId":1,"episodeId":2,"subject":"Show","sort":"3","positionNow":5000,"duration":9000,"paused":true}}""",
            ),
        )
        assertEquals("12345678", room.roomId.number)
        assertEquals("654321", room.roomId.password)
        assertFalse(room.isHost)
        assertTrue(room.reconnecting)
        assertEquals("tv", room.selfId)
        assertEquals("h", room.snapshot.hostId)
        assertEquals("Show", room.snapshot.playback?.info?.subjectName)
        assertEquals(
            listOf(TogetherMemberActivity.PAUSED, TogetherMemberActivity.IDLE, TogetherMemberActivity.OFFLINE),
            room.snapshot.members.map { it.activity() },
        )
        assertEquals(TogetherSituation.MEMBER_FOLLOWING, togetherSituation(room.snapshot, room.isHost, room.following))
    }
}
