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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.ui.exploration.TvEpisodeIntroDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_dl_other_version_only
import me.him188.ani.app.ui.lang.tv_subscribe_downloads_count
import me.him188.ani.app.ui.lang.tv_subscribe_downloads_select_all
import me.him188.ani.app.ui.lang.tv_subscribe_pick_confirm
import me.him188.ani.app.ui.lang.tv_subscribe_pick_description
import me.him188.ani.app.ui.lang.tv_subscribe_pick_episodes
import me.him188.ani.app.ui.lang.tv_subscribe_pick_footer
import me.him188.ani.app.ui.lang.tv_subscribe_pick_unwatched
import me.him188.ani.app.ui.lang.tv_subscribe_row_not_downloading
import me.him188.ani.app.ui.lang.tv_subscribe_stage_done
import me.him188.ani.app.ui.lang.tv_subscribe_stage_downloading
import me.him188.ani.app.ui.lang.tv_subscribe_stage_removed
import org.jetbrains.compose.resources.stringResource
import me.him188.ani.app.ui.lang.Res
import org.jetbrains.compose.resources.pluralStringResource

/**
 * 确认弹窗与订阅弹窗「下载」一行下面「已播出的 N 集」点开的勾选弹窗 (批量勾选弹窗的排法 [TvSubscribeBatchPickDialog], 只列 [work] 这一部):
 * 已播出的正片 ([TvSubscribeOptions.aired]) 每集一项. 能勾的是本机没有的 ([TvSubscribeOptions.candidates], 看过的也能勾; 打开下载以后播出的去掉勾就记「跳过」),
 * 一打开照 [download] 勾着 (照下载计划: 没看过的勾着, 整机「下载已看剧集」勾着时看过的也勾; 跳过过的、删过的不勾;
 * 这次改过勾的照改成的, [TvSubscribeOptions.pickedOf]); 本机有弹窗上这一路下好的、订阅正在下的压淡、焦点不落、按不动, 勾着、写「已下载」(在下的写「下载中」).
 * 下好的只有别的版本的 ([TvSubscribeOptions.otherVersion]) 能勾, 一打开不勾, 写「已下载其他版本」: 勾上照当前版本另下一份, 原来的留着; 已经要了、还没下好的
 * ([TvSubscribeOptions.replacing]) 勾着, 写「已下载其他版本 · 等待当前版本」.
 * 看过的写「已看过」; 删过的 ([TvSubscribeOptions.deleted]: 一打开不勾, 勾上就重下) 写「已删除」(看过的也是), 跳过的 ([TvSubscribeOptions.skipped]) 没勾时写「不下载」.
 * 「全选」、勾了几集、底下一句 (下几集、跳过几集; 勾着要另下一份的时写其中几集另下, [tvDownloadsDownloadSentence]) 都只算能勾的. 能勾的里有看过的时「全选」旁边多一颗「只选未看剧集」:
 * 勾上没看过的、去掉看过的 ([TvSubscribeOptions.unwatchedPicks]).
 * 按确定把勾着的交给 [onPick] (存的时候只交跟上一次存下的比改了勾的那几集, 锁着的不交, 见 [TvSubscribeOptions.choiceOf]), 按返回 [onDismiss], 不改. 长按一集开这一集的介绍
 * ([TvEpisodeIntroDialog], 剧照、简介, 同继续观看长按开的那张), 盖在勾选弹窗上, 返回回到勾选, 勾着的都还在. 要这部作品的条目 [info],
 * 没有时长按不开.
 */
