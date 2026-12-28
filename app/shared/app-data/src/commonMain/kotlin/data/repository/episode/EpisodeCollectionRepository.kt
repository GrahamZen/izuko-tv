/*
 * Copyright (C) 2024-2025 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.episode

import androidx.paging.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withContext
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.network.EpisodeService
import me.him188.ani.app.data.network.toBangumiEpType
import me.him188.ani.app.data.persistent.database.dao.EpisodeCollectionDao
import me.him188.ani.app.data.persistent.database.dao.EpisodeCollectionEntity
import me.him188.ani.app.data.persistent.database.dao.EpisodeCollectionPendingOpDao
import me.him188.ani.app.data.persistent.database.dao.EpisodeCollectionPendingOpEntity
import me.him188.ani.app.data.persistent.database.dao.SubjectCollectionDao
import me.him188.ani.app.data.persistent.database.dao.SubjectCollectionEntity
import me.him188.ani.app.data.repository.Repository
import me.him188.ani.app.data.repository.RepositoryException
import me.him188.ani.app.data.repository.subject.GetEpisodeTypeFiltersUseCase
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.data.repository.subject.SubjectRewatch
import me.him188.ani.app.data.repository.subject.episodesPending
import me.him188.ani.app.domain.episode.EpisodeCollections
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.datasources.api.topic.isDoneOrDropped
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis
import me.him188.ani.utils.serialization.BigNum
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds

/**
 * 剧集看过状态的本地待同步操作. 每集只有最后一次.
 */
data class EpisodeCollectionPendingOp(
    val id: Long,
    val subjectId: Int,
    val episodeId: Int,
    val collectionType: UnifiedCollectionType,
    val updatedAtMillis: Long,
)

/**
 * 待同步操作涉及的剧集与条目名, 只读本地缓存, 供同步状态页面显示.
 */
data class EpisodeCollectionPendingOpNames(
    val subjectName: String?,
    val episodeName: String?,
)

/**
 * [EpisodeCollectionSyncer] 对仓库的最小依赖, 让 syncer 能脱离数据库测试.
 */
interface EpisodeCollectionPendingOpSource {
    val pendingOpsFlow: Flow<List<EpisodeCollectionPendingOp>>

    /** 同步成功或用户放弃后移除待同步操作. 本地看过状态不回滚, 下次从服务端刷新时会被覆盖. */
    suspend fun deletePendingOps(ids: Collection<Long>)
}

