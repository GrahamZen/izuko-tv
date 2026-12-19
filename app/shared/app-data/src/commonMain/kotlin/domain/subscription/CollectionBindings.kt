/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.subscription.rules.withDevice
import me.him188.ani.app.domain.subscription.rules.without
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.time.Duration.Companion.minutes

/**
 * 收藏联动 (产品设计基本规则 2、12): 当前用户档的收藏改成两张清单 ([SubscriptionBindings], 整机一份) 里的状态时, 不替他订阅、不替他取消:
 * 这台设备的界面上改的 ([askHere]) 不进通知, 交回界面当场问 (订阅弹窗 / 取消订阅的确认); 别处改的 (手机控制台、系统主屏、别的设备与网页)
 * 记进这个档的收藏通知 (N7, [CollectionAsk]), 订不订由他在通知里定 —— 订阅那一侧开导入收藏 ([SubscriptionOnboarding.importCollections]),
 * 取消那一侧 [unsubscribeAsked], 没勾的、忽略的 [dismissAsked]:
 *
 * - 本应用里改的 ([collectionChanged], 改收藏的用例里一行钩子 [withInAppCollectionChange]): 改成了当场记; 后台盯收藏的那边看到同一改动不再记.
 * - 同步进来的 ([applyBindings]): 只办新的改动 ([SeenCollections.changes]: 比上次看到的改得晚、状态又不一样); 第一次 (头一回、换了账号) 只记下看到的.
 * - 「订阅」关着时只记下看到的. 照此刻的订阅不用问的不记 (改成订阅那一侧的状态而已经订着、改成取消那一侧的而没订着).
 *   一部作品又改了收藏 (不论改成什么、在哪改的), 先前记的那一条作废, 照新的状态再定.
 * - 上次看到的收藏与收藏通知都记在这个档自己的数据里 ([SubscriptionProfileState]); 一个操作一次写 ([SubscriptionRecordStore.write]), 在锁里照当时的订阅定.
 *   本应用里改的记成 [SubscriptionOrigin.User], 同步进来的记成 [SubscriptionOrigin.UserElsewhere].
 * 两张清单与收藏通知的读法见 [SubscriptionReads.bindingsFlow] / [SubscriptionReads.collectionAsksFlow].
 *
 * @param recentCollections 当前用户档最近改过的收藏 (新的在前, 带名字), 联动按它处理
 * @param collectionsFetched 这一次登录里从服务端取过收藏 (取过而库里是空的, 就是真没有收藏)
 * @param subjectName 本地收藏里记着的一部的名字 (没有为 null): 本应用里改的那一刻记进收藏通知
 */
