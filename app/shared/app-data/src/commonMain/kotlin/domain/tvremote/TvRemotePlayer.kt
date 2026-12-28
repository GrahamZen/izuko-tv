/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

@file:OptIn(InternalForInheritanceMediampApi::class)

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import org.openani.mediamp.InternalForInheritanceMediampApi
import org.openani.mediamp.MediaStatus
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.PlaybackErrorCode
import org.openani.mediamp.PlaybackEvent
import org.openani.mediamp.PlaybackException
import org.openani.mediamp.PlaybackState
import org.openani.mediamp.PlayerState
import org.openani.mediamp.features.MediaMetadata
import org.openani.mediamp.features.PlaybackSpeed
import org.openani.mediamp.features.PlayerFeatures
import org.openani.mediamp.features.buildPlayerFeatures
import org.openani.mediamp.metadata.MediaProperties
import org.openani.mediamp.source.MediaData
import kotlin.concurrent.Volatile
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * 接到电视上的播放器: 遥控模式下播放页 (EpisodeViewModel) 用它代替本机播放器, 界面照旧 (进度条、播放暂停、倍速),
 * 画面在电视上. 状态一直读电视的控制台 ([TvRemoteConsole.player], 长轮询: 电视有变化才回), 两次之间按倍速往前推进度;
 * 播放 / 暂停 / 跳转 / 倍速发给电视, 发出去那一刻界面就按新状态画 (电视那边跟上来之前的那一两次读数不采信, 见 [Pending]).
 *
 * 不在手机上放任何东西: [setMediaData] 不接 (遥控模式下手机不查源、不选源), [stopPlayback] 只清本地 (换集、退出播放页不让电视停).
 */
