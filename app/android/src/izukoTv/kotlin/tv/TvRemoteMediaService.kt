/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android.tv

import android.R as AndroidR
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import me.him188.ani.app.domain.tvremote.TvNowPlayingLabel
import me.him188.ani.app.domain.tvremote.TvPlayerSnapshot
import me.him188.ani.app.domain.tvremote.TvRemoteNowPlaying
import me.him188.ani.app.domain.tvremote.TvRemoteNowPlayingCard
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.platform.R as PlatformR
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.playback_session_rewind_seconds
import me.him188.ani.app.ui.lang.subject_episode_fast_forward_seconds
import me.him188.ani.app.ui.lang.touch_phone_remote_on_tv
import me.him188.ani.app.ui.lang.touch_phone_remote_title
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.openani.mediamp.MediaStatus
import org.openani.mediamp.PlayerState
import kotlin.math.roundToInt

/**
 * 手机遥控电视 (docs/contributing/code/tv-remote.md) 的系统媒体控件: 有接着电视的播放器 ([TvRemoteNowPlaying]) 时起一个媒体播放类的
 * 前台服务, 带一个系统 MediaSession 与媒体通知 —— 通知栏、锁屏、快捷设置里的播放控件写番名、集与封面 (写哪一集、封面从哪来见
 * [TvRemoteNowPlayingCard], iPhone 的控制中心同一份), 播放暂停、快退快进 10 秒、拖进度条、上一集 / 下一集都发给电视 ([TvRemotePlayer]),
 * 同网页控制台的锁屏控件; 手机的音量键与系统音量条调电视的音量 ([updateVolume]). 前台服务也让应用退到后台时进程不被冻结, 接着读电视的状态.
 * 那个播放器关了 (退出遥控模式的播放页且没有保留会话) 就停.
 *
 * 只在应用在前台时起 (安卓 12 起后台起不了前台服务): 由 [follow] 在 Activity 在前台期间看着, 有播放器就起.
 */
class TvRemoteMediaService : Service() {
    private val scope = MainScope()
    private var session: MediaSession? = null
    private var player: TvRemotePlayer? = null
    private var foreground = false
    private var volumeProvider: VolumeProvider? = null

    /** 通知上次画的样子 (番名、集、播放与否、封面): 变了才重发通知 (播放状态与进度走 MediaSession, 系统自己往前推). */
    private var shown: List<Any?>? = null

    /** 封面 ([TvRemotePlayer.nowPlayingArt] 解成位图); 还没取到 / 没有时不放. */
    private var art: Bitmap? = null

