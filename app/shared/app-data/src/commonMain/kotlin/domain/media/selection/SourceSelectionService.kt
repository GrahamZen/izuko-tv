/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.repository.media.EpisodePreferencesRepository
import me.him188.ani.app.data.network.TmdbSubjectMapRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.episode.SubjectEpisodeInfoBundle
import me.him188.ani.app.domain.media.continuation.EpisodeContinuation
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.coversEpisodeOf
import me.him188.ani.app.domain.media.continuation.encodedKey
import me.him188.ani.app.domain.media.continuation.selectionSnapshotOf
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.fetch.MediaSourceFetchState
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.media.fetch.create
import me.him188.ani.app.domain.media.selector.DefaultMediaSelector
import me.him188.ani.app.domain.media.selector.KindOrder
import me.him188.ani.app.domain.media.selector.MaybeExcludedMedia
import me.him188.ani.app.domain.media.selector.MediaAutoSelectSnapshot
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.media.selector.MediaSelectionDecider
import me.him188.ani.app.domain.media.selector.MediaSourceSelectionSnapshot
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.media.selector.UnsafeOriginalMediaAccess
import me.him188.ani.app.domain.media.selector.filter.MediaSelectorFilterSortAlgorithm
import me.him188.ani.app.domain.mediasource.search.TitleForms
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind
import kotlinx.coroutines.Dispatchers
import org.koin.core.Koin
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * 一套选源偏好, 合并照播放的选源器: [subject] (这部作品记的, 播放时手选存下的) 叠在 [default] 上.
 * 连载中用播放的那套 ([playbackOf]); 已完结的订阅那一套由订阅给 ([subject] 为空).
 */
data class SelectionPreferences(
    val subject: MediaPreference,
    val default: MediaPreference,
    val settings: MediaSelectorSettings,
) {
    companion object {
        /** 播放的那套: 这部作品记的偏好、默认偏好、选源设置 */
        suspend fun playbackOf(subjectId: Int, episodePreferences: EpisodePreferencesRepository, settings: SettingsRepository): SelectionPreferences =
            SelectionPreferences(
                subject = episodePreferences.mediaPreferenceFlow(subjectId).first(),
                default = settings.defaultMediaPreference.flow.first(),
                settings = settings.mediaSelectorSettings.flow.first(),
            )
    }
}

/**
 * 选源服务的输入: 这一集 ([bundle]) 与各源交出的结果 ([results]: 整部的, 含别的集; 本地缓存不算).
 * [request] 是查这批结果用的请求 (用户在编辑器里改了当前集集数时以它为准); null 时照 [bundle] 建.
 */
data class SelectionInput(
    val bundle: SubjectEpisodeInfoBundle,
    val results: List<Media>,
    val request: MediaFetchRequest? = null,
)

/**
 * 选源服务: 不联网, 拿一批结果、这一集与一套偏好, 给
 * - [versions]: 这一集按线索分的版本 (偏好内 / 偏好外 / 已排除), 同一个 BT 发布在几个站上的合成一个;
 * - [preferred]: 只按偏好挑一个版本, 没有偏好内的就没有;
 * - [best]: 按偏好挑一条, 挑不出就兜底, 同播放的自动选源查完以后那一步;
 * - [onLineage] / [onLineageUnfiltered]: 结果里一条线索上的这一集.
 *
 * 过滤、排序、偏好合并都照播放的选源器 (每次调用用 [contexts] 的上下文建一个选源器, 取一份自动选源快照), 不另写一套.
 * 先顺着版本找还是先挑, 由调用方的规则决定; 结果从哪来 (查询会话、查询中心) 也由调用方定.
 */