class TvRemotePlayer(
    val console: TvRemoteConsole,
    parentCoroutineContext: CoroutineContext,
    /** 读数、往前推进度、发操作都在这一个线程上 (界面也在主线程上调播放器), 状态不用另外加锁 */
    dispatcher: CoroutineContext = Dispatchers.Main,
    /** 叫电视播某部番时带上的来源 ([TvCastSource.sourceOf]) */
    private val sourceOf: suspend (subjectId: Int) -> String? = { null },
) : MediampPlayer {
    private val logger = logger<TvRemotePlayer>()
    private val scope = CoroutineScope(parentCoroutineContext + SupervisorJob(parentCoroutineContext[Job]) + dispatcher)

    override val impl: Any get() = console
    override val mainDispatcher: CoroutineDispatcher get() = Dispatchers.Main

    private val _snapshot = MutableStateFlow<TvPlayerSnapshot?>(null)

    /** 电视最近一次的样子; 连上之前是 null */
    val snapshot: StateFlow<TvPlayerSnapshot?> = _snapshot.asStateFlow()

    /**
     * 在播放器这一头做一件事 (主线程, 与播放器同寿命): 发起它的界面关了也做完, 如选完资源就关掉的选源面板发的那一下; 播放器关了就不做.
     */
    fun launchRequest(block: suspend CoroutineScope.() -> Unit): Job = scope.launch(block = block)

    private val _reachable = MutableStateFlow<Boolean?>(null)

    /** 连得上电视: null = 还没读过, false = 连着几次读不到 (不在同一个网络 / 电视关了 / 码失效了) */
    val reachable: StateFlow<Boolean?> = _reachable.asStateFlow()

    private val _rejections = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** 电视没做成某个操作时的原因 (电视给的原文), 界面上提示一下 */
    val rejections: SharedFlow<String> = _rejections.asSharedFlow()

    private val _state = MutableStateFlow(PlayerState.Initial)
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<PlaybackEvent>(extraBufferCapacity = 16)
    override val events: SharedFlow<PlaybackEvent> = _events.asSharedFlow()

    override val mediaData: StateFlow<MediaData?> = MutableStateFlow(null)

    private val _mediaProperties = MutableStateFlow<MediaProperties?>(null)
    override val mediaProperties: StateFlow<MediaProperties?> = _mediaProperties.asStateFlow()

    private val _position = MutableStateFlow(0L)
    override val currentPositionMillis: StateFlow<Long> = _position.asStateFlow()

    override val playbackProgress: Flow<Float> = combine(_position, _mediaProperties) { position, properties ->
        val duration = properties?.durationMillis ?: 0L
        if (duration <= 0L) 0f else (position.toFloat() / duration).coerceIn(0f, 1f)
    }

    override val playbackState: StateFlow<PlaybackState> =
        _state.map { it.toPlaybackState() }.stateIn(scope, SharingStarted.Eagerly, PlaybackState.CREATED)

    private val speed = RemoteSpeed()

    /** 字幕轨与音轨照电视的, 选了发给电视, 见 [TvRemoteTracks] */
    private val tracks = TvRemoteTracks(
        scope,
        _snapshot.map { s -> s?.takeIf { it.matchesPage() }?.content?.get("tracks") as? JsonObject },
    ) { kind, id, onRejected ->
        send("track $kind") {
            console.post(TvRemoteConsole.PATH_TRACK, "kind" to kind, "id" to id).also { if (it !is TvRemoteResult.Ok) onRejected() }
        }
    }

    override val features: PlayerFeatures = buildPlayerFeatures {
        add(PlaybackSpeed, speed)
        add(MediaMetadata, tracks)
    }

    /** 发给电视的操作排成一队按顺序发 (连点播放暂停时后一个不会先到) */
    private val commands = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    /** 进度从哪儿往前推: 上次读到 (或跳转到) 的位置、那一刻、每毫秒走多少 (在播时 = 倍速, 否则 0) */
    private var anchorPosition = 0L
    private var anchorMark: TimeMark = TimeSource.Monotonic.markNow()
    private var anchorRate = 0f

    /** 最后一次读到电视在播这一集时的进度: 电视失联后进度停在这里 (见 [holdPosition]) */
    private var heardPosition = 0L

    /** 刚发出去、电视还没跟上的操作: 在 [until] 之前读到的电视状态里这一项不采信 */
    private class Pending<T>(val value: T, val until: TimeMark)

    private var pendingPlayWhenReady: Pending<Boolean>? = null
    private var pendingSeek: Pending<Long>? = null
    private var pendingSpeed: Pending<Float>? = null
    private var pendingVolume: Pending<Float>? = null

    /** 电视的音量: [level] 0~1 (电视的系统媒体音量), [step] 一档多大 (Shield 15 档) */
    class TvVolume(val level: Float, val muted: Boolean, val step: Float)

    private val _tvVolume = MutableStateFlow<TvVolume?>(null)

    /**
     * 电视的音量; 还没读到 (电视不在播放页) 时 null. 不当作播放器的音量 (播放页开页时会把手机记的播放器音量套到播放器上,
     * 接上就会改电视的音量), 由画面上的音量手势与系统音量键 (媒体通知) 来调, 见 [setTvVolume].
     */
    val tvVolume: StateFlow<TvVolume?> = _tvVolume.asStateFlow()

    /**
     * 要发给电视的音量: 拖动时一连串, 只发最新的 (一个还没发完时来的只留最后一个). 与上一次相同的值照样发:
     * 电视那边的音量可能已经被别处调过 (遥控器、电视自己), 手机再调回同一档也要发出去
     */
    private val volumeRequests = Channel<Float>(Channel.CONFLATED)

    /**
     * 播放页正在换集 ([beginSwitch] 到 [endSwitch] 之间, 最多 [SWITCH_HOLD]): 播放页换集前会先暂停播放器, 那一下不发给电视
     * (跟着电视换集时电视已经在播新的一集了; 手机上换集时电视收到新的一集自己会接着播).
     */
    @Volatile
    private var switchingUntil: TimeMark? = null

    private val _page = MutableStateFlow<Pair<Int, Int>?>(null)

    /** 播放页此刻是哪一集 (subjectId, episodeId): 电视在播别的时, 播放器当作什么也没在播 (进度条不画别的番的进度). */
    val page: StateFlow<Pair<Int, Int>?> = _page.asStateFlow()
    private val expected: Pair<Int, Int>? get() = _page.value

    /**
     * 手机播放页的番与集 (`pageSubject` / `pageEpisode`), 跟着会让电视记下东西的操作 (手动查找点一集、「记住选择」、从网盘挑、网盘分享) 一起发:
     * 电视此刻不在这一集时不动 (两边一时对不上时, 手机上点的别记到电视那一部上)。还不知道是哪一集时不带, 电视就不核对。
     */
    fun pageFields(): Array<Pair<String, String>> =
        expected?.let { (subjectId, episodeId) -> arrayOf(TvRemotePageFields.SUBJECT to subjectId.toString(), TvRemotePageFields.EPISODE to episodeId.toString()) }
            ?: emptyArray()

    /** 播放页这一集的番名与集 (播放页交过来, 见 [setPageLabel]) */
    class PageLabel(
        val subjectId: Int,
        val episodeId: Int,
        val subjectTitle: String,
        /** 第几集 (如 `05`、`SP`) */
        val episodeSort: String,
        val episodeName: String,
    )

    private val _pageLabel = MutableStateFlow<PageLabel?>(null)

    /** 播放页这一集的番名与集 ([page] 那一集的, 还没交过来时 null): 电视上什么也没在播时系统媒体控件写它, 见 [TvRemoteNowPlayingCard] */
    val pageLabel: StateFlow<PageLabel?> = _pageLabel.asStateFlow()

    /** 播放页交过来这一集的番名与集; 不是此刻 [page] 那一集的不收 (换集时晚到的) */
    fun setPageLabel(label: PageLabel) {
        if (expected == label.subjectId to label.episodeId) _pageLabel.value = label
    }

    private val _tvMovedTo = MutableStateFlow<Pair<Int, Int>?>(null)

    /**
     * 电视换到了别的番的这一集 (subjectId, episodeId), 手机要跟过去 (TvRemoteExtension 报的, 见 [followTo]): 界面那层把播放页或保留会话换成它
     * (ui 的 TvRemoteFollowEffect). 同一部番里换集播放页自己就地跟, 不走这里.
     */
    val tvMovedTo: StateFlow<Pair<Int, Int>?> = _tvMovedTo.asStateFlow()

    /** 电视换到了第 [subjectId] 部的 [episodeId], 手机跟过去 (见 [tvMovedTo]) */
    fun followTo(subjectId: Int, episodeId: Int) {
        _tvMovedTo.value = subjectId to episodeId
    }

    /**
     * 此刻算不算电视上的播放器没了: 这一集在电视上播起来过, 之后电视上 [GONE_AFTER] 都没有播放器 (在电视上退出播放页又关掉了后台会话、
     * 手机上别处关掉的) 为 true, 电视上又有了为 false。一直报着 (不只在没了的那一刻报一次): 跟着电视的后台会话据此一起结束
     * (ui 的 TvRemoteFollowEffect, 手机播放页开着时等它退出再结束), 手机回到「接下来播放」, 同网页控制台。
     * 还没播起来 (刚叫电视播、电视还在换过来) 时电视上没有播放器不算。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun tvPlayerGone(): Flow<Boolean> = combine(_snapshot.filterNotNull(), shownOnTv) { s, shown -> shown && !s.available }
        .distinctUntilChanged()
        .transformLatest { gone ->
            if (gone) delay(GONE_AFTER)
            emit(gone)
        }
        .distinctUntilChanged()

    /** 电视上播起来过播放页这一集 (读到过电视在这一集上, 前台或后台会话都算); 换了一集清掉. 见 [tvPlayerGone] */
    private val shownOnTv = MutableStateFlow(false)

    /** 手机建来跟着电视的会话 (见 [markFollowOnly]) 的第一集还没开始 */
    @Volatile
    private var followOnly = false

    /** [followOnly] 说的是哪一集; null = 第一集, 不管是哪一集 */
    @Volatile
    private var followOnlyEpisode: Int? = null

    /**
     * 这个播放器是手机建来跟着电视的 (开着「播放到电视」而手机上没有会话时电视上本来就有播放器, 见 [TvRemoteWatch]): 第一集开始时
     * 不叫电视做任何事 (电视退出播放页后留着的后台会话也不叫回前台), 只读; 之后在手机上换集照常叫电视。
     * 不是用户点开的播放页、跟着电视换过去的一集 ([episodeId]) 也是这样: 电视播什么由电视定, 用户没点播放就不叫它。
     */
    fun markFollowOnly(episodeId: Int? = null) {
        followOnlyEpisode = episodeId
        followOnly = true
    }

    /** 见 [markFollowOnly]; 取一次就清掉 (TvRemoteExtension 每一集开始时取) */
    internal fun takeFollowOnly(episodeId: Int): Boolean {
        val marked = followOnly && followOnlyEpisode.let { it == null || it == episodeId }
        followOnly = false
        return marked
    }

    /**
     * 系统媒体控件与应用内小窗上的封面 (图片字节, 见 [TvRemoteNowPlayingCard.artwork]); 有人看着时才取, 两处共用一份.
     */
    val nowPlayingArt: StateFlow<ByteArray?> by lazy {
        TvRemoteNowPlayingCard.artwork(this).stateIn(scope, SharingStarted.WhileSubscribed(ART_KEEP_MILLIS), null)
    }

    init {
        scope.launch { for (command in commands) command() }
        scope.launch { pollLoop() }
        scope.launch { tickLoop() }
        scope.launch {
            for (level in volumeRequests) report("volume", console.control("volume", "v" to level.toString()))
        }
        TvRemoteNowPlaying.opened(this)
        // 播放页的 ViewModel 清掉时作用域跟着取消, 不一定调 [close]
        scope.coroutineContext.job.invokeOnCompletion { TvRemoteNowPlaying.closed(this@TvRemotePlayer) }
    }

    /**
     * 切到这台电视时手机 (或原来那台电视) 播到哪、在不在播 (见 [TvRemoteHandoff]): 电视播起那一集后跳过去 (TvRemoteExtension), 跳完或换了集就是 null.
     * 还没跳就又切走时原样传给下一个. 跳之前在手机上按了播放 / 暂停的照新的来.
     */
    @Volatile
    internal var startAt: TvRemoteHandoff.Progress? = null

    /** 电视最近一次确实在播的播放页那一集: 手机换了集、电视还没换过去时是上一集 (这时切走, 电视还在放它, 见 [TvRemoteStop]) */
    @Volatile
    internal var lastOnPage: Pair<Int, Int>? = null
        private set

    /** 播放页要换集了: 接下来那一下暂停只改本地. */
    fun beginSwitch() {
        switchingUntil = TimeSource.Monotonic.markNow() + SWITCH_HOLD
    }

    /** 播放页换到了 [subjectId] 的 [episodeId] (新一集开始). */
    fun endSwitch(subjectId: Int, episodeId: Int) {
        switchingUntil = null
        // 换了一集: 上一集的进度与没跟上的跳转作废, 电视播起这一集读到它的进度前一直是 0 (交接时不会把上一集的位置记到这一集上)
        if (_page.value != subjectId to episodeId) resetPosition()
        _page.value = subjectId to episodeId
        _pageLabel.value = _pageLabel.value?.takeIf { it.subjectId == subjectId && it.episodeId == episodeId }
        scope.launch { _snapshot.value?.let { apply(it) } }
    }

    /** [snapshot] 那一刻电视在播的就是播放页这一集 */
    fun showsPage(snapshot: TvPlayerSnapshot): Boolean = snapshot.matchesPage()

    // region 让电视播

    /** 手机最近一次让电视播的那一集 (见 [askToPlay]): 第 [subjectId] 部第 [episodeId] 集, 发出时电视在播的那一集 [before] (没在播是 null) 与时刻 [sentAt]. */
    class PlayRequest internal constructor(
        val subjectId: Int,
        val episodeId: Int,
        internal val before: Pair<Int?, Int?>?,
        internal val sentAt: TimeMark,
    )

    private val _playRequest = MutableStateFlow<PlayRequest?>(null)

    /**
     * 让电视播第 [subjectId] 部的 [episodeId] (同 [TvRemoteConsole.play]), 记下这一次: 视频框与动作面板照它分「电视还在换过来」
     * ([awaitingSwitch]) 与「电视在播别的」. 电视不肯播就不用等它换过来, 记的这一次随即清掉.
     * 播放器关掉以后 (切走了, 旧页的扩展还没销毁) 不再叫, 抛取消.
     */
    suspend fun askToPlay(subjectId: Int, episodeId: Int): TvRemoteResult {
        scope.coroutineContext.job.ensureActive()
        val request = PlayRequest(subjectId, episodeId, _snapshot.value?.shown(), TimeSource.Monotonic.markNow())
        _playRequest.value = request
        val result = console.play(subjectId, episodeId, sourceOf(subjectId))
        if (result is TvRemoteResult.Rejected) _playRequest.compareAndSet(request, null)
        return result
    }

    /**
     * 刚让电视播第 [subjectId] 部的 [episodeId]、电视还在换过来: 请求发出不到 [PLAY_REQUEST_WAIT], 而且电视 ([snapshot]) 还停在请求之前那一集上
     * (换集前它自己先报的变化不算换走), 或报「没在播」(换播放页的那一下). 电视换到了别的 (被控制台等别处换走了) 就不算.
     * 手机没让电视播过 (比如从小窗回到播放页) 也不算: 照电视此刻的样子写.
     */
    fun awaitingSwitch(subjectId: Int, episodeId: Int, snapshot: TvPlayerSnapshot? = _snapshot.value): Boolean {
        val request = _playRequest.value ?: return false
        if (request.subjectId != subjectId || request.episodeId != episodeId) return false
        if (request.sentAt.elapsedNow() >= PLAY_REQUEST_WAIT) return false
        return snapshot == null || !snapshot.available || snapshot.shown() == request.before
    }

    private fun TvPlayerSnapshot.shown(): Pair<Int?, Int?>? = if (available) this.subjectId to this.episodeId else null

    /** 播放页这一集 ([endSwitch]) 是不是 [awaitingSwitch]: 随电视的状态变, 请求过了 [PLAY_REQUEST_WAIT] 自己变回 false. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun awaitingSwitchFlow(): Flow<Boolean> = combine(_playRequest, _snapshot) { request, snapshot -> request to snapshot }
        .transformLatest { (request, snapshot) ->
            val page = expected
            val waiting = page != null && awaitingSwitch(page.first, page.second, snapshot)
            emit(waiting)
            if (waiting && request != null) {
                delay(PLAY_REQUEST_WAIT - request.sentAt.elapsedNow())
                emit(false)
            }
        }
        .distinctUntilChanged()

    // endregion

    /**
     * 读到了电视、电视此刻不在播放页这一集上 (在播别的 / 没在播放页; 这一集留在后台会话里不算, 见 [bringBackIfLeft]):
     * 播放器操作不能照原样发给电视, 不然作用到电视上别的东西 (见 [setPlayWhenReady]).
     */
    private fun offPage(): Boolean {
        if (expected == null) return false
        val s = _snapshot.value ?: return false
        return !s.matchesPage()
    }

    private fun TvPlayerSnapshot.matchesPage(): Boolean {
        val (subjectId, episodeId) = expected ?: return available
        return available && this.subjectId == subjectId && (this.episodeId == null || this.episodeId == episodeId)
    }

    /**
     * 切回手机时电视算不算在播: 电视在换集、找源、装载的那一阵读到的是停着 (装好自己就播), 换到了别的集时 [state] 也当作没在播, 这两种照电视真正在做的算;
     * 在这一集上刚按了暂停的不算.
     */
    internal val playingOnTv: Boolean
        get() {
            if (state.value.playWhenReady) return true
            val tv = snapshot.value?.takeIf { it.available } ?: return false
            if (pendingPlayWhenReady?.value == false) return false
            return tv.status == "idle" || tv.status == "opening" || (tv.playWhenReady && !tv.matchesPage())
        }

    // region polling

    private suspend fun pollLoop() {
        var failures = 0
        while (true) {
            val previous = _snapshot.value
            // 长轮询里电视拿它跟自己的进度比 (对不上 = 电视上拖了进度, 马上回); 电视在播别的时不给, 不然每次都对不上
            val position = if (previous?.matchesPage() == true) predictedPosition() else null
            val next = console.player(previous, position)
            if (next == null) {
                failures++
                if (failures >= UNREACHABLE_AFTER && _reachable.value != false) {
                    _reachable.value = false
                    holdPosition()
                }
            } else {
                failures = 0
                _reachable.value = true
                _snapshot.value = next
                if (next.matchesPage()) lastOnPage = expected
                apply(next)
            }
            delay(
                when {
                    next == null -> RETRY_INTERVAL
                    // 电视太旧时没有长轮询可等, 只看它连不连得上
                    console.outdated.value -> OUTDATED_POLL_INTERVAL
                    // 电视自己等到有变化才回, 这边不用再等
                    else -> LONG_POLL_GAP
                },
            )
        }
    }

    private fun apply(s: TvPlayerSnapshot) {
        val now = TimeSource.Monotonic.markNow()
        // 音量是电视整机的, 不看在播哪一集
        val level = s.volume?.takeIf { it in 0f..1f }
        if (level == null) {
            pendingVolume = null
            _tvVolume.value = null
        } else {
            val shown = pendingVolume.resolve(level) { abs(it - level) < VOLUME_TOLERANCE }
                .also { if (abs(it - level) < VOLUME_TOLERANCE) pendingVolume = null }
            _tvVolume.value = TvVolume(shown, s.muted, s.volumeStep?.takeIf { it > 0f } ?: DEFAULT_VOLUME_STEP)
        }
        val on = s.matchesPage()
        if (on) shownOnTv.value = true
        if (!on) {
            // 电视不在播这一集 (还在换过来 / 在播别的 / 不在播放页)
            _state.value = PlayerState(MediaStatus.Idle, playWhenReady = false, isBuffering = false)
            _mediaProperties.value = null
            anchorRate = 0f
            return
        }
        val playWhenReady = pendingPlayWhenReady.resolve(s.playWhenReady) { it == s.playWhenReady }
            .also { if (it == s.playWhenReady) pendingPlayWhenReady = null }
        val status: MediaStatus = when (s.status) {
            "opening" -> MediaStatus.Opening
            "ended" -> MediaStatus.Ended
            "idle" -> MediaStatus.Idle
            "error" -> MediaStatus.Error(PlaybackException(PlaybackErrorCode.INTERNAL, "Playback failed on TV", null))
            else -> MediaStatus.Ready
        }
        _state.value = PlayerState(status, playWhenReady = playWhenReady, isBuffering = s.buffering)

        _mediaProperties.value = if (s.durationMillis > 0) MediaProperties(title = s.title, durationMillis = s.durationMillis) else null

        val rate = if (s.playing) (s.speed ?: 1f) else 0f
        val seek = pendingSeek
        if (seek != null && seek.until.hasNotPassedNow() && abs(s.positionMillis - seek.value) > SEEK_TOLERANCE_MILLIS) {
            // 电视还没跳过去: 照跳转的目标往前推
            anchorRate = if (_state.value.isPlaying) rate else 0f
        } else {
            pendingSeek = null
            val predicted = predictedPosition()
            // 差得不多就不拉回去 (读数本身晚了半个来回), 免得进度条一顿一顿的
            if (!(rate > 0f && anchorRate > 0f && abs(predicted - s.positionMillis) < DRIFT_TOLERANCE_MILLIS)) {
                anchorPosition = s.positionMillis
                anchorMark = now
            } else {
                anchorPosition = predicted
                anchorMark = now
            }
            anchorRate = rate
        }
        _position.value = predictedPosition()
        heardPosition = _position.value

        speed.update(s.speed)
    }

    /**
     * 电视失联 (断电、断网): 进度停在最后一次读到电视在播这一集时的位置, 不再按倍速往前推 —— 不然会一直推到片尾,
     * 这时退出或换设备, 交接 (见 TvRemoteHandoff) 会把推出来的位置当成看到的地方存下. 电视回来后下一次读数照常接上.
     */
    private fun holdPosition() {
        anchorPosition = heardPosition
        anchorMark = TimeSource.Monotonic.markNow()
        anchorRate = 0f
        _position.value = heardPosition
    }

    private fun resetPosition() {
        shownOnTv.value = false
        pendingSeek = null
        heardPosition = 0L
        anchorPosition = 0L
        anchorMark = TimeSource.Monotonic.markNow()
        anchorRate = 0f
        _position.value = 0L
    }

    /** 两次读数之间按倍速往前推进度. */
    private suspend fun tickLoop() {
        while (true) {
            delay(TICK_INTERVAL)
            if (anchorRate > 0f) _position.value = predictedPosition()
        }
    }

    private fun predictedPosition(): Long {
        val elapsed = anchorMark.elapsedNow().inWholeMilliseconds
        val position = anchorPosition + (elapsed * anchorRate).toLong()
        val duration = _mediaProperties.value?.durationMillis?.takeIf { it > 0 }
        return if (duration != null) position.coerceIn(0L, duration) else position.coerceAtLeast(0L)
    }

    private inline fun <T> Pending<T>?.resolve(actual: T, matches: (T) -> Boolean): T {
        if (this == null) return actual
        if (matches(value) || !until.hasNotPassedNow()) return actual
        return value
    }

    // endregion

    // region commands

    private fun send(description: String, block: suspend () -> TvRemoteResult) {
        commands.trySend { report(description, block()) }
    }

    /** 电视没做成: 刚才按的不再采信, 回到电视的读数; 电视给了原因就提示一下 */
    private fun report(description: String, result: TvRemoteResult) {
        when (result) {
            is TvRemoteResult.Ok -> logger.info { "TV did $description" }
            is TvRemoteResult.Rejected -> {
                logger.info { "TV rejected $description: ${result.message}" }
                clearPending()
                if (result.message.isNotBlank()) _rejections.tryEmit(result.message)
            }

            TvRemoteResult.Unreachable -> {
                logger.info { "TV unreachable for $description" }
                clearPending()
            }
        }
    }

    private fun clearPending() {
        pendingPlayWhenReady = null
        pendingSeek = null
        pendingSpeed = null
        pendingVolume = null
        _snapshot.value?.let { apply(it) }
    }

    /** 调电视的音量 (0~1; 电视按自己的档位取整). 界面上马上按新值画, 发给电视的只留最新的一个 (见 [volumeRequests]). */
    fun setTvVolume(level: Float) {
        if (!level.isFinite()) return
        val v = level.coerceIn(0f, 1f)
        // 手势可以先尝试发一次。只有电视确实报过可调音量时，预览值才能接管手机的系统音量键。
        _tvVolume.value?.let { current ->
            pendingVolume = Pending(v, pendingUntil())
            _tvVolume.value = TvVolume(v, current.muted && v == 0f, current.step)
        }
        volumeRequests.trySend(v)
    }

    /** 电视的音量加减 [steps] 档 (系统音量键) */
    fun adjustTvVolume(steps: Int) {
        val current = _tvVolume.value ?: return
        setTvVolume(current.level + steps * current.step)
    }

    /** 电视静音 / 取消静音 */
    fun toggleTvMute() {
        _tvVolume.value?.let { _tvVolume.value = TvVolume(it.level, !it.muted, it.step) }
        send("mute") { console.control("mute") }
    }

    private fun pendingUntil(duration: Duration = PENDING_TIMEOUT) = TimeSource.Monotonic.markNow() + duration

    /**
     * 播放 / 暂停, 各处入口 (播放页、小窗、系统媒体控件) 都走这里. 电视不在这一集上 ([offPage]) 时: 按播放 = 让电视播这一集
     * (同视频框「在电视上播放此集」, 电视播起来以后照常跟上); 按暂停不发 (会停掉电视上别的).
     */
    private fun setPlayWhenReady(playWhenReady: Boolean) {
        val page = expected
        startAt = startAt?.copy(playing = playWhenReady)
        if (page != null && offPage()) {
            if (playWhenReady) {
                send("play this episode") { askToPlay(page.first, page.second) }
            } else {
                logger.info { "pause: the TV is not on this episode, not sent" }
            }
            return
        }
        pendingPlayWhenReady = Pending(playWhenReady, pendingUntil())
        _state.value = _state.value.copy(playWhenReady = playWhenReady)
        anchorPosition = predictedPosition()
        anchorMark = TimeSource.Monotonic.markNow()
        if (!playWhenReady) anchorRate = 0f
        // 电视上这一集是退出播放页后留着的后台会话: 先让电视把播放页打开, 等它到了前台再发播放
        // (播放页换回来之前按的播放, 电视当成后台起播马上又按回暂停). 命令按顺序发, 下面那一下播放排在等完之后
        if (playWhenReady) bringBackIfLeft()
        send(if (playWhenReady) "play" else "pause") { console.control(if (playWhenReady) "play" else "pause") }
    }

    /**
     * 电视上播放页这一集是退出播放页后留着的后台会话 ([TvPlayerSnapshot.background]) 时, 让电视把播放页打开
     * (手机上打开 / 回到播放页、在手机上按播放时). 等电视报到前台 (最多 [BRING_BACK_WAIT]) 才算发完, 排在后面的操作等它.
     */
    fun bringBackIfLeft() {
        val page = expected ?: return
        if (_snapshot.value?.let { it.background && it.matchesPage() } != true) return
        send("bring the player back") {
            askToPlay(page.first, page.second).also {
                withTimeoutOrNull(BRING_BACK_WAIT) { _snapshot.first { s -> s != null && !s.background && s.matchesPage() } }
            }
        }
    }

    /**
     * 要播第 [subjectId] 部的 [episodeId] (常驻条上按播放起的会话, 见 RetainedPlaybackSessionHolder.startInBackground): 等电视上的播放页到了这一集
     * (前台, 最多 [PLAY_REQUEST_WAIT]), 那时停着就叫它播。电视本来不在这一集上时 TvRemoteExtension 让它播这一集, 它自己播起来;
     * 电视本来就停在这一集上时那边什么也不发, 由这里补这一下。等不到就不发 (电视在播别的, 发了会作用到别的上)。
     */
    suspend fun playOnceShown(subjectId: Int, episodeId: Int) {
        val requestedAt = currentTimeMillis()
        val shown = withTimeoutOrNull(PLAY_REQUEST_WAIT) {
            _snapshot.filterNotNull().first {
                it.available && !it.background && it.subjectId == subjectId && (it.episodeId == null || it.episodeId == episodeId)
            }
        }
        when {
            shown == null -> logger.info { "play requested: the TV did not show episode $episodeId within $PLAY_REQUEST_WAIT, not sent" }
            // 应用被系统挂起过 (iPhone 锁屏): 早就不是用户刚按的了
            currentTimeMillis() - requestedAt > PLAY_REQUEST_WAIT.inWholeMilliseconds * 2 -> logger.info { "play requested too long ago, not sent" }
            shown.playWhenReady -> logger.info { "play requested: the TV is already playing episode $episodeId" }
            else -> {
                logger.info { "play requested: the TV is paused on episode $episodeId, sending play" }
                play()
            }
        }
    }

    override fun play() = setPlayWhenReady(true)

    override fun pause() {
        if (switchingUntil?.hasNotPassedNow() == true) {
            logger.info { "pause: local only, the page is switching episodes" }
            return
        }
        setPlayWhenReady(false)
    }

    override fun resume() = play()

    override fun seekTo(positionMillis: Long) {
        // 电视不在这一集上: 跳的会是电视上别的东西, 不发 (这时进度条也不画)
        if (offPage()) {
            logger.info { "seek: the TV is not on this episode, not sent" }
            return
        }
        val duration = _mediaProperties.value?.durationMillis?.takeIf { it > 0 }
        val target = positionMillis.coerceAtLeast(0L).let { if (duration != null) it.coerceAtMost(duration) else it }
        pendingSeek = Pending(target, pendingUntil(SEEK_PENDING_TIMEOUT))
        anchorPosition = target
        anchorMark = TimeSource.Monotonic.markNow()
        _position.value = target
        _events.tryEmit(PlaybackEvent.SeekCompleted(target))
        send("seek") { console.control("seek", "ms" to target.toString()) }
    }

    override fun skip(deltaMillis: Long) = seekTo(predictedPosition() + deltaMillis)

    /**
     * 上一集 ([step] = -1) / 下一集 (1), 系统媒体控件的上一首 / 下一首 (耳机、锁屏) 用, 同网页控制台: 照电视的选集列表 (状态里的 `episodes`)
     * 让电视换集 (`api/player/episode`), 播放页跟着电视换过去 (见 TvRemoteExtension). 已经是第一集 / 最后一集时什么也不做;
     * 电视不在这一集上 ([offPage]) 时不发 (换的会是电视上别的东西).
     */
    fun stepEpisode(step: Int) {
        if (offPage()) {
            logger.info { "episode step: the TV is not on this episode, not sent" }
            return
        }
        val target = (_snapshot.value?.content?.get("episodes") as? JsonArray)?.let { episodeAfter(it, step) } ?: return
        send("episode $target") { console.post(TvRemoteConsole.PATH_EPISODE, "id" to target.toString()) }
    }

    /** 换集 / 退出播放页时播放页会停掉播放器: 只清本地的样子, 电视照播. */
    override fun stopPlayback() {
        logger.info { "stopPlayback: local only, the TV keeps playing" }
    }

    override suspend fun setMediaData(data: MediaData, playWhenReady: Boolean, startPositionMillis: Long) {
        logger.info { "setMediaData ignored: the TV picks its own source" }
        data.close()
    }

    override fun close() {
        TvRemoteNowPlaying.closed(this)
        commands.close()
        scope.cancel()
    }

    // endregion

    private inner class RemoteSpeed : PlaybackSpeed {
        private val flow = MutableStateFlow(1f)
        override val valueFlow: Flow<Float> get() = flow
        override val value: Float get() = flow.value

        fun update(tv: Float?) {
            if (tv == null) return
            flow.value = pendingSpeed.resolve(tv) { abs(it - tv) < 0.01f }.also { if (abs(it - tv) < 0.01f) pendingSpeed = null }
        }

        override fun set(speed: Float) {
            if (abs(speed - flow.value) < 0.001f && pendingSpeed == null) return
            // 电视不在这一集上: 改的会是电视上别的东西的倍速, 不发
            if (offPage()) {
                logger.info { "speed: the TV is not on this episode, not sent" }
                return
            }
            pendingSpeed = Pending(speed, pendingUntil())
            flow.value = speed
            send("speed") { console.control("speed", "v" to speed.toString()) }
        }
    }

    internal companion object {
        /**
         * 选集列表 [episodes] (电视状态里的 `episodes`: `{id, current}`) 里当前那一集往后第 [step] 集的 id; 没有当前集、越过了头尾时 null.
         */
        fun episodeAfter(episodes: JsonArray, step: Int): Int? {
            val entries = episodes.mapNotNull { it as? JsonObject }
            val at = entries.indexOfFirst { (it["current"] as? JsonPrimitive)?.booleanOrNull == true }
            if (at < 0) return null
            return (entries.getOrNull(at + step)?.get("id") as? JsonPrimitive)?.intOrNull
        }

        /** 系统控件与小窗都不看封面了以后, 取到的图再留这么久 (从小窗回到播放页、锁屏亮灭时不重取) */
        const val ART_KEEP_MILLIS = 30_000L

        /** 读不到时隔这么久再读 */
        val RETRY_INTERVAL = 1.seconds

        /** 电视上的 Izuko 太旧时多久读一次 */
        val OUTDATED_POLL_INTERVAL = 2.seconds

        val TICK_INTERVAL = 200.milliseconds

        /** 连着这么多次读不到算连不上 */
        const val UNREACHABLE_AFTER = 3

        /** 长轮询回来以后隔这么一下再发下一个 (电视那边自己会等) */
        val LONG_POLL_GAP = 100.milliseconds

        const val VOLUME_TOLERANCE = 0.04f

        /** 电视没报一档多大时按 15 档 (Shield 的系统音量) */
        const val DEFAULT_VOLUME_STEP = 1f / 15

        /** 播放页换集最多这么久; 过了还没换完 (换集出错) 就照常把暂停发给电视 */
        val SWITCH_HOLD = 10.seconds

        /** 让电视把播放页打开后, 最多等这么久它到前台再发播放 */
        val BRING_BACK_WAIT = 5.seconds

        /** 让电视播一集后最多等这么久它换过来 (见 [awaitingSwitch]); 过了还没换过来就照电视此刻的样子写 */
        val PLAY_REQUEST_WAIT = 20.seconds

        /** 电视上的播放器没了这么久才算关掉了 (见 [tvPlayerGone]): 电视换番时先退出一个播放页再开下一个, 中间那一下不算 */
        val GONE_AFTER = 5.seconds

        /** 发出去的操作等电视跟上最多这么久, 过了就照电视的读数 */
        val PENDING_TIMEOUT = 3.seconds

        /** 跳转要等电视缓冲到那里, 给得长一点 */
        val SEEK_PENDING_TIMEOUT = 5.seconds

        const val SEEK_TOLERANCE_MILLIS = 3_000L
        const val DRIFT_TOLERANCE_MILLIS = 700L

        fun PlayerState.toPlaybackState(): PlaybackState = when (val status = mediaStatus) {
            MediaStatus.Idle -> PlaybackState.CREATED
            MediaStatus.Opening -> if (playWhenReady) PlaybackState.PAUSED_BUFFERING else PlaybackState.READY
            MediaStatus.Ready -> when {
                isBuffering -> PlaybackState.PAUSED_BUFFERING
                playWhenReady -> PlaybackState.PLAYING
                else -> PlaybackState.PAUSED
            }

            MediaStatus.Ended -> PlaybackState.FINISHED
            is MediaStatus.Error -> PlaybackState.ERROR
            else -> if (status == MediaStatus.Released) PlaybackState.DESTROYED else PlaybackState.CREATED
        }
    }
}
