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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.subscription.SeriesWorks
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_set_pick_version
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.utils.platform.currentTimeMillis
import org.jetbrains.compose.resources.stringResource
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus

/*
 * 一部作品已播出的各集在本机怎么样了 ([tvDownloadEpisodes], 订阅详情的下载弹窗读它), 订阅弹窗与订阅详情下载弹窗的版本列表 ([TvSubscribeVersionChoiceDialog]).
 */

/** 版本列表、选集弹窗是给哪部作品开的 */
@Immutable
internal data class TvDownloadWork(val subjectId: Int, val title: String)

/** 一集在本机怎么样了 */
internal enum class TvDownloadEpisodeState {
    /** 本机没有, 也没让下 */
    NONE,

    /** 让下了, 还没有 (在找资源、排着) */
    WANTED,

    /** 在下 */
    DOWNLOADING,

    /** 下好了 */
    DONE,
}

/**
 * 标签里的一集: 集号 [sort]、集标题 [name]、看过没有 [watched]、本机怎么样了 [state]、本机那一份多大 [bytes] (不知道为 null);
 * [elsewhere]: 在下的那一份不是订阅要的 (你自己缓存的、播放时缓存的), 订阅照样会下自己那份
 */
@Immutable
internal data class TvDownloadEpisode(
    val subjectId: Int,
    val episodeId: Int,
    val sort: String,
    val name: String,
    val watched: Boolean,
    val state: TvDownloadEpisodeState,
    val bytes: Long? = null,
    val elsewhere: Boolean = false,
) {
    /** 有下载 (下好的、在下的、让下了还没有的): 下载已播出里勾着、动不了, 删除下载里列它 */
    val hasDownload: Boolean get() = state != TvDownloadEpisodeState.NONE

    /** 本机有下好的, 或订阅正在下: 不重下 */
    val local: Boolean get() = state == TvDownloadEpisodeState.DONE || state == TvDownloadEpisodeState.DOWNLOADING && !elsewhere
}

/** 要下 (J2) 而还没交到下载那边的阶段 (等版本、等更新、被挡着、出了问题): 本机还没有它时算让下了 */
private val TV_DOWNLOAD_WANTED_STAGES = setOf(EpisodeStage.NO_VERSION, EpisodeStage.WAITING, EpisodeStage.HELD, EpisodeStage.PROBLEM)

/**
 * 一部作品已经播出的各集在本机怎么样了 (按集号的先后), 订阅详情的下载弹窗与取消订阅时勾要删的集列它: 本机有那一集的缓存的照缓存 (下好了 / 在下),
 * 没有的照领域层 (每集到哪一步, 整机一份); 用户要停、要删而下载那边还在办的那几份不在本机的各份里 ([TvSubscribeModel.downloadsOf] 不列).
 * 记着在下的照它 (刚建的下载还没进下载列表); 要下而还没交到下载那边的 ([TV_DOWNLOAD_WANTED_STAGES]) 算让下了; 别的 (不下的、跳过的、
 * 删掉的) 是没有.
 */
internal fun tvDownloadEpisodes(input: TvSubscribeHeroInput): List<TvDownloadEpisode> {
    return tvSubscribeEpisodes(input).filter { it.aired }.map { episode ->
        val copy = episode.copy
        val stage = episode.state?.stage
        val state = when {
            copy?.completed == true -> TvDownloadEpisodeState.DONE
            copy != null -> TvDownloadEpisodeState.DOWNLOADING
            stage == EpisodeStage.DOWNLOADING -> TvDownloadEpisodeState.DOWNLOADING
            episode.state?.wanted == true && stage in TV_DOWNLOAD_WANTED_STAGES -> TvDownloadEpisodeState.WANTED
            else -> TvDownloadEpisodeState.NONE
        }
        val elsewhere = copy != null && !copy.completed && stage != EpisodeStage.DOWNLOADING && copy.mediaId != episode.state?.download?.mediaId
        TvDownloadEpisode(input.subscribed.subjectId, episode.id, episode.sort, episode.name, episode.watched, state, copy?.totalBytes, elsewhere)
    }.asReversed()
}

/** 一部作品读出来的: 条目、已播各集、现在的下载计划 (没有为 null) */
@Immutable
internal class TvDownloadWorkData(val info: SubjectCollectionInfo?, val episodes: List<TvDownloadEpisode>, val plan: SubscribedSubject?)

