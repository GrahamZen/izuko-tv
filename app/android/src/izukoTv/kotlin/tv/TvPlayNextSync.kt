/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android.tv

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.models.preference.TvPlayNextAction
import me.him188.ani.app.data.repository.subject.SetSubjectCollectionTypeOrDeleteUseCase
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.domain.episode.EpisodeLink
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.ui.main.TvPlayNextChanges
import me.him188.ani.app.ui.main.TvPlayNextRecord
import me.him188.ani.app.ui.main.TvPlayNextRemoval
import me.him188.ani.app.ui.main.TvPlayNextRow
import me.him188.ani.app.ui.main.detectPlayNextChangesWithManual
import me.him188.ani.app.ui.main.tvPlayNextAction
import me.him188.ani.app.ui.main.tvPlayNextManualRemoval
import me.him188.ani.app.ui.main.tvPlayNextRemoval
import me.him188.ani.app.ui.main.tvPlayNextStillDismissed
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.logging.error
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.koin.core.Koin
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/**
 * 系统主屏「接下来播放」(Watch Next) 上用户的两个操作. 这一行放什么跟着设置「继续观看」(在看 / 订阅 / 订阅的下一集),
 * 操作改什么跟着设置「主屏操作」(在看 / 订阅, 按用户档, 见 [TvPlayNextAction]; 在用户做这个操作时取, 改了设置只影响之后的操作):
 *
 * - 在频道 (热门动画 / 今日更新) 的卡片上长按「添加到接下来播放」: 系统把卡复制进本应用名下的这一行 (类型 WATCHLIST)
 *   → 在看: 标成在看 (没收藏 / 想看 / 搁置才改; 看过、抛弃不动, 重温不该抹掉看过); 订阅: 照这一类的默认订阅、不弹窗 (订着的不动).
 *   这部进了这一行要写的卡后, [TvHomeChannels] 重写时换成按集画的那张. 一张手动卡只认一次 (认过的行 id 落盘): 之后改了设置、
 *   在应用里取消了订阅, 进程重启也不会再照它加一遍; 手动卡认出来时先登记 ([TvPlayNextManualRegistry]) 再去订, 订上了的留着,
 *   之后移除它同移除我们写的卡 (同一部还有卡在这一行里的不算移除);
 * - 在这一行里移除我们写的卡: 系统直接删掉那一行 → 在看: 在看的标成搁置; 订阅: 直接取消订阅卡上这一部 (见 [tvPlayNextRemoval];
 *   下载留着、不弹确认, 同系列别的不动). 移除的卡挡到它换了一集再写回去 (见 [tvPlayNextStillDismissed]):
 *   改的那样不一定让这部离开这一行 (这一行放在看而操作改订阅时).
 *
 * 系统不给应用发 `ACTION_PREVIEW_PROGRAM_ADDED_TO_WATCH_NEXT` / `ACTION_WATCH_NEXT_PROGRAM_BROWSABLE_DISABLED` 广播 (Shield 的
 * tvlauncher 与 TvProvider 里都没有发它们的代码), 只能自己看行: 记住上次写进去的行 id (落盘, 进程被杀后下次接着认),
 * 不见了又不是我们删的 = 用户移除. 进程在时监听这张表当场处理 ([watch]), 每次重写前也对一遍 ([detect]).
 *
 * 多用户: 这一行整台电视一份, 是最后一个退到后台的用户写的; 记录里连同写它的人一起记 ([TvPlayNextRecord]),
 * 只有当前用户就是写的人时才认主屏上的操作, 换了人就只重写、不改谁的收藏 (见 [detectPlayNextChanges]).
 *
 * 读写都要在 [TvHomeChannels] 的同一把锁里: 我们自己重写时删掉的行, 记录同时换成新写的, 不会被当成用户移除.
 */
