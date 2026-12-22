/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.subject.details.state.SubjectDetailsState
import me.him188.ani.app.ui.subject.details.state.SubjectDetailsUiState
import me.him188.ani.app.ui.subject.details.state.rememberTmdbSubjectProgressState
import me.him188.ani.app.ui.subject.episode.tv.remote.rememberTvRemotePlayLabel
import me.him188.ani.app.ui.subject.rememberSubjectStatusStrings

/**
 * 手机与平板详情页的主按钮: 播放 (正文色实底, 分集还没出来时转圈等着, 一集都没有时弹说明)。文字是「开始观看 / 继续观看第几话」,
 * 那一集看到一半时补上看到哪、底色铺一截 (见 TvPlayButtonResume)。
 * 开着「播放到电视」时写「在电视上播放第几话」、图标换成投屏, 不写本机看到哪 (见 rememberTvRemotePlayLabel)。
 */
@Composable
internal fun TouchDetailsPlayButton(
    state: SubjectDetailsState,
    uiState: SubjectDetailsUiState,
    onPlay: (episodeId: Int) -> Unit,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    iconSize: Dp = 20.dp,
    contentPadding: PaddingValues = ButtonDefaults.ButtonWithIconContentPadding,
) {
    val contentColor = MaterialTheme.colorScheme.onSurface
    // 连载信息按 TMDB 改成已开播时按钮文字跟着改 (见 rememberTmdbAiringLabelState); 要播哪一集不变
    val progressState = state.rememberTmdbSubjectProgressState(uiState)
    val playGate = rememberTvPlayEpisodesGate(
        state,
        loaded = !uiState.isPlaceholder,
        hasEpisodes = uiState.episodeListUiState.allEpisodes.isNotEmpty(),
        episodeIdToPlay = progressState.episodeIdToPlay,
        onPlay = onPlay,
    )
    val strings = rememberSubjectStatusStrings()
    val resume = rememberTvPlayResume(progressState.episodeIdToPlay)
    val onTv = rememberTvRemotePlayLabel(progressState.episodeIdToPlay, uiState.episodeListUiState.allEpisodes)
    Button(
        onClick = playGate::press,
        modifier = modifier.tvPlayResumeBackground(resume.takeIf { onTv == null }, contentColor),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.surface),
        contentPadding = contentPadding,
    ) {
        if (playGate.waiting) {
            CircularProgressIndicator(Modifier.size(18.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
        } else {
            Icon(if (onTv != null) Icons.Rounded.CastConnected else Icons.Rounded.PlayArrow, contentDescription = null, Modifier.size(iconSize))
        }
        Text(onTv ?: tvPlayButtonText(progressState, uiState, strings, resume), Modifier.padding(start = 8.dp), style = textStyle, maxLines = 1)
    }
    playGate.dialog?.let { outcome ->
        TvSubjectNoEpisodesDialog(fetchFailed = outcome == TvPlayEpisodesOutcome.FETCH_FAILED, onDismiss = playGate::dismissDialog)
    }
}
