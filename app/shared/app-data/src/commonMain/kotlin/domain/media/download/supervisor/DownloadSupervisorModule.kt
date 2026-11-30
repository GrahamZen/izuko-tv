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
import kotlinx.coroutines.flow.flowOf
import me.him188.ani.app.data.persistent.dataStores
import me.him188.ani.app.domain.devicemigration.DeviceMigrationFileRules
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocations
import me.him188.ani.app.domain.media.download.DownloadSpaceGuard
import me.him188.ani.app.platform.Context
import me.him188.ani.app.platform.files
import me.him188.ani.utils.io.resolve
import org.koin.core.qualifier.named
import org.koin.core.scope.Scope
import org.koin.dsl.module

/**
 * 下载监督 ([DownloadSupervisor]) 与它的归属文件 ([DownloadOwners]) 的装配. 归属存在数据目录, 换设备时不搬 (缓存不跟着搬).
 *
 * @param locations 缓存可以放的位置 (平台没有外接盘的实现时只有内部存储)
 */
fun downloadSupervisorModule(
    getContext: () -> Context,
    coroutineScope: CoroutineScope,
    locations: Scope.() -> MediaCacheLocations,
) = module {
    single<DownloadOwners> { DownloadOwners.inFile(getContext().files.dataDir.resolve(DownloadOwners.FILE_NAME)) }
    single<DeviceMigrationFileRules>(named("downloadOwners")) { DownloadOwners.deviceMigrationRules }

    single<DownloadSupervisor> {
        DownloadSupervisor(
            manager = get(),
            records = getContext().dataStores.mediaCacheMetadataStore.data,
            owners = get(),
            addDownload = get(),
            torrent = getOrNull(),
            locations = locations(),
            // 关了缓存的平台没有空间守卫: 没有因空间停下的
            pausedForSpace = getOrNull<DownloadSpaceGuard>()?.pausedForSpace ?: flowOf(emptySet()),
            scope = coroutineScope,
        )
    }
}
