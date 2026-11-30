/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.usecase

import kotlinx.coroutines.flow.first
import me.him188.ani.app.data.network.TmdbSubjectMapRepository
import me.him188.ani.app.data.repository.episode.EpisodeCollectionRepository
import me.him188.ani.app.data.repository.episode.EpisodeSubjectRepository
import me.him188.ani.app.data.repository.media.SelectorMediaSourceEpisodeCacheRepository
import me.him188.ani.app.data.repository.subject.GetEpisodeTypeFiltersUseCase
import me.him188.ani.app.data.repository.subject.GetEpisodeTypeFiltersUseCaseImpl
import me.him188.ani.app.data.repository.subject.SetSubjectCollectionTypeOrDeleteUseCase
import me.him188.ani.app.data.repository.subject.SetSubjectCollectionTypeOrDeleteUseCaseImpl
import me.him188.ani.app.data.repository.subject.SubjectRelationsRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.comment.PostCommentUseCase
import me.him188.ani.app.domain.comment.PostCommentUseCaseImpl
import me.him188.ani.app.domain.danmaku.SetDanmakuEnabledUseCase
import me.him188.ani.app.domain.danmaku.SetDanmakuEnabledUseCaseImpl
import me.him188.ani.app.domain.episode.CreateMediaFetchSelectBundleFlowUseCase
import me.him188.ani.app.domain.episode.CreateMediaFetchSelectBundleFlowUseCaseImpl
import kotlinx.coroutines.flow.map
import me.him188.ani.app.domain.media.fetch.MediaFetchSessionRefresh
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.media.fetch.withRegionalNames
import me.him188.ani.app.domain.episode.GetAnimeScheduleFlowUseCase
import me.him188.ani.app.domain.episode.GetAnimeScheduleFlowUseCaseImpl
import me.him188.ani.app.domain.episode.GetAnimeSeasonIdsFlowUseCase
import me.him188.ani.app.domain.episode.GetAnimeSeasonIdsFlowUseCaseImpl
import me.him188.ani.app.domain.episode.GetEpisodeCollectionInfoFlowUseCase
import me.him188.ani.app.domain.episode.GetEpisodeCollectionInfoFlowUseCaseImpl
import me.him188.ani.app.domain.episode.GetEpisodeCollectionTypeUseCase
import me.him188.ani.app.domain.episode.GetEpisodeCollectionTypeUseCaseImpl
import me.him188.ani.app.domain.episode.GetSubjectEpisodeInfoBundleFlowUseCase
import me.him188.ani.app.domain.episode.GetSubjectEpisodeInfoBundleFlowUseCaseImpl
import me.him188.ani.app.domain.episode.GetSubjectRecommendationUseCase
import me.him188.ani.app.domain.episode.GetSubjectRecommendationUseCaseImpl
import me.him188.ani.app.domain.episode.ResolveEpisodeLinkUseCase
import me.him188.ani.app.domain.episode.SetEpisodeCollectionTypeUseCase
import me.him188.ani.app.domain.episode.SetEpisodeCollectionTypeUseCaseImpl
import me.him188.ani.app.domain.episode.seriesInfoForFetchOrNull
import me.him188.ani.app.domain.danmaku.DanmakuRepository
import me.him188.ani.app.domain.media.cache.DeleteCacheUseCase
import me.him188.ani.app.domain.media.cache.DeleteCacheUseCaseImpl
import me.him188.ani.app.domain.media.cache.DeleteCacheWhenMarkedDoneUseCase
import me.him188.ani.app.domain.media.cache.GetMediaCacheUseCase
import me.him188.ani.app.domain.media.cache.GetMediaCacheUseCaseImpl
import me.him188.ani.app.domain.media.download.AddDownloadUseCase
import me.him188.ani.app.domain.media.download.AddDownloadUseCaseImpl
import me.him188.ani.app.domain.media.download.DownloadRequestSessionFactory
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.continuation.EpisodeCacheSelection
import me.him188.ani.app.domain.media.continuation.EpisodeContinuation
import me.him188.ani.app.domain.media.continuation.EpisodeContinuations
import me.him188.ani.app.domain.media.continuation.PlaybackLineageSelection
import me.him188.ani.app.domain.media.continuation.PreferencesRememberedSourceForgetter
import me.him188.ani.app.domain.media.continuation.TorrentContinuation
import me.him188.ani.app.domain.media.continuation.WebSourceContinuation
import me.him188.ani.app.domain.media.continuation.finishedCacheMediaIds
import me.him188.ani.app.domain.media.selection.SourceSelectionService
import me.him188.ani.app.domain.media.selection.sourceSelectionServiceOf
import me.him188.ani.app.domain.media.selector.GetPreferredMediaSourceSortingUseCase
import me.him188.ani.app.domain.media.selector.GetPreferredMediaSourceSortingUseCaseImpl
import me.him188.ani.app.domain.media.selector.MediaSelectorAutoSelectUseCase
import me.him188.ani.app.domain.media.selector.MediaSelectorAutoSelectUseCaseImpl
import me.him188.ani.app.domain.media.selector.MediaSelectorEventSavePreferenceUseCase
import me.him188.ani.app.domain.media.selector.MediaSelectorEventSavePreferenceUseCaseImpl
import me.him188.ani.app.domain.media.selector.MediaSelectorFactory
import me.him188.ani.app.domain.media.selector.ReplayBrowseMemoryUseCase
import me.him188.ani.app.domain.media.selector.ReplayBrowseMemoryUseCaseImpl
import me.him188.ani.app.domain.mediasource.clouddrive.DriveEpisodeContinuation
import me.him188.ani.app.domain.mediasource.GetMediaSelectorSourceTiersUseCase
import me.him188.ani.app.domain.mediasource.GetMediaSelectorSourceTiersUseCaseImpl
import me.him188.ani.app.domain.mediasource.GetPreferredWebMediaSourceUseCase
import me.him188.ani.app.domain.mediasource.GetPreferredWebMediaSourceUseCaseImpl
import me.him188.ani.app.domain.mediasource.SetPreferredWebMediaSourceUseCase
import me.him188.ani.app.domain.mediasource.SetPreferredWebMediaSourceUseCaseImpl
import me.him188.ani.app.domain.mediasource.instance.GetMediaSourceInstancesUseCase
import me.him188.ani.app.domain.mediasource.instance.GetMediaSourceInstancesUseCaseImpl
import me.him188.ani.app.domain.settings.GetDanmakuRegexFilterListFlowUseCase
import me.him188.ani.app.domain.settings.GetDanmakuRegexFilterListFlowUseCaseImpl
import me.him188.ani.app.domain.settings.GetMediaSelectorSettingsFlowUseCase
import me.him188.ani.app.domain.settings.GetMediaSelectorSettingsFlowUseCaseImpl
import me.him188.ani.app.domain.settings.GetMediaSelectorSettingsUseCase
import me.him188.ani.app.domain.settings.GetMediaSelectorSettingsUseCaseImpl
import me.him188.ani.app.domain.settings.GetVideoScaffoldConfigUseCase
import me.him188.ani.app.domain.settings.GetVideoScaffoldConfigUseCaseImpl
import org.koin.core.KoinApplication
import org.koin.dsl.module
import org.koin.mp.KoinPlatform

