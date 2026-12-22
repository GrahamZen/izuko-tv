/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import me.him188.ani.app.domain.subscription.rules.withDevice
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/**
 * 系列的新作通知 (产品设计「新作通知」, 整机一份): 开、关 (用户的), 后台对系列时记下发现的新作 ([SubscriptionAutomation] 调,
 * 记成 [SubscriptionOrigin.Automatic]). 读见 [SubscriptionReads.newWorksFlow]. 写都经 [SubscriptionRecordStore].
 *
 * @param series 此刻已经读进来的本地系列关系图; 还没有为 null
 */
class SubscriptionNewWorks internal constructor(
    private val store: SubscriptionRecordStore,
    private val series: () -> SeriesLookup?,
) {
    /**
     * 开 [subjectId] (系列主线上的一部) 所在系列的新作通知: 那一刻主线上已有的作品都算见过, 之后新出现的才通知.
     * 系列的名字取主线上首播最早那一部的, 系列关系表还答不了时用 [fallbackName]. 这个系列已经开着的不动; 你关过的 ([NewWorksOff]) 那一条去掉.
     * 返回开上的那一份; 已经开着为 null.
     */
    suspend fun turnOn(subjectId: Int, fallbackName: String, origin: SubscriptionOrigin): NewWorksWatch? {
        val lookup = series()
        val start = lookup?.let { newWorksStart(subjectId, it::nodeOf, it::edgesOf) } ?: NewWorksStart(null, null)
        var added: NewWorksWatch? = null
        store.write(origin) { state, now ->
            state.withDevice { device ->
                val ids = listOf(subjectId) + start.known.orEmpty()
                if (device.newWorks.seriesOf(ids) != null) return@withDevice device
                val watch = NewWorksWatch(subjectId, start.name ?: fallbackName, now, start.known)
                added = watch
                device.copy(newWorks = device.newWorks + watch, newWorksOff = device.newWorksOff.filterNot { off -> ids.any { it in off } })
            }
        }
        added?.let { logger.info { "Subscriptions: turned on new works of series $subjectId (${it.name}), known ${it.known}" } }
        return added
    }

    /**
     * 导入收藏里勾了「有新作时通知我」(产品设计「新作通知」): [subjects] (作品 → 名字, 系列关系表答不了时当系列名) 各自所在的系列都开新作通知,
     * 同 [turnOn] (那一刻主线上已有的都算见过), 一次写完; 已经开着的、你关过的 ([NewWorksOff]) 不动, 同一个系列只开一份. 返回开上了的那几份.
     */
    suspend fun turnOnFor(subjects: Map<Int, String>, origin: SubscriptionOrigin): List<NewWorksWatch> {
        if (subjects.isEmpty()) return emptyList()
        val lookup = series()
        val starts = subjects.keys.associateWith { id -> lookup?.let { newWorksStart(id, it::nodeOf, it::edgesOf) } ?: NewWorksStart(null, null) }
        var added = emptyList<NewWorksWatch>()
        store.write(origin) { state, now ->
            state.withDevice { device ->
                val watches = device.newWorks.toMutableList()
                val opened = ArrayList<NewWorksWatch>()
                for ((subjectId, fallbackName) in subjects) {
                    val start = starts.getValue(subjectId)
                    val ids = listOf(subjectId) + start.known.orEmpty()
                    if (watches.seriesOf(ids) != null || device.newWorksOff.offSeriesOf(ids) != null) continue
                    val watch = NewWorksWatch(subjectId, start.name ?: fallbackName, now, start.known)
                    watches += watch
                    opened += watch
                }
                added = opened
                if (opened.isEmpty()) device else device.copy(newWorks = watches.toList())
            }
        }
        if (added.isNotEmpty()) logger.info { "Subscriptions: turned on new works of ${added.size} series from import: ${added.map { it.seriesId }}" }
        return added
    }

    /**
     * 关 [seriesId] 那一份新作通知, 记成「你关的」([NewWorksOff]): 开着的那一份 (认系列用的是 [seriesId]) 去掉; 没开着的 ([seriesId] 是系列主线上的一部,
     * 订阅弹窗里没定过、你去掉了勾) 照系列关系表认出系列记下. 不确认 (不丢东西), 订阅着的作品不受影响. 返回记下了没有 (已经是你关的为 false)
     */
    suspend fun turnOff(seriesId: Int, origin: SubscriptionOrigin): Boolean {
        val start = series()?.let { newWorksStart(seriesId, it::nodeOf, it::edgesOf) }
        var changed = false
        store.write(origin) { state, now ->
            state.withDevice { device ->
                val watch = device.newWorks.firstOrNull { it.seriesId == seriesId }
                val ids = listOf(seriesId) + (watch?.known ?: start?.known).orEmpty()
                if (watch == null && device.newWorksOff.offSeriesOf(ids) != null) return@withDevice device
                changed = true
                device.copy(
                    newWorks = device.newWorks.filterNot { it.seriesId == seriesId },
                    newWorksOff = device.newWorksOff.filterNot { off -> ids.any { it in off } } + NewWorksOff(seriesId, watch?.known ?: start?.known, now),
                )
            }
        }
        if (changed) logger.info { "Subscriptions: turned off new works of series $seriesId" }
        return changed
    }

    /**
     * 取消订阅 [subjectId] 以后 (见 [SubscriptionFollowSeries.unsubscribe]): 认得出它的新作通知里, 这个系列已经一部都不订着的去掉, 不记成你关的
     * (以后再订照开). 还订着同系列别的作品的不动. 在写锁里照锁内的订阅判断. 返回去掉的那几份的 [NewWorksWatch.seriesId].
     */
    internal suspend fun dropUnfollowed(subjectId: Int, origin: SubscriptionOrigin): List<Int> {
        var dropped = emptyList<Int>()
        store.write(origin) { state, _ ->
            state.withDevice { device ->
                val gone = device.newWorks.filter { watch -> subjectId in watch && state.subjects.keys.none { it in watch } }
                dropped = gone.map { it.seriesId }
                if (gone.isEmpty()) device else device.copy(newWorks = device.newWorks.filterNot { it in gone })
            }
        }
        if (dropped.isNotEmpty()) logger.info { "Subscriptions: dropped new works of series $dropped, none subscribed after $subjectId" }
        return dropped
    }

    /**
     * 后台对 [seriesId] 那一份新作通知 (见 [SubscriptionAutomation.checkSeries]): 在写锁里照锁内的那一份对 ([check], 见 [checkNewWorks]) ——
     * 这期间关了的不记. 新出现的记进 [NewWorksWatch.found] (此刻已经订阅着的只算见过, 不通知), 见过的主线作品记下.
     * 返回这一次发现、要通知的 (按 [NewWorksCheck.due] 的先后).
     */
    internal suspend fun recordFound(seriesId: Int, check: (NewWorksWatch) -> NewWorksCheck?): List<NewWork> {
        var added: List<NewWork> = emptyList()
        store.write(SubscriptionOrigin.Automatic) { state, now ->
            state.withDevice { device ->
                val index = device.newWorks.indexOfFirst { it.seriesId == seriesId }
                if (index < 0) return@withDevice device
                val watch = device.newWorks[index]
                val result = check(watch) ?: return@withDevice device
                added = result.due.filter { it.id !in device.subjects }.distinctBy { it.id }.map { NewWork(it.id, it.nameCn.ifBlank { it.name }, now) }
                // 再发现的 (调试里忘掉了见过的) 换成这一次的, 不重复
                val again = added.mapTo(HashSet()) { it.subjectId }
                val next = watch.copy(known = result.known, found = watch.found.filterNot { it.subjectId in again } + added)
                if (next == watch) device else device.copy(newWorks = device.newWorks.toMutableList().also { it[index] = next })
            }
        }
        if (added.isNotEmpty()) logger.info { "Subscriptions: found new works ${added.map { it.subjectId }} of series $seriesId" }
        return added
    }

    /**
     * 调试用 (控制台 `api/debug/prep/newworks/forget`): [seriesId] 那一份见过的主线作品里去掉 [subjectIds] (null = 除了认系列的那一部都去掉),
     * 下一次对的时候它们算新作 (测新作通知). 没开着的不动.
     */
    suspend fun debugForget(seriesId: Int, subjectIds: Set<Int>?) {
        store.write(SubscriptionOrigin.User) { state, _ ->
            state.withDevice { device ->
                device.copy(
                    newWorks = device.newWorks.map { watch ->
                        if (watch.seriesId != seriesId) watch
                        else watch.copy(known = if (subjectIds == null) setOf(seriesId) else watch.known.orEmpty() - subjectIds)
                    },
                )
            }
        }
    }

    private companion object {
        val logger = logger<SubscriptionNewWorks>()
    }
}
