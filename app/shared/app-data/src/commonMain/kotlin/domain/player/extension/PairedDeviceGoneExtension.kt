/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.player.extension

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.domain.episode.EpisodeSession
import me.him188.ani.app.domain.tvremote.TvDownloadedMedia
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.downloadsConsole
import me.him188.ani.app.videoplayer.link.PlaybackLinks
import me.him188.ani.app.videoplayer.link.RefreshablePlaybackLink
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.koin.core.Koin
import org.openani.mediamp.PlayerState
import org.openani.mediamp.features.Buffering
import org.openani.mediamp.source.MediaData
import org.openani.mediamp.source.UriMediaData
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * 正从配对的设备 (见 [TvDownloadedMedia]) 播着时留意那台还在不在: 平板切到别的应用十来秒就被系统冻住, 电视会休眠.
 * 不在了就把正在播的这条记成接不上 ([RefreshablePlaybackLink.markUnreachable]), 之后同别的源断流一样趁缓冲还在播换源
 * (见 [PlaybackFailureRecovery.trackPlayback]). 不等播放器自己发现: 被冻住的设备收下连接却不回话, 播放器一次等 8 秒、试四次才报错,
 * 每跳转一次又从头算.
 *
 * 只在要播、而缓冲没往前涨时才问 (还在涨说明那台正在给), 连着两次没回话、缓冲也没涨才算不在, 那台只是忙、答得慢时不会认错.
 * 它又回话时撤销, 还没换走的接着从它播.
 *
 * @param mediaData 播放器里那条
 * @param bufferedPositionMillis 缓冲到哪了, 播放器不报时为 `null`
 * @param device 选中的资源来自配对的设备时, 问那台在不在 (最多等给的时长) 的办法; 不是时为 `null`
 */
class PairedDeviceGoneExtension(
    private val mediaData: Flow<MediaData?>,
    private val state: Flow<PlayerState>,
    private val bufferedPositionMillis: suspend () -> Long?,
    private val device: suspend () -> (suspend (timeout: Duration) -> Boolean)?,
) : PlayerExtension("PairedDeviceGone") {
    override fun onStart(episodeSession: EpisodeSession, backgroundTaskScope: ExtensionBackgroundTaskScope) {
        backgroundTaskScope.launch("PairedDeviceGone") { watchPlayback() }
    }

    internal suspend fun watchPlayback() {
        mediaData.collectLatest { data ->
            val link = (data as? UriMediaData)?.let { PlaybackLinks.of(it.uri) } ?: return@collectLatest
            watch(link, device() ?: return@collectLatest)
        }
    }

    private suspend fun watch(link: RefreshablePlaybackLink, isAround: suspend (timeout: Duration) -> Boolean) {
        var marked = false
        while (true) {
            state.first { it.playWhenReady }
            val before = bufferedPositionMillis()
            // 转圈时马上问
            val waiting = withTimeoutOrNull(CHECK_INTERVAL) { state.first { it.playWhenReady && it.isBuffering } } != null
            if (!waiting && bufferedPositionMillis() != before) continue

            if (isAround(FIRST_TIMEOUT) || isAroundAfterAll(isAround)) {
                if (marked) {
                    marked = false
                    logger.info { "The paired device being played from is back" }
                    link.markReachable()
                }
            } else if (!link.unreachable.value) {
                marked = true
                logger.info { "The paired device being played from is gone, marking its link unreachable" }
                link.markUnreachable()
            }
            delay(MIN_GAP)
        }
    }

    /** 第一次没回话: 隔一下再问一次, 这期间缓冲往前涨了也算在 */
    private suspend fun isAroundAfterAll(isAround: suspend (timeout: Duration) -> Boolean): Boolean {
        val before = bufferedPositionMillis()
        delay(SECOND_DELAY)
        return isAround(SECOND_TIMEOUT) || bufferedPositionMillis() != before
    }

    companion object : EpisodePlayerExtensionFactory<PairedDeviceGoneExtension> {
        private val logger = logger<PairedDeviceGoneExtension>()

        /** 照常放着时隔这么久看一次缓冲涨了没有 */
        internal val CHECK_INTERVAL = 5.seconds

        /** 一直在转圈时, 问完一轮隔这么久再问 */
        private val MIN_GAP = 1.seconds

        internal val FIRST_TIMEOUT = 2.seconds
        private val SECOND_DELAY = 500.milliseconds
        internal val SECOND_TIMEOUT = 3.seconds

        /** 这么久以内有过来往就算在, 不另外问 */
        private val JUST_MET = 2.seconds

        override fun create(context: PlayerExtensionContext, koin: Koin): PairedDeviceGoneExtension {
            val link = koin.getOrNull<TvRemoteLink>()
            return PairedDeviceGoneExtension(
                mediaData = context.player.mediaData,
                state = context.player.state,
                bufferedPositionMillis = { context.player.features[Buffering]?.bufferedPositionMillis?.first() },
                device = {
                    val media = context.sessionFlow.first().fetchSelectFlow.first()?.mediaSelector?.selected?.value
                    val tv = media?.let(TvDownloadedMedia::refOf)?.tv
                    if (link == null || tv == null) null
                    // 播着时在这台上删掉了它: 不归这里管
                    else { timeout -> link.downloadsConsole(tv)?.isAround(within = JUST_MET, timeout = timeout) ?: true }
                },
            )
        }
    }
}
