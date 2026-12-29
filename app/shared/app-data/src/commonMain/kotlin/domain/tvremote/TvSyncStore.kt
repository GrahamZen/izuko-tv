/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.data.persistent.database.AniDatabase
import me.him188.ani.app.data.persistent.database.ProtoConverters
import me.him188.ani.app.data.persistent.database.dao.toEntity
import me.him188.ani.app.data.repository.player.EpisodePlayHistoryRepository
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.data.repository.user.UserRepository
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.subscription.SubscriptionSync
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

/**
 * 同步时读写本机这个用户的数据 (手机与电视两边都用它, 见 docs/contributing/code/tv-sync.md):
 * 身份、播放记录 (只发 / 只回某个时间点之后变过的, 见 [changedSince]; 合进来的记在 [ledger])、本地用户的收藏、订阅 ([subscriptions]),
 * 手机这边再记跟每台电视同步到哪。合并规则在 [newerHistory] / [newerCollections] 与 [SubscriptionSync]。
 * 这些是哪个账号的、换了账号怎么办在 [TvSyncWatchingOwner]。
 */
class TvSyncStore(
    private val database: AniDatabase,
    private val history: EpisodePlayHistoryRepository,
    private val subjects: SubjectCollectionRepository,
    private val users: UserRepository,
    private val ledger: TvSyncLedger,
    shelfFile: SystemPath,
    /** 订阅的读、合、「变了」都经它 */
    val subscriptions: SubscriptionSync,
    /** 存着 Bangumi 登录 (哪怕眼下连不上); 没登录时不用等账号编号 */
    private val hasSession: suspend () -> Boolean = { true },
    private val clock: () -> Long = { currentTimeMillis() },
) {
    private val logger = logger<TvSyncStore>()
    private val historyDao get() = database.playbackHistoryDao()
    private val subjectDao get() = database.subjectCollection()
    private val episodeDao get() = database.episodeCollection()

    /** 这个用户是谁; Bangumi 用户没登录 (取不到账号编号) 时 null */
    suspend fun identity(): TvSyncIdentity? {
        val profile = UserProfiles.current
        if (profile.isLocal) return TvSyncIdentity(local = true, name = profile.name, profileId = profile.id)
        if (!hasSession()) return null
        // 刚启动时登录状态还没定下来 (先出一个空的), 等到拿到为止; 到点还没有就当没登录
        val id = withTimeoutOrNull(IDENTITY_TIMEOUT) { users.selfInfoFlow.filterNotNull().first() }?.id ?: return null
        return TvSyncIdentity(local = false, bangumiId = id, profileId = profile.id)
    }

    /** 登录着的 Bangumi 账号的编号, 变了才出; 没登录为 null */
    val accountIds: Flow<Int?> get() = users.selfInfoFlow.map { it?.id }.distinctUntilChanged()

    private val owner = TvSyncWatchingOwner(
        ledger, shelfFile, subscriptions,
        readHistory = ::readHistory,
        clearHistory = { historyDao.deleteAllRecords() },
        mergeHistory = { mergeHistory(it) },
    )

    /** 播放记录与订阅归哪个 Bangumi 账号 (最后同步过的那个, 退出登录后照旧); 没同步过、本地用户为 null */
    suspend fun ownerId(): Int? = ledger.owner()

    /** 见 [TvSyncWatchingOwner.claim] */
    suspend fun claim(identity: TvSyncIdentity, begin: Boolean = true): Boolean = owner.claim(identity, begin)

    /** 本机此刻的时间 (本机的钟), 记「同步到哪」用 */
    fun now(): Long = clock()

    /** 本机全部播放记录, 含删掉的 (墓碑) */
    suspend fun readHistory(): List<EpisodeHistory> = history.allHistoriesFlow.first()

    /** 本机在 [since] (本机的钟) 之后变过的播放记录 (见 [changedSince]); null = 全部 */
    suspend fun changedHistory(since: Long?): List<EpisodeHistory> {
        val all = readHistory()
        return if (since == null) all else changedSince(all, ledger.mergedAt(), since)
    }

    /** 合进 [incoming] 里比本机新的 ([newerHistory]), 记下合进来的时刻, 返回写进去的那些 */
    suspend fun mergeHistory(incoming: List<EpisodeHistory>): List<EpisodeHistory> {
        if (incoming.isEmpty()) return emptyList()
        val newer = newerHistory(readHistory(), incoming)
        if (newer.isNotEmpty()) {
            historyDao.upsertRecords(newer.map { it.copy(isDirty = false).toEntity() })
            ledger.recordMerged(newer.map { it.episodeId }, now())
        }
        return newer
    }

    /**
     * 本机要同步的 (播放记录、订阅) 最后一次变的时刻 (本机的钟; 自己存的、删的、从对方合进来的都算): 内容一变就出此刻的时间, 开始时不出 (由调用方当 0)。
     * 电视在 `api/notice` 里给手机 (`historyAt`), 手机比它看电视有没有新的。只用本机的钟, 不看记录里带的时间 —— 从别处合进来的那条带的是别处的钟,
     * 两台差几分钟时拿它比会看不出这几分钟里本机的改动。
     */
    fun changeMarkerFlow(): Flow<Long> =
        merge(history.allHistoriesFlow.distinctUntilChanged().drop(1).map { }, subscriptions.changes).map { now() }

    /** 跟 [key] 那台电视同步到哪 (手机用) */
    suspend fun peer(key: String): TvSyncPeer? = ledger.peer(key)

    suspend fun setPeer(key: String, peer: TvSyncPeer?) = ledger.setPeer(key, peer)

    /** 与 [key] 那台电视不同步订阅了: 在手机上取消订阅不影响电视上的下载 */
    suspend fun forgetDownloading(key: String) {
        val peer = ledger.peer(key) ?: return
        if (peer.downloading.isNotEmpty()) ledger.setPeer(key, peer.copy(downloading = emptySet()))
    }

    /** 上次同步时, 连过的电视上开着自动下载的订阅 (作品; 手机用): 在手机上取消它们, 电视上没下完的会停下删掉 */
    suspend fun downloadingOnTv(): Set<Int> = ledger.peers().flatMapTo(HashSet()) { it.downloading }

    /** 本地用户改过的全部收藏 (修改时间不是 0 的); 不是本地用户时 null */
    suspend fun readCollections(): List<TvSyncCollection>? {
        if (!UserProfiles.current.isLocal) return null
        return subjectDao.selfUpdatedSubjectIds().mapNotNull { read(it) }
    }

    private suspend fun read(subjectId: Int): TvSyncCollection? {
        val row = subjectDao.getById(subjectId) ?: return null
        val rating = row.selfRatingInfo
        return TvSyncCollection(
            subjectId = subjectId,
            type = row.collectionType,
            lastUpdated = row.lastUpdated,
            score = rating.score,
            comment = rating.comment.orEmpty(),
            tags = rating.tags,
            isPrivate = rating.isPrivate,
            episodes = subjectDao.episodeSelfStatesOf(subjectId)
                .filter { it.selfCollectionType != UnifiedCollectionType.NOT_COLLECTED }
                .associate { it.episodeId to it.selfCollectionType },
        )
    }

    /**
     * 合进 [incoming] 里比本机新的那几部 ([newerCollections], 整部换): 收藏类型、评分、各集状态 (对方没列的集改回未看), 修改时间照对方的写。
     * 本机还没有那一部 (没打开过) 或缺对方列的集时先取一次公开信息与各集; 取不到、取过仍缺集的跳过 (下次同步再来)。返回合进去的部数。只在本地用户下做。
     */
    suspend fun mergeCollections(incoming: List<TvSyncCollection>): Int {
        if (!UserProfiles.current.isLocal || incoming.isEmpty()) return 0
        val local = incoming.mapNotNull { read(it.subjectId) }
        var applied = 0
        for (theirs in newerCollections(local, incoming)) {
            try {
                if (apply(theirs)) applied++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn(e) { "TV sync: failed to merge collection of subject ${theirs.subjectId}" }
            }
        }
        return applied
    }

    private suspend fun apply(theirs: TvSyncCollection): Boolean {
        val id = theirs.subjectId
        // 还没有这一部 (或它的集) 时取一次: 本地用户落库时保留库里的收藏与看过 (见 upsertSubjectKeepingSelfState), 下面再写对方的。
        // 强制重取各集: 订阅只给缓存, 缓存没过期时取不到刚播的新集, 这一部会一直合不进来
        val missingEpisodes = theirs.episodes.keys - subjectDao.episodeSelfStatesOf(id).map { it.episodeId }.toSet()
        if (subjectDao.getById(id) == null || missingEpisodes.isNotEmpty()) {
            withTimeoutOrNull(FETCH_TIMEOUT) { subjects.refreshSubjectCollection(id) }
        }
        if (subjectDao.getById(id) == null) {
            logger.info { "TV sync: subject $id not available locally, skipped this time" }
            return false
        }
        // 取过之后对方列的集还有本机没有的 (刚播的新集、这会儿取不到): 整部这次不写, 修改时间也不照对方的记,
        // 下次同步这部仍比本机新, 集齐了再合 (不然对方看过的那几集落空, 之后同一版本又被当成合过了)
        if (missingEpisodes.isNotEmpty()) {
            val stillMissing = missingEpisodes - subjectDao.episodeSelfStatesOf(id).map { it.episodeId }.toSet()
            if (stillMissing.isNotEmpty()) {
                logger.info { "TV sync: subject $id lacks episodes $stillMissing locally, skipped this time" }
                return false
            }
        }
        subjectDao.updateRating(
            id,
            theirs.score,
            theirs.comment,
            ProtoConverters.StringList().fromList(theirs.tags),
            theirs.isPrivate,
        )
        for (state in subjectDao.episodeSelfStatesOf(id)) {
            val target = theirs.episodes[state.episodeId] ?: UnifiedCollectionType.NOT_COLLECTED
            if (target != state.selfCollectionType) episodeDao.updateSelfCollectionType(id, state.episodeId, target)
        }
        // 最后写类型与修改时间: 修改时间照对方的 (写成此刻会让两边来回覆盖)
        subjectDao.updateType(id, theirs.type, theirs.lastUpdated)
        return true
    }

    companion object {
        /** 收起来的别的账号的播放记录与订阅 (按用户档一份) */
        const val SHELF_FILE_NAME = "tv-sync-shelf.json"

        private val IDENTITY_TIMEOUT = 10.seconds
        private val FETCH_TIMEOUT = 15.seconds
    }
}
