/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.subscription.rules.withDevice
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis

/*
 * 手机 (平板) 与电视之间同步订阅 (产品设计 4b; 跟哪台、哪个用户、什么时候见 docs/contributing/code/tv-sync.md). 只同步「订了哪几部」与本机记的看过 (R11):
 * 版本、下载开关、每集记录、设置、通知都是各台设备自己的.
 */

/**
 * 一部作品的订阅: 订着 ([subscribed]) 或取消了, 是在 [atMillis] 按下的 (按下的那台设备的钟; 传来传去都是它, 见 [Subscription.actedAt]).
 *
 * @property downloading 那台设备上开着自动下载: 只用来在这边取消时写清楚那边会停下没下完的, 不照它改这边的下载开关
 * @property name 作品名, 这边还认不出它所在的系列时当系列名用 ([SubscriptionFollowSeries])
 */
@Serializable
data class SyncedSubscription(
    val subjectId: Int,
    val atMillis: Long,
    val subscribed: Boolean = true,
    val downloading: Boolean = false,
    val name: String = "",
)

/** 一部作品在一台设备上本机记的看过 (R11): [episodes] 这几集, 最后一次改在 [atMillis] (那台设备的钟) */
@Serializable
data class SyncedWatchedHere(val subjectId: Int, val episodes: Set<Int> = emptySet(), val atMillis: Long = 0)

/**
 * 一台设备上这个用户的订阅, 每次都是全部 (一部只有几十字节).
 *
 * @property first 这台设备还没跟别的设备同步过: 这一次只合并, 两边以前的取消都不算
 */
@Serializable
data class SyncedSubscriptions(
    val first: Boolean = false,
    val subjects: List<SyncedSubscription> = emptyList(),
    val watchedHere: List<SyncedWatchedHere> = emptyList(),
)

/** 照对方的这台要改的: 订上 [subscribe] (作品 → 按下订阅的那一刻)、取消 [unsubscribe] (作品 → 对方取消的时刻) */
internal data class SubscriptionMerge(val subscribe: Map<Int, Long>, val unsubscribe: Map<Int, Long>)

/**
 * 这台设备上这个用户订着的与取消过的 (排着队还没订上的算订着的). [mine] 判一次订阅的 [Subscription.subscribedBy] 是不是这个用户;
 * 别人订的不列, 这个用户取消以后别人又订上的照这个用户的取消列.
 */
internal fun SubscriptionStoreState.syncedSubscriptions(mine: (subscribedBy: Int?) -> Boolean): List<SyncedSubscription> {
    val on = subjects.filterValues { mine(it.subscribedBy) }
        .map { (id, sub) -> SyncedSubscription(id, sub.actedAt, downloading = sub.download.on) } +
        imports.filter { it.subjectId !in subjects && mine(it.profileId) }.map { SyncedSubscription(it.subjectId, it.actedAt) }
    val onIds = on.mapTo(HashSet()) { it.subjectId }
    val off = ended.filter { (id, it) -> id !in onIds && mine(it.subscribedBy) }.map { (id, it) -> SyncedSubscription(id, it.atMillis, subscribed = false) }
    return on + off
}

/**
 * 对方那台上的 [theirs] 合进这台: 一部作品照最后一次操作 (订上、取消里晚的那个) 办; 两边都订着的不动 (版本、下载开关是各自的).
 * [first] (有一边是第一次同步) 时只合并: 有一边订着就都订着, 谁的取消都不算. 这台上别人订着的 ([mine] 为 false) 不订也不取消.
 */
internal fun SubscriptionStoreState.mergeOf(theirs: List<SyncedSubscription>, first: Boolean, mine: (subscribedBy: Int?) -> Boolean): SubscriptionMerge {
    val queued = imports.mapTo(HashSet()) { it.subjectId }
    val subscribe = theirs.filter { it.subscribed && it.subjectId !in subjects && it.subjectId !in queued }.filter { entry ->
        val cancelled = ended[entry.subjectId]?.takeIf { mine(it.subscribedBy) }
        first || cancelled == null || entry.atMillis > cancelled.atMillis
    }
    val unsubscribe = if (first) emptyList() else theirs.filter { entry ->
        val current = subjects[entry.subjectId]
        !entry.subscribed && current != null && mine(current.subscribedBy) && entry.atMillis > current.actedAt
    }
    return SubscriptionMerge(subscribe.associate { it.subjectId to it.atMillis }, unsubscribe.associate { it.subjectId to it.atMillis })
}

