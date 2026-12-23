/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.domain.episode.SubjectTimeHints
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.mediaCacheKey
import me.him188.ani.app.domain.media.continuation.DriveFolderLineage
import me.him188.ani.app.domain.media.continuation.DriveShareLineage
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.query.Query
import me.him188.ani.app.domain.media.query.QueryCenter
import me.him188.ani.app.domain.media.query.QueryHold
import me.him188.ani.app.domain.media.query.QueryResult
import me.him188.ani.app.domain.media.query.QueryState
import me.him188.ani.app.domain.media.query.QueryWhat
import me.him188.ani.app.domain.media.query.Urgency
import me.him188.ani.app.domain.media.selection.SelectionInput
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.media.selection.SelectionScope
import me.him188.ani.app.domain.media.selection.SourceSelectionService
import me.him188.ani.app.domain.media.selection.Version
import me.him188.ani.app.domain.media.selection.VersionStanding
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.facts.EpisodeQueryInput
import me.him188.ani.app.domain.subscription.facts.QuerySource
import me.him188.ani.app.domain.subscription.facts.SubscriptionFacts
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TimeSource
import me.him188.ani.app.domain.subscription.rules.LookTimes
import me.him188.ani.app.domain.subscription.rules.VersionRules
import me.him188.ani.app.domain.subscription.rules.answeredForNow
import me.him188.ani.app.domain.subscription.rules.sameRoute
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.subscriptionProgress
import me.him188.ani.app.domain.subscription.rules.scheduledEpisodesOf
import me.him188.ani.app.domain.subscription.rules.selectionEpisodeOf
import me.him188.ani.app.domain.subscription.rules.unlistedOf

/**
 * 版本列表的一行: 一个版本 ([version]: 选源服务按线索分的, 带对这套偏好的结果 [Version.standing] 与排除的原因 [Version.excludedBy]).
 *
 * @property delayMillis 这一路平常比电视播出晚多久 (毫秒): 订阅记过的用记的, 没记过的照它最近几集的发布时刻算 ([VersionRules.usualLagOf]);
 *   不知道为 null
 * @property faster 比现在用的那一路更新更快 ([VersionRules.fasterThan], 只在连载中标)
 * @property notRefreshed 这次没刷新: 它的资源都来自这次没答上来的站, 照那个站上一次查成的结果列着 (见 [VersionListView.partial])
 */
data class VersionRow(
    val version: Version,
    val delayMillis: Long?,
    val faster: Boolean,
    val notRefreshed: Boolean = false,
)

/** 列版本时一个源的情况 */
sealed interface SourceListing {
    val mediaSourceId: String
    val name: String
    val category: SourceCategory?

    /** 在查; 被全局的挡停着的 (没网、内存低、播放页开着) 带上 [heldBy] */
    data class Searching(
        override val mediaSourceId: String,
        override val name: String,
        override val category: SourceCategory?,
        val heldBy: QueryHold? = null,
    ) : SourceListing

    /** 查完了; [storedAtMillis] 不为 null 时这一次没发请求, 照存着的结果出的, 那份结果是这一刻查回来的 */
    data class Done(
        override val mediaSourceId: String,
        override val name: String,
        override val category: SourceCategory?,
        val storedAtMillis: Long? = null,
    ) : SourceListing

    data class Failed(override val mediaSourceId: String, override val name: String, override val category: SourceCategory?, val reason: String) : SourceListing

    /** 这个源要登录网盘才查得了 (没登录或登录过期; 这回没查): 登录好了下次打开时再列 */
    data class NeedsLogin(override val mediaSourceId: String, override val name: String, override val category: SourceCategory?) : SourceListing

    /** 被拦, 冷却到 [untilMillis] (这回没查) */
    data class Cooling(override val mediaSourceId: String, override val name: String, override val category: SourceCategory?, val untilMillis: Long) : SourceListing
}

/**
 * 一部 (一集) 的版本列表 (订阅详情「版本」、单集「更换资源…」). 行按选源器的先后 (满足偏好的在前), 外面一层是这次列的情况.
 *
 * @property episodeId 列的是哪一集 (没指定时是最新播出的那一集); 还不知道为 null
 * @property listing 正在列 (各源还在查)
 * @property sources 各源的情况; 各类别查了几个 / 一共几个、出错几个、冷却到几点照它数 ([checkedOf] 等)
 * @property listedAtMillis 列到的这些是什么时候真查回来的: 各源结果里最早那一份查询的时刻 (照存着的答时是当初查的时刻); 还没列完过、没有要查的 (还没开播、没有能查的集) 为 null
 * @property refreshedAtMillis 这一次列完的时刻 (判旧照它, 见 [VersionListing.STALE_AFTER]); 还没列完过为 null
 * @property expired 列完的那一份旧了 (过了 [VersionListing.STALE_AFTER], 或那部又播出了新的一集): 照显示, 后面在更新
 * @property notAired 这一集还没播出 (列到的多半很少)
 * @property unanswered 这一次外站没答上来 (J3a 失败、没去问; 只有本机缓存、设备上的文件夹答了也是): 行照上一次列到的 (没列到过的照本机答的),
 *   不算列完 ([refreshedAtMillis] 不变、不续期), 下次打开、按刷新再列
 * @property partial 这一次有外站答上来、也有外站没答上来: 没答上来的站照它上一次查成的结果并进来 (那几行标 [VersionRow.notRefreshed]),
 *   答上来的照这一次的; 同 [unanswered] 不算列完, 下次打开再列 (答上来的站在查询中心里存着的够新, 不重发).
 *   要登录才查得了的网盘 ([SourceListing.NeedsLogin]) 不算没答上来 (J3a 没登录的当没启用): 其余外站都答了就算列完, 登录好了下次打开再列
 * @property unlisted 整部的列表首播过了却没有能查的集 (同订阅, 见 [selectionEpisodeOf]; 连载中的正片都没写播出日期是 [MissReason.UNDATED]): 不查, 列表空着时照它写为什么;
 *   每次打开照本地的分集表再判 (不联网), 选得出要列的集就清掉、照常列
 * @property local J1.7 本机那一路 (见 [LocalRoute]): 只在整部的列表、本机有这部下好的正片时有. 列到了同一个版本键的那一行就是它 (带对偏好的结论),
 *   没列到时照本机那几份建 (照「不满足偏好」). 它不并进 [rows]、不改 [rows] 的先后 (同一路照常在原来的位置); 界面放在「自动」下面那一行, 选了就是指定它
 * @property localEpisodes [local] 那一路本机下好了几集正片 (界面那一行写「本机已下载 N 集」: 下了一集与下齐了选法不同); 没有 [local] 时为 0
 */
data class VersionListView(
    val subjectId: Int,
    val episodeId: Int?,
    val rows: List<VersionRow> = emptyList(),
    val listing: Boolean = false,
    val sources: List<SourceListing> = emptyList(),
    val listedAtMillis: Long? = null,
    val refreshedAtMillis: Long? = null,
    val expired: Boolean = false,
    val notAired: Boolean = false,
    val unanswered: Boolean = false,
    val partial: Boolean = false,
    val unlisted: MissReason? = null,
    val local: VersionRow? = null,
    val localEpisodes: Int = 0,
) {
    /** 这一次真要发请求的源有几个: 照存着的结果出的、开查时就在冷却里的不算 */
    val fetchingCount: Int get() = sources.count { it.sendsRequests }

    /** 其中查完了几个 (查成、查不成都算; 这一次发了请求被拦下的是查不成) */
    val fetchedCount: Int get() = sources.count { it.sendsRequests && it !is SourceListing.Searching }

    /** [category] 这一类查完了几个源 (出错、冷却的也算查过) */
    fun checkedOf(category: SourceCategory): Int = sources.count { it.category == category && it !is SourceListing.Searching }

    /** [category] 这一类一共几个源 */
    fun totalOf(category: SourceCategory): Int = sources.count { it.category == category }

    /** [category] 这一类查不成的源 (出错、冷却) 有几个 */
    fun failedOf(category: SourceCategory): Int = sources.count {
        it.category == category && (it is SourceListing.Failed || it is SourceListing.Cooling || it is SourceListing.NeedsLogin)
    }

    /** [category] 这一类冷却中的源最晚冷却到几点; 没有为 null */
    fun coolingUntilOf(category: SourceCategory): Long? =
        sources.filterIsInstance<SourceListing.Cooling>().filter { it.category == category }.maxOfOrNull { it.untilMillis }
}

/** 这个源这一次真发请求: 不是照存着的结果出的, 也不是开查时就在冷却里 */
private val SourceListing.sendsRequests: Boolean
    get() = this !is SourceListing.Cooling && this !is SourceListing.NeedsLogin && (this as? SourceListing.Done)?.storedAtMillis == null

