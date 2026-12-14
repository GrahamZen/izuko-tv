/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

@file:OptIn(UnsafeOriginalMediaAccess::class)

package me.him188.ani.app.ui.subject.episode.tv.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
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
import me.him188.ani.app.ui.mediafetch.MediaSourceResultPresentation
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvRemoteSourcesCodecTest {
    private fun media(id: String, source: String, kind: MediaSourceKind = MediaSourceKind.WEB) = createTestDefaultMedia(
        mediaId = id,
        mediaSourceId = source,
        originalUrl = "https://example.com/$id",
        download = ResourceLocation.HttpStreamingFile("https://example.com/$id.m3u8"),
        originalTitle = "Title $id",
        publishedTime = 123,
        properties = createTestMediaProperties(alliance = "group", resolution = "1080P", subtitleLanguageIds = listOf("CHS")),
        episodeRange = EpisodeRange.single(EpisodeSort(3)),
        location = MediaSourceLocation.Online,
        kind = kind,
    )

    private fun source(id: String, state: MediaSourceFetchState, total: Int = 0) = MediaSourceResultPresentation(
        instanceId = "instance-$id",
        mediaSourceId = id,
        state = state,
        info = MediaSourceInfo(displayName = "Name $id", iconUrl = "https://example.com/$id.png"),
        kind = MediaSourceKind.WEB,
        totalCount = total,
        isPreferred = id == "a",
    )

    /** 电视写出去再在手机上读回来 (中间过一遍字符串, 同局域网上传的那样) */
    private fun roundTrip(
        candidates: List<MaybeExcludedMedia>,
        selected: Media?,
        sources: List<MediaSourceResultPresentation>,
        fullSearch: Boolean?,
    ): TvRemoteSources {
        val text = TvRemoteSourcesCodec.encode(candidates, selected, sources, fullSearch).toString()
        return TvRemoteSourcesCodec.decode(Json.parseToJsonElement(text).jsonObject)
    }

    @Test
    fun `current media outside the candidate list is display only`() {
        val playing = media("playing", "a")
        val candidate = MaybeExcludedMedia.Included(
            media("candidate", "b"),
            MatchMetadata(MatchMetadata.SubjectMatchKind.EXACT, MatchMetadata.EpisodeMatchKind.SORT, 87),
        )
        assertEquals("playing", roundTrip(listOf(candidate), playing, emptyList(), false).displayOnlyMediaId())
        assertNull(roundTrip(listOf(candidate), candidate.original, emptyList(), false).displayOnlyMediaId())
        assertNull(roundTrip(listOf(candidate), null, emptyList(), false).displayOnlyMediaId())
    }

    @Test
    fun `candidates come back as the same media with their match and exclusion`() {
        val included = MaybeExcludedMedia.Included(
            media("m1", "a"),
            MatchMetadata(MatchMetadata.SubjectMatchKind.EXACT, MatchMetadata.EpisodeMatchKind.SORT, 87),
        )
        val excluded = MaybeExcludedMedia.Excluded(media("m2", "b"), MediaExclusionReason.ExcludedAlliance)
        val ranged = MaybeExcludedMedia.Excluded(
            media("m3", "b"),
            MediaExclusionReason.SingleEpisodeForCompleteSubject(EpisodeRange.single(EpisodeSort(3))),
        )
        val back = roundTrip(listOf(included, excluded, ranged), selected = included.original, sources = emptyList(), fullSearch = true)

        assertEquals(3, back.candidates.size)
        val first = assertIs<MaybeExcludedMedia.Included>(back.candidates[0])
        assertEquals(included.original, first.original)
        assertEquals(included.metadata, first.metadata)
        val second = assertIs<MaybeExcludedMedia.Excluded>(back.candidates[1])
        assertEquals(excluded.original, second.original)
        assertEquals(MediaExclusionReason.ExcludedAlliance, second.exclusionReason)
        assertEquals(ranged.exclusionReason, back.candidates[2].exclusionReason)
        assertEquals(included.original, back.selected)
        assertEquals(true, back.fullSearch)
    }

    @Test
    fun `source states come back including login and captcha`() {
        val sources = listOf(
            source("a", MediaSourceFetchState.Succeed(1), total = 5),
            source("b", MediaSourceFetchState.Working),
            source("c", MediaSourceFetchState.Paused(1)),
            source("d", MediaSourceFetchState.RateLimited(retryAt = 99_000, id = 1)),
            source("e", MediaSourceFetchState.Failed(CloudDriveAuthException(driveId = "drive"), 1)),
            source("f", MediaSourceFetchState.Disabled),
            source("g", MediaSourceFetchState.Failed(IllegalStateException("boom"), 1)),
            source(
                "h",
                MediaSourceFetchState.CaptchaRequired(SolveRequest("h", "https://example.com", WebCaptchaKind.Image, PageExpectation.AnyContent), 1),
            ),
        )
        val back = roundTrip(emptyList(), selected = null, sources = sources, fullSearch = null).results.list

        assertEquals(sources.map { it.mediaSourceId }, back.map { it.mediaSourceId })
        assertEquals("instance-a", back[0].instanceId)
        assertEquals("Name a", back[0].info.displayName)
        assertEquals("https://example.com/a.png", back[0].info.iconUrl)
        assertEquals(5, back[0].totalCount)
        assertTrue(back[0].isPreferred)
        assertIs<MediaSourceFetchState.Succeed>(back[0].state)
        assertTrue(back[1].isWorking)
        assertTrue(back[2].isPaused)
        assertEquals(99_000, back[3].rateLimitedUntilMillis)
        // 要登录网盘的: 手机上照样是「未登录」, 带着是哪个网盘
        assertEquals("drive", back[4].state.cloudDriveLoginRequired?.driveId)
        assertTrue(back[5].isDisabled)
        assertTrue(back[6].isFailedOrAbandoned)
        assertNull(back[6].state.cloudDriveLoginRequired)
        assertTrue(back[7].isCaptchaRequired)
    }

    @Test
    fun `nothing playing and an empty TV read back empty`() {
        val back = roundTrip(emptyList(), selected = null, sources = emptyList(), fullSearch = null)
        assertTrue(back.candidates.isEmpty())
        assertNull(back.selected)
        assertTrue(back.results.list.isEmpty())
        assertNull(back.fullSearch)
    }
}