/** 这个档本机记的看过 (R11), 含都撤销了的 */
internal fun SubscriptionProfileState.syncedWatchedHere(): List<SyncedWatchedHere> =
    watchedHereAt.map { (subjectId, at) -> SyncedWatchedHere(subjectId, watchedHere[subjectId].orEmpty(), at) }

/** 对方本机记的看过 [theirs] 合进来: 每部照最后一次改得晚的那边整部换 */
internal fun SubscriptionProfileState.withSyncedWatchedHere(theirs: List<SyncedWatchedHere>): SubscriptionProfileState = theirs.fold(this) { state, entry ->
    val mineAt = state.watchedHereAt[entry.subjectId]
    if (mineAt != null && mineAt >= entry.atMillis) state
    else state.copy(
        watchedHere = if (entry.episodes.isEmpty()) state.watchedHere - entry.subjectId else state.watchedHere + (entry.subjectId to entry.episodes),
        watchedHereAt = state.watchedHereAt + (entry.subjectId to entry.atMillis),
    )
}

/**
 * 跟别的设备同步订阅时读写这台的 (两边都用它). 手机那边先 [read] 发出去, 收到电视的再 [merge]; 电视收到手机的 [merge] 以后 [read] 回给它.
 *
 * @param nameOf 作品名 (本地库里的), 没有为 null
 * @param profileId 这个进程的用户档
 * @param onlyProfile 这台设备上只有这一个用户: 订阅都算这个用户的 (没记过谁订的也是); 有几个用户时只同步记着是这个用户订的
 */
