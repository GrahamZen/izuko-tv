/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeEpisodeCard
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeEpisodeGrid
import me.him188.ani.app.ui.foundation.tv.nativeview.useComposeWalls
import me.him188.ani.app.ui.foundation.tv.tvPrefersTmdbText
import me.him188.ani.app.ui.foundation.tv.tvUseOriginalTitle
import me.him188.ani.app.ui.subject.details.sections.episodeStillImageUrl
import me.him188.ani.app.ui.subject.details.sections.tvEpisodeName
import me.him188.ani.app.ui.subject.episode.list.EpisodeListItem

/**
 * 安卓上是原生网格 (TvNativeEpisodeGrid): 剧照卡同详情页的选集行, 集号格自己画. 手机与调试开关 ([useComposeWalls]) 画 Compose 版, 同 iOS.
 */
@Composable
internal actual fun TvAllEpisodesGrid(
    episodes: List<EpisodeListItem>,
    numbers: Boolean,
    selectedIndex: Int,
    currentEpisodeId: Int?,
    stills: Map<Int, String>,
    names: Map<Int, String>,
    playProgress: Map<Int, Float>,
    touch: Boolean,
    onFocused: (index: Int) -> Unit,
    onClick: (index: Int) -> Unit,
    onLongPress: (index: Int) -> Unit,
    modifier: Modifier,
) {
    if (useComposeWalls) {
        TvAllEpisodesComposeGrid(
            episodes, numbers, selectedIndex, currentEpisodeId, stills, names, playProgress, touch, onFocused, onClick, onLongPress, modifier,
        )
        return
    }
    val useOriginalTitle = tvUseOriginalTitle()
    val prefersTmdb = tvPrefersTmdbText()
    val cards = remember(episodes, stills, names, playProgress, currentEpisodeId, useOriginalTitle, prefersTmdb, touch) {
        episodes.map { it.toNativeCard(stills, names, playProgress, currentEpisodeId, prefersTmdb, useOriginalTitle, watchedCheck = touch) }
    }
    TvNativeEpisodeGrid(
        cards = cards,
        numbers = numbers,
        watchedCheck = touch,
        selectedIndex = selectedIndex,
        touchTaps = touch,
        onFocused = onFocused,
        onClick = onClick,
        onLongPress = onLongPress,
        modifier = modifier,
    )
}

/** 一集换成原生网格的一格 (同详情页选集行的那张卡: 剧照用卡片档的 URL, 看过的满条). */
private fun EpisodeListItem.toNativeCard(
    stills: Map<Int, String>,
    names: Map<Int, String>,
    playProgress: Map<Int, Float>,
    currentEpisodeId: Int?,
    prefersTmdb: Boolean,
    useOriginalTitle: Boolean,
    /** 触屏 (平板) 的看过样式: 看完的打勾不给满条, 进度只给看到一半且不是正在看的 (同平板的 TvPadEpisodeCard). */
    watchedCheck: Boolean,
): TvNativeEpisodeCard {
    val watched = isDoneOrDropped
    val progress = playProgress[episodeId]
    return TvNativeEpisodeCard(
        id = episodeId,
        sort = sort.toString(),
        name = tvEpisodeName(names, prefersTmdb, useOriginalTitle),
        stillUrl = stills[episodeId]?.let(::episodeStillImageUrl),
        playing = episodeId == currentEpisodeId,
        watched = watched,
        progress = when {
            !watchedCheck -> if (watched) 1f else progress
            watched || episodeId == currentEpisodeId -> null
            else -> progress?.takeIf { it > 0f && it < 1f }
        },
    )
}
