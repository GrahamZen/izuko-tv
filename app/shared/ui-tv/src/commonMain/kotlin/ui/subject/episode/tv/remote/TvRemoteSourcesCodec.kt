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
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.domain.media.fetch.MediaSourceFetchState
import me.him188.ani.app.domain.media.selector.MatchMetadata
import me.him188.ani.app.domain.media.selector.MaybeExcludedMedia
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.media.selector.UnsafeOriginalMediaAccess
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAuthException
import me.him188.ani.app.domain.mediasource.clouddrive.cloudDriveLoginRequired
import me.him188.ani.app.domain.mediasource.web.PageExpectation
import me.him188.ani.app.domain.mediasource.web.SolveRequest
import me.him188.ani.app.domain.mediasource.web.WebCaptchaKind
import me.him188.ani.app.ui.mediafetch.MediaSourceResultListPresentation
import me.him188.ani.app.ui.mediafetch.MediaSourceResultPresentation
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.topic.EpisodeRange

/** 电视那边「选择数据源」面板的样子, 手机遥控模式照它画同一个面板 (见 [TvRemoteSourcesCodec]). */
internal class TvRemoteSources(
    /** 候选, 含被排除的 (同选源器的 filteredCandidates) */
    val candidates: List<MaybeExcludedMedia>,
    val selected: Media?,
    val results: MediaSourceResultListPresentation,
    /** 电视上开没开完整搜索; null = 电视那边不支持 */
    val fullSearch: Boolean?,
)

/**
 * 遥控模式的「选择数据源」面板要的数据在电视与手机之间的写法: 电视照它写 (见 ui-tv androidMain 的 RemotePhonePlayback.sources),
 * 手机照它读回 [MaybeExcludedMedia] / [MediaSourceResultPresentation], 喂给与本机同一个面板 (TabletSourcePanelContent).
 * 资源按 [DefaultMedia] 写 (缓存的那种照它的字段拆平, 选的时候电视按 mediaId 认); 排除原因、数据源状态按固定的名字写 (不用类名: 正式包混淆后类名会变).
 * 电视上要验证、要登录网盘的源在手机上照样是这两种状态 (验证让电视打开验证页, 登录在手机上扫码登录电视的网盘).
 */
