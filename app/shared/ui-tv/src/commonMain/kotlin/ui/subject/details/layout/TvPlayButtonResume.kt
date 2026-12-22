/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import androidx.compose.foundation.background
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.data.models.player.playProgress
import me.him188.ani.app.data.repository.player.EpisodePlayHistoryRepository
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.subject.SubjectProgressState
import me.him188.ani.app.ui.subject.SubjectStatusStrings
import me.him188.ani.app.ui.subject.details.state.SubjectDetailsUiState
import me.him188.ani.app.ui.subject.renderEpAndSort

/*
 * 详情页 (手机 / 平板) 播放键上「这一集看到哪」: 按钮要播的那一集在这台设备的播放记录里看到一半时, 字写成「继续观看 第 N 话 · 05:25」,
 * 按钮底色左边按看到的比例铺深一截。只看这台设备自己的播放记录 (开着「播放到电视」时电视按它自己的记录续播, 这里不管)。
 */

/** 看到一半的那一集: 位置与看到的比例 (没有时长时 null, 不铺底色) */
@Immutable
internal class TvPlayResume(val positionMillis: Long, val progress: Float?)

/** [episodeId] 这一集在本机播放记录里看到一半 (位置大于 0、没到结尾) 时的样子, 否则 null; 播放记录一变跟着变 */
@Composable
internal fun rememberTvPlayResume(episodeId: Int?): TvPlayResume? {
    val repository = remember { GlobalKoin.get<EpisodePlayHistoryRepository>() }
    val flow = remember(repository, episodeId) {
        if (episodeId == null) {
            flowOf(null)
        } else {
            repository.flowByEpisodeIds(listOf(episodeId)).map { list -> list.firstOrNull { it.episodeId == episodeId }?.toResume() }
        }
    }
    val resume by flow.collectAsStateWithLifecycle(null)
    return resume
}

internal fun EpisodeHistory.toResume(): TvPlayResume? =
    takeIf { !isDeleted && positionMillis > 0 && !isFinished }?.let { TvPlayResume(positionMillis, playProgress) }

/**
 * 播放键的字: 有 [resume] 时「继续观看 第 N 话 · 05:25」(没标过看过时原本写「开始观看」, 也照这样写), 否则照 [SubjectProgressState.buttonText].
 */
internal fun tvPlayButtonText(
    progressState: SubjectProgressState,
    uiState: SubjectDetailsUiState,
    strings: SubjectStatusStrings,
    resume: TvPlayResume?,
): String {
    val episode = resume?.let { uiState.episodeListUiState.allEpisodes.firstOrNull { it.episodeId == progressState.episodeIdToPlay } }
        ?: return progressState.buttonText(strings)
    return strings.continueWatching(renderEpAndSort(episode.ep, episode.sort)) + " · " + renderResumePosition(resume.positionMillis)
}

/** 「05:25」, 过一小时「1:02:03」 */
internal fun renderResumePosition(millis: Long): String {
    val total = (millis / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    fun Long.two() = toString().padStart(2, '0')
    return if (h > 0) "$h:${m.two()}:${s.two()}" else "${m.two()}:${s.two()}"
}

/**
 * 播放键的底: 按钮的颜色 [base] 自己画 (按钮的容器色给透明), 左边按 [TvPlayResume.progress] 铺一截往页面底色靠一点的颜色, 字照旧压在上面。
 */
@Composable
internal fun Modifier.tvPlayResumeBackground(resume: TvPlayResume?, base: Color): Modifier {
    val fill = lerp(base, MaterialTheme.colorScheme.surface, TV_PLAY_RESUME_FILL_MIX)
    val progress = resume?.progress
    return clip(ButtonDefaults.shape).background(base).then(
        if (progress == null || progress <= 0f) Modifier
        else Modifier.drawBehind { drawRect(fill, size = Size(size.width * progress, size.height)) },
    )
}

/** 看过的那截往页面底色靠多少 */
private const val TV_PLAY_RESUME_FILL_MIX = 0.22f
