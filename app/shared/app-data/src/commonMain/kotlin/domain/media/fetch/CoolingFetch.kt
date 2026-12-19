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
import me.him188.ani.app.domain.media.query.SiteBudget
import me.him188.ani.app.domain.mediasource.instance.MediaSourceInstance
import me.him188.ani.datasources.api.paging.SizedSource
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaMatch

/**
 * 播放的查询会话里一个源 ([instance]) 开查时过的冷却 (见 [SiteCooling]) 与记账 (见 [SiteBudget]), [MediaSourceMediaFetcher] 每个源一份:
 * - 会话里这个源**第一次**开查时, 它的站 ([siteOf]) 在冷却中就不发请求, 记成 [SiteCoolingException];
 * - 重查 (按确定重试、完整搜索放开暂停的、改搜索名) 一律真查: 那是用户要它查;
 * - 真查时记进这个站这一小时的账 ([SiteBudget.recordSent]; 播放不受额度限制, 只让后台的查询少用), 成败照 [observedFetch] 记.
 * [cooling] 为 null (单测与预览) 时不冷却, [budget] 为 null 时不记账; 用账号查的源与本地缓存 ([siteOf] 为 null) 都不管.
 */
class CoolingFetch(
    private val cooling: SiteCooling?,
    private val instance: MediaSourceInstance,
    private val budget: SiteBudget? = null,
) {
    private val site: String? by lazy { siteOf(instance) }
    private val calls = atomic(0)

    /** 查 [request]; 真查时调 [block] */
    suspend fun fetch(
        request: MediaFetchRequest,
        block: suspend (MediaFetchRequest) -> SizedSource<MediaMatch>,
    ): SizedSource<MediaMatch> {
        val site = site ?: return block(request)
        if (cooling != null && calls.getAndIncrement() == 0) {
            cooling.coolingUntil(site)?.let { until -> throw SiteCoolingException(site, until) }
        }
        budget?.recordSent(site)
        return cooling?.observedFetch(site) { block(request) } ?: block(request)
    }
}
