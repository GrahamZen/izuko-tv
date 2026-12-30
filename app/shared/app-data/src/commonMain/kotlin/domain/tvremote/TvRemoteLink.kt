/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import me.him188.ani.app.data.persistent.JsonFileCache
import me.him188.ani.app.data.repository.user.SettingsBackupFromDevice
import me.him188.ani.app.platform.LocalNetworkCheckCallback
import me.him188.ani.app.platform.PlatformLocalNetworkAccess
import me.him188.ani.app.platform.platformLanServiceBrowser
import me.him188.ani.app.platform.platformLocalNetworkAccess
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.ktor.createDefaultHttpClient
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * 手机遥控电视 (见 docs/contributing/code/tv-remote.md): 扫电视上 Web 控制台的码连上那台电视, 打开「播放到电视」后,
 * 手机上点播放就让电视播、播放页的播放器接到电视上 ([TvRemotePlayer]).
 */
@Serializable
data class TvRemoteTarget(
    /** 电视控制台的地址 `http://IP:端口/token/` */
    val root: String,
    /** 「播放到电视」开着: 播放页接电视; 关着时照常在手机上播, 电视只是记着 */
    val enabled: Boolean = true,
)

/**
 * 绑定过的一台电视 (手机「电视」页的列表, 最近连上的在前): 控制台地址、电视报的名字
 * 与它的设备编号 [tvId] (电视换了 IP 时按它找回来, 见 [TvRemoteRediscovery]; 连上时问来的, 还没问到时空)。
 * [syncOnly] = 只跟它同步 (见 [TvRemoteSync.followOthers]), 不会成为连着的那台 ([TvRemoteLink.target]): iPhone 与 iPad, 以及自己来配对这台的手机与平板 (见 [TvPeers])。
 */
@Serializable
data class KnownTv(
    val root: String,
    val name: String = "",
    val tvId: String = "",
    val syncOnly: Boolean = false,
) {
    /** `IP:端口` */
    val host: String get() = SettingsBackupFromDevice.hostOf(root)
}

/**
 * 绑定过的电视 [list] 里 [root] 那一条问来了设备编号 [id]: 记上; 别的地址上编号一样的是同一台电视换了 IP 前的旧地址
 * (换 IP 后在找回之前手动扫了新地址, 两条都在), 并掉, 留下刚连上的这一条 —— 不然列表里同一台电视列两遍, 之后旧地址被找回改成新地址时还会一模一样,
 * 删一条两条一起没.
 */
internal fun knownWithLearnedId(list: List<KnownTv>, root: String, id: String): List<KnownTv> {
    // 问的时候这一条已经删了: 不动
    if (list.none { it.root == root }) return list
    return list.mapNotNull {
        when {
            it.root == root -> it.copy(tvId = id)
            it.tvId == id -> null
            else -> it
        }
    }
}

/**
 * 连着哪台电视、「播放到电视」开没开 ([TvRemoteTarget], 存在 [file]), 以及绑定过的电视 ([known], 存在 [knownFile]); 重启后照旧.
 * 同一台电视 (同一个 `IP:端口`) 只记一条: 控制台地址重置过 (token 变了) 时换成新的.
 * 连局域网的客户端各处共用一个 (不带应用的代理设置, 同扫码取设置备份).
 */
