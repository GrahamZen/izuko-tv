/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.ServerResponseException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.him188.ani.app.domain.foundation.SourcePageFreshness
import kotlinx.io.IOException
import me.him188.ani.app.domain.media.continuation.EpisodeContinuation
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.fetch.BatchedSizedSource
import me.him188.ani.app.domain.media.fetch.SiteCooling
import me.him188.ani.app.domain.media.fetch.SiteCoolingException
import me.him188.ani.app.domain.media.fetch.fetchWithSeriesName
import me.him188.ani.app.domain.media.fetch.observedCall
import me.him188.ani.app.domain.media.fetch.observedFetch
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAddedShareMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveShareSearchMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.cloudDriveAuthException
import me.him188.ani.app.domain.mediasource.instance.MediaSourceInstance
import me.him188.ani.app.domain.mediasource.web.BlockReason
import me.him188.ani.app.domain.mediasource.web.BlockedException
import me.him188.ani.app.domain.mediasource.web.WebPageCaptchaException
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.paging.SizedSource
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaMatch
import me.him188.ani.datasources.api.source.SiteWideFeedMediaSource
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * 真发一个查询 (排到了以后): 照搜索名搜 (同播放的查询会话, `fetchWithSeriesName`)、打开记住的位置 ([EpisodeContinuation.mediaAt])、
 * 拉全站列表 ([LatestFeeds]). 站点拦人照 [SiteCooling] 记 (见 observedFetch), 出了错分类 ([Outcome]).
 * 搜索与位置把查询的 fetchedAfter 带进请求 ([MediaFetchRequest.fetchedAfter]), 源里的内容缓存早于它时重开位置.
 */
