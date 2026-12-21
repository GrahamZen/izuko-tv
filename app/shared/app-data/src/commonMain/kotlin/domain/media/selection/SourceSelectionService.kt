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
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.episode.displayName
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
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.topic.EpisodeRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.him188.ani.utils.logging.debug
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.koin.core.Koin
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * 一套选源偏好, 合并照播放的选源器: [subject] (这部作品记的, 播放时手选存下的) 叠在 [default] 上.
 * 播放的那套照 [playbackOf]; 订阅挑版本用的两套由订阅给 ([subject] 为空: 只照整机的偏好).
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

/** [SourceSelectionService.versionsAndPreferred] 的结果: 这一集的版本 [versions] 与只按偏好挑的那一个 [preferred] (没有偏好内的为 null) */
data class VersionsAndPreferred(val versions: List<Version>, val preferred: Version?)

/**
 * 选源服务真分了一次版本 (没记着、也没别人在分): 哪部哪集 ([subjectId]、[episodeId])、范围 [scope]、几条结果 [results]、分出几个版本 [versions]
 * (选源器没准备好、分不出为 null)、用了几毫秒 [millis]、谁为什么要分 [purpose] (调用方给, 如「版本列表: 结果变了」)
 */
data class GroupingEvent(
    val subjectId: Int,
    val episodeId: Int,
    val scope: SelectionScope,
    val results: Int,
    val versions: Int?,
    val millis: Long,
    val purpose: String,
)

/**
 * 选源服务的输入: 这一集 ([bundle]) 与各源交出的结果 ([results]: 整部的, 含别的集; 本地缓存不算).
 * [request] 是查这批结果用的请求 (用户在编辑器里改了当前集集数时以它为准); null 时照 [bundle] 建.
 * [scope] 选整部还是这一集 (见 [SelectionScope]); 整部的调用方明说, 其余都是这一集.
 */
data class SelectionInput(
    val bundle: SubjectEpisodeInfoBundle,
    val results: List<Media>,
    val request: MediaFetchRequest? = null,
    val scope: SelectionScope = SelectionScope.Episode,
)

