/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import me.him188.ani.app.data.persistent.JsonUserDataFile
import me.him188.ani.app.domain.devicemigration.DataFileRule
import me.him188.ani.app.domain.devicemigration.DeviceMigrationFileRules
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.hours

/**
 * 各站每小时的额度, 按查询算: 一个站 (见 siteOf) 一小时至多真发 [PER_HOUR] 次查询, 最后 [RESERVE] 次留给 [Urgency.Event] /
 * [Urgency.Interactive]. 只记真发的 ([recordSent]): 照存着的答的、冷却里没发的不算; 翻页这类 HTTP 级的请求算在一次查询里.
 * 播放的查询会话真发时也记 (CoolingFetch), 额度只挡查询中心里的查询, 不挡播放. 用账号查的源 (自己的网盘) 与本地缓存不记.
 *
 * 账存在 [FILE_NAME]: 进程在后台被杀、重启后照旧算, 不会多发.
 */
class SiteBudget internal constructor(
    private val store: Store,
    private val clock: () -> Long = { currentTimeMillis() },
) {
    internal interface Store {
        suspend fun read(): SiteBudgetState?
        suspend fun write(state: SiteBudgetState): Boolean
    }

    private val lock = Mutex()

    @Volatile
    private var loaded = false

    /** 各站最近一小时真发的时刻 (可能含刚过一小时、还没清掉的) */
    private val mutableSent = MutableStateFlow<Map<String, List<Long>>>(emptyMap())

    /** [site] 真发了一次查询 */
    suspend fun recordSent(site: String) {
        load()
        val now = clock()
        lock.withLock {
            val recent = mutableSent.value.mapValues { (_, times) -> times.filter { it > now - HOUR } }.filterValues { it.isNotEmpty() }
            val next = recent + (site to (recent[site].orEmpty() + now))
            mutableSent.value = next
            store.write(SiteBudgetState(next))
        }
    }

    /** [urgency] 的查询这会儿不能对 [site] 真发时, 能发的时刻; 能发为 null */
    suspend fun blockedUntil(site: String, urgency: Urgency): Long? {
        load()
        val now = clock()
        val limit = when (urgency) {
            Urgency.Interactive, Urgency.Event -> PER_HOUR
            Urgency.Periodic, Urgency.Bulk -> PER_HOUR - RESERVE
        }
        val times = mutableSent.value[site].orEmpty().filter { it > now - HOUR }.sorted()
        if (times.size < limit) return null
        // 再过多久, 最近一小时里就只剩 limit - 1 次
        return times[times.size - limit] + HOUR
    }

    /** 各站最近一小时真发了几次 (没发过的不列) */
    suspend fun usage(): Map<String, Int> {
        load()
        val now = clock()
        return mutableSent.value.mapValues { (_, times) -> times.count { it > now - HOUR } }.filterValues { it > 0 }
    }

    /** [site] 最近一小时真发了几次 */
    suspend fun usedOf(site: String): Int = usage()[site] ?: 0

    /**
     * 清掉记的次数, 只给调试用 (控制台 `api/debug/queries/budget/reset`: 走查一条接一条重订同几部, 一小时就会把额度用完): [site] 给了只清这一个站,
     * 不给全清. 冷却不在这里. 清了以后照常记数. 返回清了几个站 (这一小时真发过的).
     */
    suspend fun clear(site: String? = null): Int {
        load()
        val now = clock()
        return lock.withLock {
            val recent = mutableSent.value.mapValues { (_, times) -> times.filter { it > now - HOUR } }.filterValues { it.isNotEmpty() }
            val cleared = if (site == null) recent.keys else recent.keys.filter { it == site }.toSet()
            val next = recent - cleared
            mutableSent.value = next
            store.write(SiteBudgetState(next))
            cleared.size
        }
    }

    private suspend fun load() {
        if (loaded) return
        lock.withLock {
            if (loaded) return
            mutableSent.value = store.read()?.sent.orEmpty()
            loaded = true
        }
    }

    companion object {
        /** 每站每小时至多真发几次查询 */
        const val PER_HOUR = 30

        /** 其中留给 [Urgency.Event] / [Urgency.Interactive] 的 */
        const val RESERVE = 2

        const val FILE_NAME = "site_budget.json"

        /** 换电视时这个文件不搬: 额度跟着这台的网络 */
        val deviceMigrationRules: DeviceMigrationFileRules = DeviceMigrationFileRules(listOf(DataFileRule.Excluded(FILE_NAME)))

        private val HOUR = 1.hours.inWholeMilliseconds

        internal fun inFile(file: SystemPath): SiteBudget = SiteBudget(FileSiteBudgetStore(file))
    }
}

@Serializable
internal data class SiteBudgetState(val sent: Map<String, List<Long>> = emptyMap())

private class FileSiteBudgetStore(file: SystemPath) : SiteBudget.Store {
    private val json = JsonUserDataFile(file, SiteBudgetState.serializer())
    override suspend fun read(): SiteBudgetState? = json.read()
    override suspend fun write(state: SiteBudgetState): Boolean = json.write(state)
}
