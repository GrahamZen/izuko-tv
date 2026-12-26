/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Stable
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.CoroutineContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.preference.NsfwMode
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.network.SeriesGraphTableRepository
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.app.data.network.SubjectSeriesIndexService
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocations
import me.him188.ani.app.domain.media.cache.location.SelectedCacheLocationState
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.media.cache.engine.TorrentVideoFile
import me.him188.ani.app.domain.media.download.MediaDownload
import me.him188.ani.app.domain.media.download.DisplacedCopy
import me.him188.ani.app.domain.media.download.HandoverChoice
import me.him188.ani.app.domain.media.download.HandoverStart
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.download.displacedCopyOf
import me.him188.ani.app.domain.media.download.handoverChoices
import me.him188.ani.app.domain.media.download.localCopyKeyOf
import me.him188.ani.app.domain.media.download.supervisionSnapshot
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadSupervisor
import me.him188.ani.app.domain.media.download.supervisor.RequestStatus
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.subscription.CollectedSubject
import me.him188.ani.app.domain.subscription.SequelCandidate
import me.him188.ani.app.domain.subscription.CollectionBindings
import me.him188.ani.app.domain.subscription.CollectionImportResult
import me.him188.ani.app.domain.subscription.EpisodeFileChange
import me.him188.ani.app.domain.subscription.NewWorksWatch
import me.him188.ani.app.domain.subscription.NewWorksOff
import me.him188.ani.app.domain.subscription.CollectionAsk
import me.him188.ani.app.domain.subscription.NewEpisodeMark
import me.him188.ani.app.domain.subscription.DownloadChoice
import me.him188.ani.app.domain.subscription.view.EpisodeChoice
import me.him188.ani.app.domain.subscription.SeriesWorks
import me.him188.ani.app.domain.subscription.SubjectAiring
import me.him188.ani.app.domain.subscription.SubscribeConfirms
import me.him188.ani.app.domain.subscription.SubscribeDefaults
import me.him188.ani.app.domain.subscription.LateAction
import me.him188.ani.app.domain.subscription.LateWaitFrom
import me.him188.ani.app.domain.subscription.LateWaits
import me.him188.ani.app.domain.subscription.NewEpisodeNoticeTiming
import me.him188.ani.app.domain.subscription.NoDownloadNotice
import me.him188.ani.app.domain.subscription.SubscribeResult
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.subscription.SubscriptionAiring
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionFollowSeries
import me.him188.ani.app.domain.subscription.SubscriptionNewWorks
import me.him188.ani.app.domain.subscription.SubscriptionOnboarding
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.RepickResult
import me.him188.ani.app.domain.subscription.SubscribeDownloadPreview
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.SubscriptionBindings
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.airing
import me.him188.ani.app.domain.subscription.coordinator.SubscriptionCoordinator
import me.him188.ani.app.domain.subscription.rules.DevicePause
import me.him188.ani.app.domain.subscription.schedule.LocalRoute
import me.him188.ani.app.domain.subscription.schedule.SubscriptionStatus
import me.him188.ani.app.domain.subscription.schedule.SubscriptionVersionPreferences
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.subscription.schedule.VersionPreviewState
import me.him188.ani.app.domain.subscription.schedule.VersionRow
import me.him188.ani.app.domain.subscription.view.PickingView
import me.him188.ani.app.domain.subscription.view.SubscriptionLiveView
import me.him188.ani.app.domain.subscription.view.VersionDraft
import me.him188.ani.app.domain.subscription.seriesWorksFlow
import me.him188.ani.app.ui.foundation.AbstractViewModel
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * 订阅页的 [TvSubscribeModel] 放在页面条目的 ViewModel 里 (条目在返回栈里就一直在): 进播放器再回来, 页面的组合拆掉又重建,
 * 订阅、每集状态、名字封面当场就在, hero 态接着停在原来那部. ViewModel 的协程在主线程 (同页面自己的), 模型合数据的管线另在后台跑 (见 [TvSubscribeModel]).
 */
internal class TvSubscribePageViewModel : AbstractViewModel(Dispatchers.Main) {
    val model = TvSubscribeModel(backgroundScope)
}

/**
 * 订阅的数据: 订阅记录与设置 (读 [SubscriptionReads]、命令 [SubscriptionCommands], 命令都记成本机用户按的 [SubscriptionOrigin.User])、在做什么 (读模型 [SubscriptionLiveView]:
 * 每集到哪一步、选版本进度、版本列表与每行的结论)、
 * 收藏联动与收藏通知 ([CollectionBindings])、订阅的番的名字封面, 以及订阅与取消、自动下载、换版本. 订阅整机一份 (所有用户档看到的一样);
 * 新剧集通知与收藏通知照当前用户档读. 订阅流程 ([TvSubscribeFlow]) 建一个 (各弹窗共用), 订阅页、控制台各建一个.
 *
 * 合数据的管线 (订阅、每集状态、快照、各部的下载与名字封面) 都在 [workContext] 上跑 ([work]), 不占界面的线程: 界面收到的还是这几份 StateFlow.
 * 命令 (订阅、取消、改设置) 由调用方在自己的协程里调.
 *
 * @param scope 模型活多久 (页面条目的、订阅流程的、通知来源的)
 * @param watchesDownloads 一读出订阅就开着各部本机的下载 (订阅页的卡、订阅详情换番时当场就有); 通知的来源只看订阅与每集状态, 不开
 * @param workContext 合数据的管线在哪跑
 */
