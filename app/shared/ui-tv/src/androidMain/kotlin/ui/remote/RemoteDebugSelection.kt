/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.domain.media.selection.SelectionInput
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.media.selection.SourceSelectionService
import me.him188.ani.app.domain.media.selection.Version
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.datasources.api.Media
import org.koin.mp.KoinPlatform

/**
 * 调试: 用选源服务 ([SourceSelectionService]) 看播放器当前这一集的结果分成哪些版本, 对照选源面板. 只有 debug 包能用.
 *
 * `GET api/debug/selection/versions[?prefs=default]`: 版本 (名字、类别、偏好内外、偏好内的在偏好里的档 (`rank`: 分辨率.字幕语言.字幕组)、排除原因、分辨率、字幕、每集大小、合集、出到第几集、
 * 搜到几次、最好的那条), 只按偏好挑的版本 (`preferred`), 挑不出就兜底的那一条 (`best`). 偏好默认是播放的那套
 * (这部作品记的叠在默认偏好上); `prefs=default` 时只用默认偏好, 看不带这部作品手选记录时挑什么.
 */
internal object RemoteDebugSelection {
    const val PATH = "api/debug/selection/versions"

    private val service: SourceSelectionService get() = KoinPlatform.getKoin().get()

    fun handle(player: RemotePlayerHandle?, request: LanHttpRequest): JsonObject? {
        if (!RemoteDebugSettings.enabled) return result(false, "只有 debug 包能用调试操作")
        if (request.method != "GET") return null
        val handle = player ?: return result(false, "没有在播放")
        return runBlocking { versions(handle, onlyDefault = "prefs=default" in request.query.split('&')) }
    }

    private suspend fun versions(handle: RemotePlayerHandle, onlyDefault: Boolean): JsonObject {
        val session = handle.vm.episodeSession.value
        val bundle = session.infoBundleFlow.replayCache.lastOrNull() ?: return result(false, "这一集的信息还没读出来")
        val fetchSelect = session.fetchSelectFlow.replayCache.lastOrNull() ?: return result(false, "这一集还没开始查")
        val fetch = fetchSelect.mediaFetchSession
        val input = SelectionInput(bundle, fetch.cumulativeResults.first(), fetch.latestRequest.first())
        val koin = KoinPlatform.getKoin()
        val playback = SelectionPreferences.playbackOf(bundle.subjectId, koin.get(), koin.get())
        val preferences = if (onlyDefault) playback.copy(subject = MediaPreference.Empty) else playback

        val versions = service.versions(input, preferences) ?: return result(false, "选源器的上下文没准备好")
        val preferred = service.preferred(input, preferences)
        val best = service.best(input, preferences)
        return buildJsonObject {
            put("ok", true)
            put("subjectId", bundle.subjectId)
            put("episodeId", bundle.episodeId)
            put("prefs", if (onlyDefault) "default" else "playback")
            put("results", input.results.size)
            preferred?.let { put("preferred", it.name) }
            best?.let { putJsonObject("best") { putMedia(it) } }
            putJsonArray("versions") {
                for (version in versions) addJsonObject { putVersion(version) }
            }
        }
    }

    private fun JsonObjectBuilder.putVersion(version: Version) {
        put("name", version.name)
        put("category", version.category.name)
        put("standing", version.standing.name)
        version.preferenceRank?.let { put("rank", "${it.resolution}.${it.language}.${it.alliance}") }
        version.excludedBy?.let { put("excludedBy", it::class.simpleName) }
        put("kindListed", version.kindListed)
        put("source", version.mediaSourceId)
        version.tier?.let { put("tier", it.value.toLong()) }
        version.episodeSizeBytes?.let { put("episodeSize", it) }
        put("batch", version.batch)
        version.latestEpisode?.let { put("latest", it.toString()) }
        put("count", version.occurrences)
        putJsonObject("best") { putMedia(version.best) }
    }

    private fun JsonObjectBuilder.putMedia(media: Media) {
        put("id", media.mediaId)
        put("source", media.mediaSourceId)
        put("title", media.originalTitle)
        put("resolution", media.properties.resolution)
        putJsonArray("languages") { media.properties.subtitleLanguageIds.forEach { add(it) } }
    }

    private fun result(ok: Boolean, message: String): JsonObject = buildJsonObject {
        put("ok", ok)
        put("message", message)
    }
}
