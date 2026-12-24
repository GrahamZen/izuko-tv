/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.httpdownloader

import kotlinx.coroutines.sync.Semaphore
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * 按连接限速的下载 (网盘直链, 解析器给了并发提示) 同时下几段, 照实际速度自己加减.
 *
 * 网盘按连接限速, 多开几路总速度就涨, 直到碰上设备 (CPU、写盘) 或网络的上限; 那之后再多开只是白占资源, 弱的设备开多了还更慢.
 * 能开几路因设备、网络、账号而异, 所以不写死, 边下边试 (爬坡):
 * - 起步 ([ramping]) 时每次翻倍, 窗口也短 ([RAMP_WINDOW]): 一集几分钟就下完, 小步加的话下完了还没加到位. 翻倍没涨到应有的速度、出错或到顶就算起步完,
 *   没涨到的退回翻倍前的数, 之后照下面小步试.
 * - 每 [window] 算一次这次下载的总速度. 改了路数之后跳过一个窗口 (新开的连接还在起量) 再比.
 * - 往上试: 多开 1/4 (至少一路), 总速度涨到按比例应涨的 [MIN_GAIN_SHARE] 以上就留下、接着往上试 (按连接限速时多开几成就快几成);
 *   涨不到就退回, 停 [HOLD_WINDOWS] 个窗口, 下次往下试.
 * - 往下试: 少开 1/4, 总速度掉得不到按比例应掉的 [MAX_LOSS_SHARE] 就留下 (差不多快就少占设备)、接着往下试; 掉多了就退回, 停一阵, 下次往上试.
 *   两头都试过还是这个数, 停一阵后重新来 (网络与节点随时在变).
 * - 一个窗口里有分段失败 (超时、连不上): 当场少开 1/4 (正在往上试就退回试之前), 停一阵. 可能是开太多把网络或设备压垮了.
 * - 给播放让路或限速时 (等令牌的时间占了这个窗口的 [MAX_GATED_FRACTION] 以上) 速度不由路数决定, 这个窗口不算.
 *
 * 每条连接都很慢时 ([slowConnections]) 多开只在明显变慢 (不到之前的 [MIN_KEPT_SHARE]) 或出错时才退, 也不往下试:
 * 刚开的连接给得快、几十秒后慢下来 (实测每条 49 → 18 KB/s), 前后两个窗口比会低估多开的好处; 退下来要等正在下的段下完, 慢的要几分钟;
 * 而这么慢的连接多开几十条也不占多少设备.
 *
 * @param rampUp 要不要起步翻倍; 从上次调出来的数开始时不用 (那就是这台设备合适的数)
 * @param slowConnections 每条连接都很慢, 见 [SLOW_CONNECTIONS_HINT]
 *
 * 路数在 [min]~[max] 之间. 记录用 [record] / [failed] / [gated] (各段下载协程调, 线程安全), 判断用 [tick] (只由一个协程调).
 */