fun KoinApplication.useCaseModules() = module {
    single {
        val episodes = get<EpisodeCollectionRepository>()
        val subjects = get<EpisodeSubjectRepository>()
        ResolveEpisodeLinkUseCase(
            getEpisodes = { id -> episodes.subjectEpisodeCollectionInfosFlow(id).first().map { it.episodeInfo } },
            getSubjectId = subjects::getSubjectId,
        )
    }
    single<GetEpisodeCollectionInfoFlowUseCase> { GetEpisodeCollectionInfoFlowUseCaseImpl() }
    single<GetDanmakuRegexFilterListFlowUseCase> { GetDanmakuRegexFilterListFlowUseCaseImpl() }
    single<MediaSelectorAutoSelectUseCase> { MediaSelectorAutoSelectUseCaseImpl() }
    single<MediaSelectorEventSavePreferenceUseCase> { MediaSelectorEventSavePreferenceUseCaseImpl }
    single<GetSubjectEpisodeInfoBundleFlowUseCase> { GetSubjectEpisodeInfoBundleFlowUseCaseImpl() }
    single {
        MediaFetchSessionRefresh(
            get<MediaSourceManager>().allInstances.map { list -> list.map { it.instanceId to it.isEnabled } },
        )
    }
    single<CreateMediaFetchSelectBundleFlowUseCase> { CreateMediaFetchSelectBundleFlowUseCaseImpl() }
    single<GetMediaSelectorSettingsFlowUseCase> { GetMediaSelectorSettingsFlowUseCaseImpl }
    single<GetVideoScaffoldConfigUseCase> { GetVideoScaffoldConfigUseCaseImpl }
    single<SetDanmakuEnabledUseCase> { SetDanmakuEnabledUseCaseImpl(koin) }
    single<SetSubjectCollectionTypeOrDeleteUseCase> { DeleteCacheWhenMarkedDoneUseCase(SetSubjectCollectionTypeOrDeleteUseCaseImpl(get(), get(), get()), get<SettingsRepository>().mediaCacheSettings, get(), get()) }
    single<SetEpisodeCollectionTypeUseCase> { SetEpisodeCollectionTypeUseCaseImpl(koin) }
    single<GetEpisodeCollectionTypeUseCase> { GetEpisodeCollectionTypeUseCaseImpl(koin) }
    single<GetAnimeScheduleFlowUseCase> { GetAnimeScheduleFlowUseCaseImpl(get()) }
    single<GetAnimeSeasonIdsFlowUseCase> { GetAnimeSeasonIdsFlowUseCaseImpl() }
    single<PostCommentUseCase> { PostCommentUseCaseImpl(get()) }
    single<GetPreferredMediaSourceSortingUseCase> { GetPreferredMediaSourceSortingUseCaseImpl(get()) }
    single<GetMediaSelectorSourceTiersUseCase> { GetMediaSelectorSourceTiersUseCaseImpl(get()) }
    single<GetEpisodeTypeFiltersUseCase> { GetEpisodeTypeFiltersUseCaseImpl(get()) }
    single<GetMediaSelectorSettingsUseCase> { GetMediaSelectorSettingsUseCaseImpl(get()) }
    single<GetMediaSourceInstancesUseCase> { GetMediaSourceInstancesUseCaseImpl(get()) }
    single<GetSubjectRecommendationUseCase> { GetSubjectRecommendationUseCaseImpl(get(), get()) }
    single<GetMediaCacheUseCase> { GetMediaCacheUseCaseImpl(get()) }
    single<DeleteCacheUseCase> { DeleteCacheUseCaseImpl(get(), get()) }
    single<AddDownloadUseCase> {
        AddDownloadUseCaseImpl(get(), cacheDanmaku = { get<DanmakuRepository>().cacheDanmakuIfNeeded(it) })
    }
    single {
        DownloadRequestSessionFactory(
            get(), get(), get(), MediaSelectorFactory.withKoin(koin), get(), get(),
            seriesInfo = { get<SubjectRelationsRepository>().seriesInfoForFetchOrNull(it) },
            withRegionalNames = { request, series -> withRegionalNames(get<TmdbSubjectMapRepository>(), request, series) },
        )
    }
    single<GetPreferredWebMediaSourceUseCase> { GetPreferredWebMediaSourceUseCaseImpl(get()) }
    single<SetPreferredWebMediaSourceUseCase> { SetPreferredWebMediaSourceUseCaseImpl(get()) }
    single<ReplayBrowseMemoryUseCase> {
        ReplayBrowseMemoryUseCaseImpl(get(), get<MediaSourceManager>().allInstances)
    }
    // 播放线索: 切集时先顺着上一集的资源找 (各类资源的实现在这里登记)
    single<EpisodeContinuation> {
        val instances = get<MediaSourceManager>().allInstances
        // 按顺序认领资源: 网盘的资源也是在线类, 要排在在线源前面
        EpisodeContinuations(
            listOf(
                DriveEpisodeContinuation(get(), instances),
                TorrentContinuation(instances),
                WebSourceContinuation(instances, subjectUrlOf = get<SelectorMediaSourceEpisodeCacheRepository>()::subjectUrlOf),
            ),
        )
    }
    single<PlaybackLineageSelection> { PlaybackLineageSelection(get(), get(), PreferencesRememberedSourceForgetter(get())) }
    single<SourceSelectionService> { sourceSelectionServiceOf(getKoin()) }
    single<EpisodeCacheSelection> {
        val koin = getKoin()
        EpisodeCacheSelection(
            get(), get(), get(),
            finishedCaches = { subjectId, episode -> koin.get<MediaDownloadManager>().finishedCacheMediaIds(subjectId, episode) },
            playUnfinishedFirst = { koin.get<SettingsRepository>().mediaCacheSettings.flow.first().playUnfinishedCacheFirst },
        )
    }
}

val GlobalKoin get() = KoinPlatform.getKoin()
