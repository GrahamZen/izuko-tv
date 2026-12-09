/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.ui.foundation.playback.PlaybackPreparingStage
import me.him188.ani.app.ui.foundation.playback.PlaybackSessionStatus
import me.him188.ani.app.ui.foundation.playback.TvPlaybackStep
import org.openani.mediamp.MediaStatus

/**
 * 接电视的会话 (手机遥控电视, 见 docs/contributing/code/tv-remote.md「动作面板」) 在动作面板上的那行状态.
 * 选源、加载都在电视上, 手机这边的流水线一直停在「还没选源」, 不能照 [statusOf] 算, 照电视的来 (见 [tvRemoteSessionStatus]).
 */
internal fun tvRemoteSessionStatusFlow(player: TvRemotePlayer): Flow<PlaybackSessionStatus> =
    combine(
        player.snapshot, player.reachable, player.state, player.console.outdated, player.awaitingSwitchFlow(),
    ) { snapshot, reachable, state, outdated, awaitingSwitch ->
        if (outdated) return@combine PlaybackSessionStatus.OnTv(TvPlaybackStep.Outdated)
        tvRemoteSessionStatus(
            reachable = reachable,
            onPage = snapshot != null && player.showsPage(snapshot),
            awaitingSwitch = awaitingSwitch || snapshot == null,
            tvTitle = snapshot?.takeIf { it.available }?.title,
            session = snapshot?.content?.get("session") as? JsonObject,
            background = snapshot?.background == true,
            playerError = state.mediaStatus is MediaStatus.Error,
            host = player.console.host,
        )
    }

/**
 * - 连不上电视 ([reachable] = false): [TvPlaybackStep.Unreachable];
 * - 电视不在这一集上 ([onPage] = false): 手机刚让它播、它还在换过来 ([awaitingSwitch], 含还没读到电视) 是 [TvPlaybackStep.Starting];
 *   否则是在播别的 ([TvPlaybackStep.OtherContent], 带电视在播的番名 [tvTitle]; 什么也没在播时没有);
 * - 电视在这一集上且报了还没就绪的那一步 ([session], `api/player` 的 `session`, 带 [tvRemoteSessionCode] 写的码): 照那一步给,
 *   同电视自己的面板说法 (查源、缓冲、等你选源、出错…);
 * - 否则 (已就绪、电视播起来了不报、旧版电视不带码) 看电视的播放器 ([playerError]): 出错 [PlaybackSessionStatus.PlayerError];
 *   电视退出了播放页、这一集留在后台会话里 ([background]) [TvPlaybackStep.LeftPlayer]; 其余 [TvPlaybackStep.Playing].
 */
internal fun tvRemoteSessionStatus(
    reachable: Boolean?,
    onPage: Boolean,
    session: JsonObject?,
    playerError: Boolean,
    host: String,
    background: Boolean = false,
    awaitingSwitch: Boolean = true,
    tvTitle: String? = null,
): PlaybackSessionStatus = when {
    reachable == false -> PlaybackSessionStatus.OnTv(TvPlaybackStep.Unreachable, host)
    !onPage && awaitingSwitch -> PlaybackSessionStatus.OnTv(TvPlaybackStep.Starting)
    !onPage -> PlaybackSessionStatus.OnTv(TvPlaybackStep.OtherContent, title = tvTitle.orEmpty())
    else -> session?.let(::decodeTvRemoteSessionCode)?.takeUnless { it is PlaybackSessionStatus.OnTv }
        ?: when {
            playerError -> PlaybackSessionStatus.PlayerError
            background -> PlaybackSessionStatus.OnTv(TvPlaybackStep.LeftPlayer)
            else -> PlaybackSessionStatus.OnTv(TvPlaybackStep.Playing)
        }
}

/** [tvRemoteSessionCode] 的反面; 没有码 (旧版电视) 或认不得的码是 null */
private fun decodeTvRemoteSessionCode(session: JsonObject): PlaybackSessionStatus? = with(TvRemoteSessionCodes) {
    fun string(key: String) = (session[key] as? JsonPrimitive)?.contentOrNull
    fun int(key: String) = (session[key] as? JsonPrimitive)?.intOrNull ?: 0
    when (string(KEY_CODE)) {
        // 电视在后台保留着这一集、已就绪: 对手机来说就是电视在播这一集
        CODE_READY -> PlaybackSessionStatus.OnTv(TvPlaybackStep.Playing)
        CODE_PREPARING -> PlaybackSessionStatus.Preparing(
            stage = PlaybackPreparingStage.entries.firstOrNull { it.name == string(KEY_STAGE) }
                ?: PlaybackPreparingStage.SearchingSources,
            sourcesFinished = int(KEY_FINISHED),
            sourcesTotal = int(KEY_TOTAL),
            found = int(KEY_FOUND),
        )

        CODE_BUFFERING -> PlaybackSessionStatus.Buffering
        CODE_SELECTION -> PlaybackSessionStatus.NeedsSelection
        CODE_NO_MEDIA -> PlaybackSessionStatus.NoMedia
        CODE_PLAYER_ERROR -> PlaybackSessionStatus.PlayerError
        // 原因认不得 (电视上是未知错误) 时说播放出错
        CODE_LOAD_FAILED -> FAILURE_CAUSES[string(KEY_CAUSE)]?.let { PlaybackSessionStatus.LoadFailed(it) }
            ?: PlaybackSessionStatus.PlayerError

        else -> null
    }
}