class EpisodeCollectionRepository(
    private val subjectDao: SubjectCollectionDao,
    private val episodeCollectionDao: EpisodeCollectionDao,
    private val pendingOpDao: EpisodeCollectionPendingOpDao,
    private val episodeService: EpisodeService,
    private val animeScheduleRepository: AnimeScheduleRepository,
    subjectCollectionRepository: Lazy<SubjectCollectionRepository>,
    private val getEpisodeTypeFiltersUseCase: GetEpisodeTypeFiltersUseCase,
    defaultDispatcher: CoroutineContext = Dispatchers.Default,
    private val cacheExpiry: Duration = 1.hours,
    private val nowMillis: () -> Long = { currentTimeMillis() },
    /** 有新的待同步操作时调用, 由 syncer 决定何时推送. */
    private val onDirtyChanged: () -> Unit = {},
    /** 本地档: 看过状态只存在本地库, 不入同步队列、不推 Bangumi, 见 SubjectCollectionRepositoryImpl 的同名参数. */
    private val localProfile: Boolean = false,
    /** 重温 (见 [SubjectRewatch]): 重温中的条目看过状态同本地档, 只在本地库. null = 没有这个功能 (测试). */
    private val rewatch: SubjectRewatch? = null,
    /** 单集看过状态改了告诉订阅 (本机记没收藏作品的看过, 见 [EpisodeWatchedSink]). null = 没有这个功能 (测试). */
    private val watchedSink: EpisodeWatchedSink? = null,
) : Repository(defaultDispatcher), EpisodeCollectionPendingOpSource {

    /** 这一部的看过状态只在本地库: 本地档, 或这一部正在重温. */
    private suspend fun isLocalOnly(subjectId: Int): Boolean = localProfile || rewatch?.isActive(subjectId) == true

    private val subjectCollectionRepository by subjectCollectionRepository

    private fun EpisodeCollectionEntity.isExpired(): Boolean {
        return (currentTimeMillis() - lastFetched).milliseconds > cacheExpiry
    }

    private fun SubjectCollectionEntity.isExpired(): Boolean {
        return (currentTimeMillis() - lastFetched).milliseconds > cacheExpiry
    }

    /**
     * 获取指定条目的指定剧集信息, 如果没有则从网络获取并缓存
     */
    fun episodeCollectionInfoFlow(subjectId: Int, episodeId: Int): Flow<EpisodeCollectionInfo> {
        // Room 按表失效, 分集表里任何一行变了这条查询都会重发. 只在这一集的行变了时往下走:
        // 否则联网失败 (不写库) 之后, 别的条目每写一次分集, 这里就再联网一次
        return episodeCollectionDao.findByEpisodeId(episodeId).distinctUntilChanged().map { entity ->
            entity?.takeIf { !it.isExpired() }
                ?.toEpisodeCollectionInfo()
                ?: kotlin.run {
                    val saved = try {
                        refreshEpisodesOf(subjectId)
                    } catch (e: Exception) {
                        // 刷新失败时照给过期的本地那份: 集号与标题几乎不变, 选源和缓存不必陪着 bangumi 一起失败
                        if (entity == null) throw e
                        val wrapped = RepositoryException.wrapOrThrowCancellation(e)
                        logger.warn { "Failed to refresh episode $episodeId of subject $subjectId, using the expired local copy: $wrapped" }
                        return@map entity.toEpisodeCollectionInfo()
                    }
                    saved.firstOrNull { it.episodeId == episodeId }?.toEpisodeCollectionInfo()
                        ?: throw NoSuchElementException("Episode $episodeId not found")
                }
        }.flowOn(defaultDispatcher)
    }

    /**
     * 取这个条目的全部分集并全部写库: bangumi 没有取单集的接口, 只能整部取, 取回来的都留着,
     * 别的集过期时就不必再整部取一遍.
     */
    private suspend fun refreshEpisodesOf(subjectId: Int): List<EpisodeCollectionEntity> {
        val fetched = episodeService.getEpisodeCollectionEntities(subjectId, lastFetched = currentTimeMillis())
        return if (isLocalOnly(subjectId)) {
            // 本地档取到的是匿名结果, 重温中的看过只在本机: 看过状态以库里的为准
            fetched.map { episodeCollectionDao.upsertKeepingSelfState(it) }
        } else {
            episodeCollectionDao.upsert(fetched)
            fetched
        }
    }

    /**
     * 获取指定条目的所有剧集信息, 如果没有则从网络获取.
     *
     * 如果 [subjectId] 对应的 [SubjectCollectionEntity] 缓存存在, 则获取到的剧集信息还会插入到缓存 ([EpisodeCollectionEntity]). 否则不会操作缓存 (因为 foreign key).
     *
     * 当网络错误时, 总是会使用缓存.
     */
    fun subjectEpisodeCollectionInfosFlow(
        subjectId: Int,
    ): Flow<List<EpisodeCollectionInfo>> = subjectCollectionRepository.subjectCollectionFlow(subjectId).map {
        it.episodes
    }.flowOn(defaultDispatcher)

    /** 这个条目有没有还没看的集 (标成看过之后, 问要不要把各集也标上). 分集还没到时按有算: 标的时候会等它们到, 见 [setAllEpisodesWatched]. */
    suspend fun hasUnwatchedEpisodes(subjectId: Int): Boolean = withContext(defaultDispatcher) {
        val episodes = subjectEpisodeCollectionInfosFlow(subjectId).firstOrNull() ?: return@withContext true
        subjectCollectionRepository.episodesFetchStateFlow(subjectId).first().episodesPending(episodes.isNotEmpty()) ||
            episodes.any { !it.collectionType.isDoneOrDropped() }
    }

    private suspend fun shouldUseCache(
        allowCached: Boolean,
        cachedEpisodes: List<EpisodeCollectionEntity>,
        subjectId: Int,
    ): Boolean {
        if (!allowCached) return false
        if (cachedEpisodes.isEmpty()) {
            subjectDao.findById(subjectId).first()
                ?.takeIf { !it.isExpired() }
                ?.totalEpisodes
                ?: // 无法确定条目是否有剧集, 无法确认缓存是否有效, 保守判定为无效
                return false

            // 不能这样判断, 因为 bangumi 数据上 subjectTotalEpisodes 可能一直都是 0, 但是实际上有剧集.
//            if (subjectTotalEpisodes == 0) {
//                // 条目没有剧集, 缓存有效 (为空)
//                return true
//            }

            // 条目有剧集而缓存未空. 缓存肯定无效. 已经无效了就不用再判断时间了
            return false
        }

        val lastUpdated = cachedEpisodes.maxOf { it.lastFetched }
        return (currentTimeMillis() - lastUpdated).milliseconds <= cacheExpiry
    }

    fun subjectEpisodeCollectionsPager(
        subjectId: Int,
        pagingConfig: PagingConfig = defaultPagingConfig,
    ): Flow<PagingData<EpisodeCollectionInfo>> = Pager(
        config = pagingConfig,
        remoteMediator = EpisodeCollectionsRemoteMediator(
            episodeCollectionDao, episodeService,
            subjectId,
        ),
        pagingSourceFactory = {
            episodeCollectionDao.filterBySubjectIdPaging(subjectId)
        },
    ).flow.map { data ->
        data.map {
            it.toEpisodeCollectionInfo()
        }
    }.flowOn(defaultDispatcher)

    /**
     * 设置指定条目的所有剧集为已看. 先写本地并入队, 由 [EpisodeCollectionSyncer] 推到服务端.
     */
    suspend fun setAllEpisodesWatched(subjectId: Int) = withContext(defaultDispatcher) {
        // 优先用本地缓存, 离线也能标; 缓存为空 (还没打开过条目) 才走会拉网络的流.
        val episodeIds = episodeCollectionDao.listIdBySubjectId(subjectId).first().ifEmpty {
            subjectCollectionRepository.subjectCollectionWithEpisodes(subjectId).episodes.map { it.episodeId }
        }
        if (episodeIds.isEmpty()) return@withContext
        watchedSink?.edited(subjectId, episodeIds, UnifiedCollectionType.DONE, subjectDao.findById(subjectId).first()?.collectionType != UnifiedCollectionType.NOT_COLLECTED)

        val now = nowMillis()
        episodeCollectionDao.setAllEpisodesWatched(subjectId)
        // 本地档: 这一部的修改时间跟着变 (连上电视时按它同步, 见 tv-sync.md)
        if (localProfile) subjectDao.touchSelfUpdated(subjectId, now)
        // 本地档与重温中的条目只改本地, 不入同步队列
        if (isLocalOnly(subjectId)) return@withContext
        pendingOpDao.replacePendingOps(
            episodeIds.map { episodeId ->
                EpisodeCollectionPendingOpEntity(
                    subjectId = subjectId,
                    episodeId = episodeId,
                    collectionType = UnifiedCollectionType.DONE,
                    updatedAtMillis = now,
                )
            },
        )
        onDirtyChanged()
    }

    /**
     * 设置剧集看过状态. 只写本地并入队, 不发网络请求, 离线也能用; 由 [EpisodeCollectionSyncer] 推到服务端.
     */
    suspend fun setEpisodeCollectionType(
        subjectId: Int,
        episodeId: Int,
        collectionType: UnifiedCollectionType,
    ) = withContext(defaultDispatcher) {
        // 本地缓存里明确没收藏的条目不记 (Bangumi 拒收没收藏的条目的单集进度, 发了也是白发); 只看本地缓存, 不为此拉网络,
        // 缓存里没有这部时照常入队, 由服务端定
        val collected = subjectDao.findById(subjectId).first()?.collectionType != UnifiedCollectionType.NOT_COLLECTED
        watchedSink?.edited(subjectId, listOf(episodeId), collectionType, collected)
        if (!collected) {
            logger.info { "Subject $subjectId is not collected, not recording episode $episodeId as $collectionType" }
            return@withContext
        }
        episodeCollectionDao.updateSelfCollectionType(subjectId, episodeId, collectionType)
        // 本地档: 这一部的修改时间跟着变 (连上电视时按它同步, 见 tv-sync.md)
        if (localProfile) subjectDao.touchSelfUpdated(subjectId, nowMillis())
        // 本地档与重温中的条目只改本地, 不入同步队列
        if (isLocalOnly(subjectId)) return@withContext
        pendingOpDao.replacePendingOps(
            listOf(
                EpisodeCollectionPendingOpEntity(
                    subjectId = subjectId,
                    episodeId = episodeId,
                    collectionType = collectionType,
                    updatedAtMillis = nowMillis(),
                ),
            ),
        )
        onDirtyChanged()
    }

    override val pendingOpsFlow: Flow<List<EpisodeCollectionPendingOp>> = pendingOpDao.pendingOpsFlow().map { ops ->
        ops.map { it.toPendingOp() }
    }

    /**
     * 按剧集 id 索引的待同步操作显示用名字. 只读本地缓存, 缓存里没有的剧集不在结果里.
     */
    fun pendingOpNamesFlow(): Flow<Map<Int, EpisodeCollectionPendingOpNames>> = pendingOpDao.pendingOpsFlow()
        .map { ops -> ops.map { it.episodeId }.toSet() to ops.map { it.subjectId }.toSet() }
        .distinctUntilChanged()
        .flatMapLatest { (episodeIds, subjectIds) ->
            if (episodeIds.isEmpty()) return@flatMapLatest flowOf(emptyMap())
            combine(
                episodeCollectionDao.filterByEpisodeIds(episodeIds),
                subjectDao.filterByIds(subjectIds.toIntArray()),
            ) { episodes, subjects ->
                val subjectNames = subjects.associate { it.subjectId to it.nameCn.ifBlank { it.name } }
                episodes.associate { episode ->
                    episode.episodeId to EpisodeCollectionPendingOpNames(
                        subjectName = subjectNames[episode.subjectId],
                        episodeName = episode.nameCn.ifBlank { episode.name },
                    )
                }
            }
        }
        .flowOn(defaultDispatcher)

    override suspend fun deletePendingOps(ids: Collection<Long>) = withContext(defaultDispatcher) {
        if (ids.isEmpty()) return@withContext
        pendingOpDao.deletePendingOpsByIds(ids)
    }

    private fun EpisodeCollectionPendingOpEntity.toPendingOp() = EpisodeCollectionPendingOp(
        id = id,
        subjectId = subjectId,
        episodeId = episodeId,
        collectionType = collectionType,
        updatedAtMillis = updatedAtMillis,
    )

    /**
     * 获取指定条目的指定剧集的收藏状态.
     *
     * @param allowNetwork 是否允许网络请求. 如果不允许, 将只返回本地缓存, 即使已经失效.
     * @return 收藏状态. 当无法确定时返回 `null`.
     */
    suspend fun getEpisodeCollectionType(
        subjectId: Int,
        episodeId: Int,
        allowNetwork: Boolean,
    ): UnifiedCollectionType? = withContext(defaultDispatcher) {
        try {
            val local = episodeCollectionDao.findByEpisodeId(episodeId).first()
            // 本地档的看过状态只在本地库里, 服务端那份是匿名的; 重温中的以本机这一轮为准
            if (isLocalOnly(subjectId)) return@withContext local?.selfCollectionType
            // 不许联网时本地没有就是不知道
            if (local == null && !allowNetwork) return@withContext null

            if (local != null && (!local.isExpired() || !allowNetwork)) {
                return@withContext local.selfCollectionType
            } else {
                val remote = episodeService.getEpisodeCollectionById(subjectId, episodeId)
                if (remote != null) {
                    return@withContext remote.collectionType
                }

                return@withContext null
            }
        } catch (e: Throwable) {
            throw RepositoryException.wrapOrThrowCancellation(e)
        }
    }

    /**
     * 获取指定条目是否已经完结. 不是用户是否看完, 只要条目本身完结了就算.
     */
    fun subjectCompletedFlow(subjectId: Int): Flow<Boolean> {
        return subjectEpisodeCollectionInfosFlow(subjectId)
            .combine(subjectCollectionRepository.subjectCollectionFlow(subjectId)) { epCollection, subject ->
                EpisodeCollections.isSubjectCompleted(epCollection.map { it.episodeInfo }, subject.recurrence)
            }
    }

    /**
     * Loads [EpisodeCollectionEntity]
     */
    private inner class EpisodeCollectionsRemoteMediator<T : Any>(
        private val episodeCollectionDao: EpisodeCollectionDao,
        private val episodeService: EpisodeService,
        val subjectId: Int,
    ) : RemoteMediator<Int, T>() {
        override suspend fun initialize(): InitializeAction {
            return withContext(defaultDispatcher) {
                if ((currentTimeMillis() - episodeCollectionDao.lastFetched(subjectId)).milliseconds > cacheExpiry) {
                    InitializeAction.LAUNCH_INITIAL_REFRESH
                } else {
                    InitializeAction.SKIP_INITIAL_REFRESH
                }
            }
        }

        override suspend fun load(
            loadType: LoadType,
            state: PagingState<Int, T>,
        ): MediatorResult = withContext(defaultDispatcher) {
            val offset = when (loadType) {
                LoadType.REFRESH -> 0
                LoadType.PREPEND -> return@withContext MediatorResult.Success(endOfPaginationReached = true)
                LoadType.APPEND -> state.pages.size * state.config.pageSize
            }

            try {
                val episodeTypes = getEpisodeTypeFiltersUseCase().first()
                val episodes = episodeService.getEpisodeCollectionInfosPaged(
                    subjectId,
                    // TODO: 2025/4/10 这里实际上不可以用 singleOrNull.
                    //  为 null 时会查询所有类型, 然后再过滤, 导致结果数量可能少于服务器数量, UI paging 反馈的 index 可能错误, 导致无限加载某一页.
                    episodeType = episodeTypes.singleOrNull()?.toBangumiEpType(),
                    offset = offset,
                    limit = state.config.pageSize,
                )
                episodes.page.filter { it.episodeInfo.type in episodeTypes }.takeIf { it.isNotEmpty() }?.let { list ->
                    episodeCollectionDao.upsert(
                        list.map { it.toEntity(subjectId) },
                    )
                }

                MediatorResult.Success(endOfPaginationReached = episodes.hasMore)
            } catch (e: Exception) {
                return@withContext MediatorResult.Error(RepositoryException.wrapOrThrowCancellation(e))
            }

        }
    }
}