internal class TvPlayNextSync(context: Context, private val koin: Koin) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 订上了的手动卡 (见 [TvPlayNextManualRegistry]) */
    private val manualCards = TvPlayNextManualRegistry(prefs)

    /** [detect] 认出的移除里只是登记的手动卡被移除的那几部: [apply] 照 [tvPlayNextManualRemoval] 办 (在看时不动) */
    private val manualRemovals: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    /** 已经认过的手动卡 (改了、或看过 / 抛弃 / 订着不用改的), 落盘: 一张卡只认一次. 卡不在了就忘掉 (见 [detect]). */
    private val handledWatchlistRows: MutableSet<Long> = ConcurrentHashMap.newKeySet<Long>().apply {
        prefs.getStringSet(KEY_HANDLED_ADDS, null).orEmpty().mapNotNullTo(this) { it.toLongOrNull() }
    }

    /**
     * 正在改收藏 / 订阅的手动卡. 先写本地收藏, 在看列表一变就触发重写、重写前又对一遍, 那时这张卡还在、Bangumi 可能还没写完:
     * 不跳过的话同一张卡会再认一遍, 赶在本地写之前就会向 Bangumi 重复写.
     */
    private val pendingWatchlistRows: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    /**
     * 对照现有的行认出用户的操作, 并把认过的移除从记录里去掉 (只认一次).
     *
     * 记着的行 (两张以上) 一下子全没了不算用户移除: 主屏上只能一张张删, 进程在时每删一张就对一次; 整表清空是系统那边的事
     * (比如清了 TvProvider 的数据), 不该把这些番全标成搁置. 进程不在时用户一张张删光的也因此认不出, 宁可漏标.
     * [existing] 为 null (这一轮读不出这一行) 时什么都不认, 记录与认过的手动卡都留着下次再对.
     */
    fun detect(existing: List<WatchNextProgram>?): TvPlayNextChanges {
        val record = readRecord()
        val profileId = UserProfiles.currentId
        val detection = detectPlayNextChangesWithManual(
            record,
            manual = manualCards.read().of(profileId),
            currentProfileId = profileId,
            existing = existing?.map { row ->
                TvPlayNextRow(
                    id = row.id,
                    manuallyAdded = row.watchNextType == TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_WATCHLIST,
                    subjectId = subjectIdOf(row.intentUri, row.internalProviderId),
                )
            },
        ) { it in handledWatchlistRows || it in pendingWatchlistRows }
        detection.remainingRows?.let(::record)
        detection.remainingManual?.let { manualCards.keep(profileId, it) }
        manualRemovals += detection.removedManual
        if (existing != null) {
            val existingIds = existing.mapTo(HashSet()) { it.id }
            if (handledWatchlistRows.retainAll(existingIds)) saveHandledWatchlistRows()
        }
        if (detection.externalReset) {
            logger.info { "Play Next: all ${record.rows.size} recorded rows are gone at once, treated as an external reset" }
        }
        if (detection.changes.foreign && !existing.isNullOrEmpty()) {
            logger.info { "Play Next: the row was written by user profile ${record.writerProfileId}, not ${UserProfiles.currentId}; not applying changes" }
        }
        return detection.changes
    }

    /**
     * 主屏上的操作照认出来的先后一件件办 ([apply] 在调用方的锁里排进来): 加了卡又马上移除时, 取消订阅排在订阅办完之后,
     * 不会先取消了个空、订阅随后才订上.
     */
    private val operations = Channel<suspend () -> Unit>(Channel.UNLIMITED).also { queue ->
        scope.launch {
            for (operation in queue) {
                try {
                    operation()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 这里抛出去会带崩整个应用, 也会停掉后面排着的
                    logger.error(e) { "Play Next: failed to apply a home screen change" }
                }
            }
        }
    }

    /**
     * 把用户的操作照这会儿的「主屏操作」写成收藏 (先写本地再发 Bangumi) 或订阅; 在本对象自己的作用域里按先后办 ([operations]),
     * 重写被新数据打断也照样写完. 移除的卡当场记成挡着 (见 [dismissed]).
     *
     * 加进来的手动卡在调用方的锁里当场登记在做这个操作的用户档名下 ([TvPlayNextManualRegistry.add]), 再去订: 订的时候重写把它换成了我们画的那张
     * (同一部也在要写的卡里), 登记跟着拿掉 ([forgetManual]), 订完不登记回去 ([TvPlayNextManualRegistry.settle]); 没订成、改的是在看的办完拿掉.
     * [changes] 的移除与添加不会是同一部 (同一部还有卡在这一行里的不算移除, 见 [detectPlayNextChangesWithManual]).
     */
    fun apply(changes: TvPlayNextChanges) {
        if (changes.isEmpty) return
        val profileId = UserProfiles.currentId
        // 这一批移除里只是登记的手动卡被移除的 (在调用方的锁里取走)
        val manualRemoved = changes.removed.filterTo(HashSet()) { it in manualRemovals }
        manualRemovals -= changes.removed
        // 在调用方的锁里当场记下, 下一次 detect 就看得到
        pendingWatchlistRows += changes.added.keys
        manualCards.add(profileId, changes.added)
        dismiss(changes.removed)
        operations.trySend {
            try {
                val action = try {
                    currentAction()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 读不到设置就不改, 手动卡下次再认
                    logger.error(e) { "Play Next: failed to read the home screen action" }
                    manualCards.settle(changes.added.keys, subscribed = false)
                    return@trySend
                }
                for (subjectId in changes.removed) {
                    val removal = if (subjectId in manualRemoved) tvPlayNextManualRemoval(subjectId, action) else tvPlayNextRemoval(subjectId, action)
                    when (removal) {
                        is TvPlayNextRemoval.Hold -> setCollectionType(subjectId, UnifiedCollectionType.ON_HOLD) { it == UnifiedCollectionType.DOING }
                        is TvPlayNextRemoval.Unsubscribe -> unsubscribe(removal.subjectId)
                        null -> logger.info { "Play Next: manually added card of subject $subjectId removed while the action is $action, nothing changed" }
                    }
                }
                for ((rowId, subjectId) in changes.added) {
                    val handled = when (action) {
                        TvPlayNextAction.Doing -> setCollectionType(subjectId, UnifiedCollectionType.DOING) { it in ADD_REPLACES }
                        TvPlayNextAction.Subscribe -> subscribe(subjectId)
                    }
                    if (handled != null) {
                        handledWatchlistRows += rowId
                        saveHandledWatchlistRows()
                    }
                    // 订上了 (或本来订着) 的留着登记, 之后移除它同移除我们写的卡 (取消订阅)
                    manualCards.settle(listOf(rowId), subscribed = action == TvPlayNextAction.Subscribe && handled != null)
                }
            } finally {
                pendingWatchlistRows -= changes.added.keys
            }
        }
    }

    /**
     * 移除过、这一轮还不写回去的卡 ([cards]: 这一轮要写的, 条目 -> 卡上那一集, 0 = 进详情页的卡), 见 [tvPlayNextStillDismissed];
     * 当前用户不再挡的顺手忘掉. 要在调用方的锁里, 先 [apply] 再调.
     */
    fun dismissed(cards: Map<Int, Int>): Set<Int> {
        val all = readDismissed()
        val profileId = UserProfiles.currentId
        val mine = all[profileId].orEmpty()
        val still = tvPlayNextStillDismissed(mine, cards)
        if (still != mine) saveDismissed(all + (profileId to still))
        return still.keys
    }

    /** 当前用户移除了这几部的卡: 记下移除时卡上那一集 (上次写这一行时记的) */
    private fun dismiss(subjectIds: Set<Int>) {
        if (subjectIds.isEmpty()) return
        val episodes = readEpisodes()
        val all = readDismissed()
        val profileId = UserProfiles.currentId
        val added = subjectIds.mapNotNull { id -> episodes[id]?.let { id to it } }
        saveDismissed(all + (profileId to all[profileId].orEmpty() + added))
    }

    /** 这会儿当前用户档的「主屏操作」(订阅关着时改收藏, 见 [tvPlayNextAction]) */
    private suspend fun currentAction(): TvPlayNextAction {
        val subscriptions = koin.get<SubscriptionReads>()
        val setting = subscriptions.playNextAction()
        val subscriptionsOn = subscriptions.settings().enabled
        return tvPlayNextAction(setting, subscriptionsOn)
    }

    /** 我们重写这一行时自己删掉了手动卡 [rowId] (换成按集画的那张、这一行是别人写的): 不再登记, 不当成用户移除. 要在调用方的锁里. */
    fun forgetManual(rowId: Long) = manualCards.forget(listOf(rowId))

    /** 我们开始重写这一行: 先清空记录, 删到一半进程被杀时下次不会把我们删的当成用户移除. */
    fun beginRewrite() = record(emptyMap())

    /**
     * 这一轮写进去的行 (行 id -> 条目) 与各张卡上那一集 ([episodes]: 条目 -> 分集 id, 0 = 进详情页的卡; 移除时记成挡着的那一集).
     */
    fun endRewrite(rows: Map<Long, Int>, episodes: Map<Int, Int>) {
        prefs.edit()
            .putStringSet(KEY_EPISODES, episodes.mapTo(HashSet()) { (subjectId, episode) -> "$subjectId:$episode" })
            .commit()
        record(rows)
    }

    /**
     * 主屏加了一张卡、「主屏操作」是订阅: 照这一类的默认订阅它、不弹窗 (见 [SubscriptionCommands.subscribe]; 这台电视前的人按的, 记成 [SubscriptionOrigin.User]).
     * 先把这部取进本地 (同 [setCollectionType]: 「继续观看」放订阅时只读本地库). @return 订了没有; false = 已经订阅着; `null` = 没订成 (下次再认)
     */
    private suspend fun subscribe(subjectId: Int): Boolean? = try {
        withTimeoutOrNull(WRITE_TIMEOUT) {
            if (koin.get<SubscriptionReads>().isSubscribed(subjectId)) {
                logger.info { "Play Next: subject $subjectId is already subscribed" }
                return@withTimeoutOrNull false
            }
            koin.get<SubjectCollectionRepository>().subjectCollectionFlow(subjectId).first()
            val subscribed = koin.get<SubscriptionCommands>().subscribe(subjectId, SubscriptionOrigin.User).subscribed
            logger.info { "Play Next: added on the home screen, subscribed subject $subjectId: $subscribed" }
            subscribed
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.error(e) { "Play Next: failed to subscribe subject $subjectId" }
        null
    }

    /** 主屏移除了一张卡、「主屏操作」是订阅: 取消订阅卡上这一部 (下载留着; 没订阅着的不动) */
    private suspend fun unsubscribe(subjectId: Int) {
        try {
            withTimeoutOrNull(WRITE_TIMEOUT) { koin.get<SubscriptionCommands>().unsubscribe(subjectId, SubscriptionOrigin.User) }
            logger.info { "Play Next: removed from the home screen, unsubscribed subject $subjectId" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error(e) { "Play Next: failed to unsubscribe subject $subjectId" }
        }
    }

    /** 上次写这一行时记下的: 条目 -> 卡上那一集 (见 [endRewrite]) */
    private fun readEpisodes(): Map<Int, Int> =
        prefs.getStringSet(KEY_EPISODES, null).orEmpty().mapNotNull { entry ->
            val subjectId = entry.substringBefore(':').toIntOrNull() ?: return@mapNotNull null
            val episode = entry.substringAfter(':').toIntOrNull() ?: return@mapNotNull null
            subjectId to episode
        }.toMap()

    /** 挡着的卡, 按用户分: 用户 -> (条目 -> 移除时卡上那一集) */
    private fun readDismissed(): Map<Int, Map<Int, Int>> =
        prefs.getStringSet(KEY_DISMISSED, null).orEmpty().mapNotNull { entry ->
            val parts = entry.split(':')
            if (parts.size != 3) return@mapNotNull null
            val (profileId, subjectId, episode) = parts.map { it.toIntOrNull() ?: return@mapNotNull null }
            Triple(profileId, subjectId, episode)
        }.groupBy({ it.first }, { it.second to it.third }).mapValues { (_, cards) -> cards.toMap() }

    private fun saveDismissed(dismissed: Map<Int, Map<Int, Int>>) {
        val entries = dismissed.flatMapTo(HashSet()) { (profileId, cards) ->
            cards.map { (subjectId, episode) -> "$profileId:$subjectId:$episode" }
        }
        prefs.edit().putStringSet(KEY_DISMISSED, entries).commit()
    }

    private fun saveHandledWatchlistRows() {
        synchronized(handledWatchlistRows) {
            prefs.edit().putStringSet(KEY_HANDLED_ADDS, handledWatchlistRows.mapTo(HashSet()) { it.toString() }).commit()
        }
    }

    /** 进程在时监听这张表: 有变化就调 [onChange] (调用方在锁里 [detect] + [apply]); 返回取消监听. */
    fun watch(context: Context, onChange: () -> Unit): () -> Unit {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) = onChange()
        }
        val resolver = context.contentResolver
        resolver.registerContentObserver(TvContractCompat.WatchNextPrograms.CONTENT_URI, true, observer)
        return { resolver.unregisterContentObserver(observer) }
    }

    /** @return 改了没有; `null` = 没改成 (取不到条目 / 写失败, 下次再认) */
    private suspend fun setCollectionType(
        subjectId: Int,
        type: UnifiedCollectionType,
        replaces: (UnifiedCollectionType) -> Boolean,
    ): Boolean? = try {
        withTimeoutOrNull(WRITE_TIMEOUT) {
            // 先把这部取进本地: 没收藏过的番本地可能没有这一行, 改收藏先写本地时就写空了 (在看列表与这一行都靠本地库)
            val current = koin.get<SubjectCollectionRepository>().subjectCollectionFlow(subjectId).first().collectionType
            if (!replaces(current)) {
                logger.info { "Play Next: subject $subjectId is $current, not changed to $type" }
                return@withTimeoutOrNull false
            }
            koin.get<SetSubjectCollectionTypeOrDeleteUseCase>()(subjectId, type)
            logger.info { "Play Next: subject $subjectId $current -> $type" }
            true
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.error(e) { "Play Next: failed to set subject $subjectId to $type" }
        null
    }

    private fun readRecord(): TvPlayNextRecord {
        val rows = prefs.getStringSet(KEY_WRITTEN, null).orEmpty().mapNotNull { entry ->
            val rowId = entry.substringBefore(':').toLongOrNull() ?: return@mapNotNull null
            val subjectId = entry.substringAfter(':').toIntOrNull() ?: return@mapNotNull null
            rowId to subjectId
        }.toMap()
        val writer = if (prefs.contains(KEY_WRITER)) prefs.getInt(KEY_WRITER, UserProfile.PRIMARY_ID) else null
        return TvPlayNextRecord(writer, rows)
    }

    /** 记下这一行现在的样子, 写的人是当前用户. */
    private fun record(rows: Map<Long, Int>) {
        prefs.edit()
            .putStringSet(KEY_WRITTEN, rows.mapTo(HashSet()) { (rowId, subjectId) -> "$rowId:$subjectId" })
            .putInt(KEY_WRITER, UserProfiles.currentId)
            .commit()
    }

    private companion object {
        val logger = logger<TvPlayNextSync>()

        const val PREFS_NAME = "tv_home_channels"
        const val KEY_WRITTEN = "watch_next_written_rows"
        const val KEY_WRITER = "watch_next_written_profile"
        const val KEY_EPISODES = "watch_next_written_episodes"
        const val KEY_DISMISSED = "watch_next_dismissed"
        const val KEY_HANDLED_ADDS = "watch_next_handled_watchlist_rows"

        val WRITE_TIMEOUT = 30.seconds

        val ADD_REPLACES = setOf(
            UnifiedCollectionType.NOT_COLLECTED,
            UnifiedCollectionType.WISH,
            UnifiedCollectionType.ON_HOLD,
        )

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/**
 * 主屏卡片对应的条目: 先看链接 (`ani://subjects/<id>...`), 再看 internalProviderId (继续观看写的是条目 id, 今日更新是 `条目:分集`).
 * 系统复制进「接下来播放」的卡带着原卡的链接.
 */
internal fun subjectIdOf(intentUri: Uri?, internalProviderId: String?): Int? =
    (intentUri?.toString()?.let(EpisodeLink::parse) as? EpisodeLink.Subject)?.subjectId
        ?: internalProviderId?.substringBefore(':')?.toIntOrNull()
