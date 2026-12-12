/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.player.extension

import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import me.him188.ani.app.domain.episode.EpisodeSession
import me.him188.ani.app.domain.media.selection.TorrentInfoEase
import me.him188.ani.app.domain.media.selection.easiestTorrentOf
import me.him188.ani.app.domain.media.selection.torrentInfoEaseOf
import me.him188.ani.app.domain.player.VideoLoadingState
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.koin.core.Koin

/**
 * 选上的是裸磁力 (只有 btih, [TorrentInfoEase.BARE_MAGNET]) 而还没播起来 (还在取种子信息) 时: 各数据源照常一起查,
 * 哪个站交回了同一个种子、带 .torrent 或带 tracker 的那条, 当场换过去接着播 ([easiestTorrentOf]), 不管裸磁力已经等了多久.
 * 各站都答完、哪里都没有更好的就一直等它 (播放器的提示写明只有磁力链接、在从 BT 网络取种子信息).
 * 只换取种子的那一条 (同一个发布), 自动选上的不改选源偏好、记住的源与播放线索 (BT 线索认字幕组、分辨率、字幕语言, 不认站).
 */
class BareMagnetSwapExtension(
    private val context: PlayerExtensionContext,
) : PlayerExtension("BareMagnetSwap") {
    override fun onStart(episodeSession: EpisodeSession, backgroundTaskScope: ExtensionBackgroundTaskScope) {
        backgroundTaskScope.launch("BareMagnetSwap") {
            episodeSession.fetchSelectFlow.collectLatest { bundle ->
                if (bundle == null) return@collectLatest
                val selector = bundle.mediaSelector
                combine(selector.selected, selector.filteredCandidatesMedia, context.videoLoadingStateFlow) { selected, candidates, loading ->
                    Triple(selected, candidates, loading)
                }.collect { (selected, candidates, loading) ->
                    if (selected == null || torrentInfoEaseOf(selected) != TorrentInfoEase.BARE_MAGNET) return@collect
                    // 播起来了 (文件找到了, 种子信息已经有了): 不换
                    if (loading is VideoLoadingState.Succeed) return@collect
                    val easier = easiestTorrentOf(selected, candidates)
                    if (easier == selected) return@collect
                    if (selector.selectAutomatically(easier, expectedSelection = selected) != null) {
                        logger.info { "Bare magnet ${selected.mediaId} was still getting the torrent info, switched to the same torrent with a torrent file or trackers: ${easier.mediaId}" }
                    }
                }
            }
        }
    }

    companion object : EpisodePlayerExtensionFactory<BareMagnetSwapExtension> {
        private val logger = logger<BareMagnetSwapExtension>()

        override fun create(context: PlayerExtensionContext, koin: Koin): BareMagnetSwapExtension = BareMagnetSwapExtension(context)
    }
}