/** 读 [work] 的条目与各集 (本地没有分集的取一次), 配上本机的下载与引擎里的状态; 条目并上本机记的看过 ([TvSubscribeSnapshot.watchedInfo]) */
internal suspend fun TvSubscribeModel.downloadWorkData(work: Int, downloads: List<TvSubscribeDownload>): TvDownloadWorkData {
    val info = infoFetched(work)
    val current = snapshot.value
    val known = current?.of(work)
    val shown = known?.info ?: current?.watchedInfo(work, info) ?: info
    return TvDownloadWorkData(shown, downloadEpisodesOf(work, info, downloads), known?.subscription?.takeIf { known.autoDownload })
}

/**
 * [work] 已经播出的各集在本机怎么样了 ([tvDownloadEpisodes]): 条目照订阅记着的, 没有时用 [info] (调用方读好的, 这里不再取); 都并上本机记的看过
 * ([TvSubscribeSnapshot.watchedInfo]). 配上本机的下载 [downloads] 与引擎里的状态 (这个用户档在下这部时).
 */
internal fun TvSubscribeModel.downloadEpisodesOf(work: Int, info: SubjectCollectionInfo?, downloads: List<TvSubscribeDownload>): List<TvDownloadEpisode> {
    val current = snapshot.value
    val known = current?.of(work)
    val unknown = TvSubscribed(work, tvSubscribeUnsubscribed(work), follow = false, download = TvSubscribedDownload(on = false))
    val subscribed = (known ?: unknown).let {
        if (it.info == null) it.copy(info = current?.watchedInfo(work, info) ?: info) else it
    }
    return tvDownloadEpisodes(TvSubscribeHeroInput(subscribed, downloads, currentTimeMillis(), TimeZone.currentSystemDefault()))
}

/** [subjectId] 的同系列作品 (取到过的先给, 见 [TvSubscribeSeriesSeen]) */
@Composable
internal fun rememberTvSeriesWorks(subjectId: Int, model: TvSubscribeModel): SeriesWorks? {
    val flow: Flow<SeriesWorks?> = remember(subjectId) { TvSubscribeSeriesSeen.process.flowOf(subjectId, delayMillis = 0) { id -> model.seriesWorksOf(id) } }
    return flow.collectAsState(remember(subjectId) { TvSubscribeSeriesSeen.process.peek(subjectId) }).value
}

/**
 * 弹窗上「版本」那一行点开的版本列表 ([TvSubscribeVersionPicker]): 给 [work] 定版本 —— 自动或指定一个; 选了的交给 [onChoose], 保存时才生效.
 * 按返回 [onDismiss], 不改. [current] 是弹窗上现在定的, [route] 是它用的那一路 (还没有为 null; 同弹窗「版本」那一颗写的).
 * 列表与「更改版本偏好」照弹窗上此刻选的下不下那一套 [kind] (切了还没保存的也照它, 同弹窗「版本」那一颗).
 * 「更改版本偏好」叠在版本列表上 (同框), 关掉回到版本列表.
 */
@Composable
internal fun TvSubscribeVersionChoiceDialog(
    work: TvDownloadWork,
    current: VersionChoice,
    route: PickedVersion?,
    model: TvSubscribeModel,
    onChoose: (VersionChoice) -> Unit,
    onDismiss: () -> Unit,
    kind: VersionPreferenceKind? = null,
) {
    val scope = rememberCoroutineScope()
    var editingPrefs by remember { mutableStateOf(false) }
    val pinned = current as? VersionChoice.Pinned
    TvSubscribeVersionPicker(
        work.subjectId, work.title,
        TvVersionCurrent(current, pinned?.let { PickedVersion(it.lineage, it.label, it.lagMillis) } ?: route, draft = true),
        model,
        heading = stringResource(Lang.tv_subscribe_set_pick_version),
        onPick = { version -> if (version == null) onDismiss() else onChoose(version) },
        onAuto = { onChoose(VersionChoice.Auto) },
        onDismiss = onDismiss,
        onEditPrefs = { editingPrefs = true },
        kind = kind,
    )
    if (editingPrefs) TvSubscribeEditPrefsDialog(work.subjectId, model, scope, onDismiss = { editingPrefs = false }, workKind = kind)
}