@OptIn(ExperimentalAtomicApi::class)
class SegmentConcurrency(
    initial: Int,
    private val max: Int,
    private val min: Int = 1,
    rampUp: Boolean = true,
    private val slowConnections: Boolean = false,
) {
    /** 现在同时下几段. */
    var limit: Int = initial.coerceIn(min, max)
        private set

    /** 还在起步 (每次翻倍). */
    var ramping: Boolean = rampUp && limit < max
        private set

    /** 现在隔多久 [tick] 一次. */
    val window: Duration get() = if (ramping) RAMP_WINDOW else WINDOW

    /** 最近一次确认过的路数 (试探中时是试探前那个), 记下来给下一次下载当起点. */
    var settled: Int = limit
        private set

    private val bytes = AtomicLong(0L)
    private val gatedNanos = AtomicLong(0L)
    private val failures = AtomicInt(0)

    private enum class Direction { UP, DOWN }

    private class Probe(val direction: Direction, val from: Int, val fromRate: Double)

    private var probe: Probe? = null
    private var baseline: Double? = null
    private var skip = 1
    private var hold = 0
    private var upFailedAt = -1
    private var downFailedAt = -1

    /** 收到了 [count] 个字节. */
    fun record(count: Long) {
        bytes.addAndFetch(count)
    }

    /** 一段下载等令牌 (给播放让路、限速) 等了 [duration]. */
    fun gated(duration: Duration) {
        gatedNanos.addAndFetch(duration.inWholeNanoseconds)
    }

    /** 一次分段下载失败了 (之后会重试). */
    fun failed() {
        failures.addAndFetch(1)
    }

    /** 一个窗口过去了 (实际过了 [elapsed]): 看这个窗口的速度定下一步; 返回这一步做了什么, 没改路数时为 null. */
    fun tick(elapsed: Duration = window): Change? {
        val received = bytes.exchange(0L)
        val gated = gatedNanos.exchange(0L)
        val failed = failures.exchange(0)
        if (elapsed <= Duration.ZERO) return null
        val rate = received / (elapsed.inWholeNanoseconds / 1e9)

        if (failed > 0) {
            val to = probe?.takeIf { it.direction == Direction.UP }?.from ?: (limit - step(limit)).coerceAtLeast(min)
            probe = null
            ramping = false
            baseline = null
            hold = HOLD_WINDOWS
            return set(to, rate, "$failed segment attempts failed, fewer connections").also { settled = limit }
        }
        if (received == 0L || gated > elapsed.inWholeNanoseconds * limit * MAX_GATED_FRACTION) return null
        if (skip > 0) {
            skip--
            return null
        }

        probe?.let { p ->
            probe = null
            // 按比例应变多少: 开的路数变了几成
            val proportional = limit.toDouble() / p.from - 1
            val accepted = when (p.direction) {
                Direction.UP -> rate >= p.fromRate * (if (slowConnections) MIN_KEPT_SHARE else 1 + proportional * MIN_GAIN_SHARE)
                Direction.DOWN -> rate >= p.fromRate * (1 + proportional * MAX_LOSS_SHARE)
            }
            if (accepted) {
                // 多开刚证明有用, 不必再试少开是不是一样快 (那要白白慢上两个窗口)
                if (p.direction == Direction.UP) downFailedAt = limit
                settled = limit
                baseline = rate
                return next(p.direction, rate)
            }
            if (ramping) {
                // 翻倍太多, 不等于在这个数上多开没用: 马上改成小步接着试
                ramping = false
                hold = 0
            } else {
                if (p.direction == Direction.UP) upFailedAt = p.from else downFailedAt = p.from
                hold = HOLD_WINDOWS
            }
            baseline = p.fromRate
            return set(p.from, rate, "no gain from ${limit}, back to ${p.from}")
        }

        baseline = rate
        if (hold > 0) {
            hold--
            return null
        }
        // 能往上就往上试; 在这个数上往上试过没用, 就往下试
        val canUp = limit < max && upFailedAt != limit
        val canDown = limit > min && downFailedAt != limit && !slowConnections
        return when {
            canUp -> next(Direction.UP, rate)
            canDown -> next(Direction.DOWN, rate)
            else -> {
                // 两头都试过了: 歇一阵再从头试
                upFailedAt = -1
                downFailedAt = -1
                hold = HOLD_WINDOWS
                null
            }
        }
    }

    /** 从现在 (速度 [rate]) 往 [direction] 试一步; 到头了就不试. */
    private fun next(direction: Direction, rate: Double): Change? {
        val to = when (direction) {
            Direction.UP -> (if (ramping) limit * 2 else limit + step(limit)).coerceAtMost(max)
            Direction.DOWN -> (limit - step(limit)).coerceAtLeast(min)
        }
        if (to == limit) {
            ramping = false
            return null
        }
        probe = Probe(direction, limit, rate)
        return set(to, rate, if (direction == Direction.UP) "trying more connections" else "trying fewer connections")
    }

    private fun set(to: Int, rate: Double, reason: String): Change? {
        if (to == limit) return null
        val change = Change(limit, to, rate.toLong(), reason)
        limit = to
        skip = 1
        return change
    }

    private fun step(of: Int) = (of / 4).coerceAtLeast(1)

    /** 路数从 [from] 改成了 [to]; [bytesPerSecond] 是改之前那个窗口的速度. */
    class Change(val from: Int, val to: Int, val bytesPerSecond: Long, val reason: String) {
        override fun toString() = "$from -> $to connections at ${bytesPerSecond / 1024} KiB/s: $reason"
    }

    companion object {
        val WINDOW = 10.seconds

        /** 起步时的窗口: 翻倍前后差得多, 不用量那么久. */
        val RAMP_WINDOW = 5.seconds

        /** 多开之后总速度至少涨到按比例应涨的这么多 (多开 1/4 至少涨 1/10) 才算多开有用. */
        const val MIN_GAIN_SHARE = 0.4

        /** 每条连接都很慢时, 多开之后总速度不低于之前的这么多就留下. */
        const val MIN_KEPT_SHARE = 0.8

        /** 少开之后总速度掉得不到按比例应掉的这么多 (少开 1/4 掉不到 1/16) 就算差不多快. */
        const val MAX_LOSS_SHARE = 0.25

        /** 试探失败或出错之后停几个窗口再试. */
        const val HOLD_WINDOWS = 6

        /** 等令牌的时间占了窗口 (乘路数) 的这么多时, 这个窗口不算. */
        const val MAX_GATED_FRACTION = 0.2
    }
}

/**
 * 同时下几段的名额, 上限能随时改 (见 [SegmentConcurrency]): 一个按 [max] 开满的信号量, 压住其中一部分来表示现在的上限.
 * 放宽时把压住的放出去; 收紧时等正在下的段让出名额再压住, 已经在下的段不打断.
 * [setLimit] 只能由一个协程调.
 */
internal class SegmentSlots(initial: Int, private val max: Int) {
    private val semaphore = Semaphore(max, acquiredPermits = max - initial.coerceIn(1, max))
    private var reserved = max - initial.coerceIn(1, max)

    suspend fun acquire() = semaphore.acquire()

    fun release() = semaphore.release()

    suspend fun setLimit(limit: Int) {
        val target = max - limit.coerceIn(1, max)
        while (reserved > target) {
            semaphore.release()
            reserved--
        }
        while (reserved < target) {
            semaphore.acquire()
            reserved++
        }
    }
}