internal class QueryExecution(
    private val cooling: SiteCooling?,
    private val continuation: EpisodeContinuation,
    private val feeds: LatestFeeds,
) {
    /** 真发一次的结果 */
    sealed interface Outcome {
        data class Found(val media: List<Media>) : Outcome
        data class Feed(val result: QueryResult.Feed) : Outcome

        /** 记住的位置失效了 (打不开、跳走、作品名对不上、上面一集都没有) */
        data class LocationGone(val reason: String) : Outcome
        data class Cooling(val untilMillis: Long) : Outcome
        data object Captcha : Outcome
        data class DriveLogin(val driveId: String) : Outcome
        data class Failed(val reason: String, val kind: FailureKind) : Outcome
    }

    /** 源打不打得开 [lineage] 记着的位置 (只看线索与源的类型, 不联网); 打不开的位置查询当场改成搜索 */
    suspend fun canOpen(lineage: PlaybackLineage): Boolean = continuation.canOpen(lineage)

    /** 对 [instance] (站 [site], 用账号查的源与本地缓存为 null) 真发 [query]; 搜索边查边把已有的交给 [onPartial] */
    suspend fun run(query: Query, instance: MediaSourceInstance, site: String?, onPartial: (List<Media>) -> Unit): Outcome = try {
        // 数据源这次发的页面也要晚于它: 早于它记下的共用页面不用 (见 SourcePageCache)
        withTimeout(timeoutOf(query.urgency)) {
            withContext(SourcePageFreshness(query.fetchedAfter)) { runNow(query, instance, site, onPartial) }
        }
    } catch (e: TimeoutCancellationException) {
        Outcome.Failed("timed out after ${timeoutOf(query.urgency)}", FailureKind.Unreachable)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        outcomeOf(e, instance, site, location = query.what is QueryWhat.Location)
    }

    private suspend fun runNow(query: Query, instance: MediaSourceInstance, site: String?, onPartial: (List<Media>) -> Unit): Outcome =
        when (val what = query.what) {
            is QueryWhat.Search -> search(what.request.copy(fetchedAfter = query.fetchedAfter), instance, site, onPartial)
            is QueryWhat.Location -> location(what, query.fetchedAfter, site)
            QueryWhat.Latest -> latest(query.sourceId, instance, site)
        }

    private suspend fun search(request: MediaFetchRequest, instance: MediaSourceInstance, site: String?, onPartial: (List<Media>) -> Unit): Outcome {
        val sized = observed(site) { instance.source.fetchWithSeriesName(request) }
        val collected = ArrayList<Media>()
        if (sized is BatchedSizedSource) {
            sized.batches.collect { batch ->
                collected += batch.map { it.media }
                onPartial(collected.toList())
            }
        } else {
            sized.results.collect {
                collected += it.media
                if (collected.size % PARTIAL_EVERY == 0) onPartial(collected.toList())
            }
        }
        return Outcome.Found(collected)
    }

    private suspend fun location(what: QueryWhat.Location, fetchedAfter: Long, site: String?): Outcome {
        val request = what.request.copy(fetchedAfter = fetchedAfter)
        val media = called(site) { continuation.mediaAt(what.lineage, request) }
            ?: return Outcome.LocationGone("the lineage keeps no place this source can open")
        if (media.isEmpty()) return Outcome.LocationGone("nothing on the lineage at its place")
        return Outcome.Found(media)
    }

    private suspend fun latest(sourceId: String, instance: MediaSourceInstance, site: String?): Outcome {
        val url = (instance.source as? SiteWideFeedMediaSource)?.siteWideFeedUrl
            ?: return Outcome.Failed("this source has no site-wide feed", FailureKind.Error)
        return Outcome.Feed(called(site) { feeds.poll(sourceId, url) })
    }

    private suspend fun observed(site: String?, block: suspend () -> SizedSource<MediaMatch>) =
        if (cooling != null && site != null) cooling.observedFetch(site, block) else block()

    private suspend fun <T> called(site: String?, block: suspend () -> T): T =
        if (cooling != null && site != null) cooling.observedCall(site, block) else block()

    /** 出的错 [e] 归哪一类. 打开记住的位置 ([location]) 时, 不是连不上、不是被拦的错算位置失效 */
    private suspend fun outcomeOf(e: Throwable, instance: MediaSourceInstance, site: String?, location: Boolean): Outcome {
        val chain = generateSequence(e) { it.cause?.takeIf { cause -> cause !== it } }.take(8).toList()
        val blocked = chain.firstNotNullOfOrNull { it as? BlockedException }
        return when {
            e is SiteCoolingException -> Outcome.Cooling(e.untilMillis)
            chain.any { it is WebPageCaptchaException } || blocked?.reason is BlockReason.Captcha -> Outcome.Captcha
            blocked != null && blocked.reason != BlockReason.NotFound ->
                // 网页源的拦截页: 冷却已照记 (observedFetch 原样交出来)
                site?.let { cooling?.coolingUntil(it) }?.let { Outcome.Cooling(it) }
                    ?: Outcome.Failed(e.message ?: "blocked", FailureKind.Error)

            e.cloudDriveAuthException() != null ->
                Outcome.DriveLogin(e.cloudDriveAuthException()?.driveId ?: driveIdOf(instance) ?: instance.mediaSourceId)

            chain.any { it.isUnreachable() } -> Outcome.Failed(e.message ?: e::class.simpleName.orEmpty(), FailureKind.Unreachable)
            location -> Outcome.LocationGone(e.message ?: e::class.simpleName.orEmpty())
            else -> Outcome.Failed(e.message ?: e::class.simpleName.orEmpty(), FailureKind.Error)
        }
    }

    private fun Throwable.isUnreachable(): Boolean =
        this is IOException || this is HttpRequestTimeoutException || this is ConnectTimeoutException || this is SocketTimeoutException ||
                (this is ServerResponseException && response.status.value >= 500)

    companion object {
        /** 搜索边查边出: 不分批的源每收到这么多条交一次 */
        private const val PARTIAL_EVERY = 20

        /** 一次查询至多查多久: 一次查很多源的与用户等着的 10 分钟, 别的 3 分钟 */
        fun timeoutOf(urgency: Urgency): Duration = when (urgency) {
            Urgency.Interactive, Urgency.Bulk -> 10.minutes
            Urgency.Event, Urgency.Periodic -> 3.minutes
        }
    }
}

/** 网盘的源是哪个网盘的; 别的源为 null */
internal fun driveIdOf(instance: MediaSourceInstance): String? = when (val source = instance.source) {
    is CloudDriveMediaSource -> source.driveId
    is CloudDriveAddedShareMediaSource -> source.driveId
    is CloudDriveShareSearchMediaSource -> source.driveId
    else -> null
}
