/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.him188.ani.app.domain.media.fetch.SearchDispatchers
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days

/**
 * 订阅这边后台发生、要告诉用户或记给控制台看的事 (产品设计「通知」): 接到应用内通知与控制台调试区的事件上. 默认什么都不做.
 */
interface SubscriptionEvents {
    /** 开着新作通知的系列 [seriesId] ([seriesName]) 主线上发现了新作 [works] (只通知, 不订) */
    suspend fun newWorksFound(seriesId: Int, seriesName: String, works: List<NewWork>) {}

    companion object {
        val None: SubscriptionEvents = object : SubscriptionEvents {}
    }
}

/** 后台对系列这一次在 [seriesId] ([seriesName]) 那一份新作通知里发现的 [works] */
class FoundNewWorks(val seriesId: Int, val seriesName: String, val works: List<NewWork>)

/**
 * 应用替用户盯着的系列 (产品设计「新作通知」): 开着新作通知的系列主线上新出现的作品记下来发通知, 不订阅. 整机一份, 所有用户档看到的一样.
 * 收藏联动见 [CollectionBindings]. 写入都交给 [SubscriptionNewWorks] (在写锁里照锁内的那一份定, 记成 [SubscriptionOrigin.Automatic]);
 * 发现的另交给 [events] (控制台调试区).
 *
 * 「订阅」总开关 ([SubscriptionSettings.enabled]) 关着时不对系列; 打开时马上对一次 (关着期间出的新作照样发现).
 *
 * @param seriesGraph 本地系列关系表 (等它读进来, 刚安装时等第一次下载一小会儿); 没有为 null, 这一次不对系列
 * @param hideNsfw 设置里隐藏 NSFW: 这时 NSFW 的新作只算见过, 不通知
 * @param startupQuiet 应用启动后这么久内不对系列: 冷启动最忙
 */
class SubscriptionAutomation internal constructor(
    private val reads: SubscriptionReads,
    private val newWorks: SubscriptionNewWorks,
    private val seriesGraph: suspend () -> SeriesLookup?,
    private val hideNsfw: suspend () -> Boolean = { false },
    private val events: SubscriptionEvents = SubscriptionEvents.None,
    private val startupQuiet: Duration = STARTUP_QUIET,
) {
    /** 「订阅」总开关开着 */
    private suspend fun enabled(): Boolean = reads.settings().enabled

    /** 开始盯着系列 (服务起来时调一次). */
    internal fun start(scope: CoroutineScope) {
        watchSeries(scope)
    }

    /**
     * 对一遍系列关系表 (产品设计「新作通知」): 每一份开着的新作通知 ([checkNewWorks]) 里主线上新出现的作品记下来 ([SubscriptionNewWorks.recordFound]:
     * 在写锁里照锁内的那一份对, 这期间关了的不记; 已经订阅着的只算见过). 开的时候表还答不了的那一份这一次只记下主线.
     * 「订阅」关着时不对. 返回这一次发现的 (控制台当场跑一次用; 后台对的时候不看).
     */
    suspend fun checkSeries(): List<FoundNewWorks> {
        if (!enabled()) return emptyList()
        val watches = reads.stateFlow.first().device.newWorks
        if (watches.isEmpty()) return emptyList()
        val graph = withContext(SearchDispatchers.lowPriority) { seriesGraph() } ?: return emptyList()
        val hide = hideNsfw()
        val results = mutableListOf<FoundNewWorks>()
        for (watch in watches) {
            val found = newWorks.recordFound(watch.seriesId) { current -> checkNewWorks(current, hide, graph::edgesOf) }
            if (found.isEmpty()) continue
            results += FoundNewWorks(watch.seriesId, watch.name, found)
            events.newWorksFound(watch.seriesId, watch.name, found)
        }
        return results
    }

    /**
     * 启动后等一会儿; 开着新作通知的系列变了、「订阅」打开时, 与之后每天对一遍系列关系表 (表每周更新).
     */
    private fun watchSeries(scope: CoroutineScope) {
        scope.launch {
            delay(startupQuiet)
            merge(
                reads.stateFlow.map { state -> state.device.newWorks.map { it.seriesId } }.distinctUntilChanged().map { },
                reads.settingsFlow.map { it.enabled }.distinctUntilChanged().becameTrue(),
                flow {
                    while (true) {
                        delay(SERIES_CHECK_INTERVAL)
                        emit(Unit)
                    }
                },
            ).collect {
                try {
                    checkSeries()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.warn(e) { "Subscriptions: checking series failed" }
                }
            }
        }
    }

    private companion object {
        val logger = logger<SubscriptionAutomation>()

        /** 隔多久对一遍系列关系表 (新作通知; 表每周更新) */
        val SERIES_CHECK_INTERVAL = 1.days

        /** 应用启动后这么久内不对系列: 冷启动最忙 */
        val STARTUP_QUIET = 2.minutes
    }
}

/** 从 false 变成 true 的每一下 (一上来就是 true 的不算): 等着的条件满足了 */
internal fun Flow<Boolean>.becameTrue(): Flow<Unit> = distinctUntilChanged().drop(1).filter { it }.map { }