@OptIn(UnsafeOriginalMediaAccess::class)
internal object TvRemoteSourcesCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(
        candidates: List<MaybeExcludedMedia>,
        selected: Media?,
        sources: List<MediaSourceResultPresentation>,
        fullSearch: Boolean?,
    ): JsonObject = buildJsonObject {
        put("selected", selected?.let(::encodeMedia) ?: JsonNull)
        putJsonArray("candidates") { for (c in candidates) add(encodeCandidate(c)) }
        putJsonArray("sources") { for (s in sources) add(encodeSource(s)) }
        fullSearch?.let { put("fullSearch", it) }
    }

    fun decode(o: JsonObject): TvRemoteSources = TvRemoteSources(
        candidates = (o["candidates"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::decodeCandidate) },
        selected = o["selected"]?.let(::decodeMedia),
        results = MediaSourceResultListPresentation(
            (o["sources"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::decodeSource) },
        ),
        fullSearch = (o["fullSearch"] as? JsonPrimitive)?.booleanOrNull,
    )

    // region media

    private fun encodeMedia(m: Media): JsonElement = json.encodeToJsonElement(DefaultMedia.serializer(), m.flattened())

    private fun decodeMedia(e: JsonElement): Media? =
        if (e is JsonObject) runCatching { json.decodeFromJsonElement(DefaultMedia.serializer(), e) }.getOrNull() else null

    private fun Media.flattened(): DefaultMedia = this as? DefaultMedia ?: DefaultMedia(
        mediaId = mediaId,
        mediaSourceId = mediaSourceId,
        originalUrl = originalUrl,
        download = download,
        originalTitle = originalTitle,
        publishedTime = publishedTime,
        properties = properties,
        episodeRange = episodeRange,
        extraFiles = extraFiles,
        location = location,
        kind = kind,
    )

    private fun encodeCandidate(c: MaybeExcludedMedia): JsonObject = buildJsonObject {
        put("media", encodeMedia(c.original))
        when (c) {
            is MaybeExcludedMedia.Included -> putJsonObject("match") {
                put("subject", c.metadata.subjectMatchKind.name)
                put("episode", c.metadata.episodeMatchKind.name)
                put("similarity", c.metadata.similarity)
            }

            is MaybeExcludedMedia.Excluded -> put("excluded", encodeReason(c.exclusionReason))
        }
    }

    private fun decodeCandidate(o: JsonObject): MaybeExcludedMedia? {
        val media = o["media"]?.let(::decodeMedia) ?: return null
        (o["excluded"] as? JsonObject)?.let { excluded ->
            return MaybeExcludedMedia.Excluded(media, decodeReason(excluded) ?: return null)
        }
        val match = o["match"] as? JsonObject
        return MaybeExcludedMedia.Included(
            media,
            MatchMetadata(
                subjectMatchKind = match.string("subject")
                    ?.let { name -> MatchMetadata.SubjectMatchKind.entries.firstOrNull { it.name == name } }
                    ?: MatchMetadata.SubjectMatchKind.FUZZY,
                episodeMatchKind = match.string("episode")
                    ?.let { name -> MatchMetadata.EpisodeMatchKind.entries.firstOrNull { it.name == name } }
                    ?: MatchMetadata.EpisodeMatchKind.NONE,
                similarity = (match?.get("similarity") as? JsonPrimitive)?.intOrNull ?: 0,
            ),
        )
    }

    private fun encodeReason(r: MediaExclusionReason): JsonObject = buildJsonObject {
        val (type, range) = when (r) {
            is MediaExclusionReason.EpisodeMismatch -> "episode" to r.episodeRange
            is MediaExclusionReason.SingleEpisodeForCompleteSubject -> "single" to r.episodeRange
            MediaExclusionReason.ExcludedAlliance -> "alliance" to null
            MediaExclusionReason.MediaWithoutSubtitle -> "raw" to null
            MediaExclusionReason.UnsupportedByPlatformPlayer -> "unsupported" to null
            MediaExclusionReason.FromSequelSeason -> "sequel" to null
            MediaExclusionReason.FromSeriesSeason -> "series" to null
            MediaExclusionReason.PublishedBeforeAiring -> "early" to null
            MediaExclusionReason.SubjectNameMismatch -> "name" to null
            MediaExclusionReason.CacheNotReady -> "cache" to null
            MediaExclusionReason.ExcludedTitle -> "title" to null
            MediaExclusionReason.UnknownVolumeEpisodes -> "volume" to null
        }
        put("type", type)
        range?.let { put("range", json.encodeToJsonElement(EpisodeRange.serializer(), it)) }
    }

    private fun decodeReason(o: JsonObject): MediaExclusionReason? {
        val range = o["range"]?.let { runCatching { json.decodeFromJsonElement(EpisodeRange.serializer(), it) }.getOrNull() }
        return when (o.string("type")) {
            "episode" -> MediaExclusionReason.EpisodeMismatch(range)
            "single" -> MediaExclusionReason.SingleEpisodeForCompleteSubject(range)
            "alliance" -> MediaExclusionReason.ExcludedAlliance
            "raw" -> MediaExclusionReason.MediaWithoutSubtitle
            "unsupported" -> MediaExclusionReason.UnsupportedByPlatformPlayer
            "sequel" -> MediaExclusionReason.FromSequelSeason
            "series" -> MediaExclusionReason.FromSeriesSeason
            "early" -> MediaExclusionReason.PublishedBeforeAiring
            "name" -> MediaExclusionReason.SubjectNameMismatch
            "cache" -> MediaExclusionReason.CacheNotReady
            "title" -> MediaExclusionReason.ExcludedTitle
            "volume" -> MediaExclusionReason.UnknownVolumeEpisodes
            else -> null
        }
    }

    // endregion

    // region sources

    private fun encodeSource(s: MediaSourceResultPresentation): JsonObject = buildJsonObject {
        put("instance", s.instanceId)
        put("id", s.mediaSourceId)
        put("name", s.info.displayName)
        s.info.iconUrl?.let { put("icon", it) }
        s.info.iconResourceId?.let { put("iconRes", it) }
        put("kind", s.kind.name)
        put("total", s.totalCount)
        put("preferred", s.isPreferred)
        when (val state = s.state) {
            MediaSourceFetchState.Idle -> put("state", "idle")
            MediaSourceFetchState.Disabled -> put("state", "disabled")
            MediaSourceFetchState.Working -> put("state", "working")
            is MediaSourceFetchState.Succeed -> put("state", "succeed")
            is MediaSourceFetchState.Paused -> put("state", "paused")
            is MediaSourceFetchState.RateLimited -> {
                put("state", "limited")
                put("retryAt", state.retryAt)
            }

            is MediaSourceFetchState.CaptchaRequired -> put("state", "captcha")
            is MediaSourceFetchState.Failed -> {
                val login = state.cloudDriveLoginRequired
                put("state", if (login != null) "login" else "failed")
                login?.driveId?.let { put("driveId", it) }
            }

            is MediaSourceFetchState.Abandoned -> put("state", "abandoned")
        }
    }

    private fun decodeSource(o: JsonObject): MediaSourceResultPresentation? {
        val id = o.string("id") ?: return null
        val state = when (o.string("state")) {
            "idle" -> MediaSourceFetchState.Idle
            "disabled" -> MediaSourceFetchState.Disabled
            "working" -> MediaSourceFetchState.Working
            "paused" -> MediaSourceFetchState.Paused(0)
            "limited" -> MediaSourceFetchState.RateLimited((o["retryAt"] as? JsonPrimitive)?.longOrNull ?: 0L, 0)
            "failed" -> MediaSourceFetchState.Failed(TvRemoteSourceFailure, 0)
            // 电视上的网盘没登录: 手机上照样写「未登录」, 点了在手机上扫码登录电视的网盘 (见 TvRemoteDriveLogin)
            "login" -> MediaSourceFetchState.Failed(CloudDriveAuthException(driveId = o.string("driveId")), 0)
            // 要人机验证: 手机上照样写「需验证」, 点了让电视打开验证页 (验证在电视上做)
            "captcha" -> MediaSourceFetchState.CaptchaRequired(
                SolveRequest(mediaSourceId = id, pageUrl = "", kind = WebCaptchaKind.Unknown, expectation = PageExpectation.AnyContent),
                0,
            )
            "abandoned" -> MediaSourceFetchState.Abandoned(TvRemoteSourceFailure, 0)
            else -> MediaSourceFetchState.Succeed(0)
        }
        return MediaSourceResultPresentation(
            instanceId = o.string("instance") ?: id,
            mediaSourceId = id,
            state = state,
            info = MediaSourceInfo(displayName = o.string("name") ?: id, iconUrl = o.string("icon"), iconResourceId = o.string("iconRes")),
            kind = o.string("kind")?.let { name -> MediaSourceKind.entries.firstOrNull { it.name == name } } ?: MediaSourceKind.WEB,
            totalCount = (o["total"] as? JsonPrimitive)?.intOrNull ?: 0,
            isPreferred = (o["preferred"] as? JsonPrimitive)?.booleanOrNull == true,
        )
    }

    // endregion

    private fun JsonObject?.string(key: String) = (this?.get(key) as? JsonPrimitive)?.contentOrNull
}

/** 电视那边这个源没查成: 手机上只知道它没查成, 原因写在电视上 */
private object TvRemoteSourceFailure : Exception("Failed on the TV")