/**
 * 列版本 (版本列表的数据): 一集对订阅能查的各源各交一个查询 (查询中心, 照搜索名搜; 打开时是 [Urgency.Event], 按刷新是 [Urgency.Interactive]),
 * 交来的结果经选源服务按线索分成版本 ([SourceSelectionService.versions]), 叠上每一路平常晚多久. 列一部 (最新播出的那一集) 时, 连载中的
 * 上一集有、这一集还没发的版本也列上 ([Version.behind], 同订阅挑版本), 平常晚多久照上一集算.
 *
 * 存着的结果够新 (晚于 [STALE_AFTER] 以前、晚于最近一集播出) 时查询中心照它答, 不发请求; [refresh] 的 `force` 要晚于此刻, 照查.
 * 列完的存在内存里, 同一部同一集同一时刻只列一回; 各源交出的结果也留着, 换一套偏好时对同一份结果重分 ([versions] 的 `preferences`), 不联网.
 *
 * 分组 (选源器照一整批结果分版本, 一部几千条要几秒) 只在输入变了时做: 这一份的结果 (按 mediaId 认)、上一集、偏好、范围都跟分出现在这些行的那一份一样就不分
 * (列的时候各源一个个答回来, 多半答空的; 重列、重读照存着的也多半没变), 结果也沿用同一份 (预览照它认没变). 要分的交选源服务, 分好的与后台挑版本共用
 * (输入一样谁先分了另一边直接拿, 见 [SourceSelectionService]). 给界面的 flow ([versions]、[preview]) 在收的那一方的线程上走, 只有分组本身在选源服务的计算线程上,
 * 手上有的不排在别人的分组后面.
 *
 * @param preferences 这一部此刻用的那一套偏好 (下载开着照下载那套, 没开照播放那套, 见 [SubscriptionVersionPreferences.selectionPreferencesFor])
 * @param versionInfo 订阅记过的一路 (按键) 平常晚多久; 现在用的那一路的键
 * @param airing 这一部播到哪 (订阅自己的播出状态): 连载中的标「更新更快」; 整部的列表完结的照整季比 (J0), 还没开播的不查 (见 [list])
 * @param onPreferredListed 整部的列表 (最新播出的那一集) 列完、列到了满足偏好的版本时调 (A61: 自动、查完没有的那一部照查到的重挑, 见 SubscriptionCommands.preferredListed)
 * @param waitingForVersion 这一部订着、自动、还没有版本: 打开整部的列表时只收 10 分钟以内查到的, 更早的再查一次 (列过的先照存着的显示;
 *   这个进程里第一次列、重启后第一次打开也一样; 10 分钟以内查到的照它, 不重发; 额度、冷却照查询中心, A61 / J3.2)
 */