    /** 番名与集 ([TvRemoteNowPlayingCard.label]); 还没算出来时空着 */
    private var label: TvNowPlayingLabel? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val s = MediaSession(this, "IzukoTvRemote")
        s.setCallback(
            object : MediaSession.Callback() {
                override fun onPlay() {
                    player?.play()
                }

                override fun onPause() {
                    player?.pause()
                }

                override fun onSeekTo(pos: Long) {
                    player?.seekTo(pos)
                }

                override fun onFastForward() {
                    player?.skip(SKIP_MILLIS)
                }

                override fun onRewind() {
                    player?.skip(-SKIP_MILLIS)
                }

                override fun onSkipToPrevious() {
                    player?.stepEpisode(-1)
                }

                override fun onSkipToNext() {
                    player?.stepEpisode(1)
                }

                // 安卓 13 起系统的媒体控件不画快退快进 (只认上一首 / 下一首与自定义按钮), 那两颗做成自定义按钮
                override fun onCustomAction(action: String, extras: Bundle?) {
                    when (action) {
                        ACTION_REWIND -> player?.skip(-SKIP_MILLIS)
                        ACTION_FORWARD -> player?.skip(SKIP_MILLIS)
                    }
                }
            },
        )
        s.setSessionActivity(openAppIntent())
        s.isActive = true
        session = s
        scope.launch {
            TvRemoteNowPlaying.player.collectLatest { p ->
                player = p
                if (p == null) {
                    logger.info { "No remote player anymore, stopping" }
                    stopSelf()
                    return@collectLatest
                }
                coroutineScope {
                    launch { p.tvVolume.collect { updateVolume(it) } }
                    launch {
                        TvRemoteNowPlayingCard.label(p) { res, args -> getStringOffMain(res, *args) }.collect {
                            label = it
                            update(p, p.snapshot.value, p.state.value)
                        }
                    }
                    launch {
                        p.nowPlayingArt.collectLatest { bytes ->
                            art = bytes?.let { withContext(Dispatchers.Default) { decodeArt(it) } }
                            update(p, p.snapshot.value, p.state.value)
                        }
                    }
                    combine(p.snapshot, p.state) { snapshot, state -> snapshot to state }.collect { (snapshot, state) ->
                        update(p, snapshot, state)
                    }
                }
            }
        }
    }

    /**
     * 电视的音量接到这个 MediaSession 上 (远程播放): 遥控模式时手机的音量键、系统音量条调的是电视 (同投屏的做法), 档数同电视.
     * 电视还没报音量时不接, 音量键照旧调手机.
     */
    private fun updateVolume(volume: TvRemotePlayer.TvVolume?) {
        val s = session ?: return
        if (volume == null) {
            if (volumeProvider != null) {
                volumeProvider = null
                s.setPlaybackToLocal(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            }
            return
        }
        val max = (1f / volume.step).roundToInt().coerceAtLeast(1)
        val current = (volume.level * max).roundToInt().coerceIn(0, max)
        val existing = volumeProvider
        if (existing != null && existing.maxVolume == max) {
            existing.currentVolume = current
            return
        }
        val provider = object : VolumeProvider(VOLUME_CONTROL_ABSOLUTE, max, current) {
            override fun onSetVolumeTo(volume: Int) {
                currentVolume = volume
                player?.setTvVolume(volume.toFloat() / max)
            }

            override fun onAdjustVolume(direction: Int) {
                val p = player ?: return
                val muted = p.tvVolume.value?.muted == true
                when (direction) {
                    AudioManager.ADJUST_RAISE -> p.adjustTvVolume(1)
                    AudioManager.ADJUST_LOWER -> p.adjustTvVolume(-1)
                    AudioManager.ADJUST_TOGGLE_MUTE -> p.toggleTvMute()
                    AudioManager.ADJUST_MUTE -> if (!muted) p.toggleTvMute()
                    AudioManager.ADJUST_UNMUTE -> if (muted) p.toggleTvMute()
                }
            }
        }
        volumeProvider = provider
        s.setPlaybackToRemote(provider)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foreground) {
            // startForegroundService 之后要尽快 startForeground, 先用手上的样子画一版
            val p = TvRemoteNowPlaying.player.value
            val started = runCatching {
                ServiceCompat.startForeground(
                    this, NOTIFICATION_ID, buildNotification(p?.state?.value?.playWhenReady == true),
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
                )
            }.onFailure { logger.warn(it) { "Failed to start the TV remote media service" } }.isSuccess
            if (!started) {
                stopSelf()
                return START_NOT_STICKY
            }
            foreground = true
        }
        when (intent?.action) {
            ACTION_PLAY -> player?.play()
            ACTION_PAUSE -> player?.pause()
            ACTION_REWIND -> player?.skip(-SKIP_MILLIS)
            ACTION_FORWARD -> player?.skip(SKIP_MILLIS)
            ACTION_PREVIOUS -> player?.stepEpisode(-1)
            ACTION_NEXT -> player?.stepEpisode(1)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        session?.release()
        session = null
        super.onDestroy()
    }

    private fun update(p: TvRemotePlayer, snapshot: TvPlayerSnapshot?, state: PlayerState) {
        val s = session ?: return
        val playing = state.playWhenReady
        val cover = art
        val text = label
        s.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, text?.title.orEmpty())
                .putString(MediaMetadata.METADATA_KEY_ARTIST, text?.subtitle.orEmpty())
                .putLong(MediaMetadata.METADATA_KEY_DURATION, p.mediaProperties.value?.durationMillis ?: 0L)
                .apply { if (cover != null) putBitmap(MediaMetadata.METADATA_KEY_ART, cover) }
                .build(),
        )
        val code = when {
            state.mediaStatus == MediaStatus.Idle -> PlaybackState.STATE_CONNECTING
            state.isBuffering || state.mediaStatus == MediaStatus.Opening -> PlaybackState.STATE_BUFFERING
            playing -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        s.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SKIP_TO_NEXT,
                )
                .addCustomAction(PlaybackState.CustomAction.Builder(ACTION_REWIND, skipLabels.first, AndroidR.drawable.ic_media_rew).build())
                .addCustomAction(PlaybackState.CustomAction.Builder(ACTION_FORWARD, skipLabels.second, AndroidR.drawable.ic_media_ff).build())
                .setState(code, p.currentPositionMillis.value, if (state.isPlaying) snapshot?.speed ?: 1f else 0f)
                .build(),
        )
        val key = listOf(text?.title, text?.subtitle, playing, cover)
        if (key != shown && foreground) {
            shown = key
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(playing))
        }
    }

    /** 安卓 13 起系统媒体控件上那两颗自定义按钮 (快退 / 快进, 见 onCustomAction) 的名字 (读屏念的) */
    private val skipLabels: Pair<String, String> by lazy {
        val seconds = (SKIP_MILLIS / 1000).toInt()
        runBlocking {
            getStringOffMain(Lang.playback_session_rewind_seconds, seconds) to getStringOffMain(Lang.subject_episode_fast_forward_seconds, seconds)
        }
    }

    private fun buildNotification(playing: Boolean): Notification {
        val (title, onTv) = runBlocking { getStringOffMain(Lang.touch_phone_remote_title) to getStringOffMain(Lang.touch_phone_remote_on_tv) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL_ID, title, NotificationManager.IMPORTANCE_LOW))
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        builder
            .setSmallIcon(PlatformR.drawable.ic_system_notification)
            .setContentTitle(label?.title?.takeIf { it.isNotBlank() } ?: onTv)
            .setContentText(label?.subtitle.orEmpty())
            .setSubText(onTv)
            .setContentIntent(openAppIntent())
            .apply { art?.let { setLargeIcon(it) } }
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            // 安卓 13 以前通知上画这几颗 (13 起系统照 MediaSession 画); 收起时只留中间三颗
            .addAction(action(AndroidR.drawable.ic_media_previous, ACTION_PREVIOUS))
            .addAction(action(AndroidR.drawable.ic_media_rew, ACTION_REWIND))
            .addAction(
                if (playing) action(AndroidR.drawable.ic_media_pause, ACTION_PAUSE) else action(AndroidR.drawable.ic_media_play, ACTION_PLAY),
            )
            .addAction(action(AndroidR.drawable.ic_media_ff, ACTION_FORWARD))
            .addAction(action(AndroidR.drawable.ic_media_next, ACTION_NEXT))
        session?.let { builder.setStyle(Notification.MediaStyle().setMediaSession(it.sessionToken).setShowActionsInCompactView(1, 2, 3)) }
        return builder.build()
    }

    private fun action(icon: Int, action: String): Notification.Action {
        val intent = PendingIntent.getService(
            this, action.hashCode(), Intent(this, TvRemoteMediaService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Action.Builder(Icon.createWithResource(this, icon), action, intent).build()
    }

    private fun openAppIntent(): PendingIntent? {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        return PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /**
     * 封面解成长边不大于 [ART_MAX_PX] 的位图 (媒体会话的元数据过 binder, 图太大会整条发不出去); 解不出来时 null。
     * 先按 2 的倍数缩着解 (省内存, 解出来不小于 [ART_MAX_PX]), 还大的再按比例缩到 [ART_MAX_PX]。
     */
    private fun decodeArt(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= ART_MAX_PX) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val longest = maxOf(decoded.width, decoded.height)
        if (longest <= ART_MAX_PX) return decoded
        val scale = ART_MAX_PX.toFloat() / longest
        val width = (decoded.width * scale).roundToInt().coerceAtLeast(1)
        val height = (decoded.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(decoded, width, height, true).also { if (it !== decoded) decoded.recycle() }
    }

    companion object {
        private val logger = logger<TvRemoteMediaService>()
        private const val CHANNEL_ID = "tv_remote_playback"
        private const val NOTIFICATION_ID = 41895
        private const val SKIP_MILLIS = 10_000L
        private const val ART_MAX_PX = 512
        private const val ACTION_PLAY = "izuko.tvremote.PLAY"
        private const val ACTION_PAUSE = "izuko.tvremote.PAUSE"
        private const val ACTION_REWIND = "izuko.tvremote.REWIND"
        private const val ACTION_FORWARD = "izuko.tvremote.FORWARD"
        private const val ACTION_PREVIOUS = "izuko.tvremote.PREVIOUS"
        private const val ACTION_NEXT = "izuko.tvremote.NEXT"

        /** [activity] 在前台期间, 一有接着电视的播放器就起服务 (服务自己在播放器没了时停). */
        fun follow(activity: ComponentActivity) {
            val app = activity.applicationContext
            activity.lifecycleScope.launch {
                activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    TvRemoteNowPlaying.player.filterNotNull().collect { start(app) }
                }
            }
        }

        private fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, TvRemoteMediaService::class.java)) }
                .onFailure { logger.warn(it) { "Failed to start the TV remote media service" } }
        }
    }
}
