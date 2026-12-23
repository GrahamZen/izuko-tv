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

import androidx.compose.runtime.snapshotFlow
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import androidx.compose.ui.text.intl.Locale
import kotlinx.coroutines.flow.first
import me.him188.ani.app.data.models.preference.NsfwMode
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.data.network.matchToEpisodes
import me.him188.ani.app.data.network.toTmdbLanguage
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.data.repository.subject.SubjectNsfw
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.nowplaying.fetchNowPlayingImage
import me.him188.ani.app.domain.tvremote.TvRemoteNowPlaying
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.playback.RetainedPlaybackSessionInfo
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.playback_history_episode_label
import me.him188.ani.app.ui.subject.episode.LocalNowPlaying
import me.him188.ani.app.ui.subject.episode.RetainedPlaybackSessionHolder
import me.him188.ani.datasources.api.toLocalDateOrNull
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.features.PlaybackSpeed
import platform.MediaPlayer.MPMediaItemArtwork

private val logger = logger("IosLocalNowPlaying")

/**
 * 本机播放在 iPhone 控制中心与锁屏上的「正在播放」: 跟着根上的会话 ([LocalNowPlaying]: 播放页与退出播放页后保留着的那一个),
 * 写番名、第几集、封面、进度与倍速; 播放暂停、前后跳 10 秒、拖进度条 (含耳机、车载上的播放键) 都作用在这台设备的播放器上。
 * 播放 / 暂停经持有者 ([RetainedPlaybackSessionHolder.setPlayingFromSystem]), 收起的会话照常出来。
 *
 * 播放器 (AVPlayer) 自己在出声, 系统本来就把应用当作正在播放的那个, 不用另放无声音频。遥控电视的会话不归这里:
 * 那时系统控件跟着电视 (IosTvRemoteNowPlaying), 这里撤掉。没有会话 (关掉了小窗) 时清掉「正在播放」、撤掉按钮的处理。
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun startIosLocalNowPlaying(scope: CoroutineScope) {
    scope.launch(Dispatchers.Main) {
        combine(LocalNowPlaying.holder, TvRemoteNowPlaying.player) { holder, remote -> holder.takeIf { remote == null } }
            .flatMapLatest { holder ->
                if (holder == null) flowOf(null)
                else snapshotFlow { holder.currentViewModel?.player?.let { player -> Triple(holder, player, holder.session) } }
            }
            .collectLatest { current ->
                val (holder, player, info) = current ?: run {
                    IosLocalControls.detach()
                    return@collectLatest
                }
                if (player is TvRemotePlayer || info == null) {
                    IosLocalControls.detach()
                    return@collectLatest
                }
                IosLocalControls.attach(holder, player)
                IosLocalControls.title = info.subjectTitle
                IosLocalControls.subtitle = info.episodeSort.takeIf { it.isNotBlank() }
                    ?.let { getStringOffMain(Lang.playback_history_episode_label, it) }.orEmpty()
                // 换集时新图到之前留着同一部番的上一张 (同遥控电视时那张)
                if (IosLocalControls.artworkSubject != info.subjectId) {
                    IosLocalControls.artwork = null
                    IosLocalControls.artworkSubject = info.subjectId
                }
                IosLocalControls.update(player)
                // 这一个播放器的几样一起跟着它走: 换了播放器 (切集、换会话、停了) collectLatest 取消这一块, 里面的都停
                coroutineScope {
                    launch {
                        showArtwork(info) { art ->
                            IosLocalControls.artwork = art
                            IosLocalControls.update(player)
                        }
                    }
                    launch {
                        // 进度由系统按倍速往前推, 隔一会儿校一次 (拖动、卡顿后对得上)
                        while (true) {
                            delay(RESYNC_MILLIS)
                            IosLocalControls.update(player)
                        }
                    }
                    combine(player.state, player.mediaProperties) { _, _ -> }.collect { IosLocalControls.update(player) }
                }
            }
    }
}

/**
 * 锁屏上的图, 同遥控电视时那张 (TvRemoteNowPlayingCard.artwork, 电视那边由 RemoteEpisodeArt 查): 这一集的 TMDB 剧照, 没有就整部的横图,
 * 都只查本机缓存 (播放页、详情页自己会查进去); 两样都还没有时先放这部番的封面, 隔 [ART_RETRY_MILLIS] 再查, 至多 [ART_ATTEMPTS] 次
 * (刚进播放页时那边可能还在查)。取到一张就交给 [show]; NSFW 作品照本机的设置 (SubjectNsfw), 不是「显示」就不放。
 */