class VersionListing internal constructor(
    private val queries: QueryCenter,
    private val selection: SourceSelectionService,
    private val facts: SubscriptionFacts,
    private val preferences: suspend (subjectId: Int) -> SelectionPreferences,
    private val versionInfo: suspend (subjectId: Int) -> Pair<Map<String, Long>, String?>,
    private val airing: suspend (subjectId: Int) -> AiringState,
    private val onPreferredListed: suspend (subjectId: Int) -> Unit = {},
    private val waitingForVersion: suspend (subjectId: Int) -> Boolean = { false },
    /** 第 subjectId 部第 episodeId 集本机的每一份 (见 localCopiesOf; 给 [localCopyVersions]) */
    private val localCopies: suspend (subjectId: Int, episodeId: Int) -> List<MediaCache> = { _, _ -> emptyList() },
    private val scope: CoroutineScope,
    /** 各部本机那一路 (见 [LocalRoutes]): 整部的列表带上它 (J1.7, [VersionListView.local]) */
    val localRoutes: StateFlow<Map<Int, LocalRoute>> = MutableStateFlow(emptyMap()),
) {
    private data class Key(val subjectId: Int, val episodeId: Int?)

    /**
     * 列到的一份: 给界面的 [view], 与重分要的这一集的输入 [input]、各源交出的 [results]、各集的放送时刻 [airMillis] (算一路平常晚多久);
     * 还没发这一集的版本照的上一集 [previous] (不列这种的为 null). [noEpisode] = 列过了, 还没有播出的集 (这一集的资料读不出的是没准备好, 不记, 下次打开再准备).
     */
    private data class Listed(
        val view: VersionListView,
        val input: EpisodeQueryInput? = null,
        val results: List<Media> = emptyList(),
        val airMillis: Map<EpisodeSort, Long> = emptyMap(),
        val previous: EpisodeQueryInput? = null,
        val noEpisode: Boolean = false,
        /** 这一回条目、分集表读不到 (还没取到、取失败): 预览照「没有能列的」显示, 但不算列完, 下次打开再准备、再查 */
        val episodesUnreadable: Boolean = false,
        /** 这一集 (或要照它认版本的上一集) 的查询资料一时读不出 (J3a 没准备好): 下一次再读的时刻; 读得出、没在等为 null */
        val unreadyRetryAt: Long? = null,
        /** [input] 是哪一集的 (列它的那一回要的那一集); 换到新的一集重列、新的那一集的结果还没到时与 [VersionListView.episodeId] 不同, 预览不照它算 */
        val inputEpisodeId: Int? = null,
        /** 列完的这一份到这一刻旧了: 又播出一集 (列的时候知道的下一集开始找的时刻) 或存满 [STALE_AFTER], 取早的; 还没列完、没有能列的集 (每次打开都再判) 为 null */
        val expiresAtMillis: Long? = null,
        /**
         * [view] 的行照哪一份分的 (结果与 [results] 的一样); 这一份结果还没分出行 (选源器当时没准备好) 为 null.
         * 这一部此刻用的那一套偏好变了 (改了偏好、开关下载换了一套) 照新的重分
         */
        val grouped: GroupedFrom? = null,
        /** [results] 里照没答上来的站上一次的结果并进来的 (资源 id; 见 [VersionListView.partial]) */
        val kept: Set<String> = emptySet(),
    )

    /**
     * 分出一份行的输入: 这一集的 [input]、上一集 [previous]、偏好 [preferences]、范围 [scope]、结果的 mediaId [mediaIds]. 一样的不重分 (见 [rowsFor])
     */
    private data class GroupedFrom(
        val input: EpisodeQueryInput,
        val previous: EpisodeQueryInput?,
        val preferences: SelectionPreferences,
        val scope: SelectionScope,
        val mediaIds: Set<String>,
    ) {
        /** 比上一次 [before] 为什么要分 (写进日志) */
        fun reasonAfter(before: GroupedFrom?): String = when {
            before == null -> "first"
            before.mediaIds != mediaIds -> "results changed"
            before.preferences != preferences -> "preferences changed"
            else -> "episode or scope changed"
        }
    }

    private val listed = MutableStateFlow<Map<Key, Listed>>(emptyMap())

    /** 能查的源 (上一次读到的): 列表的第一份就带上要查的那几个的名字 ([searchingOf]), 不等开查 */
    @Volatile
    private var knownSources: List<QuerySource> = emptyList()

    init {
        scope.launch { knownSources = facts.sources() }
    }

    /** 预览上一次算好的: 哪部、照哪一集的结果 (换了一集不算)、哪一套 */
    private data class ShownPreviewKey(val subjectId: Int, val episodeId: Int?, val preferences: SelectionPreferences)

    private val shownPreviews = RecentlyShown<ShownPreviewKey, VersionPreview>(PREVIEWS_KEPT)
    private val running = HashMap<Key, Job>()
    private val runningLock = SynchronizedObject()

    /**
     * 第 [subjectId] 部 (第 [episodeId] 集; null 为最新播出的那一集) 的版本列表; 还没列过或旧了就开始列.
     * [preferences] 不为 null 时照这一套对同一份结果重分 (确认弹窗里改了版本偏好、还没存时), 不联网; 为 null 照这一部此刻用的那一套:
     * 跟分行时的那一套不一样了 (改了偏好、开关下载换了一套) 照此刻的对同一份结果重分, 也不联网. 偏好与分行时的一样不重分.
     *
     * 列着的那一份一变先发手上的行 (上次分的; 给了 [preferences] 时是这条 flow 上次照它分的), 要重分的分好了再发, 重分时列表不空着.
     * 只有这一部这一集的那一份变了才发 (别的部、别的集在列不算). 在收的那一方的线程上走, 分组本身在选源服务的计算线程上.
     * 整部的列表 ([episodeId] 为 null) 带上本机那一路 (J1.7, [VersionListView.local]), 这一份还没列出来时也当场有.
     */
    fun versions(subjectId: Int, episodeId: Int? = null, preferences: SelectionPreferences? = null): Flow<VersionListView> {
        val listedViews = listedVersions(subjectId, episodeId, preferences)
        if (episodeId != null) return listedViews
        // J1.7 整部的列表: 本机那一路当场就有, 不等这一份列出来
        val local = localRoutes.map { it[subjectId] }.distinctUntilChanged().map { route ->
            if (preferences == null) route else route?.forPreferences(preferences, selection, facts::episode)
        }
        return combine(listedViews.map<VersionListView, VersionListView?> { it }.onStart { emit(null) }, local) { view, route ->
            view?.withLocal(route) ?: route?.let { VersionListView(subjectId, null, listing = true, sources = searchingOf(knownSources)).withLocal(it) }
        }.filterNotNull()
    }

    /** [versions] 照列到的那一份出的 (不带本机那一路) */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun listedVersions(subjectId: Int, episodeId: Int?, preferences: SelectionPreferences?): Flow<VersionListView> = flow {
        val key = Key(subjectId, episodeId)
        // 给了 preferences 时这条 flow 上次照它分出的行 (列着的那一份又变了时先照它显示, 不闪回照这部此刻那套分的)
        var shown: List<VersionRow>? = null
        emitAll(
            entriesOf(key) { refresh(subjectId, episodeId) }.filterNotNull().transformLatest { entry ->
                emit(shown?.let { entry.view.copy(rows = it) } ?: entry.view)
                val input = entry.input ?: return@transformLatest
                val prefs = preferences ?: this@VersionListing.preferences(subjectId)
                // 还没分过行的 (选源器当时没准备好) 照此刻的那一套分
                val from = groupedFromOf(entry, input, prefs, scopeOf(key))
                if (from == entry.grouped) {
                    if (shown != null) {
                        shown = null
                        emit(entry.view)
                    }
                    return@transformLatest
                }
                val purpose = if (preferences == null) "version list" else "version list with unsaved preferences"
                val rows = rowsFor(key, entry, from, entry.results, entry.airMillis, entry.kept, purpose) ?: return@transformLatest
                if (preferences != null) {
                    shown = rows
                    emit(entry.view.copy(rows = rows))
                } else {
                    // 记下照哪一套分的 (结果在这期间换过的不动, 那一份自己照此刻的分); 记下了这条 flow 照新的那一份再发
                    update(key) { if (it.results === entry.results && it.grouped == entry.grouped) it.copy(view = it.view.copy(rows = rows), grouped = from) else it }
                }
            },
        )
    }

    /**
     * 第 [subjectId] 部换成 [preferences] 这一套时上一次挑好的 (照整部此刻列着的那一集), 当场答 (不列、不算、不等); 没挑过为 null.
     * [preview] 有它时第一份就是它. 界面打开时第一帧用它
     */
    fun previewNow(subjectId: Int, preferences: SelectionPreferences): VersionPreview? {
        val entry = listed.value[Key(subjectId, null)]?.takeIf { it.input != null && it.inputEpisodeId == it.view.episodeId } ?: return null
        return shownPreviews.get(ShownPreviewKey(subjectId, entry.inputEpisodeId, preferences))
    }

    /** 第 [subjectId] 部 (第 [episodeId] 集) 此刻列着的那一份, 当场答 (不列、不等、不联网); 这个进程里还没列过为 null. 打开列表的第一帧用它 */
    fun viewNow(subjectId: Int, episodeId: Int? = null): VersionListView? {
        val view = listed.value[Key(subjectId, episodeId)]?.view
        if (episodeId != null) return view
        val local = localRoutes.value[subjectId]
        return view?.withLocal(local) ?: local?.let { VersionListView(subjectId, null, listing = true, sources = searchingOf(knownSources)).withLocal(it) }
    }

    /** 这一部这一集列着的那一份, 换了才发 (别的部、别的集的变了不算); 开始收时先调 [onStart] */
    private fun entriesOf(key: Key, onStart: () -> Unit): Flow<Listed?> =
        listed.map { it[key] }.onStart { onStart() }.distinctUntilChanged { a, b -> a === b }

    /** [entry] 的结果照 [prefs]、[scope] 分要的输入 (结果、上一集照它的) */
    private fun groupedFromOf(entry: Listed, input: EpisodeQueryInput, prefs: SelectionPreferences, scope: SelectionScope): GroupedFrom =
        entry.grouped?.takeIf { it.input == input }?.copy(preferences = prefs, scope = scope)
            ?: GroupedFrom(input, entry.previous, prefs, scope, entry.results.mediaIds())

    /**
     * 第 [subjectId] 部 (最新播出的那一集) 换成 [preferences] 这一套时自动会挑的 (见 [VersionPreviewState]). 同 [versions] 照同一份结果重分, 不联网;
     * 还没列过、旧了或上次没列成就开始列. 有这一集的结果时照它算 (重列时先照旧的那份算; 选源器还没准备好就隔一会儿再算, 这期间是 [VersionPreviewState.Pending]);
     * 还没有结果 (在列、上次没列成) 是 [VersionPreviewState.Pending]; 列完了还没有播出的集是 [VersionPreviewState.NoEpisode];
     * 这一集 (或连载中照上一集认版本时上一集) 的查询资料一时读不出是 [VersionPreviewState.NotReady] (列表那边隔一会儿再读,
     * 读得出了这条 flow 接着发结果, 不用重开), 不当成挑不出.
     * 只在交来的结果变了时重算 (各源的情况、刷新时刻变了不算); 分组交选源服务, 列表、后台挑版本照同一份输入分过的直接拿.
     * 这一部这一集这一套上一次算好的先发 (结果变了在重算时、又打开一次时都是), 算好了再发新的; 选源器没准备好时有上一次的就不发 [VersionPreviewState.Pending].
     * 在收的那一方的线程上走 (同 [versions]).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun preview(subjectId: Int, preferences: SelectionPreferences): Flow<VersionPreviewState> {
        val key = Key(subjectId, null)
        return entriesOf(key) { refresh(subjectId) }
            .map { entry -> PreviewSource.of(entry) }
            .distinctUntilChanged { a, b -> a.sameAs(b) }
            .transformLatest { source ->
                when (source) {
                    PreviewSource.Waiting -> emit(VersionPreviewState.Pending)
                    PreviewSource.NoEpisode -> emit(VersionPreviewState.NoEpisode)
                    PreviewSource.Unanswered -> emit(VersionPreviewState.Unanswered)
                    is PreviewSource.NotReady -> emit(VersionPreviewState.NotReady(source.retryAtMillis))
                    is PreviewSource.Results -> {
                        val entry = source.entry
                        val input = entry.input ?: return@transformLatest
                        val shownKey = ShownPreviewKey(subjectId, entry.inputEpisodeId, preferences)
                        val shown = shownPreviews.get(shownKey)?.also { emit(VersionPreviewState.Ready(it)) }
                        while (true) {
                            val (lags, _) = versionInfo(subjectId)
                            val followed = facts.playbackLineage(subjectId)
                            val preview = versionPreviewOf(selection, input, entry.results, entry.previous, preferences, airing(subjectId), facts.now(), followed, "version preview") { version ->
                                lags[version.key] ?: LookTimes.usualLagOf(VersionRules.recentLagsOf(version) { entry.airMillis[it] }).takeIf { it != 0L }
                            }
                            if (preview != null) {
                                shownPreviews.put(shownKey, preview)
                                if (preview != shown) emit(VersionPreviewState.Ready(preview))
                                return@transformLatest
                            }
                            // 选源器还没准备好 (新订上的条目、分集还在读): 照在算写 (有上一次算好的照它), 隔一会儿再算
                            if (shown == null) emit(VersionPreviewState.Pending)
                            delay(PREVIEW_RETRY)
                        }
                    }
                }
            }
    }

    /**
     * 预览照的那一份: 还没有能算的 [Waiting]、这一集没有能列的 [NoEpisode]、要的查询资料一时读不出 [NotReady]、
     * 这一次外站都没答上来又没有这一集以前的结果 [Unanswered]、有这一集的结果 [Results]
     */
    private sealed interface PreviewSource {
        data object Waiting : PreviewSource

        data object NoEpisode : PreviewSource

        /** 列完了, 外站一个都没答上来, 也没有这一集以前列到的结果 (见 [VersionListView.unanswered]): 这一次查不到, 下次打开再列 */
        data object Unanswered : PreviewSource

        /** 这一集 (或要照它认版本的上一集) 的查询资料一时读不出, [retryAtMillis] 再读 (列表那边在等, 读得出了接着列) */
        data class NotReady(val retryAtMillis: Long) : PreviewSource

        class Results(val entry: VersionListing.Listed) : PreviewSource

        /** 交来的结果没变 (各源的情况、刷新时刻变了不算) */
        fun sameAs(other: PreviewSource): Boolean = when (this) {
            is Results -> other is Results && entry.input == other.entry.input && entry.results === other.entry.results && entry.previous == other.entry.previous
            else -> this == other
        }

        companion object {
            /**
             * 先看这一次: 要的资料读不出写没准备好 (手上旧的那一份、换了一集时上一集的那一份都不照它写);
             * 再取这一集的结果 (换到新一集重列、新的还没到时上一集的那一份不算); 都没有时看列完了没有、为什么没有
             */
            fun of(entry: VersionListing.Listed?): PreviewSource = when {
                entry == null -> Waiting
                entry.unreadyRetryAt != null -> NotReady(entry.unreadyRetryAt)
                entry.input != null && entry.inputEpisodeId == entry.view.episodeId -> Results(entry)
                (entry.noEpisode || entry.episodesUnreadable) && !entry.view.listing -> NoEpisode
                entry.view.unanswered && !entry.view.listing -> Unanswered
                else -> Waiting
            }
        }
    }

    /** 列 (或重列) 一次: 正在列时不重复; 列完了的没旧、不 [force] 时不重列. [force] 照查, 不用存着的结果、不管冷却 */
    fun refresh(subjectId: Int, episodeId: Int? = null, force: Boolean = false) {
        val key = Key(subjectId, episodeId)
        synchronized(runningLock) {
            // 在等这一集的资料能读 (见 list 的 J3a): 再打开时当场再读, 不等下一次重读
            running[key]?.takeIf { it.isActive }?.let { job -> if (listed.value[key]?.unreadyRetryAt != null) job.cancel() else return }
            val entry = listed.value[key]
            val current = entry?.view
            // 列完了却没有这一集的结果 (上次没列成、选源器当时没准备好), 或上一次一个源都没答上来: 照没列过算, 再列.
            // 「没有能列的集」(还没开播、正片没写日期) 只照本地的分集表判、不联网, 每次打开都再判一遍 (见 list).
            // 没旧的: 后台的查询 (顺着用的那一路看等) 可能已经带回更新的结果, 照存着的重读一遍 (不联网)
            if (!force && current?.refreshedAtMillis != null && !current.expired && !current.unanswered && !current.partial && !stale(entry) && entry.input != null) {
                running[key] = scope.launch {
                    try {
                        // A61 自动、还没有版本的: 打开整部的列表时照存着的先显示, 再查一次
                        if (episodeId == null && waitingForVersion(subjectId)) list(key, force = false, recheck = true)
                        // J3a 列的时候没登录的网盘登录好了: 再列一次, 答过的站照存着的
                        else if (signedInSince(entry)) list(key, force = false)
                        else if (entry.input != null) reread(key, entry)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.warn(e) { "Subscription: re-reading the stored versions of subject $subjectId failed" }
                        update(key) { it.copy(view = it.view.copy(listing = false)) }
                    }
                }
                return
            }
            // 旧了的照显示, 标上「旧了」, 后面在重列
            if (current?.refreshedAtMillis != null && !current.expired && !entry.noEpisode && stale(entry)) update(key) { it.copy(view = it.view.copy(expired = true)) }
            running[key] = scope.launch {
                try {
                    // A61 自动、还没有版本的整部列表: 这个进程里第一次列 (重启后第一次打开) 也照「再查一次」的条件, 不收几天前存着的
                    list(key, force, recheck = !force && episodeId == null && waitingForVersion(subjectId))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.warn(e) { "Subscription: listing versions of subject $subjectId failed" }
                    update(key) { it.copy(view = it.view.copy(listing = false)) }
                }
            }
        }
    }

    private fun stale(entry: Listed): Boolean {
        val refreshedAt = entry.view.refreshedAtMillis ?: return false
        return facts.now() >= (entry.expiresAtMillis ?: (refreshedAt + STALE_AFTER.inWholeMilliseconds))
    }

    private fun update(key: Key, transform: (Listed) -> Listed) {
        listed.update { map -> map + (key to transform(map[key] ?: Listed(VersionListView(key.subjectId, key.episodeId)))) }
    }

    /** [recheck] 存着的结果没过期也再查一次 (存着的是 [RECHECK_FLOOR] 以内查到的照它, 不重发; 不是用户按的刷新, 额度、冷却照常) */
    private suspend fun list(key: Key, force: Boolean, recheck: Boolean = false) {
        val now = facts.now()
        val info = facts.collection(key.subjectId)
        // 各集播出时刻照订阅的 (剧场版只有一集、没写日期的照条目首播日期, 见 subscriptionProgress)
        val hints = info?.let { facts.timeHints(key.subjectId, it) } ?: SubjectTimeHints.None
        val progress = info?.subscriptionProgress(Instant.fromEpochMilliseconds(now), hints)
        // 什么时候能列照实际首发 (J3.2: 有平台先上线的照平台上线那一刻); 照哪一集认版本见下
        val releases = progress?.times.orEmpty().map { it?.releaseMillis }
        val airedIndex = releases.indexOfLast { it != null && now >= it }
        // #14 整部的列表、预览同一个首播门槛: 一集都还没首发、这一部还没开播的不查, 写「开播后查找」 (每次打开照本地的再判, 见 refresh)
        if (key.episodeId == null && airedIndex < 0 && airing(key.subjectId) == AiringState.NOT_AIRED) {
            update(key) { Listed(VersionListView(key.subjectId, null, listing = false, refreshedAtMillis = now, notAired = true), noEpisode = true) }
            return
        }
        val episodeId = if (key.episodeId != null || info == null || airing(key.subjectId) == AiringState.FINISHED) {
            // 完结的整部照最近播出的那一集 (没写日期的当播出了)
            key.episodeId ?: progress?.mains?.getOrNull(airedIndex.coerceAtLeast(0))?.episodeInfo?.episodeId
        } else {
            // #24 连载中的整部照自动选版本同一个判断找要列的那一集 (播出了的最近一集, 见 selectionEpisodeOf); 选不出就不查:
            // 正片都没写播出日期的写为什么 (同订阅, [VersionListView.unlisted]), 有排上的集、一集都还没首发的写「开播后查找」; 每次打开照本地的分集表再判 (见 refresh)
            val scheduled = scheduledEpisodesOf(info, sinceMillis = 0, now = Instant.fromEpochMilliseconds(now), hints = hints)
            val target = selectionEpisodeOf(scheduled)
            if (target == null && progress != null) {
                val unlisted = unlistedOf(info, scheduled, unread = false)
                update(key) { Listed(VersionListView(key.subjectId, null, refreshedAtMillis = now, notAired = unlisted == null, unlisted = unlisted), noEpisode = true) }
                return
            }
            target?.episodeId
        }
        // 条目、分集表读不到 (还没取到、取失败): 不是「还没开播」也不是「没有能列的」, 不记列完、不写刷新时刻, 下次打开再准备、再查
        // (确认没开播的在上面的首播门槛就停了)
        if (episodeId == null) {
            update(key) { it.copy(view = it.view.copy(listing = false), episodesUnreadable = true) }
            return
        }
        // 标了不让后台查询的源只在按刷新 (用户按的) 时查
        val all = facts.sources().also { knownSources = it }
        val sources = all.filter { force || it.background }
        // 上次判的「没有能列的集」不成立了 (补上了日期、首发了): 旧原因清掉, 照还没列过的列.
        // 还没有各源情况的先照要查的那几个写在查 (第一份就有各源的名字)
        update(key) { entry ->
            val base = if (entry.noEpisode) Listed(VersionListView(key.subjectId, episodeId, listing = true)) else entry
            if (base.view.sources.isEmpty()) base.copy(view = base.view.copy(sources = searchingOf(sources))) else base
        }
        val index = progress?.mains?.indexOfFirst { it.episodeInfo.episodeId == episodeId } ?: -1
        val airMillis = releases.getOrNull(index)
        val notAired = airMillis != null && now < airMillis
        // 列一部 (最新播出的那一集) 的连载中的: 上一集有、这一集还没发的也列 (照上一集认版本, 要上一集的查询资料)
        val previousAirMillis = releases.getOrNull(index - 1)?.takeIf { key.episodeId == null && index > 0 && now >= it && airing(key.subjectId) == AiringState.AIRING }
        val previousId = previousAirMillis?.let { progress?.mains?.getOrNull(index - 1) }?.episodeInfo?.episodeId
        // J3a 没准备好 (这一集的、要照它认版本的上一集的资料本地读不出): 不查、不出行、不存, 不当成查完没有 (A166);
        // 越隔越长地再读 (同协调器: 1 分钟起翻倍, 至多 30 分钟), 读得出了接着列, 预览这期间照「没准备好」、不用重开; 再打开时当场再读 (见 refresh)
        var read = readInputs(key.subjectId, episodeId, previousId)
        if (read == null) {
            var wait = NOT_READY_RETRY_FIRST
            while (read == null) {
                val retryAt = facts.now() + wait.inWholeMilliseconds
                update(key) { it.copy(view = it.view.copy(episodeId = episodeId, listing = false), unreadyRetryAt = retryAt) }
                delay(wait)
                wait = (wait * 2).coerceAtMost(NOT_READY_RETRY_MAX)
                read = readInputs(key.subjectId, episodeId, previousId)
            }
            update(key) { it.copy(unreadyRetryAt = null) }
        }
        val (input, previousEpisode) = read
        // 各集的放送时刻: 算一路平常晚多久 (见 VersionRules.recentLagsOf)
        val airMillisBySort = progress?.mains.orEmpty().zip(progress?.times.orEmpty())
            .mapNotNull { (episode, times) -> times?.let { episode.episodeInfo.sort to it.airedAtMillis } }.toMap()
        val latestAired = releases.getOrNull(airedIndex)
        // 下一集首发的时刻: 到了这一份就旧了
        val nextAir = releases.drop(airedIndex + 1).firstNotNullOfOrNull { it?.takeIf { at -> at > now } }
        val previous = listed.value[key]
        update(key) { it.copy(view = it.view.copy(episodeId = episodeId, listing = true, notAired = notAired), episodesUnreadable = false) }

        // 要晚于: 按刷新是此刻 (照查); 再查一次是 RECHECK_FLOOR 以内 (这以内查过的照存着的, 不重发); 否则 STALE_AFTER 以内的、最近一集播出以后的结果都算数
        val fetchedAfter = when {
            force -> now
            recheck -> maxOf(now - RECHECK_FLOOR.inWholeMilliseconds, latestAired ?: 0L)
            else -> maxOf(now - STALE_AFTER.inWholeMilliseconds, latestAired ?: 0L)
        }
        val urgency = if (force) Urgency.Interactive else Urgency.Event
        val states = sources.map { source -> queries.submit(Query(source.id, QueryWhat.Search(input.request), fetchedAfter, urgency)) }
        if (states.isEmpty()) {
            update(key) { Listed(VersionListView(key.subjectId, episodeId, listing = false, listedAtMillis = now, refreshedAtMillis = now, notAired = notAired), input, inputEpisodeId = episodeId) }
            return
        }
        // 这个进程里第一次列 (还没有行): 一批答复到了先等 BATCH_WINDOW, 这期间答完的源一起分组出行, 不等全部 (都答完了当场分);
        // 重列时照旧显示旧的, 列完整份换上
        val progressive = previous?.view?.rows.isNullOrEmpty()
        val prefs = preferences(key.subjectId)
        val scope = scopeOf(key)
        var last: List<QueryState> = emptyList()
        // 最近一次照交来的结果分出了行 (选源器没准备好时分不出)
        var grouped = false
        // 这一次列: 各源答回来几回、其中输入变了要分的几回 (日志)
        var passes = 0
        var groupings = 0
        val started = TimeSource.Monotonic.markNow()
        withTimeoutOrNull(LIST_TIMEOUT) {
            coroutineScope {
                // 各源此刻的情况 (只留最新的一份)
                val answers = Channel<List<QueryState>>(Channel.CONFLATED)
                val feeder = launch { combine(states) { it.toList() }.collect { answers.send(it) } }
                var current = answers.receive()
                // 这一批第一份还没分的答复到的时刻; 上一回分 (或试着分) 的结果
                var batchFrom: Long? = null
                var tried: Set<String>? = null
                var counted: List<QueryState>? = null
                while (true) {
                    last = current
                    // 等到时限再看的那一回不算一回答复
                    if (current !== counted) {
                        passes++
                        counted = current
                    }
                    val settled = current.all { it.settled }
                    // 一个源答完了才算它这一批的 (还在查的那几个交出一半的不算, 跟挑版本那边认的同一批)
                    val fresh = resultsOf(current.filterIsInstance<QueryState.Done>())
                    // J1.6 按站合并: 列完了有外站答上来 (答空的也算) 时, 答上来的站照这一次的 (答空的清掉它自己的旧行);
                    // 没答上来的外站照它上一次查成的结果并进来, 不让它的版本从列表里没了 (那几行标这次没刷新)
                    val someAnswered = settled && outsideAnswered(sources, current)
                    val missing = if (someAnswered) sources.zip(current).filter { (source, state) -> !source.local && state !is QueryState.Done }.map { it.first.id } else emptyList()
                    val keptMedia = keptOf(missing, input, previous)
                    val merged = (fresh + keptMedia).distinctBy { it.mediaId }
                    val ids = merged.mediaIds()
                    val kept = keptMedia.mapTo(HashSet()) { it.mediaId } - fresh.mapTo(HashSet()) { it.mediaId }
                    val listings = sources.zip(current) { source, state -> listingOf(source, state) }
                    val before = listed.value[key]
                    // 结果没变 (这一回答的源答空的、照存着的答的跟上次一样): 沿用同一份结果 (预览照它认没变), 行照那一份 (不重分)
                    val results = before?.takeIf { it.input == input && it.previous == previousEpisode && (it.grouped?.mediaIds ?: it.results.mediaIds()) == ids }?.results ?: merged
                    val from = GroupedFrom(input, previousEpisode, prefs, scope, ids)
                    // 一个源都还没答上来的不出行; 列完了外站却没答上来 (只有本机的答了) 照旧显示上一次的 (见 VersionListView.unanswered);
                    // 这个进程里第一次列的攒一批出一批
                    val showable = current.any { it is QueryState.Done } && (someAnswered || progressive && current.any { it.settled })
                    // 跟这些行是照同一份分的: 沿用, 不用等
                    val reusable = before?.grouped == from
                    // 还在查、有新的结果 (只有本机缓存答了、还没有结果的不分): 这一批先等一会儿, 这期间到的一起分
                    val waiting = showable && !settled && !reusable && ids.isNotEmpty() && ids != tried
                    val now = facts.now()
                    if (!waiting) batchFrom = null else if (batchFrom == null) batchFrom = now
                    val due = showable && (settled || reusable || waiting && now - checkNotNull(batchFrom) >= BATCH_WINDOW.inWholeMilliseconds)
                    val rows = if (due) {
                        if (!reusable) groupings++
                        tried = ids
                        batchFrom = null
                        rowsFor(key, before, from, results, airMillisBySort, kept, "version list")
                    } else {
                        null
                    }
                    if (due) grouped = rows != null
                    update(key) { entry ->
                        val view = entry.view.copy(
                            sources = listings,
                            rows = rows ?: entry.view.rows,
                            listedAtMillis = if (rows != null) fetchedAtOf(current) ?: entry.view.listedAtMillis else entry.view.listedAtMillis,
                        )
                        // 查完了的结果照样记下 (选源器此刻还没准备好、出不了行时, 预览等它好了照这一份算)
                        if (rows != null) {
                            entry.copy(view = view, input = input, inputEpisodeId = episodeId, results = results, airMillis = airMillisBySort, previous = previousEpisode, noEpisode = false, grouped = from, kept = kept)
                        } else if (settled && current.any { it is QueryState.Done } && (someAnswered || entry.input == null)) {
                            // 选源器还没准备好、没分出行: 记下没分过 (下次打开、重读时照这一份再分)
                            entry.copy(view = view, input = input, inputEpisodeId = episodeId, results = results, airMillis = airMillisBySort, previous = previousEpisode, noEpisode = false, grouped = null, kept = kept)
                        } else {
                            entry.copy(view = view)
                        }
                    }
                    if (settled) break
                    // 这一批还在等: 等到它的时限或下一份答复, 先到哪个照哪个
                    val left = batchFrom?.let { it + BATCH_WINDOW.inWholeMilliseconds - facts.now() }
                    current = if (left != null) withTimeoutOrNull(left.coerceAtLeast(1)) { answers.receive() } ?: current else answers.receive()
                }
                feeder.cancel()
            }
        }
        logger.info { "Subscription: listed versions of subject ${key.subjectId} episode $episodeId: $passes answers, grouped $groupings times, ${started.elapsedNow().inWholeMilliseconds} ms" }
        val doneAt = facts.now()
        // J3a 外站一个都没答上来 (失败、没去问; 只有本机的答了也是): 不当成列到了空的 —— 行、列到的时刻照上一次的, 不记列完 (不存满 STALE_AFTER), 下次打开再列
        if (!outsideAnswered(sources, last)) {
            update(key) { entry -> entry.copy(view = entry.view.copy(listing = false, unanswered = true, notAired = notAired)) }
            return
        }
        // 有外站答上来 (答空的也算)、也有没答上来的: 整轮照 J3a 算没查全 (不能说「没有」); 要登录才查得了的网盘不算
        val partial = sources.zip(last).any { (source, state) -> !source.local && state !is QueryState.Done && !state.needsDriveLogin }
        // J1.6 选源器一时分不了组 (外站答没答全都一样): 结果收到了还不算列完 —— 行与刷新时刻照上一次的 (第一次列的照还没列完),
        // 隔一会儿照这一次收到的结果再分; 一直分不了的下次打开再分 (结果已记下, 见上面「记下没分过」)
        if (!grouped && !regrouped(key, prefs, fetchedAtOf(last))) {
            update(key) { entry -> entry.copy(view = entry.view.copy(listing = false, partial = entry.view.partial || partial, notAired = notAired)) }
            return
        }
        // 没查全的: 行照答上来的与没答上来的站上一次的出 (列表里已经并好), 不记列完、不续期, 下次打开再列
        if (partial) {
            update(key) { entry -> entry.copy(view = entry.view.copy(listing = false, unanswered = false, partial = true, notAired = notAired)) }
            preferredListed(key)
            return
        }
        update(key) { entry ->
            entry.copy(
                expiresAtMillis = listOfNotNull(doneAt + STALE_AFTER.inWholeMilliseconds, nextAir).min(),
                view = entry.view.copy(
                    listing = false,
                    // 照存着的结果出的: 写那份当初查回来的时刻, 不写「刚刚」
                    listedAtMillis = entry.view.listedAtMillis ?: doneAt,
                    refreshedAtMillis = doneAt,
                    expired = false,
                    notAired = notAired,
                    unanswered = false,
                    partial = false,
                ),
            )
        }
        preferredListed(key)
    }

    /** 第 [episodeId] 集的查询资料, 与要照它认版本的上一集 [previousId] (不照上一集认为 null) 的; 要的哪一份读不出为 null */
    private suspend fun readInputs(subjectId: Int, episodeId: Int, previousId: Int?): Pair<EpisodeQueryInput, EpisodeQueryInput?>? {
        val input = facts.episode(subjectId, episodeId) ?: return null
        if (previousId == null) return input to null
        val previous = facts.episode(subjectId, previousId) ?: return null
        return input to previous
    }

    /**
     * 列完了却没分出行 (选源器没准备好) 的那一份: 隔 [PREVIEW_RETRY] 照记下的结果再分, 分出来了换上行 (列到的时刻 [fetchedAt]) 为 true;
     * 等满 [LIST_TIMEOUT] 还分不了、这一份已经不在了为 false
     */
    private suspend fun regrouped(key: Key, prefs: SelectionPreferences, fetchedAt: Long?): Boolean {
        val scope = scopeOf(key)
        val found = withTimeoutOrNull(LIST_TIMEOUT) {
            var found: Triple<Listed, GroupedFrom, List<VersionRow>>? = null
            while (found == null) {
                delay(PREVIEW_RETRY)
                val entry = listed.value[key] ?: return@withTimeoutOrNull null
                val input = entry.input ?: return@withTimeoutOrNull null
                val from = groupedFromOf(entry, input, prefs, scope)
                found = rowsFor(key, entry, from, entry.results, entry.airMillis, entry.kept, "version list, the selector was not ready")?.let { Triple(entry, from, it) }
            }
            found
        } ?: return false
        val (entry, from, rows) = found
        update(key) {
            if (it.results !== entry.results) return@update it
            it.copy(view = it.view.copy(rows = rows, listedAtMillis = fetchedAt ?: it.view.listedAtMillis), grouped = from)
        }
        return true
    }

    /** A61 / J1.6 整部的列表 (最新播出的那一集) 的行里有满足偏好的: 告诉订阅 (自动、还没有版本的照它重挑, 不另发请求) */
    private suspend fun preferredListed(key: Key) {
        if (key.episodeId == null && listed.value[key]?.view?.rows.orEmpty().any { it.version.standing == VersionStanding.PREFERRED }) {
            onPreferredListed(key.subjectId)
        }
    }

    /** 列 [entry] 那一次要登录才查得了的网盘里有此刻登录着的 */
    private suspend fun signedInSince(entry: Listed): Boolean {
        val skipped = entry.view.sources.filterIsInstance<SourceListing.NeedsLogin>().mapTo(HashSet()) { it.mediaSourceId }
        return skipped.isNotEmpty() && facts.sources().any { it.id in skipped && !it.signedOut }
    }

    private val QueryState.needsDriveLogin: Boolean get() = this is QueryState.Held && hold is QueryHold.DriveLogin

    /** 有外站答上来了 (有或没有; 本机的源不算) */
    private fun outsideAnswered(sources: List<QuerySource>, states: List<QueryState>): Boolean =
        sources.zip(states).any { (source, state) -> !source.local && state is QueryState.Done }

    /**
     * 没旧的 [entry] 照查询中心存着的结果重读一遍 (不联网): 后台的查询 (顺着用的那一路看、选版本) 带回了更新的结果时照它重分;
     * 存着的里没有的源照这一份原来的. 结果没变、也分过行的不动 (选源器当时没准备好、没分出行的照这一份再分).
     * 重分以后整部的行里有满足偏好的, 同列完一样告诉订阅 ([preferredListed]).
     */
    private suspend fun reread(key: Key, entry: Listed) {
        val input = entry.input ?: return
        val sources = facts.sources().filter { it.background }
        val stored = sources.mapNotNull { source -> queries.stored(Query(source.id, QueryWhat.Search(input.request), 0L, Urgency.Event))?.let { source.id to it } }
        val grouped = entry.grouped
        if (stored.isEmpty() && grouped != null) return
        val storedIds = stored.mapTo(HashSet()) { it.first }
        val results = (resultsOf(stored.map { it.second }) + entry.results.filter { it.mediaSourceId !in storedIds }).distinctBy { it.mediaId }
        val ids = results.mediaIds()
        if (grouped != null && ids == grouped.mediaIds) return
        val from = GroupedFrom(input, entry.previous, preferences(key.subjectId), scopeOf(key), ids)
        val rows = rowsFor(key, entry, from, results, entry.airMillis, entry.kept, "version list, read again") ?: return
        update(key) {
            if (it.input != input || it.results !== entry.results) return@update it
            it.copy(view = it.view.copy(rows = rows), results = results, grouped = from)
        }
        preferredListed(key)
    }

    /**
     * 这一次没答上来的外站 [sourceIds] 上一次查成的结果: 查询中心存着的, 没存着的照这一份列表上一次 ([previous]) 记下的那个站的
     */
    private suspend fun keptOf(sourceIds: List<String>, input: EpisodeQueryInput, previous: Listed?): List<Media> = sourceIds.flatMap { id ->
        val stored = queries.stored(Query(id, QueryWhat.Search(input.request), 0L, Urgency.Event)) as? QueryState.Done
        if (stored != null) resultsOf(listOf(stored)) else previous?.results.orEmpty().filter { it.mediaSourceId == id }
    }

    /**
     * J1.4 第 [subjectId] 部的整部版本列表 (不看单集列表，不联网) 里 [versionKey] 那一路能不能指定 ([Version.pinnable]): 因「不是这部」「别的季」
     * 「开播前很早就发了」被排除的不能; 没列过、列着的里没有这一路为 null (照指定的记)
     */
    fun pinnable(subjectId: Int, versionKey: String): Boolean? =
        listed.value[Key(subjectId, null)]?.view?.rowForPin(versionKey)?.version?.pinnable

    /**
     * 列表里始终有本机那一份 (订阅设计 O10、T12a): 第 [subjectId] 部第 [episodeId] 集本机的每一份 (同一个完整身份只一份) 各成一行,
     * 照它当初那条资源 ([MediaCache.origin]) 用这部此刻那套偏好分 (同版本列表的口径); 一份一行, 不跟版本列表合并、不去重 (界面照同一条资源合并), 不联网.
     * 这一集的查询资料读不出、选源器没准备好、分不出这一份时照「不满足偏好」列 ([SourceSelectionService.ungradedVersionOf]); 认不出线索的不列.
     * 读不出本机各份为空
     */
    suspend fun localCopyVersions(subjectId: Int, episodeId: Int): List<VersionRow> = localCopyVersionsFlow(subjectId, episodeId).last()

    /**
     * 同 [localCopyVersions], 先发后到: 本机各份读出来当场照「不满足偏好」发一份 ([SourceSelectionService.ungradedVersionOf], 不等这一集的资料、不等选源器),
     * 照偏好分好了再发一份 (分出来一样的不再发). 读不出本机各份、没有本机的发一份空的
     */
    fun localCopyVersionsFlow(subjectId: Int, episodeId: Int): Flow<List<VersionRow>> = flow {
        val started = TimeSource.Monotonic.markNow()
        val copies = try {
            localCopies(subjectId, episodeId).distinctBy { it.mediaCacheKey }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Subscription: reading the copies here of episode $episodeId of subject $subjectId failed" }
            emit(emptyList())
            return@flow
        }
        if (copies.isEmpty()) {
            emit(emptyList())
            return@flow
        }
        val prefs = preferences(subjectId)
        val lags = versionInfo(subjectId).first
        val ungraded = copies.mapNotNull { copy -> selection.ungradedVersionOf(copy.origin, prefs)?.let { VersionRow(it, lags[it.key], faster = false) } }
        emit(ungraded)
        val shownAt = started.elapsedNow().inWholeMilliseconds
        val input = facts.episode(subjectId, episodeId)
        val readAt = started.elapsedNow().inWholeMilliseconds
        // 选源器没准备好 (等满了没分出来) 的, 剩下的几份不再等, 都照「不满足偏好」列
        var ready = input != null
        val graded = copies.mapNotNull { copy ->
            val origin = copy.origin
            val version = if (ready && input != null) {
                val versions = selection.versions(SelectionInput(input.bundle, listOf(origin), input.request, SelectionScope.Episode), prefs, purpose = "local copy")
                if (versions == null) ready = false
                versions?.firstOrNull { it.best.mediaId == origin.mediaId }
            } else {
                null
            } ?: selection.ungradedVersionOf(origin, prefs) ?: return@mapNotNull null
            VersionRow(version, lags[version.key], faster = false)
        }
        logger.info {
            "Subscription: local copies of subject $subjectId episode $episodeId: ${copies.size} copies, shown in $shownAt ms, " +
                "episode data read in ${readAt - shownAt} ms, graded in ${started.elapsedNow().inWholeMilliseconds - readAt} ms"
        }
        if (graded != ungraded) emit(graded)
    }

    /**
     * J0 / O10 单集「更换资源…」保存前再核对一次: 选的 [media] 是这部这一季的、覆盖第 [episodeId] 集 (列表过期、换了集时可能不是).
     * 不覆盖为 false (不记, 提示重开列表); 这一集读不出、选源器没准备好为 null (照列表里列着的记).
     */
    suspend fun coversEpisode(subjectId: Int, episodeId: Int, media: Media): Boolean? {
        val input = facts.episode(subjectId, episodeId) ?: return null
        val settings = preferences(subjectId).settings
        return selection.coversEpisode(SelectionInput(input.bundle, listOf(media), input.request, SelectionScope.Episode), settings, media)
    }

    /** J0 列的是整部 (最新一集那一份; 完结照订阅的播出状态) 还是这一集 (单集「更换资源…」: 只列覆盖这一集的) */
    private suspend fun scopeOf(key: Key): SelectionScope =
        if (key.episodeId != null) SelectionScope.Episode else SelectionScope.WholeSubject(airing(key.subjectId) == AiringState.FINISHED)

    /** 各源交出的: 查完的结果与在查的已经交出的 */
    private fun resultsOf(states: List<QueryState>): List<Media> = states.flatMap { state ->
        when (state) {
            is QueryState.Done -> (state.result as? QueryResult.Found)?.media.orEmpty()
            is QueryState.Running -> state.results
            else -> emptyList()
        }
    }

    private fun List<Media>.mediaIds(): Set<String> = mapTo(HashSet()) { it.mediaId }

    /** 要查的 [sources] 都照在查写 (还没开查、没答时的各源情况); 不让后台查询的不列 */
    private fun searchingOf(sources: List<QuerySource>): List<SourceListing> =
        sources.filter { it.background }.map { SourceListing.Searching(it.id, it.name, it.category) }

    /** 查完的各源里最早那一份查询的时刻; 一个都没查完为 null */
    private fun fetchedAtOf(states: List<QueryState>): Long? = states.filterIsInstance<QueryState.Done>().minOfOrNull { it.fetchedAt }

    /**
     * 交来的 [results] 照 [from] 分出行: 跟 [entry] 的行是照同一份分的就沿用那些版本, 不然交选源服务分 (给了上一集时连同还没发这一集的;
     * [purpose] 带上为什么分写进日志; 输入一样的后台挑版本、预览分过就直接拿); 再叠上每一路平常晚多久与「更新更快」([decorated]).
     * 跟 [entry] 的行一样时给回原来那一份. 选源器还没准备好为 null
     */
    private suspend fun rowsFor(
        key: Key,
        entry: Listed?,
        from: GroupedFrom,
        results: List<Media>,
        airMillis: Map<EpisodeSort, Long>,
        kept: Set<String>,
        purpose: String,
    ): List<VersionRow>? {
        val versions = if (entry != null && entry.grouped == from) {
            entry.view.rows.map { it.version }
        } else {
            val previous = from.previous?.let { SelectionInput(it.bundle, results, it.request) }
            val current = SelectionInput(from.input.bundle, results, from.input.request, from.scope)
            selection.versions(current, from.preferences, previous, "$purpose: ${from.reasonAfter(entry?.grouped)}") ?: return null
        }
        val rows = decorated(key.subjectId, versions, airMillis, kept)
        return if (entry != null && rows == entry.view.rows) entry.view.rows else rows
    }

    /** [versions] 叠上每一路平常晚多久 (照各集的放送 [airMillis], 见 [VersionRules.recentLagsOf]) 与「更新更快」; 资源都在 [kept] 里的标这次没刷新 */
    private suspend fun decorated(subjectId: Int, versions: List<Version>, airMillis: Map<EpisodeSort, Long>, kept: Set<String>): List<VersionRow> {
        val (lags, currentKey) = versionInfo(subjectId)
        val isAiring = airing(subjectId) == AiringState.AIRING
        fun delayOf(version: Version): Long? = lags[version.key] ?: LookTimes.usualLagOf(VersionRules.recentLagsOf(version) { airMillis[it] }).takeIf { it != 0L }
        val currentDelay = currentKey?.let { k -> versions.firstOrNull { it.key == k }?.let(::delayOf) ?: lags[k] }
        return versions.map { version ->
            val delay = delayOf(version)
            VersionRow(
                version, delay, faster = isAiring && version.key != currentKey && VersionRules.fasterThan(delay, currentDelay),
                notRefreshed = kept.isNotEmpty() && version.media.all { it.mediaId in kept },
            )
        }
    }

    private fun listingOf(source: QuerySource, state: QueryState): SourceListing = when (state) {
        is QueryState.Done -> SourceListing.Done(source.id, source.name, source.category, storedAtMillis = state.fetchedAt.takeIf { !state.sent })
        is QueryState.Failed -> SourceListing.Failed(source.id, source.name, source.category, state.reason)
        is QueryState.Cooling -> SourceListing.Cooling(source.id, source.name, source.category, state.untilMillis)
        QueryState.NeedsCaptcha -> SourceListing.Failed(source.id, source.name, source.category, "needs captcha")
        is QueryState.NotAllowed -> SourceListing.Failed(source.id, source.name, source.category, state.reason)
        QueryState.Idle -> SourceListing.Failed(source.id, source.name, source.category, "withdrawn")
        // 只拦这一个源的挡不等 (见 answeredForNow): 网盘要登录写「需要登录」, 这个站这一小时的次数用完照冷却写到几点; 全局的挡照旧在查
        is QueryState.Held -> when (val hold = state.hold) {
            is QueryHold.DriveLogin -> SourceListing.NeedsLogin(source.id, source.name, source.category)
            is QueryHold.Budget -> SourceListing.Cooling(source.id, source.name, source.category, hold.untilMillis)
            else -> SourceListing.Searching(source.id, source.name, source.category, heldBy = hold)
        }

        QueryState.Submitted, is QueryState.Queued, is QueryState.Running -> SourceListing.Searching(source.id, source.name, source.category)
    }

    /** 这个源这一次不再等了 (撤回的也算) */
    private val QueryState.settled: Boolean get() = answeredForNow || this == QueryState.Idle

    /**
     * 网盘版本 ([lineage] 是一个分享或自己网盘里的文件夹) 里这部番现在有哪几集: 现场列那一个文件夹 (交一个照位置取的查询, 版本详情写「这个文件夹里有第 1–12 集」).
     * 不是网盘版本、列不成、本地还没有分集为 null.
     */
    suspend fun episodesInVersion(subjectId: Int, lineage: PlaybackLineage): List<EpisodeSort>? {
        if (lineage !is DriveFolderLineage && lineage !is DriveShareLineage) return null
        val first = facts.collection(subjectId)?.episodes?.firstOrNull()?.episodeInfo ?: return null
        // 请求带着这部番的全部剧集, 哪一集做主都一样: 认的是整个文件夹
        val input = facts.episode(subjectId, first.episodeId) ?: return null
        val state = queries.answer(Query(lineage.mediaSourceId, QueryWhat.Location(lineage, input.request), facts.now(), Urgency.Interactive))
        val media = ((state as? QueryState.Done)?.result as? QueryResult.Found)?.media ?: return null
        return media.flatMap { it.episodeRange?.knownSorts.orEmpty() }.distinct().sorted()
    }

    /**
     * E16 第 [subjectId] 部列着的版本 (内存里存着的各份: 整部的、单集的; 不列、不联网) 里 [versionKey] 那一路上看得出已经有的集 ([routeEpisodesOf]).
     * 没列过、列着的里没有这一路、看不出各集 (出到的只有特典) 为 null.
     */
    fun routeEpisodes(subjectId: Int, versionKey: String): Set<EpisodeSort>? {
        for ((key, entry) in listed.value) {
            if (key.subjectId != subjectId) continue
            val version = entry.view.rows.firstOrNull { it.version.key == versionKey }?.version ?: continue
            return routeEpisodesOf(version, entry.airMillis.keys) ?: continue
        }
        return null
    }

    /**
     * J5.2 第 [subjectId] 部列着的版本 (内存里存着的各份, 不列、不联网) 里, [currentKey] (用的那一路) 以外看得出有第 [sort] 集的第一个
     * (照列表的先后; 已排除的不算; 有没有照 [routeEpisodesOf]); 没有为 null.
     */
    fun otherVersionWith(subjectId: Int, currentKey: String, sort: EpisodeSort): OtherVersion? {
        for ((key, entry) in listed.value) {
            if (key.subjectId != subjectId) continue
            for (row in entry.view.rows) {
                val version = row.version
                if (version.key == currentKey || version.standing == VersionStanding.EXCLUDED) continue
                if (routeHasEpisode(version, sort)) return OtherVersion(version.lineage, version.name)
            }
        }
        return null
    }

    /** 列完的各份变了 (新列完一份、重列完了): 协调器照它当场重算一轮 (J5.2 照列着的写「其他版本已有第 N 集」), 不发请求 */
    val listedChanges: Flow<Unit> get() = listed.map { map -> map.mapValues { it.value.view.listedAtMillis } }.distinctUntilChanged().map { }

    /**
     * J4.1 第 [subjectId] 部列着的版本 (内存里存着的各份, 不列、不联网) 里 [route] 这一路 (BT: 同一字幕组、同分辨率、同字幕语言, 见 sameRoute)
     * 在别的哪几个站上也有 (平时那个站没答上来时问它们). 没列过为 null.
     */
    fun routeSites(subjectId: Int, route: TorrentLineage): Set<String>? {
        var seen = false
        val sites = HashSet<String>()
        for ((key, entry) in listed.value) {
            if (key.subjectId != subjectId) continue
            seen = true
            for (row in entry.view.rows) {
                val version = row.version
                if (!sameRoute(version.lineage, route)) continue
                sites += version.mediaSourceId
                version.media.mapTo(sites) { it.mediaSourceId }
            }
        }
        return if (seen) sites - route.mediaSourceId else null
    }

    companion object {
        private val logger = logger<VersionListing>()

        /** 列完的这么久以后算旧了 (没到下一集播出时) */
        val STALE_AFTER: Duration = 7.days

        /** 一次列至多等这么久 (平常几十秒到两三分钟) */
        val LIST_TIMEOUT: Duration = 10.minutes

        /**
         * 第一次列时一批答复先等这么久再分组: 这期间答完的源一起分 (照存着的答的源一般这以内都到了, 正好是挑版本时分过的那一批);
         * 从这一批第一份答复到的时刻算, 后来的不往后推
         */
        val BATCH_WINDOW: Duration = 1.seconds

        /** 自动、还没有版本的作品打开整部列表再查一次时: 存着的结果是这以内查到的就照它, 不重发 (订阅不重复请求) */
        private val RECHECK_FLOOR: Duration = 10.minutes

        /** 预览时选源器还没准备好 (等了它自己的时限也没好): 隔这么久再算 */
        private val PREVIEW_RETRY: Duration = 2.seconds

        /** 预览上一次算好的至多记这么多份 (逐部查看一页一部) */
        private const val PREVIEWS_KEPT = 64

        /** 这一集的查询资料读不出 (J3a 没准备好) 时第一次隔这么久再读, 之后每次翻倍, 至多 [NOT_READY_RETRY_MAX] (同协调器) */
        private val NOT_READY_RETRY_FIRST: Duration = 1.minutes
        private val NOT_READY_RETRY_MAX: Duration = 30.minutes
    }
}