@Stable
internal class TvSubscribeModel(
    private val scope: CoroutineScope,
    private val watchesDownloads: Boolean = true,
    workContext: CoroutineContext = Dispatchers.Default,
) : KoinComponent {
    /** 合数据的管线跑在这里: 同 [scope] 一起结束, 线程照 workContext */
    private val work: CoroutineScope = scope + workContext

    private val reads: SubscriptionReads by inject()
    private val commands: SubscriptionCommands by inject()
    private val followSeries: SubscriptionFollowSeries by inject()
    private val onboardingApi: SubscriptionOnboarding by inject()
    private val newWorksRecords: SubscriptionNewWorks by inject()
    private val airingApi: SubscriptionAiring by inject()
    private val liveView: SubscriptionLiveView by inject()
    private val collectionBindings: CollectionBindings by inject()
    private val collections: SubjectCollectionRepository by inject()
    private val downloads: MediaDownloadManager by inject()
    private val supervisor: DownloadSupervisor by inject()
    private val coordinator: SubscriptionCoordinator by inject()
    private val seriesGraph: SeriesGraphTableRepository by inject()
    private val seriesIndex: SubjectSeriesIndexService by inject()
    private val settings: SettingsRepository by inject()
    private val versionPrefs: SubscriptionVersionPreferences by inject()

    /** 订阅 (控制台摆的假状态叠在上面, 见 [TvSubscribeDebugStage]); 读出来之前为 null */
    val subscriptions: StateFlow<Map<Int, SubscribedSubject>?> =
        combine(reads.subscriptionsFlow, TvSubscribeDebugStage.subscriptionLayer) { subscriptions, debug -> debug(subscriptions) }
            .stateIn(work, SharingStarted.Eagerly, null)

    /** 调度现算的每部每集到哪一步、整机为什么停着 (控制台摆的假状态叠在上面) */
    val status: StateFlow<SubscriptionStatus?> =
        combine(liveView.status, TvSubscribeDebugStage.statusLayer) { live, debug -> debug(live) }
            .stateIn(work, SharingStarted.Eagerly, null)

    /** 订阅设置 (默认设置、看过的集也下载、同时下几集、指定的版本断更时…); 读出来之前为 null */
    val config: StateFlow<SubscriptionSettings?> = reads.settingsFlow.stateIn(work, SharingStarted.Eagerly, null)

    /**
     * 版本偏好: 开播选源那一份偏好 (类别先后、最低分辨率、标题包含 / 排除; 播放也照它, 见 [TvSubscribeMediaPrefs]); 读出来之前为 null.
     * 版本列表照它标满足、排先后由选源器与调度做, 界面只写出来、在偏好弹窗里改.
     */
    val mediaPrefs: StateFlow<TvSubscribeMediaPrefs?> =
        combine(settings.defaultMediaPreference.flow, settings.mediaSelectorSettings.flow) { preference, selector -> tvSubscribeMediaPrefsOf(preference, selector) }
            .stateIn(work, SharingStarted.Eagerly, null)

    /**
     * 下载那套版本偏好 (只在订阅里用, 见 [SubscriptionVersionPreferences]): 读成界面的样子与改没改过 ([TvSubscribeDownloadPrefs]); 没改过时同播放那套、
     * BT、网盘在前. 读出来之前为 null.
     */
    val downloadPrefs: StateFlow<TvSubscribeDownloadPrefs?> =
        versionPrefs.download.map { TvSubscribeDownloadPrefs(tvSubscribeMediaPrefsOf(it.preference, it.settings), custom = it.custom) }
            .stateIn(work, SharingStarted.Eagerly, null)

    /** [tab] 那一套此刻的版本偏好; 读出来之前为 null */
    fun mediaPrefsOf(tab: TvSubscribePrefsTab): TvSubscribeMediaPrefs? = when (tab) {
        TvSubscribePrefsTab.PLAYBACK -> mediaPrefs.value
        TvSubscribePrefsTab.DOWNLOAD -> downloadPrefs.value?.media
    }

    /** [subjectId] 此刻照哪一套版本偏好挑 (下载开着照下载那套, 没开照播放那套; 还没确认的照这一类的默认设置) */
    suspend fun prefsTabOf(subjectId: Int): TvSubscribePrefsTab = tvSubscribePrefsTabOf(versionPrefs.kindOf(subjectId))

    /** 同 [prefsTabOf], 照已经读出来的订阅当场答 (见 [tvSubscribePrefsTabIn]); 订阅还没读出来为 null */
    fun prefsTabNow(subjectId: Int): TvSubscribePrefsTab? = subscriptions.value?.let { tvSubscribePrefsTabIn(it, subjectId) }

    /** [prefsTabNow] 跟着变: 这一部开关了下载换一套时发 (一样的不发); 订阅还没读出来时不发, 一打开要画的拿 [prefsTabNow] 当初值 */
    fun prefsTabFlow(subjectId: Int): Flow<TvSubscribePrefsTab> =
        subscriptions.filterNotNull().map { tvSubscribePrefsTabIn(it, subjectId) }.distinctUntilChanged()

    /**
     * [subjectId] 照的那一套版本偏好, 跟着变 (版本列表、订阅详情的「版本偏好」照它写; 这一部开关了下载跟着换一套); 给了 [kind] 照那一套
     * (确认弹窗里切了下载 / 不下载、还没保存时). 订阅或偏好读出来之前为 null; 一打开就要画的拿 [mediaPrefsNow] 当初值.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun mediaPrefsFor(subjectId: Int, kind: VersionPreferenceKind? = null): Flow<TvSubscribeMediaPrefs?> {
        val tabs = if (kind != null) flowOf(tvSubscribePrefsTabOf(kind)) else prefsTabFlow(subjectId)
        return tabs.flatMapLatest { tab -> if (tab == TvSubscribePrefsTab.DOWNLOAD) downloadPrefs.map { it?.media } else mediaPrefs }
    }

    /** [mediaPrefsFor] 此刻的值, 当场答 (照已经读出来的订阅与偏好); 还没读出来为 null */
    fun mediaPrefsNow(subjectId: Int, kind: VersionPreferenceKind? = null): TvSubscribeMediaPrefs? =
        (kind?.let(::tvSubscribePrefsTabOf) ?: prefsTabNow(subjectId))?.let(::mediaPrefsOf)

    /** [kind] 那一套交给选源服务的样子 (版本列表照另一套分满足 / 不满足偏好时用, 见 [VersionDraft.preferences]) */
    suspend fun selectionPreferencesOf(kind: VersionPreferenceKind): SelectionPreferences = versionPrefs.selectionPreferencesOf(kind)

    /** 同 [selectionPreferencesOf], 跟着那一套的内容变 (弹窗里改了偏好: 版本列表的分组、预览当场照新的; 见 [SubscriptionVersionPreferences.selectionPreferencesFlow]) */
    fun selectionPreferencesFlow(kind: VersionPreferenceKind): Flow<SelectionPreferences> = versionPrefs.selectionPreferencesFlow(kind)

    /** 两套偏好此刻交给选源服务的样子, 一直收着 (只为当场答 [versionPreviewNow]); 读出来之前为 null */
    private val selectionPreferencesNow: Map<VersionPreferenceKind, StateFlow<SelectionPreferences?>> =
        VersionPreferenceKind.entries.associateWith { kind -> selectionPreferencesFlow(kind).stateIn(work, SharingStarted.Eagerly, null) }

    /** [tab] 那一套的类别先后改成 [kinds] (null = 不限; 见 [withSubscribeKinds]); 改下载那套就不再跟着播放那套 */
    suspend fun setPrefKinds(tab: TvSubscribePrefsTab, kinds: List<SourceCategory>?) {
        when (tab) {
            TvSubscribePrefsTab.PLAYBACK -> settings.mediaSelectorSettings.update { withSubscribeKinds(kinds) }
            TvSubscribePrefsTab.DOWNLOAD -> versionPrefs.updateDownload(settings = { it.withSubscribeKinds(kinds) })
        }
    }

    /** [tab] 那一套的最低分辨率改成 [minHeight] (0 = 不限; 见 [withSubscribeMinHeight]) */
    suspend fun setPrefMinHeight(tab: TvSubscribePrefsTab, minHeight: Int) {
        when (tab) {
            TvSubscribePrefsTab.PLAYBACK -> settings.defaultMediaPreference.update { withSubscribeMinHeight(minHeight) }
            TvSubscribePrefsTab.DOWNLOAD -> versionPrefs.updateDownload(preference = { it.withSubscribeMinHeight(minHeight) })
        }
    }

    /** [tab] 那一套的字幕语言先后改成 [subtitles] (null = 不限; 见 [withSubtitle]); 改下载那套就不再跟着播放那套 */
    suspend fun setPrefSubtitles(tab: TvSubscribePrefsTab, subtitles: List<String>?) {
        when (tab) {
            TvSubscribePrefsTab.PLAYBACK -> settings.defaultMediaPreference.update { copy(fallbackSubtitleLanguageIds = subtitles) }
            TvSubscribePrefsTab.DOWNLOAD -> versionPrefs.updateDownload(preference = { it.copy(fallbackSubtitleLanguageIds = subtitles) })
        }
    }

    /** 下载那套恢复默认: 清掉存的, 又跟着播放那套走 */
    suspend fun resetDownloadPrefs() {
        versionPrefs.resetDownload()
    }

    /** [subjectId] 换成 [kind] 那一套时自动会挑的 (逐部查看里「版本」一行照它写; 照列版本存着的结果重分, 不联网); 那一套的内容变了跟着重算 */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun versionPreview(subjectId: Int, kind: VersionPreferenceKind): Flow<VersionPreviewState> =
        selectionPreferencesFlow(kind).flatMapLatest { preferences -> liveView.versionPreview(subjectId, preferences) }

    /**
     * [versionPreview] 手上此刻的那一份, 当场答 (这一部照 [kind] 那一套上一次挑好的, 见 [SubscriptionLiveView.versionPreviewNow]):
     * 版本列表「自动」那一行一打开照它写; 没有 (没算过、偏好还没读出来) 为 null.
     */
    fun versionPreviewNow(subjectId: Int, kind: VersionPreferenceKind): VersionPreviewState? =
        selectionPreferencesNow.getValue(kind).value?.let { liveView.versionPreviewNow(subjectId, it) }

    /**
     * 订阅的默认设置: 确认版本与下载时一打开照它、「全部确认」照它、导入收藏底下预告几部会下载照它 (见 [SubscribeDefaults]);
     * 照此刻的订阅方式实际办的 (播出提醒两类都不下载, 见 [SubscriptionSettings.applied]); 读出来之前为 null
     */
    val subscribeDefaults: StateFlow<SubscribeDefaults?> =
        reads.settingsFlow.map { it.applied().defaults }.distinctUntilChanged().stateIn(work, SharingStarted.Eagerly, null)

    /** 当前用户档留着的新剧集通知; 读出来之前为 null */
    val newEpisodeMarks: StateFlow<Map<Int, NewEpisodeMark>?> = reads.newEpisodeMarksFlow.stateIn(work, SharingStarted.Eagerly, null)

    /** 「已查到版本」里的作品: 作品 → 有了版本的时刻 (只列还没看过的, 产品设计 R7, 见 [SubscriptionReads.newsFlow]); 读出来之前为 null */
    val news: StateFlow<Map<Int, Long>?> = reads.newsFlow.stateIn(work, SharingStarted.Eagerly, null)

    /** 当前用户档的收藏通知, 两侧 (要订阅的、要取消订阅的; 见 [SubscriptionReads.collectionAsksFlow]); 读出来之前为 null */
    val collectionAsks: StateFlow<Map<Int, CollectionAsk>?> = reads.collectionAsksFlow.stateIn(work, SharingStarted.Eagerly, null)

    /** 当前用户档本机记的看过 (作品 → 集, 见 [SubscriptionReads.watchedHereFlow]; 快照里并进条目, 见 [TvSubscribeSnapshot.watchedInfo]); 读出来之前为 null */
    private val watchedHere: StateFlow<Map<Int, Set<Int>>?> = reads.watchedHereFlow.stateIn(work, SharingStarted.Eagerly, null)

    /** 开着的新作通知 (一个系列一份, 整机的, 见 [NewWorksWatch]); 读出来之前为 null */
    val newWorks: StateFlow<List<NewWorksWatch>?> = reads.newWorksFlow.stateIn(work, SharingStarted.Eagerly, null)

    /** 开 [subjectId] (系列主线上的一部, 名字读不出时叫 [fallbackName]) 所在系列的新作通知; 已经开着为 null */
    suspend fun turnOnNewWorks(subjectId: Int, fallbackName: String): NewWorksWatch? =
        newWorksRecords.turnOn(subjectId, fallbackName, SubscriptionOrigin.User)

    /** 关掉 [seriesId] 那一份新作通知, 记成你关的 (订阅着的作品不动); 没开过的传那一部的作品, 照系列认 */
    suspend fun turnOffNewWorks(seriesId: Int): Boolean = newWorksRecords.turnOff(seriesId, SubscriptionOrigin.User)

    /** 你关掉的新作通知 (新作通知三态里的「你关的」, 整机一份); 读出来之前为 null. 订阅弹窗只给没开过也没关过的系列预勾 */
    val newWorksOff: StateFlow<List<NewWorksOff>?> = reads.newWorksOffFlow.stateIn(work, SharingStarted.Eagerly, null)

    /**
     * 系列关系表读进来了没有: 订阅页上新作通知的卡与详情要它 (名字、封面那一部), 冷启动后表要等第一次用到才读, 这里有开着的新作通知时就去读,
     * 读出来变 true (卡跟着重算).
     */
    val seriesGraphReady: StateFlow<Boolean> = newWorks
        .map { list -> !list.isNullOrEmpty() && runCatchingNonCancel { seriesGraph.current() } != null }
        .stateIn(work, SharingStarted.Eagerly, seriesGraph.loaded() != null)

    /** 系列关系表里一部作品的节点 (名字、类型、首播; 已经读进来的那张表, 不等); 表里没有为 null */
    fun seriesNode(subjectId: Int): SeriesNode? = seriesGraph.loaded()?.nodeOf(subjectId)

    /**
     * 这几份新作通知的卡要的封面 (见 [tvNewWorksCardInputOf]; [hideNsfw] = 设置里隐藏 NSFW); 系列关系表还没读进来时没有封面
     * (读出来时 [seriesGraphReady] 变, 卡重算).
     */
    fun newWorksCardInputs(watches: List<NewWorksWatch>, hideNsfw: Boolean): List<TvNewWorksCardInput> = watches.map { tvNewWorksCardInputOf(it, ::seriesNode, hideNsfw) }

    /** 设置里隐藏 NSFW */
    val hideNsfw: StateFlow<Boolean> = settings.uiSettings.flow.map { it.searchSettings.nsfwMode == NsfwMode.HIDE }.stateIn(work, SharingStarted.Eagerly, false)

    /** 设置「操作前确认」: 各类操作要不要先弹确认 (见 [SubscribeConfirms]); 读出来之前为 null */
    val confirms: StateFlow<SubscribeConfirms?> = reads.confirmsFlow.stateIn(work, SharingStarted.Eagerly, null)

    /**
     * 设置里选的缓存位置现在能不能放新缓存 (选的盘没接上、放不了时自动下载先不下, 见 [pause]); 没有外接盘的平台总是能用
     */
    val cacheLocation: StateFlow<SelectedCacheLocationState> =
        (getKoin().getOrNull<MediaCacheLocations>()?.selectedLocationState ?: flowOf(SelectedCacheLocationState.READY))
            .stateIn(work, SharingStarted.Eagerly, SelectedCacheLocationState.READY)

    /** 走过订阅的引导没有; 读出来之前为 null */
    val onboarded: StateFlow<Boolean?> = reads.onboardedFlow.stateIn(work, SharingStarted.Eagerly, null)

    /** 看过「要用订阅吗」那一页没有; 读出来之前为 null */
    val introduced: StateFlow<Boolean?> = reads.introducedFlow.stateIn(work, SharingStarted.Eagerly, null)

    private val loadedSubjects = MutableStateFlow<Map<Int, TvSubscribeSubject>?>(null)

    /** 订阅的番的名字、封面与放送时刻 (本地条目, 只读本地; 调度补取到了照重读补上); 订阅读出来之前为 null */
    val subjects: StateFlow<Map<Int, TvSubscribeSubject>?> = loadedSubjects.asStateFlow()

    /**
     * 订阅此刻的样子, 合好的一份 ([TvSubscribeSnapshot]): 订阅、每集状态、名字封面与条目、当前档留着的新剧集通知、「已查到版本」、收藏通知、默认设置、
     * 查版本排队的位置. 都读出来了才有, 之前为 null (先到的先排的话, 后到的会把页面上的卡挤走); 之后哪一样变了都换一份新的.
     * 订阅页的卡、侧边栏的点、自动下载暂停、订阅详情都读它, 不各自拼.
     */
    val snapshot: StateFlow<TvSubscribeSnapshot?> = run {
        val core = combine(subscriptions, status, subjects, newEpisodeMarks) { subscriptions, status, subjects, marks ->
            TvSubscribeSnapshotCore(subscriptions, status, subjects, marks)
        }
        val extras = combine(news, subscribeDefaults, collectionAsks, watchedHere) { news, defaults, asks, watchedHere ->
            TvSubscribeSnapshotExtras(news, defaults, asks, watchedHere)
        }
        // 查版本的进度每查一个源报一次, 快照只在排队的位置变了时换
        val selection = TvSubscribeDebugStage.pickingOf(liveView.picking).map { it.subjects }.distinctUntilChanged()
        combine(core, extras, selection) { core, extras, selection ->
            val subscriptions = core.subscriptions ?: return@combine null
            val subjects = core.subjects ?: return@combine null
            if (core.status == null || core.marks == null) return@combine null
            val news = extras.news ?: return@combine null
            val defaults = extras.defaults ?: return@combine null
            val asks = extras.asks ?: return@combine null
            val watchedHere = extras.watchedHere ?: return@combine null
            TvSubscribeSnapshot(
                subscriptions, core.status, subjects,
                newEpisodeMarks = core.marks,
                news = news,
                asks = asks,
                defaults = defaults,
                selection = selection,
                watchedHere = watchedHere,
            )
        }.stateIn(work, SharingStarted.Eagerly, null)
    }

    /**
     * 自动下载现在是不是整个暂停着、为什么 (这台电视或网络的事, 见 [tvSubscribeDevicePause]): 订阅开着下载的有没有被挡着, 数据源查不成时不下载的订阅也算;
     * 订阅页标签行下面那一行与通知是同一个判定; 没有为 null. 每分钟按此刻重算一次. 控制台摆的假原因 ([TvSubscribeDebugStage.pause]) 给了就是它.
     */
    val pause: StateFlow<DevicePause?> = run {
        val minutes = flow {
            while (true) {
                emit(Clock.System.now().toEpochMilliseconds())
                delay(TV_SUBSCRIBE_PAUSE_TICK)
            }
        }
        combine(subscriptions, status, cacheLocation, minutes, TvSubscribeDebugStage.pause) { subscriptions, status, location, now, debug ->
            status?.let { tvSubscribeDevicePause(subscriptions.orEmpty(), it, location, now, debug) } ?: debug
        }.stateIn(work, SharingStarted.Eagerly, null)
    }

    /** 各部本机的下载, 不带速度与带速度的两份 (见 [steadyDownloadsOf] / [downloadsOf]); 订着的番一直收着不带速度的那一份 ([keepDownloads]) */
    private val downloadFlows = TvSubscribeDownloadFlows<MediaDownload>(
        work,
        downloadsOf = { subjectId -> downloads.downloadsForSubject(subjectId) },
        steadySnapshot = { download -> download.supervisionSnapshot(downloads.waitingForPlayback).map { it.toSubscribeDownload(download.id, download.origin) } },
        liveSnapshot = { download -> download.snapshot.map { it.toSubscribeDownload(download.id, download.origin) } },
        // 调度记着下好了的各份 (cacheId → 调度知道的大小): 盘没接上、读不到的那几份照它算下好了 (见 tvSubscribeWithUnreadableFinished)
        finishedOf = { subjectId ->
            status.map { state ->
                state?.subjects?.get(subjectId)?.episodes.orEmpty().flatMap { episode -> episode.copies.filter { it.finished }.map { it.cacheId to it.totalBytes } }.toMap()
            }.distinctUntilChanged()
        },
        keep = DOWNLOADS_KEEP,
    )

    /**
     * 订阅 [subjectId] 这一部各集此刻请下载那边下的那条资源 (集 → 资源): 下载管理里出了问题的那一行写它的名字 (见 [tvDownloadItems]),
     * 不写本机另一份 (别处缓存的) 的名字.
     */
    fun requestedMediaOf(subjectId: Int): Flow<Map<Int, Media>> =
        supervisor.requests.map { tvSubscribeRequestedMediaOf(it, subjectId) }.distinctUntilChanged()

    /** [requestedMediaOf] 此刻的值, 当场答 (下载管理一打开就写出了问题的那一行下的是哪条) */
    fun requestedMediaNow(subjectId: Int): Map<Int, Media> = tvSubscribeRequestedMediaOf(supervisor.requests.value, subjectId)

    /**
     * 订阅着的各部在下的那几集写什么进度 (作品 → 集 → 下到多少、停没停, 见 [tvSubscribeProgressOf]: 订阅有任务的照订阅那一份, 没有的照本机下得最多的那份,
     * 同订阅详情这一集那一行): 只给订阅页卡上「下载中 X%」读, 进度一变就变; 卡片照不带进度的 [locals] 排, 进度变了不整张重算. 有人收 (订阅页开着) 时才收.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val downloadProgress: StateFlow<Map<Int, Map<Int, TvSubscribeShownProgress>>> by lazy {
        subscriptions.filterNotNull().map { it.keys }.distinctUntilChanged().flatMapLatest { ids ->
            if (ids.isEmpty()) flowOf(emptyMap()) else {
                // 各部订阅这几集的状态 (调度现算的, 同订阅详情): 状态变了才变
                val states = snapshot.filterNotNull().map { snapshot ->
                    ids.associateWith { id -> snapshot.of(id)?.let { it.tracked + it.download.episodes }.orEmpty() }
                }.distinctUntilChanged()
                val downloads = combine(ids.map { id -> steadyDownloadsOf(id).filterNotNull().map { list -> id to list } }) { pairs -> pairs.toMap() }
                combine(downloads, states) { downloads, states ->
                    downloads.mapValues { (id, list) -> tvSubscribeProgressOf(list, states[id].orEmpty()) }
                }
            }
        }.distinctUntilChanged().stateIn(work, SharingStarted.WhileSubscribed(CARDS_KEEP.inWholeMilliseconds), emptyMap())
    }

    /**
     * 订阅着的各部本机的下载, 按集合好 ([TvSubscribeLocal]: 下好了哪几集、哪几集在下; 不带进度, 进度一变不出新值): 订阅页卡上那一行、
     * 「能看」的集数照它算. 各部的下载都读出来之前为 null. 第一次用到时才开 (不跟下载的模型用不到它, 见 [watchesDownloads]).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val locals: StateFlow<Map<Int, TvSubscribeLocal>?> by lazy {
        subscriptions.filterNotNull().map { it.keys }.distinctUntilChanged().flatMapLatest { ids ->
            if (ids.isEmpty()) flowOf(emptyMap()) else {
                combine(ids.map { id -> steadyDownloadsOf(id).filterNotNull().map { list -> id to tvSubscribeLocalOf(list) } }) { pairs -> pairs.toMap() }
            }
        }.distinctUntilChanged().stateIn(work, SharingStarted.Eagerly, null)
    }

    /**
     * 订阅页的卡 ([tvSubscribeCards]): 订阅、引擎状态、本地的名字封面、本机的下载都读出来了才排 (见 [snapshot]; 先到的先排的话,
     * 后到的插在前面, 进页的落点被挤走), 之前为 null; 开着的新作通知排在等待开播那一格最后. 在后台排 ([work]), 有人收 (订阅页开着) 时才排:
     * 每分钟按此刻重分一次 (跨过零点、某一集到点播出, 卡换到别的格), 同时重读本地条目 (看到哪一集).
     */
    val cards: StateFlow<List<TvSubscribeCard>?> by lazy {
        val minutes = flow {
            emit(Clock.System.now())
            while (true) {
                delay(TV_SUBSCRIBE_REGROUP_MILLIS)
                reloadSubjects()
                emit(Clock.System.now())
            }
        }
        val read = combine(snapshot, locals, minutes) { snapshot, locals, now -> Triple(snapshot, locals, now) }
        val newWorksInput = combine(newWorks, seriesGraphReady, hideNsfw) { watches, _, hideNsfw -> newWorksCardInputs(watches.orEmpty(), hideNsfw) }
        combine(read, newWorksInput) { (snapshot, locals, now), inputs ->
            if (snapshot == null || locals == null) null
            else tvSubscribeCards(snapshot, locals, now, TimeZone.currentSystemDefault(), inputs)
        }.distinctUntilChanged().stateIn(work, SharingStarted.WhileSubscribed(CARDS_KEEP.inWholeMilliseconds), null)
    }

    // 这里起的协程在后台调度器上可能抢在构造函数走完之前就跑: 它们碰到的属性 (如 downloadFlows) 都要声明在这个 init 之前
    init {
        work.launch {
            subscriptions.filterNotNull().collect { subscribed ->
                if (watchesDownloads) keepDownloads(subscribed.keys)
                val missing = subscribed.keys - loadedSubjects.value.orEmpty().keys
                val read = missing.associateWith { id -> runCatchingNonCancel { collections.subjectCollectionOffline(id) }?.toSubscribeSubject() }
                // 并进去, 不整个换: 读库的这一阵别处可能已经写进来了.
                // 只读本地: 本地没有条目、有条目没分集的由调度补取 (首播时刻、多久取一次归它管), 取到后照每分钟的重读跟上 ([reloadSubjects]);
                // 用户进订阅详情、刚订上的那一次各自取 ([infoFetched]、订阅流程读的 [subscribeFacts])
                loadedSubjects.update { old -> old.orEmpty() + read.mapNotNull { (id, subject) -> subject?.let { id to it } } }
            }
        }
    }

    /**
     * 重读订了的番的本地条目 (看到哪一集、后到的分集; 追更每分钟与回到前台时读, 模型跟着页面条目活得久, 只在订阅变时读的话看完一集
     * 追更也不变). 本地没有的不在这里取 (见 init). 读出来跟原来一样的不换.
     */
    suspend fun reloadSubjects() {
        val ids = subscriptions.value?.keys ?: return
        val read = ids.mapNotNull { id ->
            runCatchingNonCancel { collections.subjectCollectionOffline(id) }?.toSubscribeSubject()?.let { id to it }
        }.toMap()
        loadedSubjects.update { old -> (old.orEmpty() + read).takeIf { it != old } ?: old }
    }

    private fun SubjectCollectionInfo.toSubscribeSubject(): TvSubscribeSubject =
        TvSubscribeSubject(subjectInfo.displayName, subjectInfo.imageLarge.ifBlank { null }, this)

    /**
     * [subjectId] 的下载, 不带速度 (每一份读 [supervisionSnapshot]: 没有计时器, 缓存推来新值才变, 速度为 null): 已下载几集、在下的进度、停没停、出没出问题.
     * 本地缓存的、订阅自动下的都在里面 (删除是当场的, 删成了就不在了). 读出来之前为 null.
     * 订了的番一读出订阅就一直收着 ([keepDownloads]): 卡片、「能看」的集数、卡上的百分比、播放键与取消订阅读它, hero 里左右换番时当场就有;
     * 别的没人收时 [DOWNLOADS_KEEP] 后停下. 见 [TvSubscribeDownloadFlows.steady].
     */
    fun steadyDownloadsOf(subjectId: Int): StateFlow<List<TvSubscribeDownload>?> = downloadFlows.steady(subjectId)

    /**
     * [subjectId] 的下载, 带速度 (每一份读带计时器的 [MediaDownload.snapshot]: 进度按秒采样、速度每秒): 只给屏上写速度的地方 (订阅详情各集一行、下载管理、
     * 通知里开的那几层) 在看着的时候收, 没人收 [DOWNLOADS_KEEP] 后停下、放掉记着的值 (再开不先露出停下前那一份).
     * 每次开始收先出一次 [steadyDownloadsOf] 此刻的值 (速度为 null, 行上先不写速度), 带速度的第一拍到了接着它, 打开时不先空一下. 见 [TvSubscribeDownloadFlows.live].
     */
    fun downloadsOf(subjectId: Int): StateFlow<List<TvSubscribeDownload>?> = downloadFlows.live(subjectId)

    /** 订阅着的 [subjectIds] 各自一直收着下载 (不带速度的那一份, [steadyDownloadsOf]); 不再订阅的放开 */
    private fun keepDownloads(subjectIds: Set<Int>) = downloadFlows.keepOnly(subjectIds)

    /*
     * 下载的几个命令 (下载管理、单集详情里按的, 产品设计 §7.3 操作表): 只记下要怎样, 停、删、建由下载那边在后台办 (办不成自己再办). 返回记下了的那几集 / 记下了没有;
     * 记录写不进、出错为空 / false. 界面照它只说记没记下.
     */

    /** O5 要下 [subjectId] 的这几集 (跳过的撤掉; 见 [SubscriptionCommands.requestEpisodes]) */
    suspend fun requestEpisodes(subjectId: Int, episodeIds: Set<Int>): Set<Int> =
        runCatchingNonCancel { commands.requestEpisodes(subjectId, episodeIds, SubscriptionOrigin.User) }.orEmpty()

    /**
     * O10 单集「更换资源…」挑了 [media]: 第 [episodeId] 集再下一份它, 本机已有的几份都不动; [file] 是挑的种子里的那个文件 (「更换文件…」、
     * 每个文件一行的那种), null 照平常的挑法 (见 [SubscriptionCommands.replaceEpisode])
     */
    suspend fun replaceEpisode(subjectId: Int, episodeId: Int, media: Media, file: String? = null): Boolean =
        runCatchingNonCancel { commands.replaceEpisode(subjectId, episodeId, media, SubscriptionOrigin.User, fileInTorrent = file) } == true

    /**
     * 「更换文件…」挑了同一条资源 [media] 种子里的另一个文件 [file]: 本机这一集改指到它 (原来那个文件的数据不删, 种子里别的集可能正用着);
     * 那一份不能改指时 (搬进片库的、网盘、在线的) 回 [EpisodeFileChange.NEEDS_DELETE], 确认了带 [deleteCopy] 再调一次 (删掉那一份再照 [file] 下).
     * 出错算没存下 (见 [SubscriptionCommands.changeEpisodeFile])
     */
    suspend fun changeEpisodeFile(
        subjectId: Int,
        episodeId: Int,
        media: Media,
        file: String,
        handovers: List<EpisodeInfo> = emptyList(),
        deleteLast: Boolean = false,
        lastToStart: Boolean = false,
        deleteCopy: Boolean = false,
    ): EpisodeFileChange = runCatchingNonCancel {
        commands.changeEpisodeFile(
            subjectId, episodeId, media, file, SubscriptionOrigin.User,
            handovers = handovers, deleteLast = deleteLast, lastToStart = lastToStart, deleteCopy = deleteCopy,
        )
    } ?: EpisodeFileChange.NOT_SAVED

    /**
     * 认集连环 (见 TvSubscribeFileChain.kt): 第 [episodeId] 集改取 [incoming] 时换下来、要问是哪一集的那一份 ([displacedCopyOf]).
     * 一串里每一环都照同一个起点: [media] 是行上的资源, 照一开始那一集 [startEpisodeId] 换成本机那一份的资源 ([localCopyKeyOf]: 别的站列出的
     * 同一个种子落到本机那份), 往下各环都用它的编号找 (那一集本机那份是别的站编号的, 领域层照种子找到; 不照那一集自己的编号, 否则「同一个种子文件夹」
     * 判得跟交出去时不一样, 中途略过询问、交出去回 STALE). 只读本机、不联网. 读的时候出错当不用问 (交出去时订阅照现在的本机重算, 对不上回 STALE)
     */
    suspend fun displacedOf(subjectId: Int, startEpisodeId: Int, episodeId: Int, media: Media, incoming: String?, claimed: Set<String>): DisplacedCopy? =
        runCatchingNonCancel {
            val start = downloads.localCopyKeyOf(media, subjectId.toString(), startEpisodeId.toString())
            downloads.displacedCopyOf(MediaCacheKey(start.mediaId, subjectId.toString(), episodeId.toString()), incoming, claimed)
        }

    /**
     * [displaced] 能认给的集 ([handoverChoices]: [episodes] 里去掉 [chain] 的, 文件名像的在前; [claimed] 链里已经有主的文件;
     * [start] 一开始那一集与它挑的文件, 换下来的片库那份认出就是它时多一项认回给它); 读不出为空.
     * 资源照一开始那一集 [episodeId] 本机那一份的 ([localCopyKeyOf], 行上的 [media] 可能是别的站列出的同一个种子)
     */
    suspend fun handoversFor(
        subjectId: Int,
        episodeId: Int,
        media: Media,
        displaced: DisplacedCopy,
        episodes: List<EpisodeInfo>,
        chain: Set<Int>,
        listing: List<TorrentVideoFile>?,
        claimed: Set<String>,
        start: HandoverStart?,
    ): List<HandoverChoice> = runCatchingNonCancel {
        val mediaId = downloads.localCopyKeyOf(media, subjectId.toString(), episodeId.toString()).mediaId
        downloads.handoverChoices(mediaId, subjectId, displaced, episodes, chain, listing, claimed, start)
    }.orEmpty()

    /** 整部指定与通知里的「更改版本」都核对整部清单，没有结论时为 null。 */
    fun pinnable(subjectId: Int, versionKey: String): Boolean? = liveView.pinnable(subjectId, versionKey)

    /**
     * J0 / O10 单集「更换资源…」保存前核对 [media] 覆盖第 [episodeId] 集 (见 [SubscriptionLiveView.coversEpisode]): 不覆盖为 false (列表过期了),
     * 说不准 (这一集读不出、选源器没准备好、读的时候出错) 为 null
     */
    suspend fun coversEpisode(subjectId: Int, episodeId: Int, media: Media): Boolean? =
        runCatchingNonCancel { liveView.coversEpisode(subjectId, episodeId, media) }

    /**
     * R9 已是自动时再选「自动」: 照此刻那一套在存着的版本里重挑, 至多等一会儿挑定 (见 [SubscriptionCommands.repickAuto]); 写不进、没订着、不是自动为 null
     */
    suspend fun repickAuto(subjectId: Int): RepickResult? =
        runCatchingNonCancel { commands.repickAuto(subjectId, SubscriptionOrigin.User) }

    /** O10a 单集「自动选择」: 第 [episodeId] 集记要, 以前挑的资源清掉, 照订阅的版本与偏好取 (见 [SubscriptionCommands.autoPickEpisode]) */
    suspend fun autoPickEpisode(subjectId: Int, episodeId: Int): Boolean =
        runCatchingNonCancel { commands.autoPickEpisode(subjectId, episodeId, SubscriptionOrigin.User) } == true

    /** O6 取消这几集 (记跳过, 没下完的停下删掉; 见 [SubscriptionCommands.cancelEpisodes]) */
    suspend fun cancelEpisodes(subjectId: Int, episodeIds: Set<Int>): Set<Int> =
        runCatchingNonCancel { commands.cancelEpisodes(subjectId, episodeIds, SubscriptionOrigin.User) }.orEmpty()

    /** O12 当场删这几集本机的各份 (谁下的都删, 同缓存页); 返回删成了的那几集, 别的是没删成 (见 [SubscriptionCommands.deleteEpisodes]) */
    suspend fun deleteEpisodes(subjectId: Int, episodeIds: Set<Int>): Set<Int> =
        runCatchingNonCancel { commands.deleteEpisodes(subjectId, episodeIds, SubscriptionOrigin.User) }.orEmpty()

    /** 「看过的集也下载」([on]; 不勾时自动下载不下已经看过的集). */
    suspend fun setDownloadWatched(on: Boolean) = commands.updateSettings { it.copy(downloadWatched = on) }

    /** 订阅下的同时下几集 */
    suspend fun setMaxActiveDownloads(count: Int) = commands.updateSettings { it.copy(maxActiveDownloads = count) }

    /**
     * [subjectId] 列到的版本 ([episodeId] = 那一集的, null = 整部的: 最近播出那集), 分好组、每行带结论 (读模型的, 见 [SubscriptionLiveView.versions];
     * 弹窗里还没保存的改动给 [draft]):
     * 存着的那一份, 在列时这一回先查到的进来, 列完换上. 不联网; 开始收时读模型判要不要重列 (过期了或没列过才列).
     */
    fun versionsOf(subjectId: Int, episodeId: Int? = null, draft: VersionDraft? = null): Flow<TvSubscribeVersions> =
        liveView.versions(subjectId, episodeId, draft).map { it.toTvSubscribeVersions() }

    /**
     * [versionsOf] 手上此刻的那一份, 当场答 (读模型内存里存着的旧行, 见 [SubscriptionLiveView.versionsNow]; 不挂起、不读文件):
     * 版本列表一打开的第一帧照它画, 不等 [versionsOf] 的第一份. 手上没有 (没列过、订阅还没读出来) 为 null.
     */
    fun versionsNow(subjectId: Int, episodeId: Int? = null, draft: VersionDraft? = null): TvSubscribeVersions? =
        liveView.versionsNow(subjectId, episodeId, draft)?.toTvSubscribeVersions()

    /**
     * 本机那一路: 作品 → 本机已有的这部下好的正片是从哪一路下的 (见 [SubscriptionLiveView.localRoutes]; 照本机的各份现算, 不只订着的作品).
     * 「已查到版本」通知右栏照它写「已有下载」; 整部版本列表顶上第二行由读模型给 (VersionListView.local).
     */
    val localRoutes: StateFlow<Map<Int, LocalRoute>> get() = liveView.localRoutes

    /**
     * 第 [episodeId] 集本机的每一份照本机记录建的版本行 (见 [SubscriptionLiveView.localCopyVersionsFlow]: 一份一行, 不跟列表合并;
     * 更换资源列表里没列到的照它补, 见 TvSubscribeLocalCopies.kt): 本机各份一读出来当场发一份 (照「不满足偏好」), 照这部此刻的偏好分好了再发.
     * 不联网; 读不出为空
     */
    fun localCopyVersionsFlow(subjectId: Int, episodeId: Int): Flow<List<VersionRow>> =
        liveView.localCopyVersionsFlow(subjectId, episodeId).catch { e ->
            logger.warn(e) { "Subscription: local copies of $subjectId episode $episodeId unreadable" }
            emit(emptyList())
        }

    /**
     * 网盘版本 [lineage] 那个文件夹里这一部的集 (现场列, 一个文件夹里放着连播的几季时只算这一部的; 见 [SubscriptionLiveView.episodesInVersion]);
     * 不是网盘版本、打不开、本地没分集为 null.
     */
    suspend fun episodesInVersion(subjectId: Int, lineage: PlaybackLineage): List<EpisodeSort>? = liveView.episodesInVersion(subjectId, lineage)

    /** [subjectId] 此刻订没订阅 (见 [SubscriptionReads.isSubscribed]); 读不出来为 null */
    suspend fun isSubscribed(subjectId: Int): Boolean? = runCatchingNonCancel { reads.isSubscribed(subjectId) }

    /** [subjectId] 订没订阅, 当场答; 订阅还没读出来为 null (见 [SubscriptionReads.subscribedNow]) */
    fun subscribedNow(subjectId: Int): Boolean? = reads.subscribedNow(subjectId)

    /**
     * 此刻订上 [subjectId] 的话属于哪一类、会不会自动下载、下几集 (见 [SubscriptionCommands.subscribeDownloadPreview]): 订阅弹窗底下写「选定版本后，自动下载…」.
     * 已经订阅着、读不出来为 null
     */
    suspend fun subscribeDownloadPreview(subjectId: Int): SubscribeDownloadPreview? = runCatchingNonCancel { commands.subscribeDownloadPreview(subjectId) }

    /**
     * 刚订上的 [subjectIds] 里有几部照「播出后」通知、不在后台为它们选版本 (「不下载作品的新集通知」选了「播出后」, 下载关着, 见 [NoDownloadNotice.AIRED]):
     * 订完的提示照它写 (都是的写「新集播出后会通知你」, 有一部分的不写查版本). 读不出来为 0
     */
    suspend fun airedOnlyCount(subjectIds: Collection<Int>): Int {
        // 照此刻的订阅方式实际办的: 播出提醒都照「播出后」
        if (subjectIds.isEmpty() || config.value?.applied()?.noDownloadNotice != NoDownloadNotice.AIRED) return 0
        val subjects = runCatchingNonCancel { reads.subscriptions() } ?: return 0
        return subjectIds.count { id -> subjects[id]?.autoDownload == false }
    }

    /** 这台电视上不止一个用户档 (取消订阅对所有用户生效, 确认框上写一句) */
    fun severalProfiles(): Boolean = UserProfiles.registry.state.value.profiles.size > 1

    /** 走完引导 (见 [SubscriptionOnboarding.finishOnboarding]) */
    suspend fun finishOnboarding() = onboardingApi.finishOnboarding()

    /** 看过引导的第 1 页 (见 [SubscriptionOnboarding.markIntroduced]). */
    suspend fun markIntroduced() = onboardingApi.markIntroduced()

    /** 改订阅方式: 跟踪版本 ([on]) / 播出提醒 (见 [SubscriptionCommands.setAdvanced]; 改成播出提醒前先照 [autoDownloadingCount] 确认) */
    suspend fun setAdvanced(on: Boolean) = commands.setAdvanced(on)

    /** 打开了自动下载的订阅有几部 (见 [SubscriptionCommands.autoDownloadingCount]) */
    suspend fun autoDownloadingCount(): Int = commands.autoDownloadingCount()

    /** 改默认设置 (见 [SubscriptionCommands.updateDefaults]) */
    suspend fun updateDefaults(transform: (SubscribeDefaults) -> SubscribeDefaults) = commands.updateDefaults(transform)

    /** 「新集通知时间」(见 [SubscriptionSettings.newEpisodeNoticeTiming]) */
    suspend fun setNoticeTiming(timing: NewEpisodeNoticeTiming) = commands.updateSettings { it.copy(newEpisodeNoticeTiming = timing) }

    /** 「不下载作品的新集通知」(见 [SubscriptionSettings.noDownloadNotice]) */
    suspend fun setNoDownloadNotice(notice: NoDownloadNotice) = commands.updateSettings { it.copy(noDownloadNotice = notice) }

    /** 「当前版本断更时」: 自动下载的作品为断更的那一集换其他版本, 还是只通知 */
    suspend fun setLateAction(action: LateAction) = commands.updateSettings { it.copy(lateAction = action) }

    /** 「断更等待时间」从哪一刻算起 (见 [LateWaits.startsFrom]) */
    suspend fun setLateWaitFrom(from: LateWaitFrom) = commands.updateSettings { it.copy(lateWait = it.lateWait.startingFrom(from)) }

    /** 「断更等待时间」里 [category] 那一类等 [hours] 小时 (见 [LateWaits]) */
    suspend fun setLateWait(category: SourceCategory, hours: Int) = commands.updateSettings { it.copy(lateWait = it.lateWait.with(category, hours)) }

    /** 收藏联动的一张清单 ([subscribe]: 提示订阅 / 提示取消订阅) 勾上或去掉 [type] (见 [CollectionBindings.setBinding]) */
    suspend fun setBinding(type: UnifiedCollectionType, subscribe: Boolean, checked: Boolean) = collectionBindings.setBinding(type, subscribe, checked)

    /** 这部番的条目与分集 (本地条目里读; 没有为 null). */
    suspend fun infoOf(subjectId: Int): SubjectCollectionInfo? = runCatchingNonCancel { collections.subjectCollectionOffline(subjectId) }

    /**
     * 这部番播到哪 (挑完版本的提示写下一集是第几集, 见 [airing]). 本地没有条目或条目没有分集时先取一次
     * (没收藏过的番, 从搜索、探索页订的; 同 init 里给订了的番补条目), 至多等 [TV_SUBSCRIBE_AIRING_FETCH_WAIT]; 取不到为 null.
     */
    suspend fun airingOf(subjectId: Int): SubjectAiring? =
        infoFetched(subjectId)?.airing(Clock.System.now(), Clock.System.todayIn(TimeZone.currentSystemDefault()))

    /**
     * 这部番的条目与分集: 本地没有条目或条目没有分集时先取一次 (没收藏过的番, 从搜索、探索页订的; 同 init 里给订了的番补条目),
     * 至多等 [TV_SUBSCRIBE_AIRING_FETCH_WAIT]; 取不到的照本地有的 (没有为 null).
     */
    suspend fun infoFetched(subjectId: Int): SubjectCollectionInfo? = infoRead(subjectId).first

    /** 同 [infoFetched], 另给去取了没取到 (本地没有分集、去取又没取成为 true; 没去取为 false) */
    suspend fun infoRead(subjectId: Int): Pair<SubjectCollectionInfo?, Boolean> {
        infoOf(subjectId)?.takeIf { it.episodes.isNotEmpty() }?.let { return it to false }
        val fetched = withTimeoutOrNull(TV_SUBSCRIBE_AIRING_FETCH_WAIT) {
            runCatchingNonCancel { collections.refreshSubjectCollection(subjectId) } != null
        } == true
        return infoOf(subjectId) to !fetched
    }

    /** 这部番的名字 (本地条目里读; 没有为空). */
    suspend fun titleOf(subjectId: Int): String =
        runCatchingNonCancel { collections.subjectCollectionOffline(subjectId) }?.subjectInfo?.displayName.orEmpty()

    /** [subjectId] 的条目信息, 长按看的作品简介写它的剧情简介与评分: 本地有的当场有, 没有的去取; 取不到为 null */
    suspend fun subjectIntroOf(subjectId: Int): SubjectInfo? = runCatchingNonCancel {
        withTimeoutOrNull(TV_SUBSCRIBE_SUMMARY_TIMEOUT) { collections.subjectCollectionFlow(subjectId).first() }
    }?.subjectInfo

    /** 上次取消订阅前订的版本的键 (同 [TvSubscribeVersion.key]); 没有为 null. */
    suspend fun formerVersionOf(subjectId: Int): String? = runCatchingNonCancel { reads.formerVersionOf(subjectId) }?.key

    /** 此刻订阅是不是连同系列一起跟 (平板选着「播出提醒」, 见 [SubscriptionFollowSeries.follows]): 新作通知没有单独的开关 */
    suspend fun followsSeries(): Boolean = followSeries.follows()

    /**
     * 订阅 [subjectId] ([SubscriptionCommands.subscribe]): 记进「已查到版本」, 定下版本后照这一类的默认设置下载或在通知里确认. 这里订的都是用户按的
     * (订阅按钮、系列一起订): 命令记下按的时刻, 协调器当场选版本、不排后台的总量. 连同系列一起跟时 ([followsSeries]) 开它所在系列的新作通知,
     * [name] 是作品名 (系列关系表还认不出时当系列名)
     */
    suspend fun subscribe(subjectId: Int, name: String): SubscribeResult = followSeries.subscribe(subjectId, name)

    /**
     * 一次订阅 [subjectIds] 这一批 (订阅弹窗上这一部与勾上的同系列, 见 [SubscriptionCommands.subscribeAll]): 先整批排进队 (一次写), 这一批办完才返回;
     * 这里被取消、进程中途重启, 队里的照样在后台办完. 同 [subscribe] 记成用户按的
     */
    suspend fun subscribeAll(subjectIds: List<Int>): Map<Int, SubscribeResult> = commands.subscribeAll(subjectIds, SubscriptionOrigin.User)

    /** 此刻的选版本进度 (同通知那边看的一份, 见 [tvSubscribeBackgroundBatch]) */
    suspend fun pickingNow(): PickingView = liveView.picking.first()

    /** 此刻导入 (批量订阅) 还没出首轮结论的作品 (同通知那边看的一份, 见 [tvSubscribeBackgroundBatch]); 读不出来为空 */
    suspend fun importsUnsettledNow(): Set<Int> = runCatchingNonCancel { reads.importsUnsettled() }.orEmpty()

    /**
     * 存逐部查看里的一部 (版本 [version] (null = 不动)、下载开关与改了的勾 [download] (null = 不动), 同时算看过; 见 [SubscriptionCommands.save]); 返回存上了没有
     */
    suspend fun save(subjectId: Int, version: VersionChoice?, download: DownloadChoice?): Boolean =
        runCatchingNonCancel { commands.save(subjectId, version, download, SubscriptionOrigin.User) } == true

    /** 「已查到版本」里这几部算看过 (「全部标为已读」, 见 [SubscriptionCommands.markSeen]); 返回存上了没有 */
    suspend fun markSeen(subjectIds: Set<Int>): Boolean = runCatchingNonCancel { commands.markSeen(subjectIds, SubscriptionOrigin.User) } == true

    /** O3 / O4 开或关 [subjectId] 的下载 (下载管理里的开关, 见 [SubscriptionCommands.setDownload]); 返回存上了没有 (写不进、没订阅着为 false) */
    suspend fun setDownload(subjectId: Int, choice: DownloadChoice): Boolean =
        runCatchingNonCancel { commands.setDownload(subjectId, choice, SubscriptionOrigin.User) } == true

    /**
     * O7 [subjectId] 换成版本 [version] (版本列表里选的、通知里「更改版本」, 见 [SubscriptionCommands.setVersion]): 已经在下、下好的集不动, 之后的集照新的一路.
     * 返回存上了没有 (写不进、没订阅着为 false).
     */
    suspend fun setVersion(subjectId: Int, version: VersionChoice): Boolean =
        runCatchingNonCancel { commands.setVersion(subjectId, version, SubscriptionOrigin.User) } == true

    /**
     * 取消订阅 [subjectId] ([SubscriptionCommands.unsubscribe]; 整机的, 所有用户档都不再订; 没下完的停下删掉, 下好的留着).
     * 连同系列一起跟时 ([followsSeries]) 系列一部都不订着了的新作通知一起关.
     * 返回取消了没有; 没订阅着、记录写不进、出错为 false. 要连下好的一起删的, 取消成了再 [deleteCopies].
     */
    suspend fun unsubscribe(subjectId: Int): Boolean =
        runCatchingNonCancel { followSeries.unsubscribe(subjectId) } == true

    /** 当场删这几份 [keys] (各自的完整身份; 同缓存页的删除, 见 [SubscriptionCommands.deleteCopies]); 返回没删成的那几份 (出错时全部) */
    suspend fun deleteCopies(keys: Collection<MediaCacheKey>): Set<MediaCacheKey> =
        if (keys.isEmpty()) emptySet() else runCatchingNonCancel { commands.deleteCopies(keys) } ?: keys.toSet()

    /** 收藏通知里取消那一侧确认取消的那几部 (见 [CollectionBindings.unsubscribeAsked]); 返回记下了没有 */
    suspend fun unsubscribeAsked(subjectIds: Collection<Int>): Boolean = runCatchingNonCancel { collectionBindings.unsubscribeAsked(subjectIds) } == true

    /** 收藏通知里不处理的那几部 (弹窗里没勾的、按了「忽略」的; 见 [CollectionBindings.dismissAsked]); 返回记下了没有 */
    suspend fun dismissAsked(subjectIds: Collection<Int>): Boolean = runCatchingNonCancel { collectionBindings.dismissAsked(subjectIds) } == true

    /**
     * [subjectId] 的「同系列作品」(见 [seriesWorksFlow]): 先本地主线, 再补上关联. 设置里隐藏 NSFW 时这类不列. 等 [delayMillis] 再开始取
     * (订阅详情里停在这一部一会儿再取, 左右翻过去的不发请求).
     */
    fun seriesWorksOf(subjectId: Int, delayMillis: Long = 0): Flow<SeriesWorks> = flow {
        if (delayMillis > 0) delay(delayMillis)
        val hideNsfw = settings.uiSettings.flow.first().searchSettings.nsfwMode == NsfwMode.HIDE
        emitAll(seriesWorksFlow(subjectId, seriesGraph, seriesIndex, hideNsfw))
    }

    /** 收藏联动的两张清单 (导入收藏默认勾「提示订阅的收藏状态」里的) */
    val bindings: Flow<SubscriptionBindings> get() = reads.bindingsFlow

    /** 收藏里还没订阅的, 导入收藏列它 (见 [SubscriptionOnboarding.importableFlow]) */
    val importableCollections: Flow<List<CollectedSubject>> get() = onboardingApi.importableFlow

    /** 收藏里在跟的系列主线上还没收藏、也没订阅的作品, 导入收藏的「续作」列它 (见 [SubscriptionOnboarding.importableSequelsFlow]) */
    val importableSequels: Flow<List<SequelCandidate>> get() = onboardingApi.importableSequelsFlow

    /** [subjectIds] 里已完结的 (同订上时分两类的判法, 见 [SubscriptionAiring.finishedAmong]); 读不出来的照未开播 */
    suspend fun finishedAmong(subjectIds: Collection<Int>): Set<Int> = runCatchingNonCancel { airingApi.finishedAmong(subjectIds) }.orEmpty()

    /**
     * [subjectId] 已播出各集在选集弹窗里怎么列 (一打开勾不勾、本机已有、跳过的、看过不下的; 见 [SubscriptionLiveView.downloadChoices]);
     * 本地还没有分集、读不出为 null
     */
    suspend fun downloadChoices(subjectId: Int): List<EpisodeChoice>? = runCatchingNonCancel { liveView.downloadChoices(subjectId) }

    /** 从 Bangumi 取一遍全部收藏 (导入收藏打开时; 本地档不用取), 取到的进 [importableCollections]. 取不成就照本地记着的列. */
    suspend fun syncCollections() {
        try {
            collections.refreshCollectionList(null)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /**
     * 把导入收藏里勾的 [subjectIds] (收藏里的与「续作」) 订阅上 (见 [SubscriptionOnboarding.importCollections]; 记成导入收藏: 当场选版本, 不排后台的总量).
     * [newWorks] 时再为它们所在的系列开新作通知 (见 [SubscriptionNewWorks.turnOnFor]; [names] 是作品名, 系列关系表答不了时当系列名). 返回订上了几部.
     */
    suspend fun importCollections(subjectIds: Set<Int>, newWorks: Boolean = false, names: Map<Int, String> = emptyMap()): CollectionImportResult {
        val result = onboardingApi.importCollections(subjectIds)
        if (newWorks) newWorksRecords.turnOnFor(subjectIds.associateWith { names[it].orEmpty() }, SubscriptionOrigin.Import)
        return result
    }

    /**
     * 收藏通知里「订阅这 N 部作品」: 照导入收藏订上 [works] (作品 → 名字); 连同系列一起跟时 ([followsSeries]) 开订上的几部所在系列的新作通知. 返回订上了几部.
     */
    suspend fun subscribeAsked(works: Map<Int, String>): CollectionImportResult {
        val result = onboardingApi.importCollections(works.keys)
        followSeries.joined(works.filterKeys { it in result.subjectIds })
        return result
    }

    private suspend fun <T> runCatchingNonCancel(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.info { "Subscribe page: $e" }
        null
    }

    private companion object {
        val logger = logger<TvSubscribeModel>()

        /** 一部作品的下载没人收以后多久停下 (弹窗关了又开、页面切换时不重来) */
        val DOWNLOADS_KEEP = 5.seconds

        /** 订阅页的卡没人收以后多久停下 (进播放器、详情页再回来不重排) */
        val CARDS_KEEP = 5.seconds
    }
}

/** 拼快照的前几样 (见 [TvSubscribeModel.snapshot]): 订阅、每集状态、条目、新剧集通知; 各自没读出来为 null */
private data class TvSubscribeSnapshotCore(
    val subscriptions: Map<Int, SubscribedSubject>?,
    val status: SubscriptionStatus?,
    val subjects: Map<Int, TvSubscribeSubject>?,
    val marks: Map<Int, NewEpisodeMark>?,
)

/** 拼快照的另外几样: 「已查到版本」、默认设置、收藏通知、本机记的看过; 各自没读出来为 null */
private data class TvSubscribeSnapshotExtras(
    val news: Map<Int, Long>?,
    val defaults: SubscribeDefaults?,
    val asks: Map<Int, CollectionAsk>?,
    val watchedHere: Map<Int, Set<Int>>?,
)

/** 下载那边此刻的请求 [requests] 里订阅 [subjectId] 这一部各集请下的那条资源 (集 → 资源, 见 [TvSubscribeModel.requestedMediaOf]); 还没读出来为空 */
internal fun tvSubscribeRequestedMediaOf(requests: List<RequestStatus>?, subjectId: Int): Map<Int, Media> =
    requests.orEmpty().filter { (it.owner as? DownloadOwner.Subscription)?.subjectId == subjectId }.associate { it.episodeId to it.request.media }

/** 订阅弹窗取这部番的条目 (本地没有时, 见 [TvSubscribeModel.airingOf]) 至多等这么久, 过了就按读不出来 */
private val TV_SUBSCRIBE_AIRING_FETCH_WAIT = 3.seconds

/** 自动下载暂停没暂停隔这么久按此刻重算一次 (见 [TvSubscribeModel.pause]) */
private val TV_SUBSCRIBE_PAUSE_TICK = 1.minutes

/** 同系列简介里取剧情简介最多等多久 */
private val TV_SUBSCRIBE_SUMMARY_TIMEOUT = 15.seconds