class TvRemoteLink(
    file: SystemPath,
    knownFile: SystemPath,
    /** 这台手机自己的几项 ([TvRemotePrefs]) */
    prefsFile: SystemPath,
    private val scope: CoroutineScope,
    /** 别的设备怎么连这台 (见 [TvPeers]) */
    private val self: () -> TvRemoteSelf? = { platformTvRemoteSelf() },
    newClient: () -> HttpClient = { createDefaultHttpClient(bare = true) },
) {
    private val cache = JsonFileCache(file, TvRemoteTarget.serializer().nullable)
    private val knownCache = JsonFileCache(knownFile, ListSerializer(KnownTv.serializer()).nullable)
    private val prefsCache = JsonFileCache(prefsFile, TvRemotePrefs.serializer().nullable)
    private val lock = Mutex()
    private val _target = MutableStateFlow<TvRemoteTarget?>(null)
    private val _known = MutableStateFlow<List<KnownTv>>(emptyList())

    /** 连着的电视; null = 没连过或断开了 */
    val target: StateFlow<TvRemoteTarget?> = _target.asStateFlow()

    private val _loaded = MutableStateFlow(false)

    /** 启动时存着的读完了 ([target] 从这时起作数) */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /** 绑定过的电视, 最近用过的在前 (含 [target] 那一台) */
    val known: StateFlow<List<KnownTv>> = _known.asStateFlow()

    private val _sharers = MutableStateFlow<List<KnownTv>>(emptyList())

    /**
     * 连过这台、把下好的视频给这台播的手机与平板 (见 [downloadSources]). 与 [known] 是两份: 它们自己找来的,
     * 只当数据源, 不在界面上列, 也不跟它们同步 (手机与平板上这些设备同时也在 [known] 里, 那一份照旧)
     */
    internal val sharers: StateFlow<List<KnownTv>> = _sharers.asStateFlow()

    private val _launchQrMode = MutableStateFlow(TvLaunchQrMode.Ask)

    /** 电视上启动时的二维码弹窗还开着时这台手机怎么办 (见 [TvLaunchQrMode]) */
    val launchQrMode: StateFlow<TvLaunchQrMode> = _launchQrMode.asStateFlow()

    private val appStateRefresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val _polledAppStates = MutableSharedFlow<TvAppState>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /**
     * [appState] 每读到一次就出一次 (只在有界面看着、[appState] 在读时才有; 收它不会让 [appState] 读起来):
     * 同步那边比 [TvAppState.historyAt] 看电视有没有新的播放记录 (见 [TvRemoteSync])。
     */
    val polledAppStates: SharedFlow<TvAppState> = _polledAppStates.asSharedFlow()

    /**
     * 连着的那台电视上 Izuko 此刻的样子 ([TvAppState], 不管「播放到电视」开没开): 有界面在看时每 [APP_STATE_INTERVAL] 读一次
     * (同网页控制台轮询 `api/notice`), [refreshAppState] 当场再读; 没连电视、读不到时 null.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val appState: StateFlow<TvAppState?> = target.map { it?.root }.distinctUntilChanged().flatMapLatest { root ->
        if (root == null) {
            flowOf<TvAppState?>(null)
        } else {
            flow<TvAppState?> {
                val console = console(root)
                while (true) {
                    val state = console.appState(me)
                    // 同步时没来得及互相记住 (这台给别的设备连的服务还没起来)、它那边刚删掉这台的, 在这里跟上
                    state?.let { settlePeer(root, it.peer) }
                    state?.let { _polledAppStates.tryEmit(it) }
                    emit(state)
                    withTimeoutOrNull(APP_STATE_INTERVAL) { appStateRefresh.first() }
                }
            }
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(APP_STATE_KEEP_MILLIS), null)

    /** 刚做了会改 [appState] 的事 (切到前台、开了「从手机打开 Izuko」、关了二维码): 当场再读一次 */
    fun refreshAppState() {
        appStateRefresh.tryEmit(Unit)
    }

    private val _frontFollowed = MutableSharedFlow<TvFrontFollowed>(extraBufferCapacity = 4)

    /** 打开「播放到电视」时顺手开了那台电视上的「从手机打开 Izuko」(见 [followFront]): 界面据此提示一句 */
    val frontFollowed: SharedFlow<TvFrontFollowed> = _frontFollowed.asSharedFlow()

    /**
     * 「播放到电视」打开了 (连上一台、换到一台、开了开关): 那台电视上「从手机打开 Izuko」没开就替它开 ——
     * 开着「播放到电视」就是要电视播, 那一项关着时 Izuko 不在前台, 电视会拒绝手机的播放. 授权仍要在电视上做 (电视给的那句带回去).
     * 只在这几下做, 之后在电视设置或网页控制台里关掉的不再替它开. 读不到电视就不做 (要播时「打开 Izuko」那一行照样能开).
     */
    private fun followFront(root: String) {
        scope.launch {
            val console = console(root)
            val state = console.appState() ?: return@launch
            if (state.frontOn) return@launch
            val result = console.setBringToFront(true) as? TvRemoteResult.Ok ?: return@launch
            refreshAppState()
            _frontFollowed.emit(
                TvFrontFollowed(
                    granted = (result.body["granted"] as? JsonPrimitive)?.booleanOrNull == true,
                    message = (result.body["message"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                ),
            )
        }
    }

    suspend fun setLaunchQrMode(mode: TvLaunchQrMode) = lock.withLock {
        _launchQrMode.value = mode
        writePrefs(prefs.copy(launchQr = mode))
    }

    private var prefs = TvRemotePrefs()

    /** 拿着 [lock] 时调 */
    private suspend fun writePrefs(new: TvRemotePrefs) {
        if (new == prefs) return
        prefs = new
        _sharers.value = new.sharers
        prefsCache.write(new)
    }

    private val client: HttpClient by lazy(newClient)

    init {
        scope.launch {
            lock.withLock {
                val target = cache.read()
                _target.value = target
                // 只记过当前这台的 (还没有列表时) 也把它放进列表
                _known.value = knownCache.read().orEmpty()
                    .let { list -> if (target != null && list.none { it.root == target.root }) list + KnownTv(target.root) else list }
                prefsCache.read()?.let {
                    prefs = it
                    _launchQrMode.value = it.launchQr
                    _sharers.value = it.sharers
                }
                _loaded.value = true
            }
            // 先看一眼它们在不在: 不在的, 打开播放页时不等它
            for (device in _sharers.value) launch { console(device.root).isAround(within = 0.seconds, timeout = SHARER_CHECK_TIMEOUT) }
            // 这个功能之前绑的电视还没有设备编号: 连得上时补上 (之后换了 IP 才找得回来)
            _target.value?.root?.let { root -> if (_known.value.any { it.root == root && it.tvId.isEmpty() }) learnId(root) }
        }
    }

    /** [root] 那台电视写给用户看的名字: 它报的名字, 不知道时是 `IP:端口` */
    fun nameOf(root: String): String = (_known.value.firstOrNull { it.root == root } ?: KnownTv(root)).let { it.name.ifBlank { it.host } }

    /** 打开播放页时接哪台电视: 连着且开着「播放到电视」时是它, 否则 null (在手机上播) */
    fun activeConsole(): TvRemoteConsole? = target.value?.takeIf { it.enabled }?.let { console(it.root) }

    /** 每台电视 (按地址) 一份控制台, 各处共用: 电视换了 IP 找回来时原地改地址 ([relocate]), 用着它的播放器、会话接着用。 */
    private val consoles = MutableStateFlow<Map<String, TvRemoteConsole>>(emptyMap())

    fun console(root: String): TvRemoteConsole {
        consoles.value[root]?.let { return it }
        val created = TvRemoteConsole(root, client)
        created.onUnreachable = {
            deviceAt(created.root)?.notePresence(away = true)
            onConsoleUnreachable(created)
        }
        // 电视回了话: 系统没拦着连局域网
        created.onAnswered = {
            _localNetworkDenied.value = false
            deviceAt(created.root)?.notePresence(away = false)
        }
        consoles.update { if (root in it) it else it + (root to created) }
        return consoles.value[root] ?: created
    }

    private val _localNetworkDenied = MutableStateFlow(false)

    /**
     * 系统拦着这台手机连局域网 (iPhone、安卓 17 起的「本地网络」权限被拒, 见 [PlatformLocalNetworkAccess]): 连不上电视时查出来 ([checkLocalNetwork]),
     * 任何一台电视回了话就清掉。界面上「无法连接」的几处这时改说去设置里打开。没有这项权限的系统 (安卓 16 及更早、电脑版) 一直 false。
     */
    val localNetworkDenied: StateFlow<Boolean> = _localNetworkDenied.asStateFlow()

    private val localNetworkCheck = Mutex()
    private var lastLocalNetworkCheck: TimeMark? = null

    /**
     * 查一次系统是不是因「本地网络」权限拦着连 [root] 那台电视, 结果记进 [localNetworkDenied] 并返回。权限是整个应用的,
     * 所以 [LOCAL_NETWORK_CHECK_COOLDOWN] 内再问 (连不上时各处的请求都会来问) 直接回上次的结果; 同时来问的等同一次。
     */
    suspend fun checkLocalNetwork(root: String): Boolean {
        val access = platformLocalNetworkAccess ?: return false
        return localNetworkCheck.withLock {
            if (lastLocalNetworkCheck?.let { it.elapsedNow() < LOCAL_NETWORK_CHECK_COOLDOWN } != true) {
                lastLocalNetworkCheck = TimeSource.Monotonic.markNow()
                val hostPort = SettingsBackupFromDevice.hostOf(root)
                val denied = access.isDenied(
                    host = hostPort.substringBeforeLast(':'),
                    port = hostPort.substringAfterLast(':').toIntOrNull() ?: return@withLock _localNetworkDenied.value,
                )
                if (denied != _localNetworkDenied.value) logger.info { "Local network access ${if (denied) "denied by the system" else "allowed"} (checked $hostPort)" }
                _localNetworkDenied.value = denied
            }
            _localNetworkDenied.value
        }
    }

    // 平台那边自己到点会交结果; 外面再套一层, 免得它没交时一直占着锁
    private suspend fun PlatformLocalNetworkAccess.isDenied(host: String, port: Int): Boolean =
        withTimeoutOrNull(LOCAL_NETWORK_CHECK_TIMEOUT + 2.seconds) { askDenied(host, port) } ?: false

    private suspend fun PlatformLocalNetworkAccess.askDenied(host: String, port: Int): Boolean =
        suspendCancellableCoroutine { continuation ->
            checkDenied(
                host, port, LOCAL_NETWORK_CHECK_TIMEOUT.inWholeMilliseconds,
                object : LocalNetworkCheckCallback {
                    override fun onResult(denied: Boolean) {
                        if (continuation.isActive) continuation.resume(denied)
                    }
                },
            )
        }

    /** [console] 连不上了: 先看是不是系统拦着连局域网 (那样找也找不到), 不是再当成电视可能换了 IP 去找 ([suspectMoved])。 */
    private fun onConsoleUnreachable(console: TvRemoteConsole) {
        scope.launch {
            if (checkLocalNetwork(console.root)) return@launch
            suspectMoved(console)
        }
    }

    /** 找回换了 IP 的电视: 同一时刻只找一次, 同一台两次之间至少隔 [REDISCOVERY_COOLDOWN]。 */
    private val rediscovery = Mutex()
    private val lastRediscovery = HashMap<String, TimeMark>()

    /**
     * [console] 连不上了: 它是记着的电视 (当前这台或绑定过的) 时, 在局域网里找它 ([TvRemoteRediscovery]), 找到新地址就原地改过去 ([relocate])。
     * 电视睡着、Izuko 退到后台这类连不上也会走到这里, 那时找不到, 什么也不改。
     */
    private fun suspectMoved(console: TvRemoteConsole) {
        val old = console.root
        val known = deviceAt(old) ?: return
        scope.launch {
            if (!rediscovery.tryLock()) return@launch
            try {
                if (lastRediscovery[old]?.let { it.elapsedNow() < REDISCOVERY_COOLDOWN } == true) return@launch
                lastRediscovery[old] = TimeSource.Monotonic.markNow()
                // 等的时候可能已经被别处改过地址了
                if (console.root != old) return@launch
                logger.info { "TV at ${SettingsBackupFromDevice.hostOf(old)} unreachable, looking for it on the LAN (id known: ${known.tvId.isNotEmpty()})" }
                val found = TvRemoteRediscovery.find(old, known.tvId.ifEmpty { null }, client, platformLanServiceBrowser, known.syncOnly)
                when {
                    found == null -> logger.info { "TV ${SettingsBackupFromDevice.hostOf(old)} not found on the LAN" }
                    found == old -> logger.info { "TV answers at ${SettingsBackupFromDevice.hostOf(old)} again" }
                    else -> relocate(old, found)
                }
            } finally {
                rediscovery.unlock()
            }
        }
    }

    /** 电视从 [old] 换到了 [new] (同一个端口、token, 新的 IP): 当前这台、绑定过的列表与共用的控制台一起改过去。 */
    private suspend fun relocate(old: String, new: String) = lock.withLock {
        logger.info { "TV moved from ${SettingsBackupFromDevice.hostOf(old)} to ${SettingsBackupFromDevice.hostOf(new)}, following it" }
        consoles.update { map ->
            val moved = map[old] ?: return@update map
            moved.moveTo(new)
            map - old + (new to moved)
        }
        val current = _target.value
        if (current?.root == old) {
            val moved = current.copy(root = new)
            _target.value = moved
            cache.write(moved)
        }
        // 新地址已经记着 (还没问到编号的那台换 IP 后手动扫过新地址): 改过去之后只留一条
        val list = _known.value.map { if (it.root == old) it.copy(root = new) else it }.distinctBy { it.root }
        _known.value = list
        knownCache.write(list)
        writePrefs(prefs.copy(sharers = prefs.sharers.map { if (it.root == old) it.copy(root = new) else it }))
        // 还没有它的设备编号 (这个功能之前绑的): 这下连得上了, 补上
        if (list.any { it.root == new && it.tvId.isEmpty() }) learnId(new)
    }

    /** 问 [root] 那台电视的设备编号 (不带 token 的身份查询), 记进绑定过的列表 (见 [knownWithLearnedId])。 */
    private fun learnId(root: String) {
        scope.launch {
            val id = TvRemoteRediscovery.whoami(SettingsBackupFromDevice.hostOf(root), client) ?: return@launch
            lock.withLock {
                writePrefs(prefs.copy(removed = prefs.removed - id))
                val list = knownWithLearnedId(_known.value, root, id)
                if (list == _known.value) return@launch
                _known.value = list
                knownCache.write(list)
            }
            logger.info { "TV at ${SettingsBackupFromDevice.hostOf(root)} has id ${id.take(6)}…" }
        }
    }

    /** 扫码 (或输入地址) 连上 [root] (电视报的名字 [name]), 记进绑定过的电视 (顺带问来它的设备编号), 并打开「播放到电视」 */
    suspend fun connect(root: String, name: String = "") {
        justPaired.update { it + root }
        update(
            target = { TvRemoteTarget(root, enabled = true) },
            known = { list -> remember(list, root, name) },
        )
        learnId(root)
    }

    /** 配对了一台只能同步的 iPhone 或 iPad ([KnownTv.syncOnly]): 记进绑定过的, 连着哪台电视、「播放到电视」都不变 */
    suspend fun addSyncOnly(root: String, name: String, tvId: String) {
        justPaired.update { it + root }
        update(
            target = { it },
            known = { list -> list.filterNot { it.root == root || it.tvId == tvId } + KnownTv(root, name, tvId, syncOnly = true) },
            prefs = { it.copy(removed = it.removed - tvId) },
        )
    }

    /** [root] 是不是只能同步的 */
    fun isSyncOnly(root: String): Boolean = _known.value.any { it.root == root && it.syncOnly }

    /** 换到绑定过的 [root] 那台 (「播放到电视」开关照旧); 还没有它的设备编号时顺带问来 */
    suspend fun switchTo(root: String) {
        update(
            target = { TvRemoteTarget(root, enabled = it?.enabled ?: true) },
            known = { list -> remember(list, root, name = "") },
        )
        if (_known.value.any { it.root == root && it.tvId.isEmpty() }) learnId(root)
    }

    suspend fun setEnabled(enabled: Boolean) = update(target = { it?.copy(enabled = enabled) })

    /** 切换「播放到电视」(投屏键): 照存着的那一份反过来, 连点时每一下都算 (界面上的状态可能还没跟上) */
    suspend fun toggleEnabled() = update(target = { it?.copy(enabled = !it.enabled) })

    /** 断开当前这台 (列表里还留着, 点一下就能连回去) */
    suspend fun disconnect() = update(target = { null })

    /** 用户删掉绑定过的 [root]; 正连着它时一并断开. 它也记着这台的 (见 [TvPeers]) 跟着删: 这会儿连得上就告诉它, 连不上的等它下次来 ([peerState]) */
    suspend fun forget(root: String) {
        val id = _known.value.firstOrNull { it.root == root }?.tvId.orEmpty()
        val console = console(root)
        drop(root, removedId = id)
        val me = self() ?: return
        scope.launch { console.tellPeer(TvPeerRequest(me.id, me.name, removed = true)) }
    }

    private suspend fun drop(root: String, removedId: String = "") = update(
        target = { it?.takeIf { t -> t.root != root } },
        known = { list -> list.filterNot { it.root == root } },
        prefs = { prefs ->
            prefs.copy(
                removed = if (removedId.isEmpty()) prefs.removed else prefs.removed + removedId,
                sharers = prefs.sharers.filterNot { it.root == root || it.tvId == removedId },
            )
        },
    )

    /** 别的设备怎么认这台、连这台; 没有给别的设备连的服务时为 null (见 [platformTvRemoteSelf]) */
    internal val me: TvRemoteSelf? get() = self()

    /** 用户刚连上、还没有跟它对过认不认得的 (见 [settlePeer]) */
    private val justPaired = MutableStateFlow<Set<String>>(emptySet())

    /**
     * 发个人数据之前先看 [root] 上还是不是那台 (见 [TvRemoteConsole.checkToken]), 顺带互相记住 ([settlePeer]). 是它为 true;
     * 不是它、它那边已经删掉了这台为 false; 连不上、这会儿说不准为 null.
     */
    suspend fun meet(root: String): Boolean? {
        val check = console(root).checkToken(me) ?: return null
        return check.valid && settlePeer(root, check.peer)
    }

    /**
     * [root] 那台说它认不认得这台 ([peer], null = 它用不着认得): 不认得就把这台的地址交给它; 它那边删掉了这台的, 这台也删掉它, 返回 false.
     * 用户刚在这台上重新连了它的不算删掉.
     */
    internal suspend fun settlePeer(root: String, peer: TvPeerState?): Boolean {
        val paired = root in justPaired.value
        when (peer) {
            null, TvPeerState.KNOWN -> {}
            TvPeerState.REMOVED if !paired -> {
                logger.info { "${SettingsBackupFromDevice.hostOf(root)} has removed this device, removing it here too" }
                drop(root)
                return false
            }

            TvPeerState.UNKNOWN, TvPeerState.REMOVED -> {
                val me = self() ?: return true
                val myRoot = me.root() ?: return true
                if (!console(root).tellPeer(TvPeerRequest(me.id, me.name, myRoot, paired, downloads = me.sharesDownloads))) return true
                logger.info { "${SettingsBackupFromDevice.hostOf(root)} now remembers this device" }
            }
        }
        justPaired.update { it - root }
        return true
    }

    private suspend fun TvRemoteConsole.tellPeer(request: TvPeerRequest): Boolean =
        postForStatus(TvPeers.PATH, TV_SYNC_FIELD to TvSyncJson.encodeToString(TvPeerRequest.serializer(), request))?.first == 200

    /**
     * 编号是 [id] 的那台来了: 它此刻在, 这台上记没记它.
     *
     * @param listed 这台列连过它的设备 ([known]): 手机与平板
     * @param downloads 它给下好的视频: 要记在 [sharers] 里
     */
    internal fun visitedBy(id: String, listed: Boolean, downloads: Boolean): TvPeerState {
        val known = _known.value.firstOrNull { it.tvId == id }
        val sharer = _sharers.value.firstOrNull { it.tvId == id }
        (known ?: sharer)?.let {
            console(it.root).noteMet()
            it.notePresence(away = false)
        }
        return when {
            known == null && sharer == null && id in prefs.removed -> TvPeerState.REMOVED
            listed && known == null || downloads && sharer == null -> TvPeerState.UNKNOWN
            else -> TvPeerState.KNOWN
        }
    }

    /**
     * 手机或平板 [peer] 连了这台, 连它用 [root]: 手机与平板上 ([listed]) 记进绑定过的, 只跟它同步 (要让它播放的在这台上另外连它);
     * 它给下好的视频时记进 [sharers]. 已经记着的只换成新的地址.
     * 在这台上删过它的不记 (返回 false), 除非它的用户刚重新连上 ([TvPeerRequest.paired]).
     */
    internal suspend fun rememberPeer(peer: TvPeerRequest, root: String, listed: Boolean): Boolean {
        val id = peer.id
        val old = lock.withLock {
            if (!peer.paired && id in prefs.removed) return false
            (_known.value + _sharers.value).filter { it.tvId == id && it.root != root }.map { it.root }.distinct()
        }
        for (oldRoot in old) relocate(oldRoot, root)
        update(
            target = { it },
            known = { list ->
                when {
                    !listed || list.any { it.tvId == id } -> list
                    // 这台也刚连上它, 只是还没问来它的编号 (见 learnId)
                    list.any { it.root == root } -> knownWithLearnedId(list, root, id)
                    else -> list + KnownTv(root, peer.name, id, syncOnly = true)
                }
            },
            prefs = { prefs ->
                val others = prefs.sharers.filterNot { it.tvId == id }
                prefs.copy(removed = prefs.removed - id, sharers = if (peer.downloads) others + KnownTv(root, peer.name, id, syncOnly = true) else others)
            },
        )
        return true
    }

    /** 编号是 [id] 的那台删掉了这台: 这台也删掉它, 正连着时一并断开 */
    internal suspend fun dropPeer(id: String) {
        (_known.value + _sharers.value).filter { it.tvId == id }.map { it.root }.distinct().forEach { drop(it) }
    }

    /** 从 [sharers] 里去掉编号是 [id] 的那台: 它不认手上的地址了 (重置过), 下次来时会交来新的 */
    internal suspend fun forgetSharer(id: String) = lock.withLock { writePrefs(prefs.copy(sharers = prefs.sharers.filterNot { it.tvId == id })) }

    /** 忘掉所有 [sharers] (见 [TvPeerResponder.onAddressReset]) */
    internal suspend fun forgetSharers() = lock.withLock { writePrefs(prefs.copy(sharers = emptyList())) }

    private fun deviceAt(root: String): KnownTv? = _known.value.firstOrNull { it.root == root } ?: _sharers.value.firstOrNull { it.root == root }

    /** 读到了电视报的名字 [name] (「电视」页检查连接时): 列表里 [root] 那一条的名字不一样就换上, 别的不动 */
    suspend fun updateName(root: String, name: String) {
        if (name.isBlank() || _known.value.none { it.root == root && it.name != name }) return
        update(
            target = { it },
            known = { list -> list.map { if (it.root == root) it.copy(name = name) else it } },
        )
    }

    /** 列表里记上 [root] (同一个 `IP:端口` 的旧地址换掉), 挪到最前; [name] 为空时沿用原来记的名字 */
    private fun remember(list: List<KnownTv>, root: String, name: String): List<KnownTv> {
        val host = SettingsBackupFromDevice.hostOf(root)
        val old = list.firstOrNull { it.root == root } ?: list.firstOrNull { it.host == host }
        // 设备编号沿用 (同一台换了 token 也是它); 连上后会再问一次 (见 learnId)
        val entry = KnownTv(root, name.ifBlank { old?.name.orEmpty() }, tvId = old?.tvId.orEmpty())
        return listOf(entry) + list.filterNot { it.root == root || it.host == host }
    }

    private suspend fun update(
        target: (TvRemoteTarget?) -> TvRemoteTarget?,
        known: ((List<KnownTv>) -> List<KnownTv>)? = null,
        prefs: ((TvRemotePrefs) -> TvRemotePrefs)? = null,
    ) = lock.withLock {
        val old = _target.value
        val newTarget = target(old)
        // 只记 IP:端口 (控制台地址里的 token 不进日志)
        if (newTarget != old) logger.info { "Play-on-TV target: ${old.describe()} -> ${newTarget.describe()}" }
        _target.value = newTarget
        cache.write(newTarget)
        if (known != null) {
            val newKnown = known(_known.value)
            _known.value = newKnown
            knownCache.write(newKnown)
        }
        if (prefs != null) writePrefs(prefs(this.prefs))
        if (newTarget != null && newTarget.enabled && (old == null || old.root != newTarget.root || !old.enabled)) followFront(newTarget.root)
    }

    private fun TvRemoteTarget?.describe(): String =
        if (this == null) "none" else "${SettingsBackupFromDevice.hostOf(root)} (${if (enabled) "on" else "off"})"

    private companion object {
        private val logger = logger<TvRemoteLink>()

        /** 两次找回换了 IP 的电视之间至少隔这么久 (电视睡着时各处的请求都连不上, 别每次都扫一遍网段) */
        private val REDISCOVERY_COOLDOWN = 30.seconds

        /** 启动时看 [sharers] 在不在, 一台最多等这么久 */
        private val SHARER_CHECK_TIMEOUT = 2.seconds

        /** 两次查「本地网络」权限之间至少隔这么久 (见 [checkLocalNetwork]) */
        private val LOCAL_NETWORK_CHECK_COOLDOWN = 10.seconds

        /** 查一次「本地网络」权限最多等这么久, 说不准算没拦 */
        private val LOCAL_NETWORK_CHECK_TIMEOUT = 3.seconds
    }
}

/**
 * 替电视开了「从手机打开 Izuko」(见 [TvRemoteLink.frontFollowed]): [granted] = 电视上已经授权 (能切过去了);
 * 没授权时 [message] 是电视说的下一步 (授权页已打开 / 回到电视上的 Izuko 完成授权).
 */
data class TvFrontFollowed(val granted: Boolean, val message: String)

/**
 * 这台手机自己的几项 (跟设备走, 不分用户)
 *
 * @property removed 用户在这台上删掉的设备 (编号): 它们下次来时说删了, 跟着删掉这台 (见 [TvPeers]); 重新连上就拿掉
 * @property sharers 见 [TvRemoteLink.sharers]
 */
@Serializable
private data class TvRemotePrefs(
    val launchQr: TvLaunchQrMode = TvLaunchQrMode.Ask,
    val removed: Set<String> = emptySet(),
    val sharers: List<KnownTv> = emptyList(),
)

/** 有界面在看时多久读一次电视上 Izuko 的样子 (见 [TvRemoteLink.appState]); 界面都关了以后再留这么久才停 */
private val APP_STATE_INTERVAL = 3.seconds
private const val APP_STATE_KEEP_MILLIS = 5_000L
