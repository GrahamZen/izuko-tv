/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.network.TmdbSubjectMapRepository
import me.him188.ani.app.domain.episode.SubjectEpisodeInfoBundle
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.media.fetch.withRegionalAliases
import me.him188.ani.app.domain.media.fetch.withRegionalSeriesNames
import me.him188.ani.app.domain.media.fetch.withRequestedNumbers
import me.him188.ani.app.domain.media.fetch.withSeasonAliases
import me.him188.ani.app.domain.media.selector.MediaSelectorContext
import me.him188.ani.app.domain.media.selector.MediaSelectorContextFlowProducer
import me.him188.ani.app.domain.media.selector.sourceCategoriesFlow
import me.him188.ani.datasources.api.source.MediaFetchRequest

/**
 * 选源器的上下文 ([MediaSelectorContext]): 用一部作品的这一集 ([SubjectEpisodeInfoBundle]) 与查询请求建.
 * 播放会话 (CreateMediaFetchSelectBundleFlowUseCase) 与选源服务 ([SourceSelectionService]) 用同一份, 两边认部、认集一样.
 * 正式的见 [of]; 测试给固定的上下文.
 */
fun interface SelectorContexts {
    /** @param request 查询会话当前生效的请求: 用户在编辑器里改的当前集集数覆盖 Bangumi 的 */
    fun contextOf(bundle: SubjectEpisodeInfoBundle, request: Flow<MediaFetchRequest>): Flow<MediaSelectorContext>

    companion object {
        /**
         * 数据源列表、各源的档位与类别从 [mediaSourceManager] 读, 没下完的缓存从 [mediaCacheManager] 读,
         * 港台译名从对应表 [tmdbMap] 读 (没有时不加).
         */
        fun of(
            mediaSourceManager: MediaSourceManager,
            mediaCacheManager: MediaDownloadManager,
            tmdbMap: TmdbSubjectMapRepository?,
        ): SelectorContexts = SelectorContexts { bundle, request ->
            // 与查询请求认部用的名字 (MediaFetchRequest.nameHints) 是同一组
            val subjectInfo = bundle.subjectInfo.withSeasonAliases(bundle.seriesInfo)
            MediaSelectorContextFlowProducer(
                flowOf(bundle.subjectCompleted),
                mediaSourceManager.allInstances.map { list -> list.map { it.mediaSourceId } },
                flowOf(bundle.seriesInfo).map { withRegionalSeriesNames(tmdbMap, it, subjectInfo) },
                flowOf(subjectInfo).map { withRegionalAliases(tmdbMap, it, bundle.seriesInfo) },
                request.map { bundle.episodeInfo.withRequestedNumbers(it) },
                mediaSourceManager.mediaSourceTiersFlow(),
                // 缓存没下完时在选源菜单里标成"不可用"而不是藏掉, 见 MediaExclusionReason.CacheNotReady
                unplayableCacheMediaIds = mediaCacheManager.unplayableCacheMediaIds(bundle.subjectId, bundle.episodeId),
                sourceCategories = mediaSourceManager.sourceCategoriesFlow(),
            ).flow
        }
    }
}
