/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.tvremote.TV_SYNC_FIELD
import me.him188.ani.app.domain.tvremote.TV_SYNC_PATH
import me.him188.ani.app.domain.tvremote.TvPairingBook
import me.him188.ani.app.domain.tvremote.TvPairingResponder
import me.him188.ani.app.domain.tvremote.TvRemoteConsole
import me.him188.ani.app.domain.tvremote.TvRemoteDiscoveryProtocol
import me.him188.ani.app.domain.tvremote.TvRemoteSelf
import me.him188.ani.app.domain.tvremote.TvSyncLogin
import me.him188.ani.app.domain.tvremote.TvSyncResponder
import me.him188.ani.app.domain.tvremote.platformTvRemoteSelf
import me.him188.ani.app.domain.tvremote.sync.TV_SYNC_ITEMS_PATH
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_remote_pair_code_hint_device
import me.him188.ani.app.ui.lang.tv_remote_pair_message_sync
import me.him188.ani.app.ui.remote.socket.LanSocketRequest
import me.him188.ani.app.ui.remote.socket.LanSocketResponse
import me.him188.ani.app.ui.remote.socket.LanSocketServer
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.readText
import me.him188.ani.utils.io.writeText
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.jetbrains.compose.resources.stringResource
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * [SyncOnlyServer] 要的平台能力.
 *
 * @property stateFile 端口、口令、设备编号与配对过没有存在这里 ([SyncOnlyServerState]), 重启后不变
 * @property lanAddress 本机在局域网上的地址, 没连局域网为 null
 * @property inForeground 应用在不在前台 (配对码看不看得见)
 * @property advertise 在局域网里登记 (服务类型 [TvRemoteDiscoveryProtocol.SERVICE_TYPE]), 再调一次是换成新的; null = 撤掉
 */
class SyncOnlyServerConfig(
    val stateFile: SystemPath,
    val deviceName: () -> String,
    val lanAddress: () -> String?,
    val inForeground: () -> Boolean,
    val advertise: suspend (SyncOnlyAdvertisement?) -> Unit,
    /** 头一次用哪个端口; 被占了就随便挑一个 */
    val defaultPort: Int = 8792,
)

/** 局域网里登记的样子: 服务名 [name]、端口与 TXT */
class SyncOnlyAdvertisement(val name: String, val port: Int, val txt: Map<String, String>)

/** @property paired 跟别的手机、平板配对过 (哪边发起都算): 它随时会来, 应用开着就一直开着 */
internal data class SyncOnlyServerState(val id: String, val token: String, val port: Int? = null, val paired: Boolean = false) {
    fun toJson(): String = buildJsonObject {
        put("id", id)
        put("token", token)
        port?.let { put("port", it) }
        put("paired", paired)
    }.toString()

    companion object {
        /** 内容不对时抛出 */
        fun parse(text: String): SyncOnlyServerState = Json.parseToJsonElement(text).jsonObject.let {
            SyncOnlyServerState(
                id = it.getValue("id").jsonPrimitive.content,
                token = it.getValue("token").jsonPrimitive.content,
                port = it["port"]?.jsonPrimitive?.intOrNull,
                paired = it["paired"]?.jsonPrimitive?.booleanOrNull == true,
            )
        }
    }
}

/**
 * iPhone 与 iPad 上给别的设备同步用的小服务 (docs/contributing/code/tv-sync.md「iPhone 与 iPad」): 别的手机、平板经它跟这台同步,
 * 同经 Web 控制台跟电视同步 (怎么答在 [TvSyncResponder]). 只有同步与配对要的几个接口, 没有播放控制、日志与控制台页面:
 * 不带口令的身份查询与配对 (见 [TvRemoteDiscoveryProtocol]), 口令之下的 `api/notice` (只有同步要的几个字段)、`api/sync`、`api/sync/items`、
 * 帮忙登录的 `api/sync/login` 与互相记住的 `api/sync/device`. 这台去连别的手机、平板时把自己的地址交给它们也经这里 ([TvRemoteSelf]).
 *
 * 「电视」面板开着 ([discoverable])、正在配对、或跟别的手机、平板配对过时才开; 用不到的人这里不监听, 也不在局域网里登记
 * (登记要「本地网络」权限, 面板打开时查找附近的电视已经问过).
 */
