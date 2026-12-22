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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * 全局挡: 这会儿哪些查询不发.
 * - 没网 ([networkAvailable]): 全停;
 * - 网盘登录过期 ([driveLoginExpired], 查询报出来的): 查这个网盘的都挡着; 网盘账号一有变动 ([driveAccountsChanged]) 就放开再试;
 * - 内存低 ([lowMemory]): 全停 (用户按的也停: 低内存的设备同时查很多源会被系统杀掉);
 * - 播放页在眼前 ([playingOnScreen]): 停 [Urgency.Bulk], 别的照常.
 * 挡一放开、或等着的查询档提高了, 当场接着查 ([awaitRelease]). 内存低没有通知, 等着时每 [RECHECK] 看一次.
 * 源自己不让后台查询 (`no-background-query`) 不会自己放开, 不在这里挡, 查询中心当场给 [QueryState.NotAllowed].
 * 控制台可以模拟没网、播放中、内存低 ([simulate]), 上机测挡与放开.
 */
class QueryHolds internal constructor(
    private val networkAvailable: StateFlow<Boolean>,
    private val playingOnScreen: StateFlow<Boolean>,
    private val lowMemory: () -> Boolean,
    driveAccountsChanged: Flow<Unit>,
    scope: CoroutineScope,
) {
    /** 控制台模拟的挡 */
    enum class Simulated { Offline, Playing, LowMemory }

    private val expiredDrives = MutableStateFlow<Set<String>>(emptySet())
    private val simulated = MutableStateFlow<Set<Simulated>>(emptySet())

    /** 登录过期的网盘 */
    val drivesNeedingLogin: StateFlow<Set<String>> = expiredDrives.asStateFlow()

    /** 控制台模拟着的挡 */
    val simulating: StateFlow<Set<Simulated>> = simulated.asStateFlow()

    /** 控制台: 此刻实际的输入 (不算模拟的) */
    data class Inputs(val networkAvailable: Boolean, val playingOnScreen: Boolean, val lowMemory: Boolean)

    fun inputs(): Inputs = Inputs(networkAvailable.value, playingOnScreen.value, lowMemory())

    init {
        scope.launch { driveAccountsChanged.collect { expiredDrives.value = emptySet() } }
    }

    /** 整机没网 (控制台模拟的也算): 下载监督这段不计没进度、不判问题 (E11) */
    internal val offline: Flow<Boolean> =
        combine(networkAvailable, simulated) { available, simulated -> !available || Simulated.Offline in simulated }.distinctUntilChanged()

    /** 播放页在眼前 (控制台模拟的也算): 订阅这会儿不建要起网页内核的下载 */
    internal val playing: Boolean get() = playingOnScreen.value || Simulated.Playing in simulated.value

    /** 挡可能变了 (网络、播放、登录、模拟); 订阅协调器照它重算, 给界面的「暂停查找」跟着变 */
    internal val changes: Flow<Unit> = combine(networkAvailable, playingOnScreen, expiredDrives, simulated) { _, _, _, _ -> }.drop(1)

    /**
     * [urgency] 的查询 (网盘的源给 [driveId]) 这会儿被什么挡着; 不挡为 null.
     */
    internal fun holdOf(urgency: Urgency, driveId: String?): QueryHold? {
        val simulated = simulated.value
        return when {
            !networkAvailable.value || Simulated.Offline in simulated -> QueryHold.Offline
            driveId != null && driveId in expiredDrives.value -> QueryHold.DriveLogin(driveId)
            Simulated.LowMemory in simulated || lowMemory() -> QueryHold.LowMemory
            urgency == Urgency.Bulk && (playingOnScreen.value || Simulated.Playing in simulated) -> QueryHold.Playing
            else -> null
        }
    }

    /** 等到不挡为止 (查询的档 [urgency] 提高了也重新看); 挡着时把原因交给 [onHeld] (挡的原因变了再交一次) */
    internal suspend fun awaitRelease(urgency: StateFlow<Urgency>, driveId: String?, onHeld: (QueryHold) -> Unit) {
        var last: QueryHold? = null
        while (true) {
            val current = urgency.value
            val hold = holdOf(current, driveId) ?: return
            if (hold != last) onHeld(hold)
            last = hold
            withTimeoutOrNull(RECHECK) { merge(changes, urgency.filter { it != current }.map { }).first() }
        }
    }

    /** 查询报网盘 [driveId] 要登录 */
    internal fun driveLoginExpired(driveId: String) = expiredDrives.update { it + driveId }

    /** 控制台: 模拟 [kind] 挡着 ([on] = true) 或放开 */
    fun simulate(kind: Simulated, on: Boolean) = simulated.update { if (on) it + kind else it - kind }

    companion object {
        /** 等着放开时, 没有通知的挡 (内存低) 隔多久看一次 */
        val RECHECK: Duration = 30.seconds
    }
}