private suspend fun showArtwork(info: RetainedPlaybackSessionInfo, show: (MPMediaItemArtwork) -> Unit) {
    if (SubjectNsfw.modeOf(info.subjectId) != NsfwMode.DISPLAY) return
    var coverShown = false
    repeat(ART_ATTEMPTS) { attempt ->
        episodeArtUrls(info.subjectId, info.episodeId).firstNotNullOfOrNull { fetchNowPlayingImage(it)?.toNowPlayingArtwork() }?.let {
            show(it)
            return
        }
        if (!coverShown) {
            coverShown = true
            info.coverUrl.takeIf { it.isNotBlank() }?.let { fetchNowPlayingImage(it)?.toNowPlayingArtwork() }?.let(show)
        }
        // 最后一次也没查到就不再等
        if (attempt < ART_ATTEMPTS - 1) delay(ART_RETRY_MILLIS)
    }
}

/** 这一集的剧照与整部的横图 (w1280, 同电视给手机的那两张), 只查缓存; 都没有时空表 */
private suspend fun episodeArtUrls(subjectId: Int, episodeId: Int): List<String> {
    val tmdb = GlobalKoin.get<TmdbImageService>()
    // 同各页取剧照的语言: 剧照缓存按抓取语言记
    val language = (GlobalKoin.get<SettingsRepository>().uiSettings.flow.first().appLanguage ?: Locale.current).toTmdbLanguage()
    val still = tmdb.peekCachedEpisodeStills(subjectId, language)?.let { stills ->
        // 读这部番的资料出错 (本机没缓存又连不上、条目访问不到) 只当没有剧照: 别让异常带停同一个作用域里的锁屏控件更新
        val collection = try {
            GlobalKoin.get<SubjectCollectionRepository>().subjectCollectionFlow(subjectId).first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Could not read subject $subjectId for its episode still" }
            null
        }
        collection?.let { stills.matchToEpisodes(it.episodes, it.subjectInfo.airDate.toLocalDateOrNull()?.toString())[episodeId]?.stillUrl }
    }
    val backdrop = tmdb.peekCachedBackdropUrl(subjectId)
    return listOfNotNull(still, backdrop).distinct().map { it.replace(TMDB_SIZE_SEGMENT, "/t/p/w1280/") }
}

private const val RESYNC_MILLIS = 5_000L
private const val ART_ATTEMPTS = 4
private const val ART_RETRY_MILLIS = 10_000L
private val TMDB_SIZE_SEGMENT = Regex("""/t/p/[^/]+/""")

/** 本机播放时的「正在播放」: 按钮作用在这台设备的播放器上, 系统控件的公共部分见 [IosNowPlayingControls] */
private object IosLocalControls {
    private var player: MediampPlayer? = null

    /** 番名 */
    var title: String = ""

    /** 第几集; 还不知道时空 */
    var subtitle: String = ""

    /** 锁屏上的图 (见 showArtwork); 还没取到 / 没有时不放 */
    var artwork: MPMediaItemArtwork? = null

    /** [artwork] 是哪部番的: 同一部番换集时留着上一张, 等新图到 */
    var artworkSubject: Int? = null

    fun attach(holder: RetainedPlaybackSessionHolder, p: MediampPlayer) {
        if (player === p) return
        player = p
        IosNowPlayingControls.attach(
            p,
            IosNowPlayingControls.Actions(
                play = { holder.setPlayingFromSystem(true) },
                pause = { holder.setPlayingFromSystem(false) },
                playing = { p.state.value.playWhenReady },
                skip = { p.skip(it) },
                seekTo = { p.seekTo(it) },
            ),
        )
    }

    fun detach() {
        val p = player ?: return
        player = null
        artwork = null
        artworkSubject = null
        title = ""
        subtitle = ""
        IosNowPlayingControls.detach(p)
    }

    fun update(p: MediampPlayer) {
        if (p !== player) return
        val state = p.state.value
        val speed = p.features[PlaybackSpeed]?.value ?: 1f
        IosNowPlayingControls.show(
            p,
            IosNowPlayingControls.Info(
                title = title,
                subtitle = subtitle,
                positionMillis = p.currentPositionMillis.value,
                durationMillis = p.mediaProperties.value?.durationMillis,
                rate = if (state.isPlaying) speed.toDouble() else 0.0,
                artwork = artwork,
            ),
        )
    }
}
