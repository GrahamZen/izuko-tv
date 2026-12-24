/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.domain.media.download.DownloadEpisodeOption
import me.him188.ani.app.tools.Progress
import me.him188.ani.app.tools.toProgress
import me.him188.ani.app.ui.download.components.DownloadItem
import me.him188.ani.app.ui.download.components.DownloadStatus
import me.him188.ani.app.ui.download.subject.DownloadRequestUiState
import me.him188.ani.app.ui.download.subject.EpisodeDownloadItem
import me.him188.ani.app.ui.download.subject.SubjectDownloadListItem
import me.him188.ani.app.ui.download.subject.SubjectDownloadsUiState
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.topic.FileSize
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.httpdownloader.DownloadRejection

/** 电视上一部作品的下载页此刻的样子, 手机照它画同一页 (见 [TvRemoteDownloadsCodec]). */
internal class TvRemoteDownloads(
    val state: SubjectDownloadsUiState,
    /** 下载用到的数据源叫什么 (mediaSourceId → 名字) */
    val sourceNames: Map<String, String>,
    /** 电视上暂停 / 继续 / 删除失败的个数, 手机看过后清零 */
    val failedOperations: Int,
    val dialog: Dialog?,
) {
    /** 电视上正在加的那一个下载走到哪一步 */
    sealed interface Dialog {
        /** 等着挑资源 (候选另外传, 见 [TvRemoteDownloadPicker]) */
        data class Picking(val episodeId: Int) : Dialog

        /** 选的资源 [chosen] 还覆盖别的集, 等着勾选一并下载哪几集 */
        class Episodes(val episodeId: Int, val chosen: Media, val options: List<DownloadEpisodeOption>) : Dialog

        class Failed(val rejection: DownloadRejection?, val unsupported: Boolean) : Dialog
    }
}

/** 挑资源那一步的候选与各数据源查得怎样, 以及这次的查询条件. */
internal class TvRemoteDownloadPicker(val sources: TvRemoteSources, val request: MediaFetchRequest?)

/**
 * 投屏时的下载页: 电视上一部作品的下载在电视与手机之间的写法. 电视照自己的下载页状态机写 (见 ui-tv androidMain 的 RemotePhoneDownloads),
 * 手机读回同一套界面状态 ([SubjectDownloadsUiState]), 喂给手机自己的下载页. 挑资源那一步的候选同选源面板 ([TvRemoteSourcesCodec]).
 */
