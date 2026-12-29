/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import me.him188.ani.app.domain.media.TranscodedPlaybacks
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.player_stats_file
import me.him188.ani.app.ui.lang.player_stats_file_transcoded
import me.him188.ani.app.ui.lang.player_transcoded
import me.him188.ani.app.ui.mediaselect.summary.MediaSelectorSummary
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import org.jetbrains.compose.resources.stringResource

/*
 * 播放器里「转码」两个字: 放的是网盘转码后的视频时写在数据源名后面, 放原文件时什么都不写 (见 TranscodedPlaybacks).
 */

/** [mediaId] 这条资源放的是不是网盘转码后的视频. */
@Composable
internal fun isTranscodedPlayback(mediaId: String?): Boolean {
    val transcoded by TranscodedPlaybacks.mediaIds.collectAsState()
    return mediaId != null && mediaId in transcoded
}

/** 电视放的是不是网盘转码后的视频: 手机、平板遥控电视时照电视给的状态 ([content], 见 TvRemotePlayer.snapshot) 写. */
internal fun isTranscodedOnTv(content: JsonObject?): Boolean = (content?.get("selectedTranscoded") as? JsonPrimitive)?.booleanOrNull == true

/** 播放页上选中的资源放的是不是网盘转码后的视频; 遥控电视时说的是电视那边. */
@Composable
internal fun isTranscodedPlayback(vm: EpisodeViewModel, summary: MediaSelectorSummary): Boolean {
    (vm.player as? TvRemotePlayer)?.let { player ->
        val snapshot by player.snapshot.collectAsState()
        return isTranscodedOnTv(snapshot?.content)
    }
    return isTranscodedPlayback((summary as? MediaSelectorSummary.Selected)?.mediaId)
}

/** 数据源名 [name] 后面加上「· 转码」; 不是转码 ([transcoded] 为 false) 时原样. */
@Composable
internal fun sourceNameWithTranscoded(name: String, transcoded: Boolean): String =
    if (transcoded) name + " · " + stringResource(Lang.player_transcoded) else name

/** 选中的资源放的是转码流时, 摘要里的数据源名后面加上「· 转码」. */
@Composable
internal fun MediaSelectorSummary.withTranscodedMark(): MediaSelectorSummary {
    if (this !is MediaSelectorSummary.Selected || !isTranscodedPlayback(mediaId)) return this
    return copy(source = source.copy(sourceName = sourceNameWithTranscoded(source.sourceName, transcoded = true)))
}

/** 「播放信息」里多写的几行: 装在播放器里的是网盘转码后的视频时一行「文件」. */
@Composable
internal fun transcodedStatsRows(vm: EpisodeViewModel): List<Pair<String, String>> {
    val loaded by vm.loadedMedia.collectAsState()
    if (!isTranscodedPlayback(loaded?.mediaId)) return emptyList()
    return listOf(stringResource(Lang.player_stats_file) to stringResource(Lang.player_stats_file_transcoded))
}
