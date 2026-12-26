/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonPrimitive
import me.him188.ani.app.domain.danmaku.server.DanmakuServerEntry
import me.him188.ani.app.domain.danmaku.server.DanmakuServerStore
import me.him188.ani.app.domain.danmaku.server.normalizeDanmakuServerUrl
import me.him188.ani.app.domain.tvremote.TvSyncJson

/** 自己加的弹幕服务器 (按地址认) 与停用的服务器: [TvSyncMediaSourcesPart] 里的一部分 */
internal class TvSyncDanmakuServers(private val servers: DanmakuServerStore) {
    val changes: Flow<Unit> get() = servers.flow.map { }

    suspend fun read(): Map<String, TvSyncLocal> = buildMap {
        val saved = servers.current()
        for (server in saved.servers) {
            val url = normalizeDanmakuServerUrl(server.url) ?: continue
            getOrPut(SERVER + url) { TvSyncLocal(TvSyncJson.encodeToJsonElement(DanmakuServerEntry.serializer(), server.copy(url = url))) }
        }
        for (url in saved.disabledUrls) put(SERVER_OFF + url, OFF)
    }

    suspend fun write(entries: Map<String, TvSyncEntry>) {
        val serverEntries = entries.under(SERVER)
        val serverOff = entries.under(SERVER_OFF)
        if (serverEntries.isEmpty() && serverOff.isEmpty()) return
        servers.update { saved ->
            val changed = serverEntries.mapValues { (_, entry) ->
                if (entry.gone) null else TvSyncJson.decodeFromJsonElement(DanmakuServerEntry.serializer(), entry.value)
            }
            val kept = saved.servers.mapNotNull { server ->
                val url = normalizeDanmakuServerUrl(server.url)
                if (url != null && url in changed) changed[url] else server
            }
            val known = kept.mapNotNullTo(HashSet()) { normalizeDanmakuServerUrl(it.url) }
            saved.copy(
                servers = kept + changed.mapNotNull { (url, server) -> server?.takeIf { url !in known } },
                disabledUrls = saved.disabledUrls.toggled(serverOff),
            )
        }
    }

    companion object {
        const val SERVER = "server:"
        const val SERVER_OFF = "serverOff:"
        private val OFF = TvSyncLocal(JsonPrimitive(true))
    }
}
