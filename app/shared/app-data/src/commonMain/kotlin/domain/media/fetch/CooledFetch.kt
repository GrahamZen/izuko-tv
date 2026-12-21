/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.fetch

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import me.him188.ani.app.domain.mediasource.web.BlockedException
import me.him188.ani.datasources.api.paging.SizedSource
import me.him188.ani.datasources.api.source.MediaMatch
import kotlin.coroutines.cancellation.CancellationException

/**
 * 真查站点 [site] 一次 ([block]), 照 [SiteCooling] 记成败: 被拦了记一次冷却, 这一回的错换成 [SiteCoolingException]
 * (写明冷却到几点, 原来的错是 cause; 网页源的拦截页照原样, 会话里另有状态); 查成 (结果收完) 清零. 分批的仍分批.
 * 播放的 [CoolingFetch] 与查询中心共用这一份.
 */
internal suspend fun SiteCooling.observedFetch(site: String, block: suspend () -> SizedSource<MediaMatch>): SizedSource<MediaMatch> {
    val sized = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        throw cooledOrSelf(site, e)
    }
    return sized.watched(this, site)
}

/** 同 [observedFetch], 给一次就答完的调用 (打开记住的条目页、列网盘文件夹、拉全站列表): 成了清零, 出错照记 */
internal suspend fun <T> SiteCooling.observedCall(site: String, block: suspend () -> T): T {
    val value = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        throw cooledOrSelf(site, e)
    }
    succeeded(site)
    return value
}

private suspend fun SiteCooling.cooledOrSelf(site: String, e: Throwable): Throwable {
    val cooldown = failed(site, e) ?: return e
    // 网页源的拦截页会话里另有状态 (限流到点自己重试一次, 见 MediaSourceFetchState.RateLimited): 原样交出去, 冷却照记
    if (e is BlockedException) return e
    return SiteCoolingException(site, cooldown.untilMillis, e)
}

/** 查完记成功; 出错照 [cooledOrSelf] 换; 分批的仍分批 */
private fun SizedSource<MediaMatch>.watched(cooling: SiteCooling, site: String): SizedSource<MediaMatch> {
    val self = this
    fun <T> Flow<T>.observed(): Flow<T> = this
        .catch { e -> throw if (e is CancellationException) e else cooling.cooledOrSelf(site, e) }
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
