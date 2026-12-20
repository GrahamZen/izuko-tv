/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import kotlinx.serialization.json.JsonPrimitive
import me.him188.ani.app.domain.player.VideoLoadingState
import me.him188.ani.app.ui.foundation.playback.PlaybackSessionStatus

/**
 * 保留会话进行到哪一步, 写成码 (`code`, 准备中另带 `stage` 与查源计数, 加载失败另带 `cause`), 电视放进控制台 `api/player` 的 `session`:
 * 手机遥控电视时, 手机上接着电视的会话照它写动作面板那一行 (手机那边按 [TvRemoteSessionCodes] 同一套键读回).
 */
fun tvRemoteSessionCode(status: PlaybackSessionStatus): Map<String, JsonPrimitive> = with(TvRemoteSessionCodes) {
    when (status) {
        PlaybackSessionStatus.Ready -> mapOf(KEY_CODE to JsonPrimitive(CODE_READY))
        is PlaybackSessionStatus.Preparing -> mapOf(
            KEY_CODE to JsonPrimitive(CODE_PREPARING),
            KEY_STAGE to JsonPrimitive(status.stage.name),
            KEY_FINISHED to JsonPrimitive(status.sourcesFinished),
            KEY_TOTAL to JsonPrimitive(status.sourcesTotal),
            KEY_FOUND to JsonPrimitive(status.found),
        )

        PlaybackSessionStatus.Buffering -> mapOf(KEY_CODE to JsonPrimitive(CODE_BUFFERING))
        PlaybackSessionStatus.NeedsSelection -> mapOf(KEY_CODE to JsonPrimitive(CODE_SELECTION))
        PlaybackSessionStatus.NoMedia -> mapOf(KEY_CODE to JsonPrimitive(CODE_NO_MEDIA))
        PlaybackSessionStatus.PlayerError -> mapOf(KEY_CODE to JsonPrimitive(CODE_PLAYER_ERROR))
        is PlaybackSessionStatus.LoadFailed -> buildMap {
            put(KEY_CODE, JsonPrimitive(CODE_LOAD_FAILED))
            FAILURE_CAUSES.entries.firstOrNull { it.value == status.cause }?.let { put(KEY_CAUSE, JsonPrimitive(it.key)) }
        }

        // 只在手机上有 (接着电视的会话), 电视上不会出现
        is PlaybackSessionStatus.OnTv -> emptyMap()
    }
}

/** [tvRemoteSessionCode] 的键与码 (电视写、手机读, 两边同一份). */
internal object TvRemoteSessionCodes {
    const val KEY_CODE = "code"
    const val KEY_STAGE = "stage"
    const val KEY_FINISHED = "finished"
    const val KEY_TOTAL = "total"
    const val KEY_FOUND = "found"
    const val KEY_CAUSE = "cause"

    const val CODE_READY = "ready"
    const val CODE_PREPARING = "preparing"
    const val CODE_BUFFERING = "buffering"
    const val CODE_SELECTION = "selection"
    const val CODE_NO_MEDIA = "nomedia"
    const val CODE_PLAYER_ERROR = "player"
    const val CODE_LOAD_FAILED = "failed"

    /** 加载失败的原因在 `cause` 里的写法 (不用类名: 两边各自混淆过) */
    val FAILURE_CAUSES: Map<String, VideoLoadingState.Failed> = mapOf(
        "timeout" to VideoLoadingState.ResolutionTimedOut,
        "network" to VideoLoadingState.NetworkError,
        "cancelled" to VideoLoadingState.Cancelled,
        "unsupported" to VideoLoadingState.UnsupportedMedia,
        "nofile" to VideoLoadingState.NoMatchingFile,
        "webengine" to VideoLoadingState.WebEngineUnavailable,
    )
}
