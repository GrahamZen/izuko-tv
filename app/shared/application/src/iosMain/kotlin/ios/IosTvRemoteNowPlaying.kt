/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

@file:OptIn(ExperimentalForeignApi::class)

package me.him188.ani.app.ios

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.tvremote.TvNowPlayingLabel
import me.him188.ani.app.domain.tvremote.TvPlayerSnapshot
import me.him188.ani.app.domain.tvremote.TvRemoteNowPlaying
import me.him188.ani.app.domain.tvremote.TvRemoteNowPlayingCard
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.ui.foundation.getStringOffMain
import org.openani.mediamp.PlayerState
import platform.AVFAudio.AVAudioPlayer
import platform.Foundation.NSData
import platform.Foundation.dataWithBytes
import platform.MediaPlayer.MPMediaItemArtwork

/**
 * 手机遥控电视 (docs/contributing/code/tv-remote.md) 在 iPhone 上的控制中心与锁屏控件: 有接着电视的播放器 ([TvRemoteNowPlaying]) 时,
 * 「正在播放」写番名、集与封面 (写哪一集、封面从哪来见 [TvRemoteNowPlayingCard], 安卓的媒体通知同一份) 和进度、倍速,
 * 播放暂停、前后跳 10 秒、拖进度条、上一集 / 下一集 (耳机、车载上的上一首 / 下一首) 都发给电视, 同网页控制台的锁屏控件.
 *
 * 系统只把正在出声的应用放进控制中心, 所以这期间循环放一段无声的音频 ([SilentLoop]); 应用的音频会话启动时就是「播放」类 (见 AniIos),
 * Info.plist 里有后台音频, 退到后台也接着放、接着读电视的状态. 系统按应用此刻在不在出声画播放 / 暂停键, 所以无声音频跟着电视走:
 * 电视暂停时它也暂停 (控制中心里那颗换成「播放」, 点了发播放), 电视要放时它接着放. 暂停期间退到后台的, 系统过一会儿挂起应用、不再读电视,
 * 点控制中心的键时系统叫起应用来处理. 播放器没了就停、清掉「正在播放」、撤掉各个按钮的处理.
 */
internal fun startIosTvRemoteNowPlaying(scope: CoroutineScope) {
    scope.launch(Dispatchers.Main) {
        TvRemoteNowPlaying.player.collectLatest { player ->
            if (player == null) {
                IosTvRemoteControls.detach()
                return@collectLatest
            }
            IosTvRemoteControls.attach(player)
            // 这一个播放器的几样一起跟着它走: 换了播放器或没了 collectLatest 取消这一块, 里面的都停
            coroutineScope {
                launch {
                    TvRemoteNowPlayingCard.label(player) { res, args -> getStringOffMain(res, *args) }.collect { label ->
                        IosTvRemoteControls.label = label
                        IosTvRemoteControls.update(player, player.snapshot.value, player.state.value)
                    }
                }
                launch {
                    player.nowPlayingArt.collect { bytes ->
                        IosTvRemoteControls.artwork = bytes?.toNowPlayingArtwork()
                        IosTvRemoteControls.update(player, player.snapshot.value, player.state.value)
                    }
                }
                launch {
                    // 进度由系统按倍速往前推, 隔一会儿校一次 (长轮询时电视没变化就没有新的读数)
                    while (true) {
                        delay(RESYNC_MILLIS)
                        IosTvRemoteControls.update(player, player.snapshot.value, player.state.value)
                    }
                }
                combine(player.snapshot, player.state) { snapshot, state -> snapshot to state }.collect { (snapshot, state) ->
                    IosTvRemoteControls.update(player, snapshot, state)
                }
            }
        }
    }
}

private const val RESYNC_MILLIS = 5_000L

/** 遥控电视时的「正在播放」: 按钮发给电视, 系统控件的公共部分见 [IosNowPlayingControls] */
private object IosTvRemoteControls {
    private var player: TvRemotePlayer? = null

