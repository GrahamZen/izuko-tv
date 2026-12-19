/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.download.supervisor.DownloadProblem
import me.him188.ani.app.domain.media.download.supervisor.DownloadRequest
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.datasources.api.Media

/** 此刻要交给下载那边的一条: 第 [episodeId] 集照 [request] 下 ([reason] 记进决定日志); 带着当前请求的编号 (编号变了同一条资源也算新的一回, D1) */
data class WantRequest(val episodeId: Int, val request: DownloadRequest, val reason: String)

/** 这一部此刻要交的请求 ([submit]: 交过的、一样的也在里面, 下载那边照旧) 与要撤回的集 ([withdraw]) */
internal class EpisodeRequests(val submit: List<WantRequest>, val withdraw: Set<Int>)

/**
 * 这一部此刻交给下载那边的 (产品设计 §7.4 D1 / D2, 每一轮照 7.1a 重新判). 引擎只交请求、撤回自己的; 停哪一份、删哪一份、替换由下载那边办:
 * 新交的换了资源就顶替旧的 (旧的没下完的停下删掉、下好的留着); 撤回的没下完的停下删掉、下好的留着.
 *
 * - D2 J2 说不下的集撤回.
 * - D1 J2 说要下的集照这次要的资源 ([EpisodeView.wantedMediaId]: 你挑的、用的那一路查到的、为此刻用的那一路替你挑的) 交; 要 (换) 的带你确认换掉的那几份
 *   (R6.1a, 新的下好了只删它们). 订阅那一份已经是要的那一条、或已经下好了 (不是要换的) 的不另交.
 * - 你挑的那条下不成、提醒过的 (J6.4): 那一份留着接着等, 不交也不撤.
 * - 手上一份别的资源没下完: 出错的照新的顶替; 卡着的 ([EpisodeView.leftDownloading]: 停滞、拿不到种子信息, 下不成以后再挑到还没动的) 新请求带上它
 *   ([DownloadRequest.handsOver]): 新的那一份建起来以后才停下删掉, 新的建不成也留着; 在动的、正常在下的不换, 它下好照常交付 (你亲手挑的照换).
 * - 这次没有要的资源 (版本换了还没查到、那一条失效了): 手上那一份没下完、没出错的接着下, 别的撤回.
 * - J1.2 开关了下载 (或已经是自动时又选了「自动」), 照此刻那一套重挑还没挑定 ([regroupPending]): 新的自动下载先不交 (你挑的照交; 交过的、在下的照旧).
 * - 下载列表读出来以前什么都不交、不撤 (E13: 看不到本机那一份, 不凭「没有那一份」办).
 *
 * 资源手里还没有的 (重启后、查到的那条还没认回来) 先不交, 等认回来 (见 [needsOf]); 交过同一条的照旧.
 */
internal fun requestsOf(input: RuleInput, now: Long): EpisodeRequests {
    if (!input.settings.enabled || !input.downloadsRead) return EpisodeRequests(emptyList(), emptySet())
    val submit = ArrayList<WantRequest>()
    val withdraw = HashSet<Int>()
    for (view in input.episodeViews(now)) {
        val requested = view.requested
        val record = view.record
        // D2
        if (!view.wanted) {
            if (requested != null) withdraw += view.episodeId
            continue
        }
        val userPicked = view.userPicked
        // J6.4 你挑的那条下不成、提醒过: 那一份或交过的请求还在就留着接着等, 不换不撤 (那一份没了、撤回过、换了电视的照常再交)
        val failedPick = userPicked != null && view.request.trouble?.let { it.kind == TroubleKind.FAILED && it.mediaId == userPicked.mediaId } == true
        val pickHeld = view.ownCopyIs(userPicked?.mediaId) || view.requestedNow?.let { it.mediaId == userPicked?.mediaId && !it.copyGone } == true
        if (failedPick && pickHeld) continue
        val mediaId = view.wantedMediaId
        val replacing = record.state == EpisodeState.REPLACE
        val copy = view.ownCopy
        // 那一份已经是要的那一条 (同一条资源照 T12a 认; 交的是当前请求的; 旧请求交的同一条照新请求再交, 编号变了算新的一回, 7.1b)、或已经下好了 (不是要换的): 不另交
        val sameRequest = view.requested == null || view.requestedNow != null
        if (copy != null && (view.ownCopyIs(mediaId) && sameRequest || copy.finished && !replacing)) continue
        val failed = copy?.problem is DownloadProblem.Failed
        val left = copy?.takeIf { view.leftDownloading }
        if (mediaId == null) {
            // 这次没有要的资源: 手上那一份没下完、没出错的接着下 (在动的、卡着等替换的); 出错的、还没建的撤回
            if (copy != null && !copy.finished && !failed) continue
            if (requested != null) withdraw += view.episodeId
            continue
        }
        // 手上一份别的资源在动、正常在下 (没卡着、没出错): 不换, 它下好照常交付; 你亲手挑的照换
        if (copy != null && !copy.finished && !failed && left == null && userPicked?.mediaId != mediaId) continue
        // J1.2 照此刻那一套重挑还没挑定: 新的自动下载先不交 (交过同一条的照旧)
        if (userPicked == null && input.regroupPending && requested?.mediaId != mediaId) continue
        // 你在这条资源的种子里指定的文件 (O10b)
        val pinnedFile = userPicked?.takeIf { it.mediaId == mediaId }?.fileInTorrent
        // R6.1a 要换成的那一条本机已经有一份下好的: 不另交, 照它交付 (E7; 指定了文件的只认取着那个文件、下完了的一份)
        val here = if (pinnedFile != null) input.pinnedFileHere(view.episodeId, mediaId, pinnedFile) else input.finishedHere(view.episodeId, mediaId)
        if (replacing && here) continue
        val media: Media = input.media[mediaId] ?: requested?.request?.media?.takeIf { it.mediaId == mediaId } ?: continue
        val onRoute = view.found?.takeIf { it.mediaId == mediaId }
        val from = when {
            userPicked?.mediaId == mediaId -> "the user picked it"
            onRoute != null -> "found on ${view.version?.label}"
            else -> "picked from all sources"
        }
        submit += WantRequest(
            view.episodeId,
            DownloadRequest(
                owner = input.owner,
                subjectId = input.subjectId,
                episodeId = view.episodeId,
                media = media,
                handsOver = setOfNotNull(left?.cacheId),
                picked = userPicked?.mediaId == mediaId,
                fileInTorrent = pinnedFile,
                webView = input.webView(media),
                // 用的那一路上查到的照那一路记; 替你挑的、你挑的照那一条认出的那一路记, 认不出不记 (界面不标「其他版本」, 不猜)
                lineageKey = onRoute?.lineageKey ?: input.pickedLineages[mediaId],
                requestId = view.request.id,
            ),
            "episode ${view.episode.sort} (${view.want.row}): $from: ${media.originalTitle}" + if (replacing) ", another copy beside the finished one" else "",
        )
    }
    return EpisodeRequests(submit, withdraw)
}

/** [media] 所在的源要起网页内核才拿得到地址 (见 [me.him188.ani.app.domain.subscription.facts.QuerySource.webView]) */
internal fun RuleInput.webView(media: Media): Boolean = sources.any { it.id == media.mediaSourceId && it.webView }
