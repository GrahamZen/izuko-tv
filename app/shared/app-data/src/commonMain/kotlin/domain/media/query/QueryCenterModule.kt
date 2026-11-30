/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.devicemigration.DeviceMigrationFileRules
import me.him188.ani.app.domain.foundation.HttpClientProvider
import me.him188.ani.app.domain.foundation.ScopedHttpClientUserAgent
import me.him188.ani.app.domain.foundation.get
import me.him188.ani.app.domain.media.continuation.EpisodeContinuation
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.media.fetch.SearchConcurrency
import me.him188.ani.app.domain.media.fetch.SiteCooling
import me.him188.ani.app.domain.media.player.PlaybackActivity
import me.him188.ani.app.platform.Context
import me.him188.ani.app.platform.NetworkStatus
import me.him188.ani.app.platform.files
import me.him188.ani.utils.io.resolve
import org.koin.core.qualifier.named
import org.koin.dsl.module

/**
 * 查询中心 ([QueryCenter]) 与它的记账 ([SiteBudget]) 的装配. 结果存在缓存目录 (系统清掉应用缓存时一起没了, 下次重新查);
 * 记账存在数据目录, 换设备时不搬 (见 [SiteBudget.deviceMigrationRules]).
 */
fun queryCenterModule(getContext: () -> Context, coroutineScope: CoroutineScope) = module {
    single<SiteBudget> { SiteBudget.inFile(getContext().files.dataDir.resolve(SiteBudget.FILE_NAME)) }
    single<DeviceMigrationFileRules>(named("siteBudget")) { SiteBudget.deviceMigrationRules }

    single<QueryCenter> {
        val manager = get<MediaSourceManager>()
        val playback = get<PlaybackActivity>()
        val cooling = getOrNull<SiteCooling>()
        QueryCenter(
            instances = { manager.allInstances.first() },
            execution = QueryExecution(
                cooling = cooling,
                continuation = get<EpisodeContinuation>(),
                feeds = LatestFeeds(get<HttpClientProvider>().get(ScopedHttpClientUserAgent.BROWSER)::fetchPageConditionally),
            ),
            store = QueryResultStore.inDirectory(getContext().files.cacheDir.resolve(QueryResultStore.DIRECTORY_NAME)),
            budget = get(),
            cooling = cooling,
            holds = QueryHolds(
                networkAvailable = get<NetworkStatus>().isAvailable,
                // 播放页开着这一集、在导航栈顶、应用在前台: 用户看得到它
                playingOnScreen = combine(playback.current, playback.onScreen, playback.appForeground) { current, onScreen, foreground ->
                    current != null && onScreen && foreground
                }.stateIn(coroutineScope, SharingStarted.Eagerly, false),
                lowMemory = SearchConcurrency.Default::isLowMemory,
                driveAccountsChanged = get<SettingsRepository>().cloudDriveAccounts.flow.distinctUntilChanged().drop(1).map { },
                scope = coroutineScope,
            ),
            scope = coroutineScope,
        )
    }
}