/**
 * 选源服务: 不联网, 拿一批结果、这一集与一套偏好, 给
 * - [versions]: 这一集按线索分的版本 (偏好内 / 偏好外 / 已排除), 同一个 BT 发布在几个站上的合成一个; 给了上一集时连同还没发这一集的;
 * - [preferred]: 只按偏好挑一个版本, 没有偏好内的就没有 (给了上一集时还没发这一集的也在里面挑);
 * - [best]: 按偏好挑一条, 挑不出就兜底, 同播放的自动选源查完以后那一步;
 * - [onLineage] / [onPinned]: 结果里一条线索上的这一集 (照偏好 / 你指定的不套偏好);
 *   要分开「挑不出」与「上下文没准备好」的用 [pickPreferred] / [pickOnLineage] / [pickOnPinned] ([LineagePick]).
 *
 * 过滤、排序、偏好合并都照播放的选源器 (每次调用用 [contexts] 的上下文建一个选源器, 取一份自动选源快照), 不另写一套.
 * 先顺着版本找还是先挑, 由调用方的规则决定; 结果从哪来 (查询会话、查询中心) 也由调用方定.
 * 要建选源器、过滤排序整批结果的 (suspend 的那几个) 都在 computeContext 上算 (结果没几条的在 lightContext), 不占调用方的线程 (界面在主线程上收也不卡).
 *
 * 分好的版本 ([versions]、[preferred]、[versionsAndPreferred] 用的那一份) 记在内存里, 后台挑版本与版本列表、预览共用 ([VersionGroupingCache]):
 * 同一部同一集、同一个范围、同一套偏好、同一份上一集、同一批结果 (按 mediaId 认, 见 [GroupingKey]) 只分一次, 谁先分了另一边直接拿;
 * 真分了一次照 [onGrouped] 打一行日志. 分到一半被取消的在下一步停下 (各步之间、按线索分组的每一路之间看一次).
 * 选源上下文里的 (数据源的启用、等级) 不在认法里: 改了以后重新查回来的结果变了, 就是另一份.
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
    /** 结果没几条的 (至多 [LIGHT_RESULTS] 条: 本机的几份、保存时的核对) 在哪算: 正式的不跟大分组排同一条道, 不等它们 */
    private val lightContext: CoroutineContext = computeContext,
    /** 真分了一次版本时调 (默认打一行日志, 上机照它量) */
    private val onGrouped: (GroupingEvent) -> Unit = ::logGrouping,
) {
    private val algorithm = MediaSelectorFilterSortAlgorithm()

    /** 分好的版本 (见类说明) */
    private val grouped = VersionGroupingCache<Built>(GROUPED_MAX_RESULTS, GROUPED_MAX_ENTRIES)

    /** 逐条筛选的记忆表: 同一部的结果分几批交来时只筛新来的 (见 [FilterMemos]) */
    private val filterMemos = FilterMemos(FILTER_MEMO_TABLES)

    /**
     * 这一集的版本, 按选源器的先后排 (偏好内的在前, 然后偏好外, 最后已排除). 给了上一集 [previous] (同一批结果、上一集) 时, 上一集有、
     * 这一集还没有的版本也列上 ([Version.behind], 见 [behindOf]), 同一种里排在有这一集的后面; 这两集都没有满足偏好的 (各组都慢好几集) 时
     * 往回找结果里有满足偏好的最新一集, 照它与它的上一集也列上 (见 [newestReleasedBefore]). 上下文 [timeout] 内没准备好为 null.
     * [purpose] 谁为什么要分 (只写进日志).
     */
    suspend fun versions(input: SelectionInput, preferences: SelectionPreferences, previous: SelectionInput? = null, purpose: String = ""): List<Version>? =
        withContext(contextFor(input)) { builtOf(input, preferences, previous, purpose)?.versions() }

    /**
     * 只按偏好挑一个版本: 偏好内的版本里, 照选源顺序 ([MediaSelectionDecider.findPreferred]) 挑中的那条所在的版本.
     * 给了上一集 [previous] 时还没发这一集的版本 ([behindOf]) 也一起挑: 照选源顺序它们排得靠前就挑它们, 一样好时有这一集的先.
     * 不挑 [excludedKeys] 里的版本 ([Version.key]) 与 [excludedMediaIds] 里的资源. 没有为 null; 上下文没准备好也为 null.
     */
    suspend fun preferred(
        input: SelectionInput,
        preferences: SelectionPreferences,
        excludedKeys: Set<String> = emptySet(),
        excludedMediaIds: Set<String> = emptySet(),
        previous: SelectionInput? = null,
        purpose: String = "",
    ): Version? = withContext(contextFor(input)) { builtOf(input, preferences, previous, purpose)?.preferred(excludedKeys, excludedMediaIds) }

    /**
     * [versions] 与 [preferred] (不排除什么) 一起: 选源器的快照、上一集的那份各只建一次 (一部作品的整批结果过滤一遍要几秒, 预览一次两样都要).
     * 上下文没准备好为 null.
     */
    suspend fun versionsAndPreferred(
        input: SelectionInput,
        preferences: SelectionPreferences,
        previous: SelectionInput? = null,
        purpose: String = "",
    ): VersionsAndPreferred? =
        withContext(contextFor(input)) {
            builtOf(input, preferences, previous, purpose)?.let { built -> VersionsAndPreferred(built.versions(), built.preferred(emptySet(), emptySet())) }
        }

    /**
     * 这一集的快照与分出的版本 [current], 给了上一集时连同还没发这一集的 [behind] (照哪一集认的各一份, 新的在前; 各只建一次,
     * [versions] / [preferred] 照它出). [wholeFinished] = 完结作品的整部选 ([SelectionScope.wholeFinished]).
     */
    private class Built(val snapshot: MediaAutoSelectSnapshot, val current: Grouped, val behind: List<Behind>, val wholeFinished: Boolean) {
        fun versions(): List<Version> =
            if (behind.isEmpty()) current.versions else (current.versions + behind.flatMap { it.versions }).sortedBy { it.standing.ordinal }

        fun preferred(excludedKeys: Set<String>, excludedMediaIds: Set<String>): Version? {
            fun allowed(versions: List<Version>) = versions.filter { it.standing == VersionStanding.PREFERRED && it.key !in excludedKeys }
            val versions = allowed(current.versions) + behind.flatMap { allowed(it.versions) }
            val versionOf = versions.flatMap { version -> version.media.map { it.mediaId to version } }.toMap()
            // 完结的整部选: 档位照这一季各路满足偏好的资源定 (不只看有最后一集的; 只有第 1–11 集的合集也在里面比), 档内再由附加规则比覆盖 (VersionRules).
            // 其余照这一集的: 有这一集的在前, 选源器在一样好的里取先列的那条
            val pool = if (wholeFinished) current.candidates else snapshot.preferred + behind.flatMap { it.snapshot.preferred }
            val candidates = pool.filter { it.result.mediaId in versionOf && it.result.mediaId !in excludedMediaIds }
            val seasonAlliances = if (wholeFinished) pool.map { it.result.properties.alliance } else emptyList()
            val alliances = (snapshot.availableAlliances + behind.flatMap { it.snapshot.availableAlliances } + seasonAlliances).distinct().sorted()
            val media = MediaSelectionDecider.findPreferred(candidates, snapshot.preference, alliances, snapshot.context, snapshot.settings)
            return media?.let { versionOf.getValue(it.mediaId) }
        }
    }

    /**
     * 这一份的 [Built]: 记着的直接拿, 别人在分就等它, 不然建一份 (真建了照 [onGrouped] 记一行); 上下文没准备好 (这一集的、上一集的) 为 null.
     * 在调用方的线程上跑, 对外的入口先切到 [contextFor] 给的那一处
     */
    private suspend fun builtOf(input: SelectionInput, preferences: SelectionPreferences, previous: SelectionInput?, purpose: String): Built? {
        val network = input.network()
        val ids = network.mapTo(HashSet()) { it.mediaId }
        val previousIds = previous?.let { if (it.results === input.results) ids else it.network().mapTo(HashSet()) { media -> media.mediaId } }
        val key = GroupingKey.of(input, ids, preferences, previous, previousIds)
        val started = TimeSource.Monotonic.markNow()
        val got = grouped.getOrCompute(key) { buildOf(input, network, preferences, previous) }
        val bundle = input.bundle
        if (got.computed) {
            val versions = got.value?.let { built -> built.current.versions.size + built.behind.sumOf { it.versions.size } }
            onGrouped(GroupingEvent(bundle.subjectId, bundle.episodeId, input.scope, network.size, versions, started.elapsedNow().inWholeMilliseconds, purpose))
        } else {
            selectionLogger.debug { "Selection: reused the versions of subject ${bundle.subjectId} episode ${bundle.episodeId} (${input.scope.label}) for $purpose" }
        }
        return got.value
    }

    /** [input] 在哪算: 结果没几条的在 [lightContext], 其余在 [computeContext] */
    private fun contextFor(input: SelectionInput): CoroutineContext =
        if (input.results.size <= LIGHT_RESULTS) lightContext else computeContext

    /** 建一份 [Built] (不看记着的); 上下文没准备好为 null. 各步之间看一次取消了没有, 取消了的不往下算 */
    private suspend fun buildOf(input: SelectionInput, network: List<Media>, preferences: SelectionPreferences, previous: SelectionInput?): Built? {
        val snapshot = snapshotOf(input, preferences) ?: return null
        currentCoroutineContext().ensureActive()
        val bundle = input.bundle
        val season = filterMemos.with(FilterMemos.Key(FilterMemos.Pass.SEASON, bundle.subjectId, bundle.episodeId)) { memo ->
            SeasonMatch.of(algorithm, network, snapshot, input.episodeInfos(), memo)
        }
        currentCoroutineContext().ensureActive()
        val current = versionsOf(network, snapshot, input.requestOrDefault(), input.mainEpisodeCount(), input.scope, season, bundle.subjectId, bundle.episodeId)
        if (previous == null) return Built(snapshot, current, emptyList(), input.scope.wholeFinished)
        val behind = listOf(behindOf(input, season, previous, preferences) ?: return null)
        val standings = (current.versions + behind.single().versions).mapTo(HashSet()) { it.standing }
        // 两集都没有满足偏好的: 照结果里满足偏好的最新一集与它的上一集认
        val newest = if (VersionStanding.PREFERRED in standings) null else {
            newestReleasedBefore(previous, input, network, snapshot, season, orOutsidePreference = VersionStanding.NOT_PREFERRED !in standings)
        }
        newest ?: return Built(snapshot, current, behind, input.scope.wholeFinished)
        currentCoroutineContext().ensureActive()
        val older = ArrayList<Behind>()
        older += behindOf(input, season, newest, preferences) ?: return null
        newest.previousEpisode()?.let { older += behindOf(newest, season, it, preferences) ?: return null }
        return Built(snapshot, current, behind + older, input.scope.wholeFinished)
    }

    /**
     * [previous] 以前的正片里, 结果 [network] 中有满足偏好的 (照 [input] 的 [snapshot]; 只认这部这一季的, [season]) 的最新一集: 换成那一集的输入.
     * 哪一集都没有满足偏好的时, [orOutsidePreference] 为 true 的取有能用的 (没被排除的) 最新一集. 只照资源写的集号认, 不看那几集的播出日期; 没有为 null
     */
    private suspend fun newestReleasedBefore(
        previous: SelectionInput,
        input: SelectionInput,
        network: List<Media>,
        snapshot: MediaAutoSelectSnapshot,
        season: SeasonMatch,
        orOutsidePreference: Boolean,
    ): SelectionInput? {
        val bundle = input.bundle
        val usable = filterMemos.with(FilterMemos.Key(FilterMemos.Pass.WHOLE, bundle.subjectId, bundle.episodeId)) { memo ->
            val prepared = memo.prepare(network, snapshot.preference, snapshot.settings, snapshot.context)
            algorithm.filterMediaListForSubject(network, snapshot.preference, snapshot.settings, snapshot.context, prepared)
        }.filterIsInstance<MaybeExcludedMedia.Included>().filter { season.isOfThisSeason(it.result) }
        val earlier = generateSequence(previous.previousEpisode()) { it.previousEpisode() }
            .map { it to it.requestOrDefault() }
            .map { (episode, request) -> episode to usable.filter { it.result.coversEpisodeOf(request) } }
            .filter { (_, media) -> media.isNotEmpty() }
            .toList()
        return earlier.firstOrNull { (_, media) -> preferredOf(media, snapshot) != null }?.first ?: earlier.firstOrNull()?.first?.takeIf { orOutsidePreference }
    }

    /** [included] 里照 [snapshot] 的偏好挑出来的那条; 都不满足偏好为 null */
    private fun preferredOf(included: List<MaybeExcludedMedia.Included>, snapshot: MediaAutoSelectSnapshot): Media? = MediaSelectionDecider.findPreferred(
        // 这部作品播放时记下的字幕组、分辨率、字幕语言、数据源是硬条件 (同播放时自动选源的偏好内候选), 对不上的算偏好外
        algorithm.filterByPreference(included, snapshot.preference).filterIsInstance<MaybeExcludedMedia.Included>(),
        snapshot.preference, snapshot.availableAlliances, snapshot.context, snapshot.settings,
    )

    /** 还没发这一集的版本 ([versions]) 与分它们用的那一份快照 ([snapshot]): 照上一集的, 各组都慢好几集时照更早的那一集的 */
    private class Behind(val snapshot: MediaAutoSelectSnapshot, val versions: List<Version>)

    /**
     * 上一集 ([previous]) 的版本里这一集 ([input]) 还没有的: 这一集的结果里没有一条接得上这条线索 (被排除的也算有; 只认这部这一季的, [season]).
     * 版本的资源、偏好内外照上一集; 上下文没准备好为 null.
     */
    private suspend fun behindOf(input: SelectionInput, season: SeasonMatch, previous: SelectionInput, preferences: SelectionPreferences): Behind? {
        val snapshot = snapshotOf(previous, preferences) ?: return null
        currentCoroutineContext().ensureActive()
        val request = input.requestOrDefault()
        // 这一集有没有照这部这一季的看 (同组别的季同集号的不算这一集已经有了, 被标题词排除的别的季也不算)
        val ofThisEpisode = input.network().filter { season.isOfThisSeason(it) && it.coversEpisodeOf(request) }
        val previousNetwork = previous.network()
        val previousBundle = previous.bundle
        val previousSeason = filterMemos.with(FilterMemos.Key(FilterMemos.Pass.SEASON, previousBundle.subjectId, previousBundle.episodeId)) { memo ->
            SeasonMatch.of(algorithm, previousNetwork, snapshot, previous.episodeInfos(), memo)
        }
        val versions = versionsOf(
            previousNetwork, snapshot, previous.requestOrDefault(), previous.mainEpisodeCount(), SelectionScope.Episode, previousSeason,
            previousBundle.subjectId, previousBundle.episodeId,
        ).versions
            .filter { version -> ofThisEpisode.none { continuation.continues(version.lineage, it) } }
            .map { it.copy(behind = true) }
        return Behind(snapshot, versions)
    }

    /** 按偏好挑一条, 挑不出就兜底 ([MediaSelectionDecider.findByPreference]), 同播放的自动选源; 不挑 [excludedMediaIds] 里的. 挑不出、上下文没准备好都为 null */
    suspend fun best(input: SelectionInput, preferences: SelectionPreferences, excludedMediaIds: Set<String> = emptySet()): Media? =
        withContext(contextFor(input)) {
            val snapshot = snapshotOf(input, preferences) ?: return@withContext null
            val candidates = snapshot.preferred.filter { it.result.mediaId !in excludedMediaIds }
            MediaSelectionDecider.findByPreference(candidates, snapshot.preference, snapshot.availableAlliances, snapshot.context, snapshot.settings)
        }

    /**
     * 为这一集只按偏好挑一条, 不兜底 (订阅替你挑的: 断更、下不成另找, 你要的旧集另找); 不挑 [excludedMediaIds] 里的. 一条都不满足偏好而有没被排除的时
     * [LineagePick.Done.outsidePreference] 为 true (交给你挑)
     */
    suspend fun pickPreferred(input: SelectionInput, preferences: SelectionPreferences, excludedMediaIds: Set<String> = emptySet()): LineagePick =
        withContext(contextFor(input)) {
            val snapshot = snapshotOf(input, preferences) ?: return@withContext LineagePick.NotReady
            val candidates = snapshot.preferred.filter { it.result.mediaId !in excludedMediaIds }
            val media = MediaSelectionDecider.findPreferred(candidates, snapshot.preference, snapshot.availableAlliances, snapshot.context, snapshot.settings)
            LineagePick.Done(media, outsidePreference = media == null && candidates.isNotEmpty())
        }

    /**
     * 结果里 [lineage] 上的这一集, 照选源器的过滤与先后 (被排除的不要); 几个站收了同一条时记线索的那个站优先.
     * 不要 [excludedMediaIds] 里的. 没有为 null; 上下文没准备好也为 null ([pickOnLineage] 分得开).
     */
    suspend fun onLineage(
        input: SelectionInput,
        preferences: SelectionPreferences,
        lineage: PlaybackLineage,
        excludedMediaIds: Set<String> = emptySet(),
    ): Media? = (pickOnLineage(input, preferences, lineage, excludedMediaIds) as? LineagePick.Done)?.media

    /** 同 [onLineage], 上下文没准备好时为 [LineagePick.NotReady] */
    suspend fun pickOnLineage(
        input: SelectionInput,
        preferences: SelectionPreferences,
        lineage: PlaybackLineage,
        excludedMediaIds: Set<String> = emptySet(),
    ): LineagePick = withContext(contextFor(input)) {
        val snapshot = snapshotOf(input, preferences) ?: return@withContext LineagePick.NotReady
        LineagePick.Done(pickOn(lineage, snapshot.candidates.map { it.result }.filter { it.mediaId !in excludedMediaIds }))
    }

    /**
     * 你指定的那一路 [lineage] 上的这一集: 作品、季、集照选源器核对 (同 [onLineage]: 不是这部的、别的季的、开播前很早就发了的、不是这一集的不要),
     * 偏好里的排除都不看 (排除的字幕组、标题须包含 / 排除、生肉): 指定以后才改的偏好照样取, 「已排除」里因偏好被排除的指定了也取得到.
     * [settings] 是那套偏好的选源设置 (只用它认类别). 不要 [excludedMediaIds] 里的. 没有为 null; 上下文没准备好也为 null ([pickOnPinned] 分得开).
     */
    suspend fun onPinned(
        input: SelectionInput,
        settings: MediaSelectorSettings,
        lineage: PlaybackLineage,
        excludedMediaIds: Set<String> = emptySet(),
    ): Media? = (pickOnPinned(input, settings, lineage, excludedMediaIds) as? LineagePick.Done)?.media

    /** 同 [onPinned], 上下文没准备好时为 [LineagePick.NotReady] */
    suspend fun pickOnPinned(
        input: SelectionInput,
        settings: MediaSelectorSettings,
        lineage: PlaybackLineage,
        excludedMediaIds: Set<String> = emptySet(),
    ): LineagePick = withContext(contextFor(input)) {
        val unfiltered = SelectionPreferences(NO_EXCLUSIONS, NO_EXCLUSIONS, settings)
        val snapshot = snapshotOf(input, unfiltered) ?: return@withContext LineagePick.NotReady
        LineagePick.Done(pickOn(lineage, snapshot.candidates.map { it.result }.filter { it.mediaId !in excludedMediaIds }))
    }

    /**
     * J0 / O10 保存「更换资源」时再核对一次, 与单集列表 ([SelectionScope.Episode]) 列成能选的同一个条件: [media] 是这部这一季的 ([SeasonMatch])、
     * 明确覆盖 [input] 里的那一集 (第 0 条规则按集核对、比这一集开播早很久就发的不算; 看不出含哪几集的 BD 分卷与只写「[特典]」的
     * ([MediaExclusionReason.UnknownVolumeEpisodes]) 也不算; 偏好里的排除不看). [settings] 是那套偏好的选源设置 (只用它认类别). 上下文没准备好为 null.
     */
    suspend fun coversEpisode(input: SelectionInput, settings: MediaSelectorSettings, media: Media): Boolean? = withContext(lightContext) {
        val unfiltered = SelectionPreferences(NO_EXCLUSIONS, NO_EXCLUSIONS, settings)
        val one = input.copy(results = listOf(media), scope = SelectionScope.Episode)
        val snapshot = snapshotOf(one, unfiltered) ?: return@withContext null
        val reason = algorithm.filterMediaList(listOf(media), snapshot.preference, snapshot.settings, snapshot.context).singleOrNull()?.exclusionReason
        reason.isOfThisEpisode() && reason != MediaExclusionReason.PublishedBeforeAiring &&
            SeasonMatch.of(algorithm, listOf(media), snapshot, input.episodeInfos()).isOfThisSeason(media)
    }

    /**
     * 分不出偏好内外时 [media] 自己成一个版本 (本机那一份当初那条资源, 见 VersionListing.localCopyVersions): 照「不满足偏好」,
     * 类别在不在 [preferences] 的类别先后里照这一路的类别 (不限为在); 认不出线索为 null
     */
    suspend fun ungradedVersionOf(media: Media, preferences: SelectionPreferences): Version? {
        val lineage = continuation.lineageOf(media) ?: return null
        val batch = isBatch(lineage, media)
        val order = preferences.settings.effectiveKindOrder
        return Version(
            lineage = lineage,
            key = lineage.encodedKey(),
            name = versionNameOf(lineage, media, sourceNames()[lineage.mediaSourceId]),
            category = lineage.category,
            mediaSourceId = lineage.mediaSourceId,
            tier = null,
            media = listOf(media),
            best = media,
            standing = VersionStanding.NOT_PREFERRED,
            excludedBy = null,
            kindListed = order.isEmpty() || lineage.category in order,
            episodeSizeBytes = episodeSizeOf(media, batch),
            batch = batch,
            latestEpisode = null,
            occurrences = 1,
        )
    }

    /** [media] 是哪一路的 (线索的键, 同 [Version.key]); 认不出为 null */
    suspend fun lineageKeyOf(media: Media): String? = continuation.lineageOf(media)?.encodedKey()

    /**
     * [versions] 里 [lineage] 上的那一个版本: 资源里有线索记着的那一条本身的 (如看过的整季包 v2; 同组同规格的 v1 也接得上) 优先,
     * 再是资源里有接着这条线索的 (同播放顺着线索认); 没有为 null
     */
    fun versionOn(versions: List<Version>, lineage: PlaybackLineage): Version? =
        versions.firstOrNull { version -> version.media.any { continuation.isOrigin(lineage, it) } }
            ?: versions.firstOrNull { version -> version.media.any { continuation.continues(lineage, it) } }

    /** 线索上的那一条: 线索记着的那一条资源本身 ([EpisodeContinuation.isOrigin], 如挑中的整季包) 在就是它; 不在时记线索的那个站优先 */
    private fun pickOn(lineage: PlaybackLineage, candidates: List<Media>): Media? {
        val onLineage = candidates.filter { continuation.continues(lineage, it) }
        return onLineage.firstOrNull { continuation.isOrigin(lineage, it) }
            ?: onLineage.firstOrNull { it.mediaSourceId == lineage.mediaSourceId }
            ?: onLineage.firstOrNull()
    }

    /**
     * 用这套偏好建一个选源器, 对这批结果 (当作都查完了) 取一份自动选源快照. 整部选时作品完结与否照 [SelectionScope.WholeSubject.finished]
     * (优先整季包照它), 不照播放端的判法. 选源设置里的「隐藏完结作品的单集」只管播放, 订阅不看 (订阅设计 J0): 建选源器前关掉,
     * 整部、单集、指定的那一路取集、保存时的核对都不按它排除
     */
    private suspend fun snapshotOf(input: SelectionInput, preferences: SelectionPreferences): MediaAutoSelectSnapshot? {
        val results = input.network()
        val scope = input.scope
        val context = contexts.contextOf(input.bundle, flowOf(input.requestOrDefault()))
        val selector = DefaultMediaSelector(
            if (scope is SelectionScope.WholeSubject) context.map { it.copy(subjectFinished = scope.finished) } else context,
            flowOf(results),
            savedUserPreference = flowOf(preferences.subject),
            savedDefaultPreference = flowOf(preferences.default),
            mediaSelectorSettings = flowOf(preferences.settings.copy(hideSingleEpisodeForCompleted = false)),
            flowCoroutineContext = contextFor(input),
            enableCaching = false,
        )
        val sources = results.groupBy { it.mediaSourceId }.map { (sourceId, list) ->
            MediaSourceSelectionSnapshot(sourceId, list.first().kind, MediaSourceFetchState.Succeed(0), list)
        }
        return selectionSnapshotOf(sources, selector, timeout)
    }

    /** 分出的版本 [versions] 与完结的整部选时各路满足偏好的资源 [candidates] (照它们定档位, 见 [Built.preferred]; 别的时候不用) */
    private class Grouped(val versions: List<Version>, val candidates: List<MaybeExcludedMedia.Included>)

    /**
     * 按线索分组. 资源照选源器过滤 (被排除的照样分组) 与排序; 版本按选源器的先后排 (偏好内的在前, 然后偏好外, 最后已排除),
     * 同一个 BT 发布合成一个 ([mergeSameReleases]). [mainEpisodes] 这部的正片集数 (不知道为 null), 看不出几集的合集照它摊每集大小 ([episodeSizeOf]).
     *
     * 是不是这部这一季只照 [season] (跟偏好里的排除分开核对): 覆盖了几集、出到第几集、各集什么时候发的只数这一季的; 一路里有这一季的资源时
     * 别的季的不并进来 (被标题词先排除的别的季也不冒充这一季), 只有别的季的那一路列成已排除, 原因写别的季.
     * [scope] 是完结作品的整部选 ([SelectionScope.wholeFinished]) 时不按集裁: 都分组, 缺最后一集的合集也列上 (挑哪个照附加规则比覆盖);
     * 不是这一季正片的 (只有特典、看不出几集、开播前很早就发的, 见 [SeasonMatch.checkedWhole]) 列成已排除写原因, 别的季的同上;
     * 其余只留覆盖这一集的 (第 0 条规则按集排除的不算; 认不出集号的合集、看不出几集的分卷与特典不算: 同保存时的核对 [coversEpisode]),
     * 每一路交出的是这一路里覆盖这一集的最好那条.
     */
    @OptIn(UnsafeOriginalMediaAccess::class)
    private suspend fun versionsOf(
        network: List<Media>,
        snapshot: MediaAutoSelectSnapshot,
        request: MediaFetchRequest,
        mainEpisodes: Int?,
        scope: SelectionScope,
        season: SeasonMatch,
        subjectId: Int,
        episodeId: Int,
    ): Grouped {
        val names = sourceNames()
        val wholeFinished = scope.wholeFinished
        val pass = if (wholeFinished) FilterMemos.Pass.WHOLE else FilterMemos.Pass.EPISODE
        val filtered = filterMemos.with(FilterMemos.Key(pass, subjectId, episodeId)) { memo ->
            val prepared = memo.prepare(network, snapshot.preference, snapshot.settings, snapshot.context)
            if (wholeFinished) algorithm.filterMediaListForSubject(network, snapshot.preference, snapshot.settings, snapshot.context, prepared)
            else algorithm.filterMediaList(network, snapshot.preference, snapshot.settings, snapshot.context, prepared)
        }
        val episode = if (wholeFinished) {
            algorithm.sortMediaList(filtered, snapshot.settings, snapshot.context)
                .filter { it.exclusionReason != MediaExclusionReason.CacheNotReady }.map(season::checkedWhole)
        } else {
            algorithm.sortMediaList(filtered, snapshot.settings, snapshot.context).filter { it.exclusionReason.isOfThisEpisode() }
        }
        currentCoroutineContext().ensureActive()
        val ofSeason = network.filter { season.isOfThisSeason(it) }

        val lineages = HashMap<String, PlaybackLineage?>()
        suspend fun lineageOf(media: Media): PlaybackLineage? =
            if (media.mediaId in lineages) lineages[media.mediaId] else continuation.lineageOf(media).also { lineages[media.mediaId] = it }

        // 线索的键 (序列化成文字, 一部几千条时占得不少): 同一路只算一次
        val keys = HashMap<PlaybackLineage, String>()
        fun keyOf(lineage: PlaybackLineage): String = keys.getOrPut(lineage) { lineage.encodedKey() }

        // 各线索出到的最大一集 (照它自己写的集号, 交出时换成这部作品的集号, 见 LineageNumbering)、有的不同正片集 (整部的结果, 含别的集; 认不出集号的整季包当全有)
        val latestByKey = HashMap<String, EpisodeSort>()
        val coveredByKey = HashMap<String, MutableSet<EpisodeSort>>()
        val wholeSeason = HashSet<String>()
        // 各线索各集最早的发布时刻 (单集的资源; 合集不知道是哪一集什么时候出的)
        val releasedByKey = HashMap<String, MutableMap<EpisodeSort, Long>>()
        for (media in ofSeason) {
            val key = lineageOf(media)?.let(::keyOf) ?: continue
            val range = media.episodeRange ?: continue
            if (range is EpisodeRange.Season) wholeSeason += key
            range.knownSorts.filterTo(coveredByKey.getOrPut(key) { HashSet() }) { it is EpisodeSort.Normal }
            range.knownSorts.singleOrNull()?.takeIf { media.publishedTime > 0 }?.let { sort ->
                val released = releasedByKey.getOrPut(key) { HashMap() }
                released[sort] = minOf(released[sort] ?: Long.MAX_VALUE, media.publishedTime)
            }
            val latest = range.knownSorts.maxWithOrNull(LatestEpisodeOrder) ?: continue
            if (latestByKey[key]?.let { LatestEpisodeOrder.compare(latest, it) > 0 } != false) latestByKey[key] = latest
        }

        val byKey = LinkedHashMap<String, MutableList<MaybeExcludedMedia>>()
        val lineageByKey = HashMap<String, PlaybackLineage>()
        for (entry in episode) {
            val lineage = lineageOf(entry.original) ?: continue
            val key = keyOf(lineage)
            byKey.getOrPut(key) { mutableListOf() }.add(entry)
            if (key !in lineageByKey) lineageByKey[key] = lineage
        }

        val candidates = ArrayList<MaybeExcludedMedia.Included>()
        val versions = byKey.map { (key, grouped) ->
            currentCoroutineContext().ensureActive()
            val lineage = lineageByKey.getValue(key)
            // 这一路有这一季的资源时别的季的不算它的; 只有别的季的, 列成已排除、原因写别的季 (偏好里的排除先拦下的也照季写)
            val entries = grouped.filter { season.isOfThisSeason(it.original) }.ifEmpty {
                grouped.map { entry -> season.reasonOf(entry.original)?.let { MaybeExcludedMedia.Excluded(entry.original, it) } ?: entry }
            }
            val included = entries.filterIsInstance<MaybeExcludedMedia.Included>()
            // 这部作品播放时记下的字幕组、分辨率、字幕语言、数据源是硬条件 (同播放时自动选源的偏好内候选), 对不上的算偏好外
            val inPreference = algorithm.filterByPreference(included, snapshot.preference).filterIsInstance<MaybeExcludedMedia.Included>()
            candidates += inPreference
            val preferredPick = MediaSelectionDecider.findPreferred(
                inPreference, snapshot.preference, snapshot.availableAlliances, snapshot.context, snapshot.settings,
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
            // 同 findPreferred 判类别的那一处: 一条线索上的资源同一个源, 照 best 的类别
            val kindListed = KindOrder.allows(best, snapshot.settings, snapshot.context)
            val offset = LineageNumbering.offsetOf(entries.map { e -> e.original }, request)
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
                kindListed = kindListed,
                episodeSizeBytes = episodeSizeOf(best, batch, mainEpisodes),
                batch = batch,
                latestEpisode = latestByKey[key]?.let { LineageNumbering.shifted(it, offset) },
                occurrences = entries.size,
                episodesCovered = if (key in wholeSeason) Int.MAX_VALUE else coveredByKey[key]?.size ?: 0,
                preferenceRank = preferredPick?.let { PreferenceRank.of(it, snapshot.preference) },
                mismatches = if (standing == VersionStanding.NOT_PREFERRED) mismatchesOf(best, kindListed, snapshot.preference) else emptySet(),
                releasedAt = releasedByKey[key].orEmpty().mapKeys { (sort, _) -> LineageNumbering.shifted(sort, offset) },
                coveredEpisodes = coveredByKey[key].orEmpty().mapTo(HashSet()) { LineageNumbering.shifted(it, offset) },
            )
        }.sortedBy { it.standing.ordinal }.let(::mergeSameReleases)
        return Grouped(versions, if (wholeFinished) candidates else emptyList())
    }

    /** 这部的正片集数 (分集里的正片; 本地还没有分集为 null) */
    private fun SelectionInput.mainEpisodeCount(): Int? =
        bundle.subjectCollectionInfo.episodes.count { it.episodeInfo.type == EpisodeType.MainStory }.takeIf { it > 0 }

    private fun SelectionInput.episodeInfos(): List<EpisodeInfo> = bundle.subjectCollectionInfo.episodes.map { it.episodeInfo }

    /** 同一批结果, 换成这部的上一集正片; 没有为 null */
    private fun SelectionInput.previousEpisode(): SelectionInput? {
        val mains = bundle.subjectCollectionInfo.episodes.filter { it.episodeInfo.type == EpisodeType.MainStory }
        val previous = mains.getOrNull(mains.indexOfFirst { it.episodeInfo.episodeId == bundle.episodeId } - 1) ?: return null
        val info = previous.episodeInfo
        return copy(
            bundle = bundle.copy(episodeId = info.episodeId, episodeCollectionInfo = previous),
            request = requestOrDefault().copy(episodeId = info.episodeId.toString(), episodeSort = info.sort, episodeEp = info.ep, episodeName = info.displayName),
        )
    }

    private fun SelectionInput.network(): List<Media> = results.filter { it.kind != MediaSourceKind.LocalCache }.distinctBy { it.mediaId }

    private fun SelectionInput.requestOrDefault(): MediaFetchRequest = request ?: MediaFetchRequest.create(
        bundle.subjectCollectionInfo.subjectInfo,
        bundle.episodeCollectionInfo.episodeInfo,
        episodes = bundle.subjectCollectionInfo.episodes.map { it.episodeInfo },
        seriesInfo = bundle.seriesInfo,
    )

    private companion object {
        /** 偏好里的排除都不设 (排除的字幕组、标题须包含 / 排除都没有, 生肉照列), [onPinned] 用 */
        val NO_EXCLUSIONS: MediaPreference = MediaPreference.Empty.copy(showWithoutSubtitle = true)

        /** 分好的版本记着的各份加起来至多这么多条结果 (一部几千条的记得下几部) */
        const val GROUPED_MAX_RESULTS = 12_000

        /** 分好的版本至多记这么多份 */
        const val GROUPED_MAX_ENTRIES = 32

        /** 结果至多这么多条的算没几条 (见 lightContext) */
        const val LIGHT_RESULTS = 50

        /** 逐条筛选的记忆表至多记这么多张 (一部一集一遍一张) */
        const val FILTER_MEMO_TABLES = 24
    }
}

