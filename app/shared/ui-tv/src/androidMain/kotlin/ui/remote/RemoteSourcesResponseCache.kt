/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.him188.ani.app.domain.media.selector.MaybeExcludedMedia
import me.him188.ani.app.ui.mediafetch.MediaSourceResultPresentation
import me.him188.ani.app.ui.subject.episode.tv.remote.TvRemoteSourcesCodec
import me.him188.ani.datasources.api.Media

/** 每个播放页只持有最近一次选源快照。输入来自不可变的界面状态，替换同长度列表也会重新编码。 */
internal class RemoteSourcesResponseCache {
    private class Entry(
        val candidates: List<MaybeExcludedMedia>,
        val selected: Media?,
        val sources: List<MediaSourceResultPresentation>,
        val fullSearch: Boolean?,
    ) {
        private val body = TvRemoteSourcesCodec.encode(candidates, selected, sources, fullSearch)
        val version = body.toString().hashCode().toString()
        val response = JsonObject(body + ("v" to JsonPrimitive(version)))
        val same = buildJsonObject {
            put("v", version)
            put("same", true)
        }
    }

    private var last: Entry? = null

    @Synchronized
    fun response(
        knownVersion: String?,
        candidates: List<MaybeExcludedMedia>,
        selected: Media?,
        sources: List<MediaSourceResultPresentation>,
        fullSearch: Boolean?,
    ): JsonObject {
        val entry = last?.takeIf {
            it.candidates === candidates && it.selected === selected && it.sources === sources && it.fullSearch == fullSearch
        } ?: Entry(candidates, selected, sources, fullSearch).also { last = it }
        return if (entry.version == knownVersion) entry.same else entry.response
    }
}
