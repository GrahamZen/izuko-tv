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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.ui.episode.share.MediaShareData
import me.him188.ani.app.ui.subject.episode.EpisodePageState
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.datasources.api.topic.ResourceLocation

/** 播放页「外部链接」菜单要的链接: 平时是本机的, 投屏时是电视正在播的那条 (见 [tvShareDataOf]). */
@Composable
internal fun playbackShareData(vm: EpisodeViewModel, page: EpisodePageState): MediaShareData {
    val player = vm.player as? TvRemotePlayer ?: return page.shareData
    val snapshot by player.snapshot.collectAsState()
    val content = snapshot?.content
    return remember(content) { content?.let(::tvShareDataOf) ?: MediaShareData(null, null) }
}

/** 电视的播放状态 (`api/player`) 里正在播的那条: 来源网页是候选列表里选中那一项的 `url`, 播放地址 (视频流、种子) 是 [KEY_DOWNLOAD]. */
internal fun tvShareDataOf(content: JsonObject): MediaShareData {
    val selectedId = content.string("selectedId")
    val selected = content.objects("groups").flatMap { it.objects("items") }.firstOrNull { it.string("id") == selectedId }
    return MediaShareData(
        websiteUrl = selected?.string("url")?.ifEmpty { null },
        download = content[KEY_DOWNLOAD]?.let { runCatching { Json.decodeFromJsonElement(ResourceLocation.serializer(), it) }.getOrNull() },
    )
}

/** 电视给手机的播放地址 ([KEY_DOWNLOAD]); 只有在电视上才打得开的 (电视存储里的文件、电视本机的转发) 为 null, 不给. */
internal fun encodeShareDownload(download: ResourceLocation?): JsonElement? = download
    ?.takeUnless { it is ResourceLocation.LocalFile || LOOPBACK.containsMatchIn(it.uri) }
    ?.let { Json.encodeToJsonElement(ResourceLocation.serializer(), it) }

private fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

internal const val KEY_DOWNLOAD = "download"

private val LOOPBACK = Regex("^https?://(127\\.|localhost\\b|\\[::1])", RegexOption.IGNORE_CASE)
