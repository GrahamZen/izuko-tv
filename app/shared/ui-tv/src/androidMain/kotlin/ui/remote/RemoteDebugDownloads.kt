/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadProblem
import me.him188.ani.app.domain.media.download.supervisor.DownloadSupervisor
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.utils.platform.currentTimeMillis
import org.koin.mp.KoinPlatform
import kotlin.time.Duration.Companion.seconds

/**
 * 调试: 看下载监督 ([DownloadSupervisor]) 眼里的各份下载 (设计见 docs/contributing/code/media/media-downloads.md「下载监督」).
 * 只有 debug 包能用 (经 [RemoteDebugActions]).
 *
 * `GET api/debug/downloads[?owner=subscription]`: 各份的归属、在不在 (`PRESENT` / `UNREADABLE` / `PENDING` / `GONE`)、名额键、
 * 进度、问题与从几点开始, 以及整机挡着新下载的原因; `counts` 是下载监督重建各份、走排队的次数 (进程起来以后). 给了 `owner=subscription` 时只列订阅建的.
 */
internal object RemoteDebugDownloads {
    const val PATH = "api/debug/downloads"

    /** 下载列表至多等这么久读出来 */
    private val LOAD_TIMEOUT = 15.seconds

    private val supervisor: DownloadSupervisor get() = KoinPlatform.getKoin().get()

    fun handle(request: LanHttpRequest): JsonObject? {
        if (request.method != "GET") return null
        val subscriptionOnly = "owner=subscription" in request.query.split('&')
        val downloads = runBlocking { withTimeoutOrNull(LOAD_TIMEOUT) { supervisor.downloads.filterNotNull().first() } }
            ?: return buildJsonObject {
                put("ok", false)
                put("message", "the download list is not loaded yet")
            }
        val now = currentTimeMillis()
        return buildJsonObject {
            put("ok", true)
            supervisor.deviceHold.value?.let { put("deviceHold", it.name) }
            supervisor.counts.value.let { counts ->
                putJsonObject("counts") {
                    put("rebuilds", counts.rebuilds)
                    put("passes", counts.passes)
                }
            }
            putJsonArray("downloads") {
                for (download in downloads) {
                    if (subscriptionOnly && download.owner !is DownloadOwner.Subscription) continue
                    addJsonObject { putDownload(download, now) }
                }
            }
        }
    }

    private fun JsonObjectBuilder.putDownload(download: SupervisedDownload, now: Long) {
        put("cacheId", download.cacheId)
        when (val owner = download.owner) {
            is DownloadOwner.Subscription -> putJsonObject("owner") {
                put("kind", "subscription")
                put("subjectId", owner.subjectId)
                put("subscribedAt", owner.subscribedAtMillis)
            }

            DownloadOwner.Other -> putJsonObject("owner") { put("kind", "other") }
        }
        download.subjectId?.let { put("subjectId", it) }
        download.episodeId?.let { put("episodeId", it) }
        put("mediaId", download.mediaId)
        put("slot", download.slotKey)
        put("presence", download.presence.name)
        put("progress", download.progress)
        put("totalBytes", download.totalBytes)
        put("finished", download.finished)
        put("awaitingTorrentInfo", download.awaitingTorrentInfo)
        put("pausedForSpace", download.pausedForSpace)
        put("pausedByUser", download.pausedByUser)
        download.createdAtMillis?.let { put("createdAt", it) }
        download.problem?.let { problem ->
            putJsonObject("problem") {
                put(
                    "kind",
                    when (problem) {
                        is DownloadProblem.NoTorrentInfo -> "NO_TORRENT_INFO"
                        is DownloadProblem.Stalled -> "STALLED"
                        is DownloadProblem.Failed -> "FAILED"
                    },
                )
                put("since", problem.sinceMillis)
                put("minutes", (now - problem.sinceMillis) / 60_000)
            }
        }
    }
}