/**
 * E16 / J5.2 [version] 这一路看得出已经有的正片集 ([episodes] 是这部的各集):
 * - 合集 ([Version.batch]) 只算它写明的几集 ([Version.coveredEpisodes]), 不往前推; 集数未知的整季包算全有;
 * - 单集的照各集的发布 ([Version.releasedAt], 结果里这一路的各集都在);
 * - 都没有 (在线源没有发布时刻) 照出到的最大一集 ([Version.latestEpisode]), 之前的正片都算 (站上常只列最近几集).
 * 看不出 (合集一集都没写明、出到的只有特典) 为 null.
 */
internal fun routeEpisodesOf(version: Version, episodes: Collection<EpisodeSort>): Set<EpisodeSort>? = when {
    version.batch && version.episodesCovered == Int.MAX_VALUE -> episodes.filterTo(HashSet()) { it is EpisodeSort.Normal }
    version.batch -> version.coveredEpisodes.takeIf { it.isNotEmpty() }
    version.releasedAt.isNotEmpty() -> version.releasedAt.keys
    else -> (version.latestEpisode as? EpisodeSort.Normal)?.let { latest -> episodes.filterTo(HashSet()) { it is EpisodeSort.Normal && it <= latest } }
}

/** J5.2 [version] 这一路看得出有第 [sort] 集 (照 [routeEpisodesOf] 的认法; 照出到的最大一集认的不看这部的分集表) */
internal fun routeHasEpisode(version: Version, sort: EpisodeSort): Boolean = when {
    version.batch && version.episodesCovered == Int.MAX_VALUE -> sort is EpisodeSort.Normal
    version.batch -> sort in version.coveredEpisodes
    version.releasedAt.isNotEmpty() -> sort in version.releasedAt.keys
    else -> (version.latestEpisode as? EpisodeSort.Normal)?.let { latest -> sort is EpisodeSort.Normal && sort <= latest } == true
}

