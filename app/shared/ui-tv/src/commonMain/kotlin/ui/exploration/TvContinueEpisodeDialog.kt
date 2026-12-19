/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.him188.ani.app.data.network.TmdbEpisodeMedia
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.episode.EpisodeCompletionContext.isKnownOnAir
import me.him188.ani.app.domain.episode.SetEpisodeCollectionTypeRequest
import me.him188.ani.app.domain.episode.SetEpisodeCollectionTypeUseCase
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.tv.getTvEpisodeMedia
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.showLoadError
import me.him188.ani.app.ui.main.TvContinueWatchingPick
import me.him188.ani.app.ui.subject.details.layout.TvEpisodeDetailsDialog
import me.him188.ani.app.ui.subject.episode.list.EpisodeListItem
import me.him188.ani.datasources.api.EpisodeSort
import kotlin.time.Clock

/**
 * 继续观看横版卡 (订阅的下一集) 上长按: 那一集的介绍 (同详情页长按选集卡, 见 [TvEpisodeDetailsDialog]) —— 剧照、简介, 底下「标记看过 / 取消看过」,
 * 它上面一颗「查看详情」([onOpenDetails]: 进这部的详情页, 同在别处点开这部), 左右翻这部番的正片. 标了看过先写本地, 继续观看那一行
 * 当场换成下一集, 最新一集看完的那部就不在了.
 * 写看过放在页面的 [scope] 里: 按下去弹窗当场关, 放在弹窗自己的协程里会跟着取消, 先写本地的那一下随之撤回.
 */
@Composable
internal fun TvContinueEpisodeDialog(
    pick: TvContinueWatchingPick,
    scope: CoroutineScope,
    onOpenDetails: () -> Unit,
    onDismiss: () -> Unit,
) {
    val start = pick.episode ?: return
    TvEpisodeIntroDialog(pick.info, start.episodeId, scope, onOpenDetails, onDismiss)
}

/**
 * 一部作品 [info] 里一集 ([startEpisodeId]) 的介绍卡 (继续观看长按、订阅详情里还没播出的集按确定): 同 [TvContinueEpisodeDialog], 左右翻这部番的正片;
 * [onOpenDetails] 为 null 时没有「查看详情」那一颗.
 */
@Composable
internal fun TvEpisodeIntroDialog(
    info: SubjectCollectionInfo,
    startEpisodeId: Int,
    scope: CoroutineScope,
    onOpenDetails: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val tmdb = remember { GlobalKoin.get<TmdbImageService>() }
    val settings = remember { GlobalKoin.get<SettingsRepository>() }
    val setCollectionType = remember { GlobalKoin.get<SetEpisodeCollectionTypeUseCase>() }
    val toaster = LocalToaster.current
    val episodes = remember(info) {
        val now = Clock.System.now()
        info.episodes.filter { it.episodeInfo.sort is EpisodeSort.Normal }
            .map { EpisodeListItem.from(it, isBroadcast = !it.episodeInfo.isKnownOnAir(info.recurrence, now)) }
    }
    var targetId by remember(info.subjectId, startEpisodeId) { mutableIntStateOf(startEpisodeId) }
    val target = episodes.firstOrNull { it.episodeId == targetId } ?: return
    // 剧照、片长、简介、集名 (非中文界面) 同详情页的选集卡, 永久缓存过的当场就有
    val media by produceState<Map<Int, TmdbEpisodeMedia>?>(null, info.subjectId) {
        value = try {
            tmdb.getTvEpisodeMedia(info.subjectId, info.subjectInfo, info.episodes, settings)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    // 取到了再弹 (最多等 [TV_EPISODE_INTRO_WAIT]): 弹出来就是最终的样子, 不先画没剧照的那一版 (主题色的面板底) 再换成剧照; 等不到也弹, 剧照到了再铺上
    val waited by produceState(false, info.subjectId) {
        delay(TV_EPISODE_INTRO_WAIT)
        value = true
    }
    if (media == null && !waited) return
    val current = media?.get(target.episodeId)
    TvEpisodeDetailsDialog(
        target,
        episodes = episodes,
        onNavigate = { targetId = it.episodeId },
        stillUrl = current?.stillUrl,
        runtime = current?.runtimeMinutes,
        overview = current?.overview,
        names = media.orEmpty().mapNotNull { (id, it) -> it.name?.let { name -> id to name } }.toMap(),
        onSetCollectionType = { type ->
            val request = SetEpisodeCollectionTypeRequest(info.subjectId, target.episodeId, type)
            scope.launch { setCollectionType.invokeSafe(request)?.let { toaster.showLoadError(it) } }
        },
        onDismiss = onDismiss,
        onOpenDetails = onOpenDetails,
    )
}

/** 介绍卡弹出前最多等剧照等多久 (同订阅简介的 TV_SERIES_INTRO_WAIT) */
private const val TV_EPISODE_INTRO_WAIT = 500L
