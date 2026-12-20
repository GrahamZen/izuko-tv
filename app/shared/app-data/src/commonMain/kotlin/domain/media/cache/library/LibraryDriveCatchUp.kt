/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.library

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocations
import me.him188.ani.app.domain.media.cache.location.SelectedCacheLocationState
import me.him188.ani.app.domain.media.cache.location.selectedCacheLocationState
import me.him188.ani.app.domain.media.cache.mediaCacheKey
import me.him188.ani.app.domain.media.cache.storage.MediaCacheStorage
import me.him188.ani.app.domain.media.cache.storage.PendingHttpMediaCache
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * 放进片库、片库在外接盘上时, 让没下完的下载都到那块盘上接着下 ([MediaStorageSetup.moveUnfinished]). 会不在那块盘上的:
 * 那块盘没接上时新建的 (落在内部存储, 见 [MediaCacheLocations.locationForNewCache]), 选这块盘时没搬完盘就拔了的.
 * 那块盘接上时 (应用启动时已经接着也算) 搬. 盘没接上的期间下完的不归这里: 发布 ([MediaLibraryPublisher]) 等盘接上后放进那块盘的片库.
 *
 * 每次接上, 一条下载只试一次: 搬不成的、用户停下的留在原处, 拔掉再接上 (或重开应用) 时再搬.
 * 盘接着的时候改了缓存放在哪, 当时已有的由 [MediaStorageSetup.apply] 搬, 这里不管.
 */
class LibraryDriveCatchUp(
    private val setup: MediaStorageSetup,
    private val locations: MediaCacheLocations,
    /** 下载的存储 (不含片库) */
    private val storages: () -> List<MediaCacheStorage>,
    /** 盘接上、列表有变化之后等多久再看 */
    private val settle: Duration = 3.seconds,
    /** 第一次读接着哪些位置时要列盘 */
    private val flowContext: CoroutineContext = Dispatchers.IO_,
) {
    /**
     * 不在片库那块盘上的下载.
     *
     * @property location 片库所在的外接盘; 没放进片库、片库在内部存储、那块盘用不了时为 `null`
     * @property round 第几次接上
     * @property leftToSetup 这一次是因为改了设置才开始的: 当时已有的, 由 [MediaStorageSetup.apply] 搬
     */
    private data class Elsewhere(
        val choice: MediaStorageSetup.Choice?,
        val location: String?,
        val downloads: Set<MediaCacheKey>,
        val round: Int = 0,
        val leftToSetup: Set<MediaCacheKey> = emptySet(),
    )

    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope): Job = scope.launch {
        var round = 0
        var handled = emptySet<MediaCacheKey>()
        elsewhere().debounce(settle).conflate().collect { now ->
            if (now.round != round) {
                round = now.round
                handled = now.leftToSetup
            }
            val location = now.location ?: return@collect
            val found = now.downloads - handled
            if (found.isEmpty()) return@collect
            handled = handled + found
            try {
                setup.moveUnfinished(location, found)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn(e) { "Failed to move unfinished downloads to $location" }
            }
        }
    }

    private fun elsewhere(): Flow<Elsewhere> = flow {
        emitAll(
            combine(setup.choice, locations.locations, downloads()) { choice, connected, caches ->
                val location = choice.location?.takeIf {
                    choice.library && selectedCacheLocationState(it, connected) == SelectedCacheLocationState.READY
                }
                Elsewhere(
                    choice, location,
                    if (location == null) emptySet()
                    else caches.filter { !it.isLocationUnavailable && it.locationId != location }.mapTo(HashSet()) { it.mediaCacheKey },
                )
            },
        )
    }.distinctUntilChanged().scan(Elsewhere(null, null, emptySet())) { previous, now ->
        when {
            previous.choice != null && now.choice != previous.choice -> now.copy(round = previous.round + 1, leftToSetup = now.downloads)
            now.location != previous.location -> now.copy(round = previous.round + 1)
            else -> now.copy(round = previous.round, leftToSetup = previous.leftToSetup)
        }
    }.flowOn(flowContext)

    /** 列出来的下载. 启动恢复没做完的存储先不算 (搬一份要让存储重新恢复它, 得等启动恢复完); 正在新建的还不知道放在哪, 不算 */
    private fun downloads(): Flow<List<MediaCache>> {
        val lists = storages().map { storage ->
            combine(storage.listFlow, storage.restoring) { caches, restoring ->
                if (restoring) emptyList() else caches.filter { it !is PendingHttpMediaCache }
            }
        }
        return if (lists.isEmpty()) flowOf(emptyList()) else combine(lists) { all -> all.flatMap { it } }
    }

    private companion object {
        private val logger = logger<LibraryDriveCatchUp>()
    }
}