/** 整部指定以整部列表的分组为准。跨站合并的同一发布沿用代表行的指定限制。 */
private fun VersionListView.rowForPin(key: String): VersionRow? =
    rows.firstOrNull { it.version.key == key } ?: rows.firstOrNull { key in it.version.mergedKeys }

/**
 * J1.7 整部的列表带上本机那一路 [local] (见 [VersionListView.local]): 列到了同一个版本键的那一行就用它, 没列到时照本机那几份建一行;
 * [rows][VersionListView.rows] 不动. 没有 [local] 时不带
 */
internal fun VersionListView.withLocal(local: LocalRoute?): VersionListView {
    if (local == null) return if (this.local == null) this else copy(local = null, localEpisodes = 0)
    val listed = rowForPin(local.version.key)
    // 跨站合并时仍指定本机原来的站点，但不能通过本机入口绕过代表行的作品与季核对。
    val row = when {
        listed == null -> VersionRow(local.version, delayMillis = null, faster = false)
        listed.version.key == local.version.key -> listed
        else -> listed.copy(
            version = local.version.copy(
                standing = listed.version.standing,
                excludedBy = listed.version.excludedBy,
                kindListed = listed.version.kindListed,
                mismatches = listed.version.mismatches,
            ),
        )
    }
    return copy(local = row, localEpisodes = local.episodeIds.size)
}

/** 最近显示过的几份 (至多 [capacity] 份, 超了先清最久没用的); 几条 flow 一起读写 */
private class RecentlyShown<K, V : Any>(private val capacity: Int) {
    private val lock = SynchronizedObject()
    private val values = LinkedHashMap<K, V>()

    fun get(key: K): V? = synchronized(lock) {
        values.remove(key)?.also { values[key] = it }
    }

    fun put(key: K, value: V) = synchronized(lock) {
        values.remove(key)
        values[key] = value
        while (values.size > capacity) values.remove(values.keys.first())
    }
}
