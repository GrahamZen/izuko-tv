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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import me.him188.ani.app.domain.subscription.rules.SubscribeRead
import me.him188.ani.app.domain.subscription.rules.subscribed
import me.him188.ani.app.domain.subscription.rules.withDevice
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.concurrent.Volatile

/**
 * O1 订阅 (导入收藏、批量订阅都是) 排着队的一部: 作品 [subjectId], 谁要的 [origin], 排进来的时刻 [atMillis] (订上的时刻照它), 当时的用户档 [profileId],
 * 当时两类作品的下载默认设置 [defaults] 与「下载已看剧集」[downloadWatched] (办的时候照这些, 不照办那一刻的设置; 切到基础订阅时排着的都改成不下载,
 * 见 [SubscriptionCommands.setAdvanced]);
 * [actedAtMillis] 按下订阅的那一刻 (见 [Subscription.actedAt]), 与 [atMillis] 一样时为 null.
 */
@Serializable
data class PendingImport(
    val subjectId: Int,
    val origin: SubscriptionOrigin,
    val atMillis: Long,
    val profileId: Int,
    val defaults: SubscribeDefaults,
    val downloadWatched: Boolean,
    val actedAtMillis: Long? = null,
) {
    /** 同 [Subscription.actedAt] */
    val actedAt: Long get() = actedAtMillis ?: atMillis

    /** 与 [other] 是同一次排进来的 (设置可以不同) */
    internal fun sameRequestAs(other: PendingImport): Boolean = copy(defaults = other.defaults, downloadWatched = other.downloadWatched) == other
}

/**
 * O1 订阅的排队 (规则 14、T2): 要订的那一批先一次写进记录 ([SubscriptionStoreState.imports]), 再在后台一部一部办 —— 先取到这一部的分集
 * (本地没有的当场补取), 照取到的判完结还是连载, 照排队时的默认设置定下载与已播出那一批, 写这一部的订阅, 同一次写把它从队里去掉. 办完一部存一部;
 * 调用的那一头被取消、离开, 照样在后台办完; 进程没了, 下次起来 ([start]) 接着办剩下的. 读不出分集的照 R5a 先订上 (已播出那一批待补), 不在队里卡着.
 * 读分集的时候队里的那一条可能改了 (切到基础订阅) 或去掉了 (换账号, 见 [SubscriptionSync.leave]): 写进订阅的那一次照队里此刻的办, 不在队里了就不订.
 * 已播出那一批照排队的那个用户档的进度定: 办的时候这个进程是别的档 ([profileId] 不是排队时的), 照样定下完结还是连载, 已播出那一批照 R5a 留给排队的那个档补 (E14).
 */
internal class SubscriptionImports(
    private val store: SubscriptionRecordStore,
    private val airing: SubscriptionAiring,
    private val airedFacts: suspend (subjectId: Int) -> AiredFacts?,
    private val profileId: () -> Int,
) {
    private val lock = Mutex()

    @Volatile
    private var scope: CoroutineScope? = null

    /** 应用起来时调一次: 之后排进来的在 [scope] 里办 (调用的那一头被取消也不停), 先把上一次没办完的接着办 */
    fun start(scope: CoroutineScope) {
        this.scope = scope
        scope.launch { drain() }
    }

    /**
     * 把 [subjectIds] 里还没订阅着、还没排着的排进队 (一次写, 记下此刻、用户档 [profileId] 与此刻的默认设置), 交给后台办.
     * 按下订阅的那一刻 ([Subscription.actedAt]) 是此刻, 从别的设备同步来的照那边的 [actedAtOf]; 总比上一次取消的时刻晚 (同取消那一头, 见 `rules/RecordDecisions.kt` 的 without).
     * 返回写进了没有 (写不进的不算排上, 一部都不订).
     */
    suspend fun enqueue(
        subjectIds: Collection<Int>,
        origin: SubscriptionOrigin,
        profileId: Int,
        actedAtOf: (subjectId: Int) -> Long? = { null },
    ): Boolean {
        val written = store.write(origin) { state, now ->
            state.withDevice { device ->
                val queued = device.imports.mapTo(HashSet()) { it.subjectId }
                val added = subjectIds.distinct().filter { it !in state.subjects && it !in queued }.map {
                    val acted = actedAtOf(it) ?: now
                    val actedAt = device.ended[it]?.let { ended -> maxOf(acted, ended.atMillis + 1) } ?: acted
                    PendingImport(
                        it, origin, now, profileId, device.settings.applied().defaults, device.settings.downloadWatched,
                        actedAtMillis = actedAt.takeIf { at -> at != now },
                    )
                }
                if (added.isEmpty()) device else device.copy(imports = device.imports + added)
            }
        }
        val running = scope
        if (running != null) running.launch { drain() } else drain()
        return written.written
    }

    /**
     * 照队里的先后一部一部办, 办到队空; 写不进的那一部留着, 下次再办. 在这台电视上点的 (订阅弹窗, [SubscriptionOrigin.User]) 先于还没办的导入
     * (前台订的马上出现在订阅里, 不等整批导入); 同一类里照排队的先后
     */
    suspend fun drain() = lock.withLock {
        while (true) {
            val queue = store.state().device.imports
            val entry = queue.firstOrNull { it.origin == SubscriptionOrigin.User } ?: queue.firstOrNull() ?: return@withLock
            if (!handle(entry)) return@withLock
        }
    }

    private suspend fun handle(entry: PendingImport): Boolean {
        val id = entry.subjectId
        val read = if (id in store.state().subjects) null else {
            // 先取到分集 (本地没有的当场补取), 再照取到的判完结还是连载
            val aired = airedOf(id)
            val finished = id in airing.finishedAmong(listOf(id))
            val auto = entry.defaults.of(finished) == DownloadMode.AUTO
            // 读到的进度是此刻这个档的: 不是排队的那个档时不拿它定 (留给那个档补)
            val ownProgress = profileId() == entry.profileId
            SubscribeRead(finished = finished, aired = if (auto && ownProgress) aired?.toWant(entry.downloadWatched) else null)
        }
        val written = store.write(entry.origin) { state, _ ->
            val queued = state.device.imports.firstOrNull { it.sameRequestAs(entry) } ?: return@write state
            val rest = state.withDevice { it.copy(imports = it.imports - queued) }
            if (read == null) rest
            else rest.subscribed(listOf(id), mapOf(id to read), queued.origin, queued.atMillis, queued.profileId, queued.defaults, queued.downloadWatched, queued.actedAtMillis)
        }
        if (written.written && read != null && id in written.after.subjects) {
            logger.info { "Subscriptions: subscribed $id (${entry.origin}, ${if (read.finished) "finished" else "airing"})" }
        }
        return written.written
    }

    /** 已播出的正片与本机已有的; 读不出、出错为 null (已播出那一批待补) */
    private suspend fun airedOf(subjectId: Int): AiredFacts? = try {
        airedFacts(subjectId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.info { "Subscriptions: reading aired episodes of $subjectId failed, the aired ones are read later: $e" }
        null
    }

    private companion object {
        val logger = logger<SubscriptionImports>()
    }
}
