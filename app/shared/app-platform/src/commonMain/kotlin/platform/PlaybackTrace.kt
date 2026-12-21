/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis

/**
 * 播放器、解码器、输出面与应用进出画面最近的经过.
 *
 * 每件事写一行日志 (`[Playback .毫秒]`: 日志的时间只到秒, 毫秒写在行里), 并留在内存里最近的 [MAX_EVENTS] 条:
 * 「播放失败报告」附上出错前后的那几条 (见 `PlaybackFailureLog`), 反馈里截的那段日志没盖住出错的时刻时也看得到当时发生了什么.
 *
 * 只记不做事, 任何线程都能调. 一次进出画面、换一次解码器各几行; 会连着来的事 (拖动、缓冲) 由调用方限量.
 */
object PlaybackTrace {
    class Event(val timeMillis: Long, val text: String)

    private val logger = logger<PlaybackTrace>()
    private val events = MutableStateFlow<List<Event>>(emptyList())

    fun note(text: String) {
        val event = add(text)
        logger.info { describe(event) }
    }

    /** 不该发生的事; [error] 的堆栈写进日志, 内存里只留 [text]. */
    fun warn(text: String, error: Throwable? = null) {
        val event = add(text)
        if (error != null) logger.warn(error) { describe(event) } else logger.warn { describe(event) }
    }

    /** 最近的事, 旧的在前. */
    fun recent(): List<Event> = events.value

    private fun add(text: String): Event {
        val event = Event(currentTimeMillis(), text)
        events.update { (it + event).takeLast(MAX_EVENTS) }
        return event
    }

    private fun describe(event: Event) = "[Playback .${(event.timeMillis % 1000).toString().padStart(3, '0')}] ${event.text}"

    private const val MAX_EVENTS = 120
}
