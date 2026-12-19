/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.media.cache.engine.TorrentFilesState
import me.him188.ani.app.domain.media.selection.torrentHashOf
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.widgets.Toaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_failed
import me.him188.ani.app.ui.lang.tv_subscribe_toast_not_episode
import me.him188.ani.app.ui.lang.tv_subscribe_toast_requested
import me.him188.ani.app.ui.lang.tv_subscribe_toast_on_device
import me.him188.ani.datasources.api.Media

/*
 * 订阅详情里下一集、换一集的资源 (一集的详情里「下载」「更换资源…」): 单集下载不弹确认, 交给引擎挑 ([tvSubscribeDownloadEpisodeNow]),
 * 要自己挑的在这一集的版本列表里挑, 列表最前面的「自动选择」清掉以前挑的、照订阅取 ([tvSubscribeAutoPickEpisodeNow]).
 */

/** 这一集手上的: 订阅下的那份 (卡住、没下成的也算) 与本机的每一份 (用户要停、要删而下载那边还在办的都不算, 手上已经没有了) */
internal fun tvSubscribeHeldMedia(input: TvSubscribeHeroInput, episodeId: Int): Set<String> =
    input.downloads.filter { it.episodeId == episodeId }.mapTo(HashSet()) { it.mediaId } +
            listOfNotNull(
                input.stateOf(episodeId)?.download?.mediaId?.ifEmpty { null },
            )

/**
 * 本机这一集 [episodeId] 有没有 [media] 这条资源的一份 (几份时取第一份; 没有为 null): 照种子认 ([torrentHashOf]), 同一个种子从哪个站列出来都算同一条;
 * 没有种子信息的 (在线、网盘) 照资源编号
 */
internal fun tvSubscribeCopyOf(input: TvSubscribeHeroInput, episodeId: Int, media: Media?): TvSubscribeDownload? {
    media ?: return null
    val hash = torrentHashOf(media)
    return input.downloads.firstOrNull { copy ->
        copy.episodeId == episodeId && (copy.mediaId == media.mediaId || (hash != null && copy.media?.let(::torrentHashOf) == hash))
    }
}

/**
 * 版本列表里 [version] 这一行是不是这一集手上那一份 (标「当前下载」, 按确定不用换): 订阅下的那份照资源编号, 本机的照种子认 (见 [tvSubscribeCopyOf]);
 * 每个文件一行的还要本机取的就是这个文件 ([knownFiles] 里这条资源的 cachedPath)
 */
internal fun tvSubscribeIsThisCopy(
    input: TvSubscribeHeroInput,
    episodeId: Int,
    version: TvSubscribeVersion,
    knownFiles: Map<String, TorrentFilesState.Listed>,
): Boolean {
    val media = version.item ?: return false
    val held = media.mediaId in tvSubscribeHeldMedia(input, episodeId) || tvSubscribeCopyOf(input, episodeId, media) != null
    return held && (version.file == null || knownFiles[media.mediaId]?.cachedPath == version.file.path)
}

/** 这一集行上那一份 (同剧集列表, 见 [tvSubscribeRowCopyOf]); 本机没有为 null */
internal fun tvSubscribeEpisodeRowCopy(input: TvSubscribeHeroInput, episodeId: Int): TvSubscribeDownload? =
    tvSubscribeRowCopyOf(input.downloads.filter { it.episodeId == episodeId }, input.stateOf(episodeId))

/**
 * 更换资源只是再下一份, 本机已有的几份都不动; 只有行上那一份 [rowCopy] 还在下时, 应用把它停下删掉, 改下挑的那一条
 * (更换资源列表顶上那句接「当前下载将停止，未完成的文件将删除。」)
 */
internal fun tvSubscribeReplaceStops(rowCopy: TvSubscribeDownload?): Boolean = rowCopy != null && !rowCopy.completed

