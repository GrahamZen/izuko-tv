/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.LateWaits
import kotlin.math.absoluteValue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * 什么时候顺着用的那一路看一集 (J3.1), 都是纯函数:
 * - 预计更新时刻 (T10a) = 播出时刻 + 这一路那一类的断更等待时间 ([lateWaitOf], T10); 照这一路以往的速度的, 通常晚多久 = 最近 [RECENT_LAGS] 集各晚多久的中位数
 *   ([usualLagOf], R8; 每查到一集记一个 [lagSample], 见 [recentLagsWith]);
 * - 每台设备、每部作品固定错开一点 ([offsetOf]): 所有电视不要同一时刻查同一部;
 * - 从电视播出的那一刻起看 (播出前不看; 有平台比电视早上线的从那时起, 见 lookFromOf), 到预计更新时刻后一天每小时一次, 再往后三天每 6 小时一次, 之后每天一次
 *   ([pointAtOrBefore]、[pointAfter]).
 */
internal object LookTimes {
    /** 「通常晚多久」照最近几集算 (中位数: 偶尔一集拖了很久、补发的不带偏) */
    const val RECENT_LAGS = 4

    /** 有平台比电视早上线的, 比它上线的时刻再早这么久起看 */
    val LEAD_MARGIN: Duration = 1.hours

    /** 过了预计更新时刻这么久以内, 每小时看一次 */
    private val HOURLY_AFTER_EXPECTED: Duration = 1.days

    /** 按小时那一段之后的这么久以内, 每 [SPARSE_EVERY] 看一次; 再往后每天一次 */
    private val SPARSE_FOR: Duration = 3.days
    private val SPARSE_EVERY: Duration = 6.hours

    /** 错峰至多错开这么久 */
    val MAX_OFFSET: Duration = 30.minutes

    /** 照这一路以往的速度时, 通常晚多久再加这么久才算断更 (T10) */
    val PACE_MARGIN: Duration = 6.hours

    /**
     * T10 这一路 ([category] 那一类) 的断更等待时间 (毫秒): 设置里选了固定时长 ([hours]) 的照它; 选了「照这一路以往的速度」(null) 的,
     * 这一路最近几集晚多久的中位数 ([recentLags], 先行配信的按 0) 再加 [PACE_MARGIN], 还不知道时照这一类出厂的那一档
     */
    fun lateWaitOf(hours: Int?, category: SourceCategory, recentLags: List<Long>): Long = when {
        hours != null -> hours.hours.inWholeMilliseconds
        recentLags.isNotEmpty() -> usualLagOf(recentLags) + PACE_MARGIN.inWholeMilliseconds
        else -> LateWaits.defaultOf(category).hours.inWholeMilliseconds
    }

    /** 每台设备 ([salt])、每部作品固定的错峰 */
    fun offsetOf(subjectId: Int, salt: Int): Long {
        val minutes = MAX_OFFSET.inWholeMinutes.coerceAtLeast(1)
        return ((subjectId * 31 + salt).hashCode().absoluteValue % minutes).minutes.inWholeMilliseconds
    }

    /** T10a 预计更新时刻 */
    fun expectedAt(airMillis: Long, waitMillis: Long): Long = airMillis + waitMillis

    /**
     * 时刻表 (从 [lookFromMillis] 起, 到预计更新时刻后一天每小时一次, 再往后三天每 6 小时一次, 之后每天一次, 都从错峰后的时刻算) 上不晚于 [nowMillis]
     * 的最后一个点; 还没到第一个点为 null. 顺着版本看的「要晚于」取它: 存着的结果早于这个点就不算数.
     */
    fun pointAtOrBefore(lookFromMillis: Long, airMillis: Long, waitMillis: Long, offsetMillis: Long, nowMillis: Long): Long? {
        val (start, hourlyUntil) = range(lookFromMillis, airMillis, waitMillis, offsetMillis)
        if (nowMillis < start) return null
        val sparse = SPARSE_EVERY.inWholeMilliseconds
        // 按小时的点不晚于那一段的终点; 每 6 小时的点从那个终点后 6 小时起
        if (nowMillis < hourlyUntil + sparse) return lastPoint(start, 1.hours.inWholeMilliseconds, minOf(nowMillis, hourlyUntil))
        val sparseUntil = hourlyUntil + SPARSE_FOR.inWholeMilliseconds
        if (nowMillis < sparseUntil) return lastPoint(hourlyUntil, sparse, nowMillis)
        return lastPoint(sparseUntil, 1.days.inWholeMilliseconds, nowMillis)
    }

