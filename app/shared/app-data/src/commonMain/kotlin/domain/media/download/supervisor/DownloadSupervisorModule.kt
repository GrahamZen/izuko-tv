/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download.supervisor

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import me.him188.ani.app.data.persistent.dataStores
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.domain.devicemigration.DeviceMigrationFileRules
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocations
import me.him188.ani.app.domain.media.download.DownloadSpaceGuard
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.media.query.QueryCenter
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.platform.Context
import me.him188.ani.app.platform.files
import me.him188.ani.utils.io.resolve
import org.koin.core.qualifier.named
import org.koin.core.scope.Scope
import org.koin.dsl.module

/**
 * 下载监督 ([DownloadSupervisor]) 与它记的请求 ([DownloadRequests])、没进度累计的 ([DownloadStalls]) 的装配. 都存在数据目录, 换设备时不搬 (缓存不跟着搬).
 * 要下载的人的排队规矩 ([DownloadRequestPolicy]) 由他登记 (订阅登记它的); 没登记时照默认.
 *
 * @param locations 缓存可以放的位置 (平台没有外接盘的实现时只有内部存储)
 */
fun downloadSupervisorModule(
    getContext: () -> Context,
    coroutineScope: CoroutineScope,
    locations: Scope.() -> MediaCacheLocations,
) = module {
    single<DownloadRequests> { DownloadRequests.inFile(getContext().files.dataDir.resolve(DownloadRequests.FILE_NAME)) }
    single<DeviceMigrationFileRules>(named("downloadRequests")) { DownloadRequests.deviceMigrationRules }
    single<DeviceMigrationFileRules>(named("downloadStalls")) { DownloadStalls.deviceMigrationRules }

    single<DownloadSupervisor> {
        val koin = getKoin()
        DownloadSupervisor(
            manager = get(),
            records = getContext().dataStores.mediaCacheMetadataStore.data,
            store = get(),
            addDownload = get(),
            subjectOf = { subjectId, episodeId ->
                koin.get<SubjectCollectionRepository>().subjectCollectionOffline(subjectId)?.let { info ->
                    info.episodes.firstOrNull { it.episodeInfo.episodeId == episodeId }?.let { info.subjectInfo to it.episodeInfo }
                }
            },
            torrent = getOrNull(),
            locations = locations(),
            // 关了缓存的平台没有空间守卫: 没有因空间停下的
            pausedForSpace = getOrNull<DownloadSpaceGuard>()?.pausedForSpace ?: flowOf(emptySet()),
            scope = coroutineScope,
            policy = getOrNull<DownloadRequestPolicy>() ?: DownloadRequestPolicy(),
            playing = { koin.getOrNull<QueryCenter>()?.holds?.playing == true },
            playingChanges = flow { koin.getOrNull<QueryCenter>()?.holds?.changes?.let { emitAll(it) } },
            stalls = DownloadStalls.inFile(getContext().files.dataDir.resolve(DownloadStalls.FILE_NAME)),
            // 整机没网 (E11): 查询中心的挡 (系统网络、控制台模拟); 还没有查询中心时当有网
            offline = flow { emit(false); koin.getOrNull<QueryCenter>()?.holds?.offline?.let { emitAll(it) } }.distinctUntilChanged(),
            // 本机缓存、设备上的文件夹总答得上来, 不说明外网通不通
            answeredSince = { since ->
                val local = koin.get<MediaSourceManager>().allInstances.first().filter { SourceCategory.of(it.source) == null }.mapTo(HashSet()) { it.mediaSourceId }
                koin.getOrNull<QueryCenter>()?.answeredSince(since, except = local) ?: true
            },
        )
    }
}
