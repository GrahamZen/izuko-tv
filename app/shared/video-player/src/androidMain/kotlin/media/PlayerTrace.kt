/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.videoplayer.media

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceHolder
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import me.him188.ani.app.platform.PlaybackTrace
import org.openani.mediamp.source.MediaData
import org.openani.mediamp.source.UriMediaData
import java.util.Locale

/**
 * 一个播放器经过了什么, 记进 [PlaybackTrace]: 播放 / 暂停 (谁让它停的)、缓冲与就绪、拖动、换媒体、画面格式、首帧、丢帧、出错,
 * 以及画面离开与回来: 那一刻在播什么、暂停了多久、屏幕与内存什么样、主线程等输出面拆下来用了多久、回来到出画面用了多久.
 *
 * 解码器与输出面在播放线程上的经过由 [DecoderTrace] 记, 行首的 `p数字` 相同的是同一个播放器; 应用怎么离开画面见 [AppLeaveTrace].
 * 声音见 [AudioOutputDiagnostics], 缓冲原因见 [RebufferDiagnostics], 读数据出错见 [LoadErrorLog].
 *
 * 拖动时事件一连串地来, 拖动与状态变化限量 ([BurstLimiter]). 都在主线程上调.
 */
@OptIn(UnstableApi::class)
internal class PlayerTrace(
    private val exoPlayer: ExoPlayer,
    private val currentMedia: () -> MediaData?,
) : AnalyticsListener {
    private val playbackThread: Thread get() = exoPlayer.playbackLooper.thread
    private val tag by lazy { DecoderTrace.playerTag(playbackThread) }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activityManager: ActivityManager? = null
    private val limiter = BurstLimiter()

    private var pausedAt = 0L
    private var goneAt = 0L

    /** 输出面接上之后还没出画面: 接上的时刻 (开机以来毫秒), 出了画面清零. */
    private var awaitingFrameSince = 0L
    private var detachWatch: SlowStepWatch? = null
    private var droppedFrames = 0
    private var droppedReportedAt = 0L

    fun start(context: Context) {
        activityManager = context.getSystemService(ActivityManager::class.java)
        AppLeaveTrace.install(context)
        exoPlayer.addAnalyticsListener(this)
    }

    // ------------------------------------------------------------------ 画面离开与回来

    /**
     * 接在 ExoPlayer 自己的回调之前: 输出面要没了, 接下来主线程等播放线程把它拆下来 (见 [LibassExoPlayerMediampPlayer] 的 `DETACH_SURFACE_TIMEOUT_MILLIS`).
     * 拆完时 ExoPlayer 报一次输出面大小为 0 ([onSurfaceSizeChanged]); 没报就算到这一轮回调都走完.
     */
    val beforeDetach = object : SurfaceHolder.Callback {
        override fun surfaceDestroyed(holder: SurfaceHolder) {
            detachWatch?.finish()
            detachWatch = SlowStepWatch.start("$tag detaching the screen output, main thread waiting for the playback thread", playbackThread)
            mainHandler.post(::finishDetach)
        }

        override fun surfaceCreated(holder: SurfaceHolder) {}
        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
    }

    private fun finishDetach() {
        val waited = detachWatch?.finish() ?: return
        detachWatch = null
        PlaybackTrace.note("$tag main thread waited $waited ms for the screen output to detach")
    }

    override fun onSurfaceSizeChanged(eventTime: AnalyticsListener.EventTime, width: Int, height: Int) {
        if (width == 0 && height == 0) finishDetach() else noteLimited("output size ${width}x$height")
    }

    /** 全屏画面的输出面没了. */
    fun onOutputGone() {
        goneAt = SystemClock.elapsedRealtime()
        awaitingFrameSince = 0
        PlaybackTrace.note("$tag screen output gone: ${describePlayer()}; ${AppLeaveTrace.describeNow()}; ${describeMemory()}")
    }

    /** 全屏画面的输出面建好了. */
    fun onOutputAvailable() {
        val now = SystemClock.elapsedRealtime()
        val away = if (goneAt == 0L) "first time" else "away ${now - goneAt} ms"
        goneAt = 0
        awaitingFrameSince = now
        PlaybackTrace.note("$tag screen output available ($away): ${describePlayer()}; ${AppLeaveTrace.describeNow()}; ${describeMemory()}")
    }

    /** 主线程等输出面拆下来等到超时. [handling] 是接下来谁怎么处理. */
    fun onDetachTimeout(handling: String) {
        PlaybackTrace.warn(
            "$tag detaching the video output timed out, $handling; playing ${describeMedia()}; " +
                "${playbackThread.name} (${playbackThread.state}) at:${SlowStepWatch.describeStack(playbackThread)}",
        )
    }

    // ------------------------------------------------------------------ 播放

    override fun onPlayWhenReadyChanged(eventTime: AnalyticsListener.EventTime, playWhenReady: Boolean, reason: Int) {
        val paused = pausedAt.takeIf { it != 0L && playWhenReady }?.let { ", was paused ${SystemClock.elapsedRealtime() - it} ms" }.orEmpty()
        pausedAt = if (playWhenReady) 0 else SystemClock.elapsedRealtime()
        noteLimited("${if (playWhenReady) "play" else "pause"} (${playWhenReadyReason(reason)}) at ${eventTime.currentPlaybackPositionMs} ms$paused")
    }

    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        noteLimited(
            "state ${stateName(state)} at ${eventTime.currentPlaybackPositionMs} ms, " +
                "buffered ahead ${eventTime.totalBufferedDurationMs} ms, playWhenReady=${exoPlayer.playWhenReady}",
        )
    }

    override fun onPlaybackSuppressionReasonChanged(eventTime: AnalyticsListener.EventTime, playbackSuppressionReason: Int) {
        noteLimited("playback suppression $playbackSuppressionReason (0 = none, 1 = audio focus, 3 = unsuitable audio output)")
    }

    override fun onPlaybackParametersChanged(eventTime: AnalyticsListener.EventTime, playbackParameters: PlaybackParameters) {
        noteLimited("speed ${playbackParameters.speed}")
    }

    override fun onPositionDiscontinuity(
        eventTime: AnalyticsListener.EventTime,
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) noteLimited("seek ${oldPosition.positionMs} -> ${newPosition.positionMs} ms")
    }

    override fun onMediaItemTransition(eventTime: AnalyticsListener.EventTime, mediaItem: MediaItem?, reason: Int) {
        if (mediaItem == null) return
        droppedFrames = 0
        PlaybackTrace.note("$tag media opened: ${describeMedia()}")
    }

    override fun onTracksChanged(eventTime: AnalyticsListener.EventTime, tracks: Tracks) {
        val video = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.ifEmpty { return }
        PlaybackTrace.note(
            video.joinToString(" | ", prefix = "$tag video tracks: ") { group ->
                (0 until group.length).joinToString("; ") { i ->
                    describeFormat(group.getTrackFormat(i)) + " " + AudioOutputDiagnostics.supportName(group.getTrackSupport(i)) +
                        if (group.isTrackSelected(i)) " selected" else ""
                }
            },
        )
    }

    override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
        val reuse = decoderReuseEvaluation?.let { "${it.decoderName}, reuse result ${it.result}, discard reasons 0x${it.discardReasons.toString(16)}" }
        noteLimited("video format ${describeFormat(format)} (${reuse ?: "new decoder"})")
    }

    override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
        val waited = awaitingFrameSince.takeIf { it != 0L }?.let { ", ${SystemClock.elapsedRealtime() - it} ms after the screen output became available" }
        awaitingFrameSince = 0
        noteLimited("first frame on the current output at ${eventTime.currentPlaybackPositionMs} ms${waited.orEmpty()}")
    }

    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
        this.droppedFrames += droppedFrames
        val now = SystemClock.elapsedRealtime()
        if (this.droppedFrames < DROPPED_REPORT_FRAMES || now - droppedReportedAt < DROPPED_REPORT_MILLIS) return
        PlaybackTrace.note("$tag dropped ${this.droppedFrames} frames since the last report, the latest $droppedFrames in $elapsedMs ms")
        droppedReportedAt = now
        this.droppedFrames = 0
    }

    override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
        val causes = generateSequence<Throwable>(error) { it.cause }.take(MAX_CAUSES).joinToString(" <- ") {
            // 网址里常带签名, 只留到参数之前
            "${it.javaClass.simpleName}: ${it.message.orEmpty().replace(URL_QUERY, "?…").take(MAX_MESSAGE_CHARS)}"
        }
        PlaybackTrace.warn("$tag player error ${error.errorCodeName} at ${eventTime.currentPlaybackPositionMs} ms, ${describePlayer()}: $causes")
    }

    override fun onPlayerReleased(eventTime: AnalyticsListener.EventTime) {
        detachWatch?.finish()
        detachWatch = null
        PlaybackTrace.note("$tag player released")
    }

    // ------------------------------------------------------------------ 描述

    private fun noteLimited(text: String) {
        val suppressed = limiter.next(SystemClock.elapsedRealtime()) ?: return
        PlaybackTrace.note("$tag $text" + if (suppressed > 0) " ($suppressed events before this not recorded)" else "")
    }

    private fun describePlayer(): String = buildString {
        append(stateName(exoPlayer.playbackState))
        if (exoPlayer.playWhenReady) append(", playing")
        else append(", paused").append(if (pausedAt == 0L) "" else " for ${SystemClock.elapsedRealtime() - pausedAt} ms")
        append(", position ").append(exoPlayer.currentPosition).append(" of ").append(exoPlayer.duration.takeIf { it != C.TIME_UNSET } ?: "?").append(" ms")
        append(", buffered ahead ").append(exoPlayer.totalBufferedDuration).append(" ms")
        append(", video ").append(exoPlayer.videoFormat?.let(::describeFormat) ?: "none")
        append(", ").append(describeMedia())
        if (OffScreenDecoderFault.known) append(", decoders known to fail off screen")
    }

    /** 播的是什么来路; 网址只留主机, 路径与参数常带签名. */
    private fun describeMedia(): String = when (val data = currentMedia()) {
        null -> "no media"
        is UriMediaData -> "link ${Regex("""^([a-zA-Z][\w+.-]*)://([^/?#]*)""").find(data.uri)?.let { "${it.groupValues[1]}://${it.groupValues[2].substringAfterLast('@')}" } ?: "?"}"
        else -> "file on this device or torrent"
    }

    private fun describeMemory(): String {
        val info = ActivityManager.MemoryInfo().also { activityManager?.getMemoryInfo(it) ?: return "memory unknown" }
        return "memory ${info.availMem / MIB} MB available, kill threshold ${info.threshold / MIB} MB" + if (info.lowMemory) ", low" else ""
    }

    /** 一段时间里只放行前几件, 免得拖动时刷屏把别的记录挤掉. */
    internal class BurstLimiter(private val maxEvents: Int = 24, private val windowMillis: Long = 10_000) {
        private var windowStart = 0L
        private var count = 0
        private var suppressed = 0

        /** 记不记这一件: 不记返回 null, 记则返回它之前有几件没记. */
        fun next(nowMillis: Long): Int? {
            if (count == 0 || nowMillis - windowStart >= windowMillis) {
                windowStart = nowMillis
                count = 0
            }
            if (++count > maxEvents) {
                suppressed++
                return null
            }
            return suppressed.also { suppressed = 0 }
        }
    }

    private companion object {
        const val MIB = 1024 * 1024
        const val MAX_CAUSES = 5
        const val MAX_MESSAGE_CHARS = 200
        const val DROPPED_REPORT_FRAMES = 60
        const val DROPPED_REPORT_MILLIS = 30_000L
        val URL_QUERY = Regex("""\?[^\s"']*""")

        fun stateName(state: Int): String = when (state) {
            Player.STATE_IDLE -> "idle"
            Player.STATE_BUFFERING -> "buffering"
            Player.STATE_READY -> "ready"
            Player.STATE_ENDED -> "ended"
            else -> "state $state"
        }

        fun playWhenReadyReason(reason: Int): String = when (reason) {
            Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> "app or user"
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> "audio focus lost"
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> "audio output unplugged"
            Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE -> "remote"
            Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM -> "end of media"
            Player.PLAY_WHEN_READY_CHANGE_REASON_SUPPRESSED_TOO_LONG -> "suppressed too long"
            else -> "reason $reason"
        }

        fun describeFormat(format: Format): String = buildString {
            append(format.sampleMimeType ?: "?")
            format.codecs?.let { append(' ').append(it) }
            if (format.width != Format.NO_VALUE) append(' ').append(format.width).append('x').append(format.height)
            if (format.frameRate > 0) append(' ').append(String.format(Locale.ROOT, "%.3f", format.frameRate)).append(" fps")
            format.colorInfo?.let { append(" color ").append(it.colorSpace).append('/').append(it.colorRange).append('/').append(it.colorTransfer) }
        }
    }
}