    fun attach(p: TvRemotePlayer) {
        if (player === p) return
        player = p
        artwork = null
        label = null
        IosNowPlayingControls.attach(
            p,
            IosNowPlayingControls.Actions(
                // 无声音频当场跟上 (暂停着被挂起的应用此刻刚被叫起来, 接着放才不会又被挂起)
                play = {
                    SilentLoop.resume()
                    p.play()
                },
                pause = {
                    SilentLoop.pause()
                    p.pause()
                },
                playing = { p.state.value.playWhenReady },
                skip = { p.skip(it) },
                seekTo = { p.seekTo(it) },
                stepEpisode = { p.stepEpisode(it) },
            ),
        )
        SilentLoop.start()
    }

    fun detach() {
        val p = player ?: return
        player = null
        artwork = null
        label = null
        IosNowPlayingControls.detach(p)
        SilentLoop.stop()
    }

    /** 封面 ([TvRemotePlayer.nowPlayingArt]); 还没取到 / 没有时不放. */
    var artwork: MPMediaItemArtwork? = null

    /** 番名与集 ([TvRemoteNowPlayingCard.label]); 还没算出来时空着 */
    var label: TvNowPlayingLabel? = null

    fun update(p: TvRemotePlayer, snapshot: TvPlayerSnapshot?, state: PlayerState) {
        if (p !== player) return
        // 系统照应用在不在出声画播放 / 暂停键: 电视要放 (含缓冲中) 才放
        if (state.playWhenReady) SilentLoop.resume() else SilentLoop.pause()
        IosNowPlayingControls.show(
            p,
            IosNowPlayingControls.Info(
                title = label?.title.orEmpty(),
                subtitle = label?.subtitle.orEmpty(),
                positionMillis = p.currentPositionMillis.value,
                durationMillis = p.mediaProperties.value?.durationMillis,
                rate = if (state.isPlaying) (snapshot?.speed ?: 1f).toDouble() else 0.0,
                artwork = artwork,
            ),
        )
    }
}

/**
 * 循环放的一段无声音频 (1 秒 8 kHz 单声道 16 位的 WAV, 全零): 只为让系统把本应用当作「正在播放」的那个,
 * 控制中心与锁屏才显示、才把按钮交给它.
 */
private object SilentLoop {
    private var player: AVAudioPlayer? = null

    fun start() {
        if (player != null) return
        val wav = silentWav()
        val data = wav.usePinned { NSData.dataWithBytes(it.addressOf(0), wav.size.convert()) }
        player = AVAudioPlayer(data = data, error = null).apply {
            numberOfLoops = -1
            prepareToPlay()
            play()
        }
    }

    /** 跟着电视暂停 (控制中心里的键随之换成「播放」). */
    fun pause() {
        player?.takeIf { it.playing }?.pause()
    }

    /** 跟着电视接着放. */
    fun resume() {
        player?.takeUnless { it.playing }?.play()
    }

    fun stop() {
        player?.stop()
        player = null
    }

    private fun silentWav(): ByteArray {
        val sampleRate = 8000
        val samples = sampleRate // 1 秒
        val dataSize = samples * 2
        val out = ByteArray(44 + dataSize)
        fun putString(offset: Int, s: String) = s.forEachIndexed { i, c -> out[offset + i] = c.code.toByte() }
        fun putInt(offset: Int, v: Int) {
            for (i in 0 until 4) out[offset + i] = (v shr (8 * i)).toByte()
        }
        fun putShort(offset: Int, v: Int) {
            out[offset] = v.toByte()
            out[offset + 1] = (v shr 8).toByte()
        }
        putString(0, "RIFF")
        putInt(4, 36 + dataSize)
        putString(8, "WAVE")
        putString(12, "fmt ")
        putInt(16, 16)
        putShort(20, 1) // PCM
        putShort(22, 1) // 单声道
        putInt(24, sampleRate)
        putInt(28, sampleRate * 2)
        putShort(32, 2)
        putShort(34, 16)
        putString(36, "data")
        putInt(40, dataSize)
        return out
    }
}
