/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.media

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import me.him188.ani.app.platform.PlaybackTrace

/**
 * 盯着 [thread] 上的一步 (换输出面、建或释放解码器): 超过 [CHECK_MILLIS] 里的时长还没做完就记下它这时的调用栈, 做完 ([finish]) 为止.
 *
 * 系统的解码服务卡住时这一步可能几秒不返回甚至永远不返回, 等它做完再记就什么都看不到.
 * 检查都在自己的线程上, 平时一步几毫秒, 到不了第一次检查.
 */
internal class SlowStepWatch private constructor(
    private val label: String,
    private val thread: Thread,
) {
    private val startedAt = SystemClock.elapsedRealtimeNanos()
    private val checks = CHECK_MILLIS.map { delay ->
        Runnable {
            PlaybackTrace.warn("$label still running after $delay ms, ${thread.name} (${thread.state}) at:${describeStack(thread)}")
        }
    }

    val elapsedMillis: Long get() = (SystemClock.elapsedRealtimeNanos() - startedAt) / 1_000_000

    /** 这一步做完了, 返回用了多少毫秒. */
    fun finish(): Long {
        checks.forEach(handler::removeCallbacks)
        return elapsedMillis
    }

    companion object {
        /** 第三个在主线程等输出面拆下来的上限 ([LibassExoPlayerMediampPlayer] 的 `DETACH_SURFACE_TIMEOUT_MILLIS`) 之前. */
        private val CHECK_MILLIS = listOf(500L, 1_500L, 2_800L, 10_000L, 60_000L)
        private const val MAX_FRAMES = 16

        private val handler by lazy { Handler(HandlerThread("ani-playback-watch").apply { start() }.looper) }

        fun start(label: String, thread: Thread = Thread.currentThread()): SlowStepWatch =
            SlowStepWatch(label, thread).also { watch ->
                CHECK_MILLIS.forEachIndexed { index, delay -> handler.postDelayed(watch.checks[index], delay) }
            }

        /** [thread] 此刻的调用栈, 每层一行, 最多 [MAX_FRAMES] 层. */
        fun describeStack(thread: Thread): String =
            thread.stackTrace.take(MAX_FRAMES).joinToString("") { "\n    $it" }.ifEmpty { " (no stack)" }
    }
}
