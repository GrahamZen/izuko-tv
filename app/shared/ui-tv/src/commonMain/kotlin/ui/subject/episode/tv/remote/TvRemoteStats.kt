/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import me.him188.ani.app.domain.tvremote.TvRemoteConsole
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.app.videoplayer.ui.PlayerStatsRowsOverlay
import kotlin.time.Duration.Companion.seconds

/**
 * 遥控模式下的「播放信息」: 同本机那块悬浮层, 写的是电视上播放器的 (`api/player?stats=1`, 开着期间每秒读一次; 电视有人读才采集).
 * 电视还没采到时先不画.
 * @return 是遥控模式 (调用方就不画本机的了)
 */
@Composable
internal fun tvRemotePlayerStats(vm: EpisodeViewModel, modifier: Modifier = Modifier): Boolean {
    val player = vm.player as? TvRemotePlayer ?: return false
    var rows by remember(player) { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(player) {
        while (true) {
            // 带上手上的版本: 整份状态没变时电视只回进度与播放信息那一截
            val version = player.snapshot.value?.version
            val params = listOfNotNull("stats" to "1", version?.let { "v" to it }).toTypedArray()
            player.console.getJson(TvRemoteConsole.PATH_PLAYER, *params)?.let { rows = tvPlayerStatsRows(it) }
            delay(1.seconds)
        }
    }
    if (rows.isNotEmpty()) PlayerStatsRowsOverlay(rows, modifier)
    return true
}

/** 电视回包里「播放信息」的各行 (名字 to 值, 都是电视写好的字); 电视还没采到或退出了播放页时为空. */
internal fun tvPlayerStatsRows(answer: JsonObject): List<Pair<String, String>> =
    ((answer["playback"] as? JsonObject)?.get("stats") as? JsonArray).orEmpty()
        .mapNotNull { row -> (row as? JsonObject)?.let { it.string("k") to it.string("v") } }