@Composable
internal fun TvSubscribeEpisodePickDialog(
    work: TvDownloadWork,
    options: TvSubscribeOptions,
    download: TvDownloadPick,
    onPick: (Set<Int>) -> Unit,
    onDismiss: () -> Unit,
    info: SubjectCollectionInfo? = null,
) {
    // 开着介绍的那一集; 没开为 null
    var intro by remember(work.subjectId) { mutableStateOf<Int?>(null) }
    val introScope = rememberCoroutineScope()
    val heroTexts = rememberTvSubscribeHeroTexts()
    val downloadedText = stringResource(Lang.tv_subscribe_stage_done)
    val downloadingText = stringResource(Lang.tv_subscribe_stage_downloading)
    val skippedText = stringResource(Lang.tv_subscribe_row_not_downloading)
    val deletedText = stringResource(Lang.tv_subscribe_stage_removed)
    val otherVersionText = stringResource(Lang.tv_subscribe_dl_other_version_only)
    val items = remember(options) { options.aired.orEmpty() }
    val pickable = remember(options) { options.candidates.orEmpty().mapTo(HashSet()) { it.episodeId } }
    var picked by remember(work.subjectId) { mutableStateOf(options.pickedOf(download)) }
    // 勾着的里要另下一份的 (下好的只有别的版本的)
    val newCopies = picked.count { it in options.otherVersion }
    val unwatchedLabel = stringResource(Lang.tv_subscribe_pick_unwatched)
    val actions = if (options.hasWatchedCandidates) {
        listOf(TvBatchPickAction(TV_SUBSCRIBE_PICK_UNWATCHED, unwatchedLabel) { picked = options.unwatchedPicks })
    } else {
        emptyList()
    }

    TvSubscribeBatchPickDialog(
        title = stringResource(Lang.tv_subscribe_pick_episodes),
        description = stringResource(Lang.tv_subscribe_pick_description, work.title),
        loading = false,
        tabs = listOf(TvBatchPickTab(work.subjectId, work.title, items)),
        key = { it.episodeId },
        isPicked = { if (it.episodeId in pickable) it.episodeId in picked else it.local },
        locked = { it.episodeId !in pickable },
        onToggle = { item ->
            val id = item.episodeId
            picked = if (id in picked) picked - id else picked + id
        },
        onPickAll = { all, pick ->
            val ids = all.mapTo(HashSet()) { it.episodeId }
            picked = if (pick) picked + ids else picked - ids
        },
        label = { tvFill(heroTexts.episode, it.sort) },
        detail = { item ->
            val id = item.episodeId
            val status = when {
                id in options.otherVersion -> if (id in options.replacing) heroTexts.awaitingNewCopy else otherVersionText
                item.state == TvDownloadEpisodeState.DONE -> downloadedText
                item.state == TvDownloadEpisodeState.DOWNLOADING -> downloadingText
                id in options.deleted -> deletedText
                id in pickable && id !in picked && id in options.skipped -> skippedText
                else -> heroTexts.watched.takeIf { item.watched }
            }
            listOfNotNull(status, item.name.ifBlank { null }).joinToString(" · ")
        },
        empty = null,
        confirmLabel = stringResource(Lang.tv_subscribe_pick_confirm),
        confirmEnabled = true,
        onConfirm = { onPick(picked) },
        onDismiss = onDismiss,
        onLongClick = { item, _ -> if (info != null) intro = item.episodeId },
        columns = TV_SUBSCRIBE_PICK_COLUMNS,
        maxWidth = TV_SUBSCRIBE_DIALOG_WIDE,
        initialTab = work.subjectId,
        selectAllLabel = Lang.tv_subscribe_downloads_select_all,
        countLabel = Lang.tv_subscribe_downloads_count,
        footer = if (newCopies > 0) {
            val (text, args) = tvDownloadsDownloadSentence(picked.size, newCopies, routeLabel = null)
            stringResource(text, *args.toTypedArray())
        } else {
            pluralStringResource(Res.plurals.tv_subscribe_pick_footer, picked.size, picked.size, pickable.size - picked.size)
        },
        actions = actions,
    )
    val shown = intro
    if (shown != null && info != null) {
        TvEpisodeIntroDialog(info, shown, introScope, onOpenDetails = null, onDismiss = { intro = null })
    }
}

/** 一行几项 (集标题放得下十来个字) */
private const val TV_SUBSCRIBE_PICK_COLUMNS = 2

/** 「只选未看剧集」那一颗的 id */
internal const val TV_SUBSCRIBE_PICK_UNWATCHED = "unwatched"
