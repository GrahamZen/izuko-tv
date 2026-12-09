/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

@file:OptIn(InternalForInheritanceMediampApi::class, InternalMediampApi::class)

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.openani.mediamp.InternalForInheritanceMediampApi
import org.openani.mediamp.InternalMediampApi
import org.openani.mediamp.features.MediaMetadata
import org.openani.mediamp.metadata.AudioTrack
import org.openani.mediamp.metadata.Chapter
import org.openani.mediamp.metadata.SubtitleTrack
import org.openani.mediamp.metadata.TrackGroup
import org.openani.mediamp.metadata.TrackLabel
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * 遥控模式下播放器的字幕轨与音轨: 候选与选中的照电视 (`api/player` 的 `tracks`, 名字是电视写好的), 选一条发给电视 (`api/player/track`),
 * 选了马上按新的画, 电视没做成 (轨道没了、这台电视放不了这条音轨) 就退回电视的. 电视在播的不是播放页这一集时没有候选.
 * 章节不给: 跳过片头片尾是电视的事.
 */
internal class TvRemoteTracks(
    scope: CoroutineScope,
    /** 电视的 `tracks`; 电视在播的不是播放页这一集时 null */
    tracks: Flow<JsonObject?>,
    /** 发给电视: kind (`sub` / `audio`)、id (空 = 关字幕 / 音轨自动); 电视没做成时调 onRejected */
    private val send: (kind: String, id: String, onRejected: () -> Unit) -> Unit,
) : MediaMetadata {
    private val shared = tracks.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, null)

    override val subtitleTracks: TrackGroup<SubtitleTrack> = Group(scope, "subs", "sub", idOf = { it.id }) { id, name ->
        SubtitleTrack(id, id, name, listOf(TrackLabel(null, name)))
    }

    override val audioTracks: TrackGroup<AudioTrack> = Group(scope, "audio", "audio", idOf = { it.id }) { id, name ->
        AudioTrack(id, id, name, listOf(TrackLabel(null, name)))
    }

    override val chapters: Flow<List<Chapter>> = flowOf(emptyList())

    private inner class Group<T>(
        scope: CoroutineScope,
        /** `tracks` 里的哪一组 */
        private val key: String,
        /** 发给电视时的 kind */
        private val kind: String,
        private val idOf: (T) -> String,
        private val make: (id: String, name: String) -> T,
    ) : TrackGroup<T> {
        private val fromTv: StateFlow<Pair<List<T>, T?>> = shared.map { parse(it?.get(key) as? JsonObject) }
            .stateIn(scope, SharingStarted.Eagerly, emptyList<T>() to null)

        private val _selected = MutableStateFlow<T?>(null)
        override val selected: StateFlow<T?> = _selected.asStateFlow()
        override val candidates: Flow<List<T>> = fromTv.map { it.first }

        init {
            // 电视那边换了 (电视上选的、手机选的电视做成了) 就照电视的
            fromTv.map { it.second }.distinctUntilChanged().onEach { _selected.value = it }.launchIn(scope)
        }

        /**
         * 电视刚拒了的那条 ([REJECT_HOLD] 内) 不再发: 字幕控件会把播放器「纠正」回用户选的那条 (见 SubtitleTrackState),
         * 电视拒了退回去以后它会马上再选一次.
         */
        private var rejected: Pair<String, TimeMark>? = null

        override fun select(track: T?): Boolean {
            if (track != null && track !in fromTv.value.first) return false
            val id = track?.let(idOf).orEmpty()
            rejected?.let { (rejectedId, at) -> if (rejectedId == id && at.elapsedNow() < REJECT_HOLD) return false }
            _selected.value = track
            send(kind, id) {
                rejected = id to TimeSource.Monotonic.markNow()
                _selected.value = fromTv.value.second
            }
            return true
        }

        private fun parse(o: JsonObject?): Pair<List<T>, T?> {
            val items = (o?.get("items") as? JsonArray).orEmpty().mapNotNull { e ->
                val item = e as? JsonObject ?: return@mapNotNull null
                val id = (item["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                id to make(id, (item["name"] as? JsonPrimitive)?.contentOrNull ?: id)
            }
            val sel = (o?.get("sel") as? JsonPrimitive)?.contentOrNull
            return items.map { it.second } to items.firstOrNull { it.first == sel }?.second
        }
    }
}

private val REJECT_HOLD = 5.seconds
