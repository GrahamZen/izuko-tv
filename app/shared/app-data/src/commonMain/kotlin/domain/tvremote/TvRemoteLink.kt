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
import kotlinx.coroutines.launch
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
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.ktor.createDefaultHttpClient
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.time.Duration.Companion.seconds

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

/** 绑定过的一台电视 (手机「电视」页的列表): 控制台地址、电视报的名字 (旧版电视不报, 空)、上次连上它的时刻. */
@Serializable
data class KnownTv(
    val root: String,
    val name: String = "",
    val lastUsedAtMillis: Long = 0,
) {
    /** `IP:端口` */
    val host: String get() = SettingsBackupFromDevice.hostOf(root)
}

/**
 * 连着哪台电视、「播放到电视」开没开 ([TvRemoteTarget], 存在 [file]), 以及绑定过的电视 ([known], 存在 [knownFile]); 重启后照旧.
 * 同一台电视 (同一个 `IP:端口`) 只记一条: 控制台地址重置过 (token 变了) 时换成新的.
 * 连局域网的客户端各处共用一个 (不带应用的代理设置, 同扫码取设置备份).
 */
class TvRemoteLink(
    file: SystemPath,
    knownFile: SystemPath,
    /** 这台手机自己的几项偏好 ([TvRemotePrefs]) */
    prefsFile: SystemPath,
    private val scope: CoroutineScope,
) {
    private val cache = JsonFileCache(file, TvRemoteTarget.serializer().nullable)
    private val knownCache = JsonFileCache(knownFile, ListSerializer(KnownTv.serializer()).nullable)
    private val prefsCache = JsonFileCache(prefsFile, TvRemotePrefs.serializer().nullable)
    private val lock = Mutex()
    private val _target = MutableStateFlow<TvRemoteTarget?>(null)
    private val _known = MutableStateFlow<List<KnownTv>>(emptyList())

    /** 连着的电视; null = 没连过或断开了 */
    val target: StateFlow<TvRemoteTarget?> = _target.asStateFlow()

    /** 绑定过的电视, 最近用过的在前 (含 [target] 那一台) */
    val known: StateFlow<List<KnownTv>> = _known.asStateFlow()

    private val _launchQrMode = MutableStateFlow(TvLaunchQrMode.Ask)

    /** 电视上启动时的二维码弹窗还开着时这台手机怎么办 (见 [TvLaunchQrMode]) */
    val launchQrMode: StateFlow<TvLaunchQrMode> = _launchQrMode.asStateFlow()

    private val appStateRefresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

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
                    emit(console.appState())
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

    suspend fun setLaunchQrMode(mode: TvLaunchQrMode) {
        _launchQrMode.value = mode
        prefsCache.write(TvRemotePrefs(launchQr = mode))
    }

    private val client: HttpClient by lazy { createDefaultHttpClient(bare = true) }

    init {
        scope.launch {
            lock.withLock {
                val target = cache.read()
                _target.value = target
                // 只记过当前这台的 (还没有列表时) 也把它放进列表
                _known.value = knownCache.read().orEmpty()
                    .let { list -> if (target != null && list.none { it.root == target.root }) list + KnownTv(target.root) else list }
                prefsCache.read()?.let { _launchQrMode.value = it.launchQr }
            }
        }
    }

    /** 打开播放页时接哪台电视: 连着且开着「播放到电视」时是它, 否则 null (在手机上播) */
    fun activeConsole(): TvRemoteConsole? = target.value?.takeIf { it.enabled }?.let { console(it.root) }

    fun console(root: String): TvRemoteConsole = TvRemoteConsole(root, client)

    /** 扫码 (或输入地址) 连上 [root] (电视报的名字 [name]), 记进绑定过的电视, 并打开「播放到电视」 */
    suspend fun connect(root: String, name: String = "") = update(
        target = { TvRemoteTarget(root, enabled = true) },
        known = { list -> remember(list, root, name) },
    )

    /** 换到绑定过的 [root] 那台 (「播放到电视」开关照旧) */
    suspend fun switchTo(root: String) = update(
        target = { TvRemoteTarget(root, enabled = it?.enabled ?: true) },
        known = { list -> remember(list, root, name = "") },
    )

    suspend fun setEnabled(enabled: Boolean) = update(target = { it?.copy(enabled = enabled) })

    /** 断开当前这台 (列表里还留着, 点一下就能连回去) */
    suspend fun disconnect() = update(target = { null })

    /** 从绑定过的电视里删掉 [root]; 正连着它时一并断开 */
    suspend fun forget(root: String) = update(
        target = { it?.takeIf { t -> t.root != root } },
        known = { list -> list.filterNot { it.root == root } },
    )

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
        val entry = KnownTv(root, name.ifBlank { old?.name.orEmpty() }, currentTimeMillis())
        return listOf(entry) + list.filterNot { it.root == root || it.host == host }
    }

    private suspend fun update(
        target: (TvRemoteTarget?) -> TvRemoteTarget?,
        known: ((List<KnownTv>) -> List<KnownTv>)? = null,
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
        if (newTarget != null && newTarget.enabled && (old == null || old.root != newTarget.root || !old.enabled)) followFront(newTarget.root)
    }

    private fun TvRemoteTarget?.describe(): String =
        if (this == null) "none" else "${SettingsBackupFromDevice.hostOf(root)} (${if (enabled) "on" else "off"})"

    private companion object {
        private val logger = logger<TvRemoteLink>()
    }
}

/**
 * 替电视开了「从手机打开 Izuko」(见 [TvRemoteLink.frontFollowed]): [granted] = 电视上已经授权 (能切过去了);
 * 没授权时 [message] 是电视说的下一步 (授权页已打开 / 回到电视上的 Izuko 完成授权).
 */
data class TvFrontFollowed(val granted: Boolean, val message: String)

/** 这台手机自己的几项偏好 (跟设备走, 不分用户) */
@Serializable
private data class TvRemotePrefs(
    val launchQr: TvLaunchQrMode = TvLaunchQrMode.Ask,
)

/** 有界面在看时多久读一次电视上 Izuko 的样子 (见 [TvRemoteLink.appState]); 界面都关了以后再留这么久才停 */
private val APP_STATE_INTERVAL = 3.seconds
private const val APP_STATE_KEEP_MILLIS = 5_000L