class SubscriptionSync internal constructor(
    private val store: SubscriptionRecordStore,
    private val commands: SubscriptionCommands,
    private val followSeries: SubscriptionFollowSeries,
    private val nameOf: suspend (subjectId: Int) -> String?,
    private val profileId: () -> Int = { UserProfiles.currentId },
    private val onlyProfile: () -> Boolean = { UserProfiles.registry.state.value.profiles.size <= 1 },
) {
    private val lock = Mutex()

    private fun mine(): (Int?) -> Boolean {
        val only = onlyProfile()
        val current = profileId()
        return { subscribedBy -> only || subscribedBy == current }
    }

    /** 在这台设备上订阅 (含别处订上、同步过来的) 会不会自动下载 */
    val downloadsHere: Flow<Boolean> get() = store.flow.map { it.device.downloadsHere() }.distinctUntilChanged()

    /** 这台设备还没选过同步哪几项时, 同步不同步订阅: 会自动下载的不同步 (别处订的在这里会再下一份); 已经在同步的, 之后打开自动下载也不会悄悄停 */
    suspend fun onByDefault(): Boolean = store.state().let { it.profile.synced || !it.device.downloadsHere() }

    private fun SubscriptionStoreState.downloadsHere(): Boolean =
        settings.applied().defaults.let { DownloadMode.AUTO in setOf(it.airing, it.finished) }

    /** 要同步的 (订了哪几部、本机记的看过) 变了, 不管是在这台上改的还是合进来的; 开始收集时不发 */
    val changes: Flow<Unit>
        get() = store.flow.map { it.device.syncedSubscriptions(mine()) to it.profile.syncedWatchedHere() }.distinctUntilChanged().drop(1).map { }

    /** 这台上这个用户此刻的 (全部); 订阅记录一时读不出来为 null (不同步, 不当成一部都没有) */
    suspend fun read(): SyncedSubscriptions? {
        val state = store.state()
        if (store.readFailed) return null
        val subjects = state.device.syncedSubscriptions(mine()).map { if (it.subscribed) it.copy(name = nameOf(it.subjectId).orEmpty()) else it }
        return SyncedSubscriptions(first = !state.profile.synced, subjects = subjects, watchedHere = state.profile.syncedWatchedHere())
    }

    /**
     * 合进对方的 [theirs] (见 [mergeOf]、[withSyncedWatchedHere]), 记下同步过了. 订上的照这台的默认设置排进队里在后台办, 不等办完;
     * 取消的同在这台上取消 (没下完的停下删掉, 下好的留着). 返回这台合之前是不是第一次同步 (回给对方的 [SyncedSubscriptions.first]); 写不进为 null.
     */
    suspend fun merge(theirs: SyncedSubscriptions): Boolean? = lock.withLock {
        val before = store.state()
        if (store.readFailed) return@withLock null
        val first = !before.profile.synced
        val change = before.device.mergeOf(theirs.subjects, first || theirs.first, mine())
        val subscribed = commands.subscribeSynced(change.subscribe)
        val cancelled = change.unsubscribe.filter { (id, at) -> commands.unsubscribe(id, SubscriptionOrigin.UserElsewhere, at) }.keys
        val cancelledAll = cancelled.size == change.unsubscribe.size
        val names = theirs.subjects.associate { it.subjectId to it.name }
        followSeries.changedElsewhere(if (subscribed) change.subscribe.keys.associateWith { names[it].orEmpty() } else emptyMap(), cancelled)
        val written = store.write(SubscriptionOrigin.UserElsewhere) { state, _ ->
            val profile = state.profile.withSyncedWatchedHere(theirs.watchedHere)
            state.copy(profile = if (subscribed && cancelledAll) profile.copy(synced = true) else profile)
        }
        if (change.subscribe.isNotEmpty() || cancelled.isNotEmpty()) {
            logger.info { "Subscriptions: synced from another device: subscribing ${change.subscribe.keys}, unsubscribed $cancelled${if (first || theirs.first) " (first sync)" else ""}" }
        }
        first.takeIf { subscribed && written.written }
    }

    /**
     * 导入设置备份里的 [theirs]: 这台还没订的都当成此刻在这台上订的, 照这台的默认设置排队; 备份里没有的不动, 不算跟别的设备同步过.
     * 写不进为 false.
     */
    suspend fun addAll(theirs: SyncedSubscriptions): Boolean = lock.withLock {
        val now = currentTimeMillis()
        val change = store.state().device.mergeOf(theirs.subjects, first = true, mine())
        if (store.readFailed || !commands.subscribeSynced(change.subscribe.mapValues { now })) return@withLock false
        val names = theirs.subjects.associate { it.subjectId to it.name }
        followSeries.changedElsewhere(change.subscribe.mapValues { (id, _) -> names[id].orEmpty() }, emptySet())
        logger.info { "Subscriptions: added ${change.subscribe.keys} from a settings backup" }
        store.write(SubscriptionOrigin.UserElsewhere) { state, _ ->
            state.copy(profile = state.profile.withSyncedWatchedHere(theirs.watchedHere))
        }.written
    }

    /**
     * 这个用户档换了 Bangumi 账号: 上一个账号的订阅与本机记的看过拿掉 (调用方已经照 [read] 的另存了, 登录回去时 [merge] 回来), 之后算没同步过。
     * 开着自动下载的留着: 取消会把没下完的删掉。排着队的先去掉, 正在办的那一部就不会再订上 (见 [SubscriptionImports])。
     */
    internal suspend fun leave() = lock.withLock {
        val mine = mine()
        store.write(SubscriptionOrigin.UserElsewhere) { state, _ -> state.withDevice { it.copy(imports = it.imports.filterNot { queued -> mine(queued.profileId) }) } }
        val leaving = store.state().device.subjects.filterValues { mine(it.subscribedBy) && !it.download.on }.keys
        for (subjectId in leaving) commands.unsubscribe(subjectId, SubscriptionOrigin.UserElsewhere)
        followSeries.changedElsewhere(emptyMap(), leaving)
        store.write(SubscriptionOrigin.UserElsewhere) { state, _ ->
            state.copy(
                device = state.device.copy(ended = state.device.ended.filterValues { !mine(it.subscribedBy) }),
                profile = state.profile.copy(watchedHere = emptyMap(), watchedHereAt = emptyMap(), synced = false),
            )
        }
        logger.info { "Subscriptions: the account changed, set aside $leaving" }
    }

    private companion object {
        val logger = logger<SubscriptionSync>()
    }
}
