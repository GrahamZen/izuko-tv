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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.ui.episode.share.MediaShareData
import me.him188.ani.app.ui.subject.episode.EpisodePageState
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.datasources.api.topic.ResourceLocation

/**
 * 播放页「外部链接」菜单要的链接: 投屏时是电视正在播的那条 (`api/player` 的 [KEY_LINKS]), 平时是本机的. 旧版电视不给时为 null, 调用方不放这一项.
 */
@Composable
internal fun playbackShareData(vm: EpisodeViewModel, page: EpisodePageState): MediaShareData? {
    val player = vm.player as? TvRemotePlayer ?: return page.shareData
    val snapshot by player.snapshot.collectAsState()
    val links = snapshot?.content?.get(KEY_LINKS) as? JsonObject
    return remember(links) { links?.let(::decodeShareLinks) }
}

/** [MediaShareData] 在电视与手机之间的写法; 只有在电视上才打得开的地址 (电视存储里的文件、电视本机的转发) 不给. */
internal fun encodeShareLinks(data: MediaShareData): JsonObject = buildJsonObject {
    data.websiteUrl?.let { put("web", it) }
    data.download?.takeUnless { it is ResourceLocation.LocalFile || LOOPBACK.containsMatchIn(it.uri) }
        ?.let { put("download", Json.encodeToJsonElement(ResourceLocation.serializer(), it)) }
}

internal fun decodeShareLinks(o: JsonObject): MediaShareData = MediaShareData(
    websiteUrl = (o["web"] as? JsonPrimitive)?.contentOrNull,
    download = o["download"]?.let { runCatching { Json.decodeFromJsonElement(ResourceLocation.serializer(), it) }.getOrNull() },
)

internal const val KEY_LINKS = "links"

private val LOOPBACK = Regex("^https?://(127\\.|localhost\\b|\\[::1])", RegexOption.IGNORE_CASE)