    /** 时刻表 (见 [pointAtOrBefore]) 上晚于 [nowMillis] 的第一个点 */
    fun pointAfter(lookFromMillis: Long, airMillis: Long, waitMillis: Long, offsetMillis: Long, nowMillis: Long): Long {
        val (start, hourlyUntil) = range(lookFromMillis, airMillis, waitMillis, offsetMillis)
        if (nowMillis < start) return start
        val hour = 1.hours.inWholeMilliseconds
        val nextHourly = lastPoint(start, hour, nowMillis) + hour
        if (nextHourly <= hourlyUntil) return nextHourly
        val sparse = SPARSE_EVERY.inWholeMilliseconds
        val sparseUntil = hourlyUntil + SPARSE_FOR.inWholeMilliseconds
        if (nowMillis < sparseUntil) return lastPoint(hourlyUntil, sparse, maxOf(nowMillis, hourlyUntil)) + sparse
        val day = 1.days.inWholeMilliseconds
        return lastPoint(sparseUntil, day, nowMillis) + day
    }

    /** 从 [from] 起每隔 [every] 一个的点里不晚于 [at] 的最后一个 ([at] 不早于 [from]) */
    private fun lastPoint(from: Long, every: Long, at: Long): Long = from + (at - from) / every * every

    /** 时刻表的起点与按小时那一段的终点 (预计更新时刻后 [HOURLY_AFTER_EXPECTED]) */
    private fun range(lookFromMillis: Long, airMillis: Long, waitMillis: Long, offsetMillis: Long): Pair<Long, Long> {
        val expected = expectedAt(airMillis, waitMillis) + offsetMillis
        return minOf(lookFromMillis + offsetMillis, expected) to expected + HOURLY_AFTER_EXPECTED.inWholeMilliseconds
    }

    /** 两次看相隔不超过这么久 (每小时看的那一段) 时, 才拿「这一次看到的时刻」当这一路晚多久的上界 */
    val OBSERVE_WINDOW: Duration = 2.hours

    /**
     * 这一次 (在 [foundAtMillis]) 看到这一集 (放送在 [airMillis]) 能知道这一路晚了多久: 资源写了发布时刻 ([publishedMillis] > 0) 照发布时刻;
     * 没写的, 上一次在这一路上看 ([previousLookMillis], 那时还没有) 与这一次相隔不超过 [OBSERVE_WINDOW] 时照这一次看到的时刻 (上界).
     * 比放送早的 (先行配信) 按 0, 晚得再多也照记. 第一次看就有了 (订阅时早就出了)、隔得太久才看到的, 不知道是什么时候出的, 为 null (不记).
     */
    fun lagSample(airMillis: Long, foundAtMillis: Long, publishedMillis: Long, previousLookMillis: Long): Long? {
        val at = when {
            publishedMillis > 0 -> publishedMillis
            previousLookMillis > 0 && foundAtMillis - previousLookMillis <= OBSERVE_WINDOW.inWholeMilliseconds -> foundAtMillis
            else -> return null
        }
        return (at - airMillis).coerceAtLeast(0)
    }

    /** 最近几集各晚多久 [recent] (旧的在前) 再记一集 [sampleMillis]: 至多留 [RECENT_LAGS] 个 */
    fun recentLagsWith(recent: List<Long>, sampleMillis: Long): List<Long> = (recent + sampleMillis).takeLast(RECENT_LAGS)

    /** 通常晚多久: 最近几集各晚多久 [recent] 的中位数, 至少记成 1 (0 表示没记过); 一个都没有为 0 */
    fun usualLagOf(recent: List<Long>): Long {
        if (recent.isEmpty()) return 0
        val sorted = recent.sorted()
        val middle = sorted.size / 2
        val median = if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
        return median.coerceAtLeast(1)
    }
}