class SyncOnlyServer(
    private val config: SyncOnlyServerConfig,
    private val sync: TvSyncResponder,
    private val scope: CoroutineScope,
) {
    private val logger = logger<SyncOnlyServer>()
    private val state = MutableStateFlow<SyncOnlyServerState?>(null)

    /** 开着几个「电视」面板 */
    private val visitors = MutableStateFlow(0)

    private var serving: Job? = null

    /** 此刻监听在哪 (`IP:端口`); null = 没开着、没连局域网 */
    private val reachableAt = MutableStateFlow<String?>(null)

    private val startedAt = TimeSource.Monotonic.markNow()

    internal val pairing = TvPairingResponder(
        TvPairingBook(now = { startedAt.elapsedNow().inWholeMilliseconds }),
        token = {
            save { it.copy(paired = true) }
            state.value?.token
        },
        inForeground = config.inForeground,
    )

    /** 这台的设备编号: 「附近的设备」里不列自己 */
    val id: String? get() = state.value?.id

    private val self = object : TvRemoteSelf {
        override val id: String get() = state.value?.id.orEmpty()
        override val name: String get() = config.deviceName()

        override suspend fun root(): String? {
            save { it.copy(paired = true) }
            val hostPort = withTimeoutOrNull(REACHABLE_TIMEOUT) { reachableAt.filterNotNull().first() } ?: return null
            return state.value?.let { "http://$hostPort/${it.token}/" }
        }
    }

    /** 只起一次, 由启动流程调用 */
    fun start() {
        current = this
        platformTvRemoteSelf = { self.takeIf { state.value != null } }
        scope.launch {
            state.value = load() ?: SyncOnlyServerState(id = newKey(), token = newKey()).also(::write)
            combine(visitors, pairing.book.pending, state) { visitors, pending, state -> visitors > 0 || pending != null || state?.paired == true }
                .distinctUntilChanged()
                // 关了再开时等上一次收完, 不然端口还占着
                .collect { on ->
                    serving?.let {
                        it.cancel()
                        it.join()
                    }
                    serving = if (on) scope.launch { serve() } else null
                }
        }
    }

    /** 面板开着时一直收着: 别的设备找得到这台 */
    suspend fun discoverable(): Nothing {
        visitors.update { it + 1 }
        try {
            awaitCancellation()
        } finally {
            visitors.update { it - 1 }
        }
    }

    private suspend fun serve() {
        val saved = state.value ?: return
        try {
            LanSocketServer(
                "Sync service",
                maxBodyBytes = TvSyncResponder.MAX_BODY_BYTES,
                lanAddress = { config.lanAddress() },
                onReachable = { host, port ->
                    reachableAt.value = host?.let { "$it:$port" }
                    config.advertise(
                        host?.let {
                            SyncOnlyAdvertisement(
                                "Izuko-${saved.id.take(6)}", port,
                                mapOf(
                                    TvRemoteDiscoveryProtocol.KEY_ID to saved.id,
                                    TvRemoteDiscoveryProtocol.KEY_NAME to config.deviceName(),
                                    TvRemoteDiscoveryProtocol.KEY_IP to it,
                                    TvRemoteDiscoveryProtocol.KEY_PORT to port.toString(),
                                    TvRemoteDiscoveryProtocol.KEY_KIND to TvRemoteDiscoveryProtocol.KIND_SYNC,
                                ),
                            )
                        },
                    )
                },
                respond = ::respond,
            ).serve(saved.port ?: config.defaultPort) { port -> save { it.copy(port = port) } }
        } finally {
            reachableAt.value = null
            withContext(NonCancellable) { config.advertise(null) }
        }
    }

    private suspend fun respond(request: LanSocketRequest): LanSocketResponse? {
        val state = state.value ?: return null
        when (request.path) {
            TvRemoteDiscoveryProtocol.PATH_WHOAMI -> return LanSocketResponse.json(
                buildJsonObject {
                    put(TvRemoteDiscoveryProtocol.KEY_APP, TvRemoteDiscoveryProtocol.APP)
                    put(TvRemoteDiscoveryProtocol.KEY_ID, state.id)
                    put(TvRemoteDiscoveryProtocol.KEY_KIND, TvRemoteDiscoveryProtocol.KIND_SYNC)
                },
            )

            TvRemoteDiscoveryProtocol.PATH_PAIR -> return pairingAnswer(pairing.ask(request.params::get))
            TvRemoteDiscoveryProtocol.PATH_PAIR_CODE -> return pairingAnswer(pairing.code(request.params::get))
            TvRemoteDiscoveryProtocol.PATH_PAIR_RESULT -> return pairingAnswer(pairing.result(request.params::get))
        }
        val inside = request.under(state.token) ?: return null
        val post = inside.method == "POST"
        return when {
            inside.path == TvRemoteConsole.PATH_NOTICE -> LanSocketResponse.json(notice { inside.params[it] })
            inside.path == TV_SYNC_PATH && post -> LanSocketResponse.json(sync.answer(inside.params[TV_SYNC_FIELD]))
            inside.path == TV_SYNC_ITEMS_PATH && post -> LanSocketResponse.json(sync.answerItems(inside.params[TV_SYNC_FIELD]))
            inside.path == TvSyncLogin.PATH && post -> LanSocketResponse.json(sync.login.answer(inside.params[TV_SYNC_FIELD]))
            inside.path == TvSyncResponder.PEER_PATH && post -> LanSocketResponse.json(sync.peers.answer(inside.params[TV_SYNC_FIELD]))
            else -> null
        }
    }

    private fun pairingAnswer(answer: JsonObject?): LanSocketResponse =
        if (answer == null) LanSocketResponse.text("bad request", 400) else LanSocketResponse.json(answer)

    /** 同 Web 控制台的 `api/notice`, 只有同步要的: 换没换用户, 两样内容各变到哪 (见 TvAppState), 认不认得来的那台 ([param] 取它带的参数, 见 TvPeers) */
    private fun notice(param: (String) -> String?): JsonObject = buildJsonObject {
        put("seq", 0)
        put(TvRemoteDiscoveryProtocol.KEY_KIND, TvRemoteDiscoveryProtocol.KIND_SYNC)
        put("user", UserProfiles.currentId)
        put("historyAt", sync.historyMarker())
        put("itemsAt", sync.itemsMarker())
        sync.peers.stateOf(param)?.let { put(TvSyncResponder.PEER_FIELD, it) }
    }

    private fun load(): SyncOnlyServerState? = config.stateFile.takeIf { it.exists() }?.let { file ->
        runCatching { SyncOnlyServerState.parse(file.readText()) }
            .onFailure { logger.warn(it) { "Failed to read the sync service state, starting over" } }
            .getOrNull()
    }

    private fun save(change: (SyncOnlyServerState) -> SyncOnlyServerState) {
        val before = state.value ?: return
        val next = change(before)
        if (next == before) return
        state.value = next
        write(next)
        if (next.paired != before.paired) logger.info { "A device paired with this one" }
    }

    private fun write(state: SyncOnlyServerState) {
        runCatching { config.stateFile.writeText(state.toJson()) }
            .onFailure { logger.warn(it) { "Failed to save the sync service state" } }
    }

    @OptIn(ExperimentalUuidApi::class)
    private fun newKey(): String = Uuid.random().toHexString()

    companion object {
        /** 交出地址之前等服务起来最多这么久 */
        private val REACHABLE_TIMEOUT = 5.seconds

        /** 这台上起着的那一个; 有 Web 控制台的安卓、没有这个服务的电脑版为 null */
        @Volatile
        var current: SyncOnlyServer? = null
            private set
    }
}

/** 有设备请求连接这台 iPhone 或 iPad 时整屏显示配对码 ([PairingCodeDialog]); 挂在界面根部, 没有这个服务的端什么都不做. */
@Composable
internal fun SyncOnlyPairingHost() {
    val pairing = SyncOnlyServer.current?.pairing ?: return
    val request by pairing.book.pending.collectAsState()
    val current = request ?: return
    PairingCodeDialog(
        pairing.book,
        current,
        codeHint = stringResource(Lang.tv_remote_pair_code_hint_device),
        message = stringResource(Lang.tv_remote_pair_message_sync),
        onCancel = { pairing.cancelHere(current.id) },
    )
}

/** 「电视」面板开着时放一份: 别的设备找得到这台 iPhone 或 iPad (见 [SyncOnlyServer.discoverable]) */
@Composable
internal fun SyncOnlyDiscoverable() {
    val server = SyncOnlyServer.current ?: return
    LaunchedEffect(server) { server.discoverable() }
}