suspend inline fun EpisodeCollectionRepository.setEpisodeWatched(subjectId: Int, episodeId: Int, watched: Boolean) =
    setEpisodeCollectionType(
        subjectId,
        episodeId,
        if (watched) UnifiedCollectionType.DONE else UnifiedCollectionType.WISH,
    )

fun EpisodeCollectionInfo.toEntity(
    subjectId: Int,
    lastFetched: Long = currentTimeMillis(),
): EpisodeCollectionEntity {
    return EpisodeCollectionEntity(
        subjectId = subjectId,
        episodeId = episodeId,
        episodeType = episodeInfo.type,
        name = episodeInfo.name,
        nameCn = episodeInfo.nameCn,
        airDate = episodeInfo.airDate,
        comment = episodeInfo.comment,
        desc = episodeInfo.desc,
        sort = episodeInfo.sort,
        sortNumber = episodeInfo.sort.number ?: Float.MAX_VALUE,
        ep = episodeInfo.ep,
        imageMedium = episodeInfo.imageMedium,
        imageLarge = episodeInfo.imageLarge,
        durationSeconds = episodeInfo.durationSeconds,
        selfCollectionType = collectionType,
        lastFetched = lastFetched,
    )
}

fun EpisodeCollectionEntity.toEpisodeCollectionInfo() =
    EpisodeCollectionInfo(
        episodeInfo = toEpisodeInfo(),
        collectionType = selfCollectionType,
    )

private fun EpisodeCollectionEntity.toEpisodeInfo(): EpisodeInfo {
    return EpisodeInfo(
        episodeId = this.episodeId,
        type = this.episodeType,
        name = this.name,
        nameCn = this.nameCn,
        airDate = this.airDate,
        comment = this.comment,
        desc = this.desc,
        sort = this.sort,
        ep = this.ep,
        imageMedium = this.imageMedium,
        imageLarge = this.imageLarge,
        durationSeconds = this.durationSeconds,
    )
}

