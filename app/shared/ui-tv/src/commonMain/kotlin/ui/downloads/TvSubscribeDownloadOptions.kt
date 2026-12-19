/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChipRole
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeNote
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionItem
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_aired_all
import me.him188.ani.app.ui.lang.tv_subscribe_aired_skipped
import me.him188.ani.app.ui.lang.tv_subscribe_all_local
import me.him188.ani.app.ui.lang.tv_subscribe_download_off
import me.him188.ani.app.ui.lang.tv_subscribe_download_off_desc
import me.him188.ani.app.ui.lang.tv_subscribe_download_on
import me.him188.ani.app.ui.lang.tv_subscribe_download_on_desc
import me.him188.ani.app.ui.lang.tv_subscribe_download_on_desc_watched
import me.him188.ani.app.ui.lang.tv_subscribe_download_on_finished_desc
import me.him188.ani.app.ui.lang.tv_subscribe_download_on_finished_desc_watched
import me.him188.ani.app.ui.lang.tv_subscribe_download_row
import org.jetbrains.compose.resources.stringResource

/*
 * 逐部查看「下载」一行 (下载的界面在哪些文件, 见 docs/contributing/code/tv/tv-subscribe-ui.md): [subscribeOptions] 读这部作品要的,
 * [tvSubscribeDownloadRows] 画「下载」一行与选着自动下载时它下面那一行「已全选（N 集）›」.
 */

/**
 * [subjectId] 「下载」一行要的 ([TvSubscribeOptions]): 已播出的正片与各集本机有没有 (下好的、在下的算本机有), 与整机「下载已看剧集」勾没勾,
 * 一打开勾着的与跳过的、删过的、打开下载以后播出的 (领域层的选集表 [TvSubscribeModel.downloadChoices]: 跳过的、删过的不勾, 打开以后播出的看过也勾).
 * 已经有集播出、却一集已播出的正片都认不出 (分集表读不出、正片没写日期) 时不知道是哪几集 ([TvSubscribeOptions.aired] 为 null).
 */
internal suspend fun TvSubscribeModel.subscribeOptions(subjectId: Int, facts: TvSubscribeFacts): TvSubscribeOptions {
    val finished = facts.airing?.state == AiringState.FINISHED
    val downloadWatched = config.filterNotNull().first().downloadWatched
    val episodes = downloadEpisodesOf(subjectId, facts.info, steadyDownloadsOf(subjectId).filterNotNull().first())
    val choices = downloadChoices(subjectId)
    return tvSubscribeOptionsOf(finished, facts.hasAired, episodes, downloadWatched).copy(
        planned = choices?.filter { it.ticked }?.mapTo(HashSet()) { it.episodeId },
        skipped = choices.orEmpty().filter { it.skipped }.mapTo(HashSet()) { it.episodeId },
        deleted = choices.orEmpty().filter { it.deleted }.mapTo(HashSet()) { it.episodeId },
        afterOn = choices.orEmpty().filter { it.afterOn }.mapTo(HashSet()) { it.episodeId },
        localRoutes = localRoutes.value[subjectId]?.routes.orEmpty(),
        replacing = choices.orEmpty().filter { it.replacing }.mapTo(HashSet()) { it.episodeId },
    )
}

/**
 * 照已播出的各集 [episodes] ([tvDownloadEpisodes]: 本机怎么样了、看过没有) 算「下载」一行要的: 本机有的 (下好的、在下的) 不算进会下的
 * ([TvSubscribeOptions.missing]). 已经有集播出 ([hasAired]) 却一集都认不出时不知道是哪几集. 确认弹窗与「已查到版本」右栏
 * ([tvSubscribeReviewEpisodeCount]) 都照它.
 */
internal fun tvSubscribeOptionsOf(finished: Boolean, hasAired: Boolean, episodes: List<TvDownloadEpisode>, downloadWatched: Boolean): TvSubscribeOptions {
    val aired = when {
        episodes.isNotEmpty() -> episodes
        hasAired -> null
        else -> emptyList()
    }
    return TvSubscribeOptions(finished, hasAired, aired, downloadWatched)
}

/** 读不出本机有哪几集时「下载」一行要的: 照播到哪 ([facts]), 不知道是哪几集 */
internal fun unreadSubscribeOptions(facts: TvSubscribeFacts): TvSubscribeOptions =
    TvSubscribeOptions(facts.airing?.state == AiringState.FINISHED, hasAired = facts.hasAired)

