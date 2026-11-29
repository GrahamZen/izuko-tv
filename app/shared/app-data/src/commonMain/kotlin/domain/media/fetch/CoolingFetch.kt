/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.fetch

import kotlinx.atomicfu.atomic
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import me.him188.ani.app.domain.mediasource.instance.MediaSourceInstance
import me.him188.ani.app.domain.mediasource.web.BlockedException
import me.him188.ani.datasources.api.paging.SizedSource
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaMatch
import kotlin.coroutines.cancellation.CancellationException

/**
 * 会话里一个源 ([instance]) 开查时过的冷却 (见 [SiteCooling]), [MediaSourceMediaFetcher] 每个源一份:
 * - 会话里这个源**第一次**开查时, 它的站 ([siteOf]) 在冷却中就不发请求, 记成 [SiteCoolingException];
 * - 重查 (按确定重试、完整搜索放开暂停的、改搜索名) 一律真查: 那是用户要它查;
 * - 真查时被拦了记一次, 这一回的错换成 [SiteCoolingException] (写明冷却到几点, 原来的错是 cause; 网页源的拦截页照原样); 查成清零.
 * [cooling] 为 null (单测与预览) 或用账号查的源 ([siteOf] 为 null) 不冷却.
 */
class CoolingFetch(private val cooling: SiteCooling?, private val instance: MediaSourceInstance) {
    private val site: String? by lazy { siteOf(instance) }
    private val calls = atomic(0)

    /** 查 [request]; 真查时调 [block] */
    suspend fun fetch(
        request: MediaFetchRequest,
        block: suspend (MediaFetchRequest) -> SizedSource<MediaMatch>,
    ): SizedSource<MediaMatch> {
        val cooling = cooling ?: return block(request)
        val site = site ?: return block(request)
        if (calls.getAndIncrement() == 0) {
            cooling.coolingUntil(site)?.let { until -> throw SiteCoolingException(site, until) }
        }
        val sized = try {
            block(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw cooledOrSelf(cooling, site, e)
        }
        return sized.watched(cooling, site)
    }

    private suspend fun cooledOrSelf(cooling: SiteCooling, site: String, e: Throwable): Throwable {
        val cooldown = cooling.failed(site, e) ?: return e
        // 网页源的拦截页会话里另有状态 (限流到点自己重试一次, 见 MediaSourceFetchState.RateLimited): 原样交出去, 冷却照记
        if (e is BlockedException) return e
        return SiteCoolingException(site, cooldown.untilMillis, e)
    }

    /** 查完记成功; 出错照 [cooledOrSelf] 换; 分批的仍分批 */
    private fun SizedSource<MediaMatch>.watched(cooling: SiteCooling, site: String): SizedSource<MediaMatch> {
        val self = this
        fun <T> Flow<T>.observed(): Flow<T> = this
            .catch { e -> throw if (e is CancellationException) e else cooledOrSelf(cooling, site, e) }
            .onCompletion { cause -> if (cause == null) cooling.succeeded(site) }
        if (self is BatchedSizedSource<MediaMatch>) {
            return batchedSizedSource(self.batches.observed(), self.finished, self.totalSize)
        }
        return object : SizedSource<MediaMatch> {
            override val results: Flow<MediaMatch> = self.results.observed()
            override val finished: Flow<Boolean> = self.finished
            override val totalSize: Flow<Int?> = self.totalSize
        }
    }
}