class SourceSelectionService(
    private val contexts: SelectorContexts,
    private val continuation: EpisodeContinuation,
    /** 数据源给人看的名字 (按 mediaSourceId), 在线源的版本名用 */
    private val sourceNames: suspend () -> Map<String, String>,
    /** 等选源器的上下文准备好 (知道是哪一集、各项读出来) 的上限 */
    private val timeout: Duration = 10.seconds,
    /** 过滤、排序在哪算 (同播放的选源器) */
    private val computeContext: CoroutineContext = Dispatchers.Default,
) {
    private val algorithm = MediaSelectorFilterSortAlgorithm()

    /** 这一集的版本, 按选源器的先后排 (偏好内的在前, 然后偏好外, 最后已排除); 上下文 [timeout] 内没准备好为 null */
    suspend fun versions(input: SelectionInput, preferences: SelectionPreferences): List<Version>? {
        val snapshot = snapshotOf(input, preferences) ?: return null
        return versionsOf(input.network(), snapshot)
    }

    /**
     * 只按偏好挑一个版本: 偏好内的版本里, 照选源顺序 ([MediaSelectionDecider.findPreferred]) 挑中的那条所在的版本.
     * 不挑 [excludedKeys] 里的版本 ([Version.key]) 与 [excludedMediaIds] 里的资源. 没有为 null; 上下文没准备好也为 null.
     */
    suspend fun preferred(
        input: SelectionInput,
        preferences: SelectionPreferences,
        excludedKeys: Set<String> = emptySet(),
        excludedMediaIds: Set<String> = emptySet(),
    ): Version? {
        val snapshot = snapshotOf(input, preferences) ?: return null
        val allowed = versionsOf(input.network(), snapshot).filter { it.standing == VersionStanding.PREFERRED && it.key !in excludedKeys }
        val versionOf = allowed.flatMap { version -> version.media.map { it.mediaId to version } }.toMap()
        val candidates = snapshot.preferred.filter { it.result.mediaId in versionOf && it.result.mediaId !in excludedMediaIds }
        val media = MediaSelectionDecider.findPreferred(candidates, snapshot.preference, snapshot.availableAlliances, snapshot.context, snapshot.settings)
        return media?.let { versionOf.getValue(it.mediaId) }
    }

    /** 按偏好挑一条, 挑不出就兜底 ([MediaSelectionDecider.findByPreference]), 同播放的自动选源; 不挑 [excludedMediaIds] 里的 */
    suspend fun best(input: SelectionInput, preferences: SelectionPreferences, excludedMediaIds: Set<String> = emptySet()): Media? {
        val snapshot = snapshotOf(input, preferences) ?: return null
        val candidates = snapshot.preferred.filter { it.result.mediaId !in excludedMediaIds }
        return MediaSelectionDecider.findByPreference(candidates, snapshot.preference, snapshot.availableAlliances, snapshot.context, snapshot.settings)
    }

    /**
     * 结果里 [lineage] 上的这一集, 照选源器的过滤与先后 (被排除的不要); 几个站收了同一条时记线索的那个站优先.
     * 不要 [excludedMediaIds] 里的. 没有为 null.
     */
    suspend fun onLineage(
        input: SelectionInput,
        preferences: SelectionPreferences,
        lineage: PlaybackLineage,
        excludedMediaIds: Set<String> = emptySet(),
    ): Media? {
        val snapshot = snapshotOf(input, preferences) ?: return null
        return pickOn(lineage, snapshot.candidates.map { it.result }.filter { it.mediaId !in excludedMediaIds })
    }

    /**
     * 结果里 [lineage] 上的这一集, 不管选源器的排除规则 (排除的字幕组、标题关键词、条目名对不上…), 只认是这一集、在这条线索上:
     * 用户从「已排除」里指定的版本就是要它. 不要 [excludedMediaIds] 里的. 没有为 null.
     */
    fun onLineageUnfiltered(input: SelectionInput, lineage: PlaybackLineage, excludedMediaIds: Set<String> = emptySet()): Media? {
        val request = input.requestOrDefault()
        return pickOn(lineage, input.network().filter { it.coversEpisodeOf(request) && it.mediaId !in excludedMediaIds })
    }

    private fun pickOn(lineage: PlaybackLineage, candidates: List<Media>): Media? {
        val onLineage = candidates.filter { continuation.continues(lineage, it) }
        return onLineage.firstOrNull { it.mediaSourceId == lineage.mediaSourceId } ?: onLineage.firstOrNull()
    }

    /** 用这套偏好建一个选源器, 对这批结果 (当作都查完了) 取一份自动选源快照 */
    private suspend fun snapshotOf(input: SelectionInput, preferences: SelectionPreferences): MediaAutoSelectSnapshot? {
        val results = input.network()
        val selector = DefaultMediaSelector(
            contexts.contextOf(input.bundle, flowOf(input.requestOrDefault())),
            flowOf(results),
            savedUserPreference = flowOf(preferences.subject),
            savedDefaultPreference = flowOf(preferences.default),
            mediaSelectorSettings = flowOf(preferences.settings),
            flowCoroutineContext = computeContext,
            enableCaching = false,
        )
        val sources = results.groupBy { it.mediaSourceId }.map { (sourceId, list) ->
            MediaSourceSelectionSnapshot(sourceId, list.first().kind, MediaSourceFetchState.Succeed(0), list)
        }
        return selectionSnapshotOf(sources, selector, timeout)
    }

    /**
     * 按线索分组. 这一集的资源照选源器过滤 (被排除的照样分组; 别的集不算) 与排序; 版本按选源器的先后排
     * (偏好内的在前, 然后偏好外, 最后已排除), 同一个 BT 发布合成一个 ([mergeSameReleases]).
     */
    @OptIn(UnsafeOriginalMediaAccess::class)
    private suspend fun versionsOf(network: List<Media>, snapshot: MediaAutoSelectSnapshot): List<Version> {
        val names = sourceNames()
        val episode = algorithm.sortMediaList(
            algorithm.filterMediaList(network, snapshot.preference, snapshot.settings, snapshot.context),
            snapshot.settings, snapshot.context,
        ).filter { it.exclusionReason.isOfThisEpisode() }

        val lineages = HashMap<String, PlaybackLineage?>()
        suspend fun lineageOf(media: Media): PlaybackLineage? =
            if (media.mediaId in lineages) lineages[media.mediaId] else continuation.lineageOf(media).also { lineages[media.mediaId] = it }

        // 各线索出到的最大一集 (整部的结果, 含别的集)
        val latestByKey = HashMap<String, EpisodeSort>()
        for (media in network) {
            val key = lineageOf(media)?.encodedKey() ?: continue
            val latest = media.episodeRange?.knownSorts?.maxOrNull() ?: continue
            if (latestByKey[key]?.let { latest > it } != false) latestByKey[key] = latest
        }

        val byKey = LinkedHashMap<String, MutableList<MaybeExcludedMedia>>()
        val lineageByKey = HashMap<String, PlaybackLineage>()
        for (entry in episode) {
            val lineage = lineageOf(entry.original) ?: continue
            val key = lineage.encodedKey()
            byKey.getOrPut(key) { mutableListOf() }.add(entry)
            lineageByKey.putIfAbsent(key, lineage)
        }

        return byKey.map { (key, entries) ->
            val lineage = lineageByKey.getValue(key)
            val included = entries.filterIsInstance<MaybeExcludedMedia.Included>()
            val preferredPick = MediaSelectionDecider.findPreferred(
                included, snapshot.preference, snapshot.availableAlliances, snapshot.context, snapshot.settings,
            )
            // 全被排除时 (没有放行的) 才用到
            val closestExcluded by lazy(LazyThreadSafetyMode.NONE) { closestToUsable(entries.filterIsInstance<MaybeExcludedMedia.Excluded>()) }
            val best = preferredPick ?: included.firstOrNull()?.result ?: closestExcluded.original
            val standing = when {
                preferredPick != null -> VersionStanding.PREFERRED
                included.isNotEmpty() -> VersionStanding.NOT_PREFERRED
                else -> VersionStanding.EXCLUDED
            }
            val batch = isBatch(lineage, best)
            Version(
                lineage = lineage,
                key = key,
                name = versionNameOf(lineage, best, names[lineage.mediaSourceId]),
                category = lineage.category,
                mediaSourceId = lineage.mediaSourceId,
                tier = snapshot.context.mediaSourceTiers?.get(best.mediaSourceId, best.properties.alliance),
                media = entries.map { it.original },
                best = best,
                standing = standing,
                excludedBy = if (standing == VersionStanding.EXCLUDED) closestExcluded.exclusionReason else null,
                // 同 findPreferred 判类别的那一处: 一条线索上的资源同一个源, 照 best 的类别
                kindListed = KindOrder.allows(best, snapshot.settings, snapshot.context),
                episodeSizeBytes = episodeSizeOf(best, batch),
                batch = batch,
                latestEpisode = latestByKey[key],
                occurrences = entries.size,
            )
        }.sortedBy { it.standing.ordinal }.let(::mergeSameReleases)
    }

    private fun SelectionInput.network(): List<Media> = results.filter { it.kind != MediaSourceKind.LocalCache }.distinctBy { it.mediaId }

    private fun SelectionInput.requestOrDefault(): MediaFetchRequest = request ?: MediaFetchRequest.create(
        bundle.subjectCollectionInfo.subjectInfo,
        bundle.episodeCollectionInfo.episodeInfo,
        episodes = bundle.subjectCollectionInfo.episodes.map { it.episodeInfo },
        seriesInfo = bundle.seriesInfo,
    )
}