class CollectionBindings internal constructor(
    private val store: SubscriptionRecordStore,
    private val commands: SubscriptionCommands,
    private val reads: SubscriptionReads,
    private val recentCollections: () -> Flow<List<CollectionStatus>>,
    private val collectionsFetched: () -> Flow<Boolean> = { flowOf(false) },
    private val subjectName: suspend (subjectId: Int) -> String? = { null },
) {
    /** 本应用里正在改收藏的作品 → 在改的几次 (先改本地再发请求, 见 [changingHere]) */
    private val changing = MutableStateFlow<Map<Int, Int>>(emptyMap())

    /** 这台设备的界面上正在改收藏、联动交回界面当场问的作品 → 收联动算出的那一条的地方 (见 [askHere]) */
    private val here = MutableStateFlow<Map<Int, CompletableDeferred<CollectionAsk?>>>(emptyMap())

    /**
     * 这台设备的界面上改 [subjectId] 的收藏 ([change], 改收藏的用例; 产品设计规则 12): 联动照旧算该问什么, 但不记进收藏通知, 交回来由界面当场问
     * (订阅弹窗 / 取消订阅的确认; 按返回就当没发生). 返回 [change] 的结果与该问的那一条; 不用问 (没改状态、没勾、照此刻的订阅不用问、订阅关着、
     * 改收藏出错) 为 null. 改的这一会儿别处同步进来同一部的改动照常办 (几乎碰不上, 不另处理).
     */
    suspend fun <T> askHere(subjectId: Int, change: suspend () -> T): Pair<T, CollectionAsk?> {
        val claim = CompletableDeferred<CollectionAsk?>()
        here.update { it + (subjectId to claim) }
        try {
            val result = change()
            return result to (if (claim.isCompleted) claim.getCompleted() else null)
        } finally {
            here.update { if (it[subjectId] === claim) it - subjectId else it }
        }
    }

    /** 「订阅」总开关开着 */
    private suspend fun enabled(): Boolean = reads.settings().enabled

    /** 开始盯着收藏 (服务起来时调一次) */
    internal fun start(scope: CoroutineScope) {
        watchBindings(scope)
    }

    // ---- 两张清单

    /** 设置里勾上 / 去掉一个收藏状态: [subscribe] = 「设成这些状态时提示订阅」那一张, 否则是取消订阅那一张; 勾上的记下此刻 (只对之后改的生效). */
    suspend fun setBinding(type: UnifiedCollectionType, subscribe: Boolean, checked: Boolean) {
        store.write(SubscriptionOrigin.User) { state, now ->
            state.withDevice { it.copy(bindings = it.bindings.withChecked(type, subscribe, checked, now)) }
        }
    }

    // ---- 收藏通知

    /**
     * 通知里把取消那一侧的这几部 ([subjectIds]; 不在取消那一侧、已经不用问的不动) 取消订阅: 不确认, 保留下载 (通知里写明了), 一次写完,
     * 从通知里拿掉. 返回记下了没有 (写不进时那几部照旧订着、照旧在通知里).
     */
    suspend fun unsubscribeAsked(subjectIds: Collection<Int>): Boolean {
        var leaving: Set<Int> = emptySet()
        val written = store.write(SubscriptionOrigin.User) { state, now ->
            leaving = state.profile.asks.filter { (id, ask) ->
                id in subjectIds && ask.action == SubscriptionBindingAction.UNSUBSCRIBE && ask.stillAsked(state.subjects[id])
            }.keys
            val next = leaving.fold(state) { acc, id -> acc.without(id, now) }
            next.copy(profile = next.profile.copy(asks = next.profile.asks - leaving))
        }
        // 照写后的样子: 写进了、真不订了的才算
        val done = leaving.filterTo(HashSet()) { it in written.before.subjects && it !in written.after.subjects }
        for (subjectId in done) {
            val before = written.before.subjects.getValue(subjectId)
            commands.withdrawSubscription(subjectId, before.subscribedAtMillis)
        }
        logger.info { "Subscriptions: unsubscribed $done of the asked $leaving" }
        return done.size == leaving.size
    }

    /** 通知里不处理这几部 ([subjectIds], 两侧都算; 弹窗里没勾的、按了「忽略」的): 从这个档的收藏通知里拿掉, 订阅不动. 返回记下了没有 */
    suspend fun dismissAsked(subjectIds: Collection<Int>): Boolean {
        val dropping = subjectIds.toSet()
        val written = store.write(SubscriptionOrigin.User) { state, _ ->
            if (state.profile.asks.keys.none { it in dropping }) state
            else state.copy(profile = state.profile.copy(asks = state.profile.asks - dropping))
        }
        if (written.written) logger.info { "Subscriptions: collection asks of $dropping dismissed" }
        return written.written
    }

    // ---- 同步进来的

    /**
     * 同步进来的收藏 [statuses] (最近改过的) 照收藏联动 ([SubscriptionBindings.actionFor]) 记进收藏通知, 再记下看到的状态 (见类的说明); 收藏通知里
     * 还没有名字的照 [statuses] 补上. 本应用里改的已经由 [collectionChanged] 记成看到了, 这里不再记. 改动照开始看这个账号的收藏的时刻
     * ([SeenCollections.sinceMillis]) 认: 那以前改的不论分几批进来都只记下, 第一批是空的、分页进来都一样. 本地库先给出的空列表 (换账号清了库、
     * 还没同步进来) 不算开始看; 这一次登录里从服务端取过收藏 ([fetched]) 而库里还是空的, 就是真没有收藏: 从这一刻开始看.
     */
    internal suspend fun applyBindings(synced: List<CollectionStatus>, fetched: Boolean = false) {
        val before = store.state()
        if (before.profile.seen.sinceMillis == null && synced.isEmpty() && !fetched) return
        // 本应用里正在改的那几部先不看: 库里那一刻是先改的本地, 改不成会改回
        val skipped = changing.value.keys
        val statuses = if (skipped.isEmpty()) synced else synced.filter { it.subjectId !in skipped }
        val enabled = enabled()
        val names = statuses.filter { it.name.isNotEmpty() }.associate { it.subjectId to it.name }
        store.write(SubscriptionOrigin.UserElsewhere) { state, now ->
            val seen = state.profile.seen
            val changed = statuses.filter { seen.changes(it) }
            val asked = if (!enabled) emptyMap() else changed.mapNotNull { status -> state.askFor(status, seen, now)?.let { status.subjectId to it } }.toMap()
            for ((subjectId, ask) in asked) logger.info { "Subscriptions: synced collection of subject $subjectId changed to ${ask.type}: asking ${ask.action}" }
            val kept = (state.profile.asks - changed.mapTo(HashSet()) { it.subjectId }).mapValues { (subjectId, ask) ->
                if (ask.name.isEmpty()) names[subjectId]?.let { ask.copy(name = it) } ?: ask else ask
            }
            state.copy(profile = state.profile.copy(seen = seen.withSeen(statuses, now), asks = kept + asked))
        }
    }

    /**
     * 当前用户档换了 Bangumi 账号 (本地档登录、换账号、退出登录): 它看到的收藏状态与收藏通知作废, 回到没同步过的样子 ——
     * 新账号的第一次同步只记下看到的状态, 不当成新的改动.
     */
    suspend fun accountChanged() {
        store.write(SubscriptionOrigin.User) { state, now -> state.copy(profile = state.profile.copy(seen = SeenCollections(sinceMillis = now), asks = emptyMap())) }
        logger.info { "Subscriptions: the profile changed its Bangumi account, synced collections start over" }
    }

    /**
     * 本应用里改了 [subjectId] 的收藏、又不是用户改收藏的 (在这台电视上开始重温、本地档放回留下的收藏): 先记成看到的状态 (在改库之前调),
     * 后台盯收藏的那边不当成新的改动; 不进收藏通知, 先前记的那一条作废. 两张清单都空时不记 (那时不盯收藏).
     */
    suspend fun noteInAppCollection(subjectId: Int, type: UnifiedCollectionType) {
        store.write(SubscriptionOrigin.User) { state, now ->
            if (state.device.bindings.isEmpty) return@write state
            state.copy(profile = state.profile.copy(seen = state.profile.seen.withNoted(subjectId, type, now), asks = state.profile.asks - subjectId))
        }
    }

    /**
     * 调试用 (控制台 `api/debug/subscribe/synced`): 当成这几条收藏改动 ([statuses]) 是从别的设备或网页同步进来的, 照 [applyBindings] 办.
     * 没给名字的照本地收藏补上 (同真同步进来的一样带名字).
     */
    suspend fun debugSynced(statuses: List<CollectionStatus>) =
        applyBindings(statuses.map { status -> if (status.name.isNotBlank()) status else status.copy(name = subjectName(status.subjectId).orEmpty()) })

    /** 联动开着时盯着最近改过的收藏, 按联动处理. 都没勾时不盯. 出了错记一行、过一会儿重新盯: 停了这个进程里联动就再也不办. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun watchBindings(scope: CoroutineScope) {
        scope.launch {
            while (true) {
                try {
                    reads.bindingsFlow.map { it.isEmpty }.distinctUntilChanged()
                        .flatMapLatest { empty -> if (empty) emptyFlow() else recentCollections().combine(collectionsFetched()) { statuses, fetched -> statuses to fetched } }
                        .collect { (statuses, fetched) -> applyBindings(statuses, fetched) }
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.warn(e) { "Subscriptions: watching collections for bindings failed, retrying" }
                }
                delay(BINDINGS_RETRY)
            }
        }
    }

    // ---- 本应用里改的

    /**
     * 本应用里改 [subjectId] 的收藏 ([block]: 先改本地再发请求, 请求失败本地改回) 的这一会儿, 后台盯收藏的那边不看这一部: 库里先出现的是临时的状态,
     * 改不成时改回的那一行带的是改之前的时刻 (跟库里重发的旧行分不开). 改成了由 [collectionChanged] 照本机的记.
     */
    internal suspend fun <T> changingHere(subjectId: Int, block: suspend () -> T): T {
        changing.update { it + (subjectId to (it[subjectId] ?: 0) + 1) }
        try {
            return block()
        } finally {
            changing.update { it[subjectId]?.let { n -> if (n <= 1) it - subjectId else it + (subjectId to n - 1) } ?: it }
        }
    }

    /**
     * 本应用里把 [subjectId] 的收藏改成了 [type] (改成了以后调, 见 [withInAppCollectionChange]): 记下看到的状态 (后台盯收藏的那边不再当成新的改动),
     * 照收藏联动记进收藏通知 (名字照本地收藏里记着的), 先前记的那一条作废. 跟上次看到的一样 (没改状态) 时不动; 「订阅」关着时只记下看到的;
     * 两张清单都空时不记 (那时不盯收藏).
     */
    suspend fun collectionChanged(subjectId: Int, type: UnifiedCollectionType) {
        val enabled = enabled()
        val name = if (enabled) subjectName(subjectId).orEmpty() else ""
        // 这台设备的界面上改的 (见 [askHere]): 不记进收藏通知, 交回界面
        val claim = here.value[subjectId]
        var asked: CollectionAsk? = null
        store.write(SubscriptionOrigin.User) { state, now ->
            asked = null
            val seen = state.profile.seen
            if (state.device.bindings.isEmpty || seen.at[subjectId]?.type == type) return@write state
            val ask = if (enabled) state.askFor(CollectionStatus(subjectId, type, now, name), seen, now, inApp = true) else null
            asked = ask
            if (ask != null) logger.info { "Subscriptions: collection of subject $subjectId changed here to $type: asking ${ask.action}" + if (claim != null) " on the spot" else "" }
            val asks = (state.profile.asks - subjectId).let { if (ask == null || claim != null) it else it + (subjectId to ask) }
            state.copy(profile = state.profile.copy(seen = seen.withNoted(subjectId, type, now), asks = asks))
        }
        claim?.complete(asked)
    }

    private companion object {
        val logger = logger<CollectionBindings>()

        /** 盯收藏出错后隔多久重新盯 */
        val BINDINGS_RETRY = 1.minutes
    }
}

/**
 * [status] 照收藏联动 (上次看到的是 [seen]; [inApp] 见 [SubscriptionBindings.actionFor]) 该记进收藏通知的那一条 (记下的时刻 [now]);
 * 不用问的为 null: 这个状态没勾、勾上之前改的、不是新的改动, 或照此刻的订阅已经是那个样子 (改成订阅那一侧的而已经订着、改成取消那一侧的而没订着).
 */
private fun SubscriptionsState.askFor(status: CollectionStatus, seen: SeenCollections, now: Long, inApp: Boolean = false): CollectionAsk? {
    val action = device.bindings.actionFor(seen, status, inApp) ?: return null
    val subscribed = subjects[status.subjectId]
    return when (action) {
        SubscriptionBindingAction.SUBSCRIBE -> if (subscribed != null) null else CollectionAsk(status.type, action, now, status.name)
        SubscriptionBindingAction.UNSUBSCRIBE -> subscribed?.let { CollectionAsk(status.type, action, now, status.name, it.subscribedAtMillis) }
    }
}