/** 这一集第几集 (调度列的, 没有用本地条目的) */
internal fun tvSubscribeEpisodeSort(input: TvSubscribeHeroInput, episodeId: Int): String =
    input.stateOf(episodeId)?.sort
        ?: input.info?.episodes?.firstOrNull { it.episodeInfo.episodeId == episodeId }?.episodeInfo?.sort?.toString().orEmpty()

/**
 * 下这一集: [pick] 是挑的那一条 (null = 记成要, O5: 这一集记了资源 (R6.4) 照它, 否则用的那一路上有的照它, 没有的在所有来源里替你挑, J2.4).
 * 挑了一条的这一集用它 ([TvSubscribeModel.replaceEpisode], O10: 再下一份, 本机已有的几份都不动; 行上那份还在下的停下删掉, 见 [tvSubscribeReplaceStops];
 * 给了 [file] 的照种子里那个文件下, 见 TvSubscribeEpisodeFiles.kt); 没挑的记成要 ([TvSubscribeModel.requestEpisodes]).
 * 挑了的先核对它覆盖这一集 ([TvSubscribeModel.coversEpisode], J0): 不覆盖 (列表过期了) 不记, 说此资源不含这一集、重新打开列表选; 说不准的照列表里列着的记.
 * 交给订阅记下 (行上照它的阶段写, 建下载在后台办), 记下了说加进了队列 —— 挑的是本机已有的一份 ([onDevice]: 别的站列出的同一个种子、挑的正是本机那份取的文件也算;
 * 下载那边照它交付, 不另下) 时说改用本机已有的这一份; 没记下 (记录写不进) 说暂时无法保存.
 */
internal fun tvSubscribeDownloadEpisodeNow(
    subjectId: Int,
    episodeId: Int,
    sort: String,
    pick: TvSubscribeVersion?,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    toaster: Toaster,
    file: String? = null,
    onDevice: Boolean = false,
) {
    scope.launch {
        val media = pick?.item
        if (media != null && model.coversEpisode(subjectId, episodeId, media) == false) {
            toaster.toast(getStringOffMain(Lang.tv_subscribe_toast_not_episode, sort))
            return@launch
        }
        val recorded = if (media != null) model.replaceEpisode(subjectId, episodeId, media, file) else episodeId in model.requestEpisodes(subjectId, setOf(episodeId))
        val done = if (onDevice && media != null) Lang.tv_subscribe_toast_on_device else Lang.tv_subscribe_toast_requested
        toaster.toast(if (recorded) getStringOffMain(done, sort) else getStringOffMain(Lang.tv_subscribe_review_toast_failed))
    }
}

/**
 * 这一集的版本列表里「自动选择」(O10a, [TvSubscribeModel.autoPickEpisode]): 记成要, 以前挑的资源 (你挑的、替你挑的) 清掉, 照订阅的版本与偏好取.
 * 提示同 [tvSubscribeDownloadEpisodeNow].
 */
internal fun tvSubscribeAutoPickEpisodeNow(
    subjectId: Int,
    episodeId: Int,
    sort: String,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    toaster: Toaster,
) {
    scope.launch {
        val recorded = model.autoPickEpisode(subjectId, episodeId)
        toaster.toast(if (recorded) getStringOffMain(Lang.tv_subscribe_toast_requested, sort) else getStringOffMain(Lang.tv_subscribe_review_toast_failed))
    }
}

/** 一集的详情里「更换资源…」: 这一集的版本列表, 按返回回到这一集的详情, 焦点落回「更换资源…」(详情的 [back] 照旧) */
internal fun tvSubscribeEpisodeReplace(episodeId: Int, back: TvSubscribeHeroDialog? = null): TvSubscribeHeroDialog =
    TvSubscribeHeroDialog.EpisodeVersions(episodeId, back = TvSubscribeHeroDialog.EpisodeDetails(episodeId, back, landing = TV_EPISODE_DETAIL_REPLACE))