/** 第 0 条规则 (按集) 排除的不算这一集的资源; 缓存没下完的也不算 */
private fun MediaExclusionReason?.isOfThisEpisode(): Boolean =
    this !is MediaExclusionReason.EpisodeMismatch && this != MediaExclusionReason.CacheNotReady

/**
 * 同一个 BT 发布在几个站上各成一个版本 (蜜柑、动漫花园、AnimeGarden 都收了同一个种子; 字幕组也可能各站认得不一样) 的合成一个,
 * 记先列出的那一个: 键、名字、最好的那条、大小都取它, 后面几个的资源并进来、条数相加、出到的最大一集取大的.
 * 同一个发布 = 有一条资源是同一个种子 ([torrentHashOf]); 认不出种子的那条按规范化后的原标题 ([TitleForms.compact]) 相同认
 * (各站写的大小常差几十字节, 不比大小). 在线源、网盘不合.
 */
internal fun mergeSameReleases(versions: List<Version>): List<Version> {
    val merged = ArrayList<Version>(versions.size)
    val byHash = HashMap<String, Int>()
    val byTitleOfHashed = HashMap<String, Int>()
    val byTitleOfUnhashed = HashMap<String, Int>()
    for (version in versions) {
        if (version.category != SourceCategory.BT) {
            merged += version
            continue
        }
        val releases = version.media.map { torrentHashOf(it) to TitleForms.compact(it.originalTitle) }
        // 有种子的先按种子认, 再跟认不出种子的比标题; 认不出种子的跟谁都比标题
        val target = releases.firstNotNullOfOrNull { (hash, title) ->
            if (hash != null) byHash[hash] ?: byTitleOfUnhashed[title] else byTitleOfUnhashed[title] ?: byTitleOfHashed[title]
        }
        val index = if (target == null) {
            merged += version
            merged.lastIndex
        } else {
            val into = merged[target]
            merged[target] = into.copy(
                media = (into.media + version.media).distinctBy { it.mediaId },
                occurrences = into.occurrences + version.occurrences,
                latestEpisode = listOfNotNull(into.latestEpisode, version.latestEpisode).maxOrNull(),
            )
            target
        }
        for ((hash, title) in releases) {
            if (hash != null) {
                byHash.putIfAbsent(hash, index)
                byTitleOfHashed.putIfAbsent(title, index)
            } else {
                byTitleOfUnhashed.putIfAbsent(title, index)
            }
        }
    }
    return merged
}

/** 正式的选源服务: 上下文与数据源的名字从本机的数据源、缓存、港台译名对应表读 */
fun sourceSelectionServiceOf(koin: Koin): SourceSelectionService {
    val mediaSourceManager = koin.get<MediaSourceManager>()
    return SourceSelectionService(
        SelectorContexts.of(mediaSourceManager, koin.get<MediaDownloadManager>(), koin.getOrNull<TmdbSubjectMapRepository>()),
        koin.get<EpisodeContinuation>(),
        sourceNames = { mediaSourceManager.allInstances.first().associate { it.mediaSourceId to it.source.info.displayName } },
    )
}
