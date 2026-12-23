/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.player.tracks

import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.update
import org.openani.mediamp.InternalForInheritanceMediampApi
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.features.audioTracks
import org.openani.mediamp.metadata.AudioTrack
import org.openani.mediamp.metadata.TrackGroup

/**
 * 播放器后端自己没有音轨功能时, 由应用补上的那一份: mediamp 的 AVKit 后端 (iOS) 不提供轨道, 见 video-player 的 IosAudioTracks.
 * 建播放器时 [attach], 播放器关掉时 [detach]; 取的地方用 [selectableAudioTracks] 与 [trackChooserHost], 不管是后端自带的还是补上的.
 */
object AttachedAudioTracks {
    @OptIn(InternalForInheritanceMediampApi::class)
    interface Tracks : TrackGroup<AudioTrack>, TrackChooserHost

    private val attached = atomic(emptyMap<MediampPlayer, Tracks>())

    fun attach(player: MediampPlayer, tracks: Tracks) = attached.update { it + (player to tracks) }

    fun detach(player: MediampPlayer) = attached.update { it - player }

    fun of(player: MediampPlayer): Tracks? = attached.value[player]
}

/** 能让用户选的音轨; 这个播放器选不了时为 null. */
val MediampPlayer.selectableAudioTracks: TrackGroup<AudioTrack>?
    get() = audioTracks ?: AttachedAudioTracks.of(this)

/** 能按 [PlayerTrackChooser] 选轨的那一方: 播放器自己, 或给它补上的音轨. */
val MediampPlayer.trackChooserHost: TrackChooserHost?
    get() = this as? TrackChooserHost ?: AttachedAudioTracks.of(this)