internal object TvRemoteDownloadsCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(downloads: TvRemoteDownloads): JsonObject = buildJsonObject {
        val state = downloads.state
        state.title?.let { put("title", it) }
        state.totalEpisodes?.let { put("total", it) }
        put("episodesLoading", state.episodesLoading)
        put("downloadsLoading", state.downloadsLoading)
        put("episodesFailed", state.episodesFailed)
        put("downloadsFailed", state.downloadsFailed)
        putJsonArray("downloads") { for (d in state.downloads) addDownload(d) }
        putJsonArray("items") {
            for (item in state.items) addJsonObject {
                when (item) {
                    is SubjectDownloadListItem.Download -> put("download", item.download.id)
                    is SubjectDownloadListItem.Episode -> putJsonObject("episode") {
                        put("id", item.episode.episodeId)
                        put("sort", item.episode.sort.toString())
                        put("title", item.episode.title)
                        put("original", item.episode.originalTitle)
                        put("watch", item.episode.watchStatus.name)
                        put("published", item.episode.hasPublished)
                    }
                }
            }
        }
        putJsonObject("request") {
            putJsonArray("episodes") { for (id in state.request.episodeIds) add(JsonPrimitive(id)) }
            put("busy", state.request.busy)
            put("canCancel", state.request.canCancel)
            put("awaitingService", state.request.awaitingTorrentService)
        }
        putJsonObject("sources") { for ((id, name) in downloads.sourceNames) put(id, name) }
        put("failures", downloads.failedOperations)
        downloads.dialog?.let { put("dialog", encodeDialog(it)) }
    }

    fun decode(o: JsonObject): TvRemoteDownloads {
        val downloads = o.objects("downloads").mapNotNull(::decodeDownload)
        val byId = downloads.associateBy { it.id }
        return TvRemoteDownloads(
            state = SubjectDownloadsUiState(
                title = o.string("title"),
                items = o.objects("items").mapNotNull { item ->
                    item.string("download")?.let { id -> byId[id]?.let { SubjectDownloadListItem.Download(it) } }
                        ?: (item["episode"] as? JsonObject)?.let(::decodeEpisode)?.let { SubjectDownloadListItem.Episode(it) }
                },
                downloads = downloads,
                totalEpisodes = o.int("total"),
                episodesLoading = o.flag("episodesLoading"),
                downloadsLoading = o.flag("downloadsLoading"),
                episodesFailed = o.flag("episodesFailed"),
                downloadsFailed = o.flag("downloadsFailed"),
                request = (o["request"] as? JsonObject).let { r ->
                    DownloadRequestUiState(
                        episodeIds = (r?.get("episodes") as? JsonArray).orEmpty().mapNotNullTo(hashSetOf()) { (it as? JsonPrimitive)?.intOrNull },
                        busy = r.flag("busy"),
                        canCancel = r.flag("canCancel"),
                        awaitingTorrentService = r.flag("awaitingService"),
                    )
                },
            ),
            sourceNames = (o["sources"] as? JsonObject).orEmpty()
                .mapNotNull { (id, name) -> (name as? JsonPrimitive)?.contentOrNull?.let { id to it } }.toMap(),
            failedOperations = o.int("failures") ?: 0,
            dialog = (o["dialog"] as? JsonObject)?.let(::decodeDialog),
        )
    }

    fun encodePicker(sources: JsonObject, request: MediaFetchRequest?): JsonObject =
        if (request == null) sources else JsonObject(sources + ("request" to encodeRequest(request)))

    fun decodePicker(o: JsonObject): TvRemoteDownloadPicker =
        TvRemoteDownloadPicker(TvRemoteSourcesCodec.decode(o), (o["request"] as? JsonObject)?.let(::decodeRequest))

    private fun encodeRequest(request: MediaFetchRequest): JsonElement = json.encodeToJsonElement(MediaFetchRequest.serializer(), request)

    private fun decodeRequest(o: JsonObject): MediaFetchRequest? =
        runCatching { json.decodeFromJsonElement(MediaFetchRequest.serializer(), o) }.getOrNull()

    // region 一个下载

    private fun JsonArrayBuilder.addDownload(d: DownloadItem) = addJsonObject {
        put("id", d.id)
        put("subject", d.subjectId)
        put("episode", d.episodeId)
        put("sort", d.sort.toString())
        put("subjectName", d.subjectName)
        put("name", d.displayName)
        d.creationTime?.let { put("created", it) }
        putSize("speed", d.stats.downloadSpeed)
        putSize("size", d.stats.totalSize)
        putProgress("progress", d.stats.progress)
        put("status", d.status.name)
        putProgress("watched", d.playbackProgress)
        d.subjectCollectionType?.let { put("collection", it.name) }
        put("playability", d.playability.name)
        d.mediaSourceId?.let { put("source", it) }
        d.originMediaId?.let { put("media", it) }
        put("busy", d.isBusy)
        put("merging", d.isMerging)
        putProgress("mergeProgress", d.mergeProgress)
        put("awaitingService", d.awaitingTorrentService)
        put("awaitingInfo", d.awaitingTorrentInfo)
        put("waitingForPlayback", d.waitingForPlayback)
        put("unavailable", d.locationUnavailable)
        put("reconnected", d.locationReconnected)
        put("moving", d.locationMoving)
        put("accessLost", d.locationAccessLost)
        d.problem?.let {
            put("problem", it.kind.name)
            put("problemSince", it.sinceMillis)
        }
    }

    private fun decodeDownload(o: JsonObject): DownloadItem? {
        return DownloadItem(
            subjectId = o.int("subject") ?: return null,
            episodeId = o.int("episode") ?: return null,
            id = o.string("id") ?: return null,
            sort = EpisodeSort(o.string("sort").orEmpty()),
            subjectName = o.string("subjectName").orEmpty(),
            displayName = o.string("name").orEmpty(),
            creationTime = o.long("created"),
            stats = DownloadItem.Stats(downloadSpeed = o.size("speed"), progress = o.progress("progress"), totalSize = o.size("size")),
            status = o.enum<DownloadStatus>("status") ?: DownloadStatus.IN_PROGRESS,
            playbackProgress = o.progress("watched"),
            // 只给下载总页按引擎筛选用
            engineKey = null,
            subjectCollectionType = o.enum<UnifiedCollectionType>("collection"),
            playability = o.enum<DownloadItem.Playability>("playability") ?: DownloadItem.Playability.PLAYABLE,
            mediaSourceId = o.string("source"),
            isBusy = o.flag("busy"),
            originMediaId = o.string("media"),
            isMerging = o.flag("merging"),
            mergeProgress = o.progress("mergeProgress"),
            awaitingTorrentService = o.flag("awaitingService"),
            awaitingTorrentInfo = o.flag("awaitingInfo"),
            waitingForPlayback = o.flag("waitingForPlayback"),
            locationUnavailable = o.flag("unavailable"),
            locationReconnected = o.flag("reconnected"),
            locationMoving = o.flag("moving"),
            locationAccessLost = o.flag("accessLost"),
            problem = o.enum<DownloadItem.Problem.Kind>("problem")?.let { DownloadItem.Problem(it, o.long("problemSince") ?: 0L) },
        )
    }

    private fun decodeEpisode(o: JsonObject): EpisodeDownloadItem? {
        val title = o.string("title").orEmpty()
        return EpisodeDownloadItem(
            episodeId = o.int("id") ?: return null,
            sort = EpisodeSort(o.string("sort").orEmpty()),
            title = title,
            watchStatus = o.enum<UnifiedCollectionType>("watch") ?: UnifiedCollectionType.NOT_COLLECTED,
            hasPublished = o.flag("published"),
            originalTitle = o.string("original") ?: title,
        )
    }

    // endregion

    // region 加下载的那几步

    private fun encodeDialog(dialog: TvRemoteDownloads.Dialog): JsonObject = buildJsonObject {
        when (dialog) {
            is TvRemoteDownloads.Dialog.Picking -> {
                put("step", STEP_PICKING)
                put("episode", dialog.episodeId)
            }

            is TvRemoteDownloads.Dialog.Episodes -> {
                put("step", STEP_EPISODES)
                put("episode", dialog.episodeId)
                put("chosen", TvRemoteSourcesCodec.encodeMedia(dialog.chosen))
                putJsonArray("options") {
                    for (option in dialog.options) addJsonObject {
                        put("id", option.episodeId)
                        put("sort", option.sort.toString())
                        put("name", option.name)
                        put("availability", option.availability.name)
                        option.resourceTitle?.let { put("resource", it) }
                        put("current", option.isCurrent)
                    }
                }
            }

            is TvRemoteDownloads.Dialog.Failed -> {
                put("step", STEP_FAILED)
                dialog.rejection?.let { put("rejection", it.name) }
                put("unsupported", dialog.unsupported)
            }
        }
    }

    private fun decodeDialog(o: JsonObject): TvRemoteDownloads.Dialog? {
        val episodeId = o.int("episode") ?: 0
        return when (o.string("step")) {
            STEP_PICKING -> TvRemoteDownloads.Dialog.Picking(episodeId)
            STEP_EPISODES -> TvRemoteDownloads.Dialog.Episodes(
                episodeId = episodeId,
                chosen = o["chosen"]?.let(TvRemoteSourcesCodec::decodeMedia) ?: return null,
                options = o.objects("options").mapNotNull { option ->
                    DownloadEpisodeOption(
                        episodeId = option.int("id") ?: return@mapNotNull null,
                        sort = EpisodeSort(option.string("sort").orEmpty()),
                        name = option.string("name").orEmpty(),
                        availability = option.enum<DownloadEpisodeOption.Availability>("availability")
                            ?: DownloadEpisodeOption.Availability.UNMATCHED,
                        resourceTitle = option.string("resource"),
                        isCurrent = option.flag("current"),
                    )
                },
            )

            STEP_FAILED -> TvRemoteDownloads.Dialog.Failed(o.enum<DownloadRejection>("rejection"), o.flag("unsupported"))
            else -> null
        }
    }

    private const val STEP_PICKING = "pick"
    private const val STEP_EPISODES = "episodes"
    private const val STEP_FAILED = "failed"

    // endregion

    private fun JsonObjectBuilder.putSize(key: String, size: FileSize) {
        if (!size.isUnspecified) put(key, size.inBytes)
    }

    private fun JsonObjectBuilder.putProgress(key: String, progress: Progress) {
        progress.getOrNull()?.let { put(key, it) }
    }

    private fun JsonObject.size(key: String): FileSize = long(key)?.bytes ?: FileSize.Unspecified
    private fun JsonObject.progress(key: String): Progress = (this[key] as? JsonPrimitive)?.floatOrNull?.toProgress() ?: Progress.Unspecified
    private fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
    private fun JsonObject?.flag(key: String): Boolean = (this?.get(key) as? JsonPrimitive)?.booleanOrNull == true
    private inline fun <reified T : Enum<T>> JsonObject.enum(key: String): T? = string(key)?.let { name -> enumValues<T>().firstOrNull { it.name == name } }
}
