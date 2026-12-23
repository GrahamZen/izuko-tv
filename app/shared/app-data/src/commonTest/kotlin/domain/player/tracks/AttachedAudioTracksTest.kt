/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.player.tracks

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.openani.mediamp.InternalForInheritanceMediampApi
import org.openani.mediamp.metadata.AudioTrack
import org.openani.mediamp.test.TestMediampPlayer
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertSame

class AttachedAudioTracksTest {
    @OptIn(InternalForInheritanceMediampApi::class)
    private class Tracks : AttachedAudioTracks.Tracks {
        override var trackChooser: PlayerTrackChooser? = null
        override val selected = MutableStateFlow<AudioTrack?>(null)
        override val candidates = MutableStateFlow<List<AudioTrack>>(emptyList())
        override fun select(track: AudioTrack?): Boolean = true
    }

    @Test
    fun `a player without its own tracks uses the attached ones until it is closed`() = runTest {
        val player = TestMediampPlayer(StandardTestDispatcher(testScheduler))
        val other = TestMediampPlayer(StandardTestDispatcher(testScheduler))
        val tracks = Tracks()
        AttachedAudioTracks.attach(player, tracks)
        assertSame(tracks, player.trackChooserHost)
        assertNull(other.trackChooserHost)
        AttachedAudioTracks.detach(player)
        assertNull(player.trackChooserHost)
    }
}