/**
 * 「下载」一行与它下面那一行 (选着 [download]):
 * - 「下载」: 「不下载 / 自动下载」两颗, 上下走进来落选中的那颗; 对比卡写两颗的意思 (照设置写成一句: 连载中的接后续新集也下, 看过的也下时不写「未看」).
 *   已完结、已播出的都在本机时只写「所有剧集均已下载或正在下载」(没有能下的).
 * - 选着自动下载、有能勾的已播出剧集时 ([TvSubscribeOptions.candidates]) 下面一行一颗「已全选（5 集）›」(没勾全的写「可选 5 集，已选 3 集 ›」:
 *   5 是能勾的, 本机已有的不算; 看过的算在可选里, 一打开不勾), 同上面几行的控件对齐 ([TvNativeOptionItem.Row.alignControls]), 点了开勾选弹窗
 *   ([TvSubscribeEpisodePickDialog]); 选着不下载时没有这一行. 逐部查看照选着自动下载的样子定高 (见 [tvSubscribeReviewContent]): 换着按弹窗不变高.
 */
@Composable
internal fun tvSubscribeDownloadRows(options: TvSubscribeOptions, download: TvDownloadPick): List<TvNativeOptionItem.Row> {
    val label = stringResource(Lang.tv_subscribe_download_row)
    if (options.allLocal) {
        return listOf(
            TvNativeOptionItem.Row(
                TV_SUBSCRIBE_ROW_DOWNLOAD, label, listOf(TvNativeNote("download-all-local", stringResource(Lang.tv_subscribe_all_local))),
            ),
        )
    }
    val off = stringResource(Lang.tv_subscribe_download_off)
    val on = stringResource(Lang.tv_subscribe_download_on)
    val downloadRow = TvNativeOptionItem.Row(
        id = TV_SUBSCRIBE_ROW_DOWNLOAD,
        label = label,
        controls = listOf(
            TvNativeChip(TV_SUBSCRIBE_CHIP_DOWNLOAD_OFF, off, selected = !download.on),
            TvNativeChip(TV_SUBSCRIBE_CHIP_DOWNLOAD_ON, on, selected = download.on),
        ),
        anchor = if (download.on) TV_SUBSCRIBE_CHIP_DOWNLOAD_ON else TV_SUBSCRIBE_CHIP_DOWNLOAD_OFF,
        info = TvOptionInfo(
            listOf(
                TvOptionInfoItem(off, stringResource(Lang.tv_subscribe_download_off_desc)),
                TvOptionInfoItem(
                    on,
                    stringResource(
                        when {
                            options.finished && options.downloadWatched -> Lang.tv_subscribe_download_on_finished_desc_watched
                            options.finished -> Lang.tv_subscribe_download_on_finished_desc
                            options.downloadWatched -> Lang.tv_subscribe_download_on_desc_watched
                            else -> Lang.tv_subscribe_download_on_desc
                        },
                    ),
                ),
            ),
            if (download.on) 1 else 0,
        ),
    )
    val candidates = options.candidates
    if (!download.on || candidates.isNullOrEmpty()) return listOf(downloadRow)
    val skipped = options.skippedCount(download)
    val pick = if (skipped == 0) {
        stringResource(Lang.tv_subscribe_aired_all, candidates.size)
    } else {
        stringResource(Lang.tv_subscribe_aired_skipped, candidates.size, candidates.size - skipped)
    }
    val airedRow = TvNativeOptionItem.Row(
        id = TV_SUBSCRIBE_ROW_AIRED,
        label = "",
        controls = listOf(TvNativeChip(TV_SUBSCRIBE_CHIP_PICK, pick, role = TvNativeChipRole.OPENS)),
        anchor = TV_SUBSCRIBE_CHIP_PICK,
        alignControls = true,
    )
    return listOf(downloadRow, airedRow)
}

/*
 * 「下载」一行与它下面那一行各颗的 id (原生选项框按 id 报回按了哪一颗).
 */
internal const val TV_SUBSCRIBE_ROW_DOWNLOAD = "row-download"
internal const val TV_SUBSCRIBE_ROW_AIRED = "row-aired"

/** 「不下载」 */
internal const val TV_SUBSCRIBE_CHIP_DOWNLOAD_OFF = "download-off"

/** 「自动下载」 */
internal const val TV_SUBSCRIBE_CHIP_DOWNLOAD_ON = "download-on"

/** 「已全选（N 集）›」那一颗 (开勾选弹窗) */
internal const val TV_SUBSCRIBE_CHIP_PICK = "pick"
