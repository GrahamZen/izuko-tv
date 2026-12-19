/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.media

import android.os.SystemClock
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.video.PlaceholderSurface
import me.him188.ani.app.platform.PlaybackTrace

/**
 * 一个视频渲染器的输出面与解码器经过了什么, 记进 [PlaybackTrace]: 换到哪个输出面、解码器是被切过去、释放还是新建、各用多少毫秒, 出错时离上一次换输出面多久.
 * 切换与释放前后各有记录: 系统的解码服务卡住时只有「开始」没有「做完」, 卡在哪由 [SlowStepWatch] 记.
 *
 * 由 [UndecodableProfileGuardingVideoRenderer] 在播放线程上调. 行首的 `p数字` 是播放线程的编号, 同时有几个播放器时据此分清
 * (主线程那一侧见 [PlayerTrace]).
 */
@OptIn(UnstableApi::class)
internal class DecoderTrace {
    private val tag by lazy { playerTag(Thread.currentThread()) }
    private var output = "none"
    private var outputChangedAt = 0L

    /** 正在换输出面: 这期间主线程可能在等 (拆输出面时), 释放解码器落在里面就会拖住它. */
    private var changingOutput = false

    /** 换输出面 ([change]). [decoder] 读当时的解码器名, 没有时为 null. */
    inline fun outputChange(newOutput: Any?, decoder: () -> String?, change: () -> Unit) {
        val before = decoder()
        output = describeOutput(newOutput)
        outputChangedAt = SystemClock.elapsedRealtime()
        changingOutput = true
        val watch = SlowStepWatch.start("$tag changing the video output to $output")
        try {
            change()
        } finally {
            changingOutput = false
            PlaybackTrace.note("$tag output -> $output in ${watch.finish()} ms, decoder ${before ?: "none"} -> ${decoder() ?: "none"}")
        }
    }

    /** 把解码器切到 [surface] 上 ([switch]). */
    inline fun surfaceSwitch(decoder: String?, surface: Surface, switch: () -> Unit) {
        val target = describeOutput(surface)
        val watch = SlowStepWatch.start("$tag switching $decoder to $target")
        try {
            switch()
            PlaybackTrace.note("$tag switched $decoder to $target in ${watch.finish()} ms")
        } catch (e: Throwable) {
            PlaybackTrace.warn("$tag failed to switch $decoder to $target after ${watch.finish()} ms: $e")
            throw e
        }
    }

    /** 释放解码器 ([release]). */
    inline fun release(decoder: String, release: () -> Unit) {
        val where = "output $output" + if (changingOutput) ", inside the output change" else ""
        PlaybackTrace.note("$tag releasing $decoder ($where)")
        val watch = SlowStepWatch.start("$tag releasing $decoder")
        try {
            release()
        } finally {
            PlaybackTrace.note("$tag released $decoder in ${watch.finish()} ms")
        }
    }

    /** 画面不在时释放解码器出了错 (见 UndecodableProfileGuardingVideoRenderer.releaseOffScreen): 解码器已经释放了, 播放照常. */
    fun releaseFailedOffScreen(error: Exception) {
        PlaybackTrace.warn("$tag releasing the decoder off screen failed, it is released anyway and playback goes on: $error")
    }

    fun created(decoder: String, durationMillis: Long) {
        PlaybackTrace.note("$tag created $decoder in $durationMillis ms on output $output")
    }

    fun error(decoder: String?, error: Exception) {
        val since = if (outputChangedAt == 0L) "" else ", ${SystemClock.elapsedRealtime() - outputChangedAt} ms after the output became $output"
        PlaybackTrace.warn("$tag decoder ${decoder ?: "?"} error on output $output$since: $error")
    }

    private fun describeOutput(output: Any?): String = when (output) {
        null -> "none"
        is PlaceholderSurface -> "placeholder"
        is Surface -> if (output.isValid) "screen" else "invalid surface"
        else -> output.javaClass.simpleName
    }

    companion object {
        /** 日志里认播放器用的编号, 渲染器与主线程两侧都按播放线程 [playbackThread] 算. */
        @Suppress("DEPRECATION") // threadId() 要 API 36
        fun playerTag(playbackThread: Thread): String = "p${playbackThread.id}"
    }
}