private val selectionLogger = logger<SourceSelectionService>()

private val SelectionScope.label: String
    get() = when (this) {
        SelectionScope.Episode -> "episode"
        is SelectionScope.WholeSubject -> if (finished) "whole subject, finished" else "whole subject"
    }

/** [SourceSelectionService] 默认的 [GroupingEvent] 去处: 分出来了照 info 记, 选源器没准备好的照 debug 记 */
private fun logGrouping(event: GroupingEvent) {
    val head = "Selection: grouped subject ${event.subjectId} episode ${event.episodeId} (${event.scope.label}) for ${event.purpose}: ${event.results} results"
    if (event.versions != null) {
        selectionLogger.info { "$head -> ${event.versions} versions in ${event.millis} ms" }
    } else {
        selectionLogger.debug { "$head, the selector was not ready after ${event.millis} ms" }
    }
}

/** 第 0 条规则 (按集) 排除的 (含看不出几集的分卷与特典) 不算这一集的资源; 缓存没下完的也不算 */
private fun MediaExclusionReason?.isOfThisEpisode(): Boolean =
    this !is MediaExclusionReason.EpisodeMismatch && this != MediaExclusionReason.UnknownVolumeEpisodes && this != MediaExclusionReason.CacheNotReady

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
                mergedKeys = into.mergedKeys + version.key + version.mergedKeys,
                occurrences = into.occurrences + version.occurrences,
                latestEpisode = listOfNotNull(into.latestEpisode, version.latestEpisode).maxWithOrNull(LatestEpisodeOrder),
                episodesCovered = maxOf(into.episodesCovered, version.episodesCovered),
                coveredEpisodes = into.coveredEpisodes + version.coveredEpisodes,
                // 几个站各自收录的时刻: 每一集取最早的
                releasedAt = (into.releasedAt.keys + version.releasedAt.keys).associateWith { sort ->
                    listOfNotNull(into.releasedAt[sort], version.releasedAt[sort]).min()
                },
            )
            target
        }
        for ((hash, title) in releases) {
            if (hash != null) {
                if (hash !in byHash) byHash[hash] = index
                if (title !in byTitleOfHashed) byTitleOfHashed[title] = index
            } else {
                if (title !in byTitleOfUnhashed) byTitleOfUnhashed[title] = index
            }
        }
    }
    return merged
}

/**
 * 正式的选源服务: 上下文与数据源的名字从本机的数据源、缓存、港台译名对应表读.
 * 过滤、排序至多占 [SELECTION_THREADS] 个计算线程 (后台挑版本、版本列表、预览一起算), 余下的留给应用里别的事;
 * 结果没几条的 (本机的几份、保存时的核对) 不占这两个, 不排在大分组后面.
 */
fun sourceSelectionServiceOf(koin: Koin): SourceSelectionService {
    val mediaSourceManager = koin.get<MediaSourceManager>()
    return SourceSelectionService(
        SelectorContexts.of(mediaSourceManager, koin.get<MediaDownloadManager>(), koin.getOrNull<TmdbSubjectMapRepository>()),
        koin.get<EpisodeContinuation>(),
        sourceNames = { mediaSourceManager.allInstances.first().associate { it.mediaSourceId to it.source.info.displayName } },
        computeContext = Dispatchers.Default.limitedParallelism(SELECTION_THREADS),
        lightContext = Dispatchers.Default,
    )
}

/** 选源服务至多占几个计算线程 */
private const val SELECTION_THREADS = 2
