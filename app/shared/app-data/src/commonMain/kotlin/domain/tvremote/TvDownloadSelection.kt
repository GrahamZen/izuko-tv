/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.domain.media.continuation.candidatesOf
import me.him188.ani.app.domain.media.fetch.MediaFetchSession
import me.him188.ani.app.domain.media.fetch.MediaSourceFetchState
import me.him188.ani.app.domain.media.selector.LanSourceWait
import me.him188.ani.app.domain.media.selector.MediaSelector
import me.him188.ani.app.domain.media.selector.MediaSourceSelectionSnapshot
import me.him188.ani.datasources.api.Media
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.time.Duration.Companion.seconds

/**
 * 选源时紧跟缓存的一步 (顺序见 SourceSelectionExtension): 配对的电视上下好了这一集就播它, 先于这部番的播放线索 ——
 * 同本机下完的缓存, 是用户自己下好的, 不受正在看哪个版本影响, 也不改线索。
 *
 * 切集时电视的答复多半已经在手上 (查询会话按条目复用, 一次给全部的集); 刚打开播放页时等电视答完, 几台里有一台给了就不等别的。
 * 连不上的电视由数据源很快算查失败 (见 [TvDownloadsMediaSource]), 最近查失败过的不等 ([LanSourceWait])。
 *
 * @return 选上了
 */
internal suspend fun selectTvDownload(session: MediaFetchSession, selector: MediaSelector): Boolean {
    val sources = session.mediaSourceResults.filter { TvDownloadedMedia.isSource(it.mediaSourceId) }
    if (sources.isEmpty() || selector.selected.value != null) return false
    var found: Media? = null
    withTimeoutOrNull(LanSourceWait.CAP) {
        // 数据源有人收着结果才查
        combine(
            sources.map { source ->
                combine(source.state, source.results) { state, results ->
                    MediaSourceSelectionSnapshot(source.mediaSourceId, source.kind, state, results, source.location)
                }
            },
        ) { it.toList() }.first { answers ->
            LanSourceWait.observe(answers)
            if (selector.selected.value != null) return@first true
            if (answers.any { it.state is MediaSourceFetchState.Succeed }) {
                found = candidatesOf(session, selector, SELECTOR_TIMEOUT)?.firstOrNull(TvDownloadedMedia::isFrom)
            }
            found != null || LanSourceWait.pending(answers).isEmpty()
        }
    }
    val media = found ?: return false
    if (selector.selectAutomatically(media, expectedSelection = null) == null) return false
    logger.info { "Selected the file downloaded on the TV: ${media.mediaId}" }
    return true
}

/** 等选源器准备好 (知道是哪一集) 最多这么久 */
private val SELECTOR_TIMEOUT = 3.seconds

private val logger = logger("TvDownloadSelection")
