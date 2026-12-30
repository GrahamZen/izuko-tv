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
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.plugins.timeout
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import me.him188.ani.app.data.repository.user.SettingsBackupFromDevice
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * 一台电视的 Web 控制台 ([root] = `http://IP:端口/token/`, 见 [SettingsBackupFromDevice.consoleRootOf]): 手机遥控模式读电视的播放状态、
 * 发播放控制都走它. 同网页版控制台同一套接口 (电视那边见 ui-tv 的 TvRemoteControl / RemotePhonePlayback).
 */
class TvRemoteConsole(
    root: String,
    private val client: HttpClient,
) {
    /**
     * 控制台地址。电视换了 IP 被找回来时 ([TvRemoteLink] 经 [TvRemoteRediscovery]) 原地改成新的 ([moveTo]): 正在用它的播放器、会话接着用,
     * 不当成换了一台电视。
     */
    var root: String = root
        private set

    /** 主机部分 (`IP:端口`), 给界面上写「连着哪台」 */
    val host: String get() = SettingsBackupFromDevice.hostOf(root)

    /**
     * 请求连不上 (两次都出错, 或到点没回) 时调, 由 [TvRemoteLink] 接上 (它记着的电视才找, 见 [TvRemoteRediscovery]); 电视回了 (含拒绝) 不算。
     */
    var onUnreachable: (() -> Unit)? = null

    /** 电视回了话 (含拒绝、HTTP 出错) 时调, 由 [TvRemoteLink] 接上: 连得上局域网, 清掉「本地网络」权限被拒 ([TvRemoteLink.localNetworkDenied])。 */
    var onAnswered: (() -> Unit)? = null

    /** 电视换了 IP, 改用新地址 [newRoot] (同一个端口、token)。 */
    fun moveTo(newRoot: String) {
        root = newRoot
        unreachableAt = null
    }

    /** 最近一次连不上的时刻; 之后电视回过话的为 null */
    @Volatile
    private var unreachableAt: TimeMark? = null

    /** 最近一次来往 (它回了话, 或它自己找来) 的时刻 */
    @Volatile
    private var metAt: TimeMark? = null

    /** [within] 以内刚试过连不上, 之后也没再回过话: 有得选时不必再等它一次 (见 [TvDownloadsMediaSource]) */
    fun recentlyUnreachable(within: Duration): Boolean = unreachableAt?.let { it.elapsedNow() < within } == true

    /** 此刻在不在: [within] 以内有过来往就算在, 没有时问一次身份 (不带 token), 最多等 [timeout] */
    suspend fun isAround(within: Duration, timeout: Duration): Boolean =
        metAt?.let { it.elapsedNow() < within } == true || request(timeout) {
            client.get("http://$host/${TvRemoteDiscoveryProtocol.PATH_WHOAMI}") {
                expectSuccess = false
                header(HttpHeaders.Connection, "close")
            }
        } != null

    /** 有过来往 (见 [metAt]) */
    internal fun noteMet() {
        unreachableAt = null
        metAt = TimeSource.Monotonic.markNow()
    }

    private fun noteUnreachable() {
        metAt = null
        unreachableAt = TimeSource.Monotonic.markNow()
        onUnreachable?.invoke()
    }

    private val _outdated = MutableStateFlow(false)

    /**
     * 电视上的 Izuko 太旧, 遥控不了: 它在 [PATH_NOTICE] 里报的遥控接口版本 ([KEY_PROTOCOL]) 比这台的 [PROTOCOL] 小, 或者不报.
     * 每读一次电视的状态 ([appState]、[checkToken]) 就照它说的更新. 太旧时界面只让先更新电视, 遥控用的接口 (见 [isRemote]) 不发.
     * 只能同步的 iPhone、iPad、手机、平板不报, 也不拿来遥控.
     */
    val outdated: StateFlow<Boolean> = _outdated.asStateFlow()

    /** 读到了电视的状态 [notice] ([PATH_NOTICE]) */
    private fun noteProtocol(notice: JsonObject) {
        val version = (notice[KEY_PROTOCOL] as? JsonPrimitive)?.intOrNull ?: 0
        _outdated.value = version < PROTOCOL
    }

    /** 电视太旧, [path] 又是遥控用的接口: 不发 */
    private fun refused(path: String): Boolean = _outdated.value && isRemote(path)

    /** 回 404 可能是这个地址上换了一台电视, 它不认这个 token: 核对一下, 不认就交给找回 (见 [verifyToken]) */
    private suspend fun checkAddress(status: HttpStatusCode) {
        if (status == HttpStatusCode.NotFound) verifyToken()
    }

    /**
     * 读一次播放状态. 带上一次的 [previous] 时走长轮询 [PATH_WAIT]: 电视这边跟 [previous] 一样就先不回 (最多十几秒), 进度按 [positionMillis]
     * (手机此刻推算的位置) 比 (电视上拖了进度就回); 整份状态没变只回播放进度那一截 (`same`), 由 [previous] 补齐. 电视太旧 ([outdated]) 时马上就回.
     * @return 连不上 / 电视拒绝 (地址里的 token 已失效) 时 null
     */
    suspend fun player(previous: TvPlayerSnapshot?, positionMillis: Long? = null): TvPlayerSnapshot? {
        val wait = previous?.version != null && !_outdated.value
        val timeout = if (wait) POLL_TIMEOUT + LONG_POLL_WAIT else POLL_TIMEOUT
        val (status, body) = request(timeout) {
            val response = client.get(root + if (wait) PATH_WAIT else PATH_PLAYER) {
                expectSuccess = false
                previous?.version?.let { parameter("v", it) }
                if (wait) {
                    parameter("pk", previous?.playbackKey ?: "none")
                    positionMillis?.let { parameter("pos", it) }
                }
                header(HttpHeaders.Connection, "close")
                timeout { requestTimeoutMillis = timeout.inWholeMilliseconds }
            }
            response.status to if (response.status.isSuccess()) response.bodyAsText() else null
        } ?: return null
        checkAddress(status)
        body ?: return null
        val json = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        return TvPlayerSnapshot.parse(json, previous)
    }

    /**
     * 发一个操作 (POST 表单). 电视做不了时 (不在播放页、Izuko 不在前台等) 回 [TvRemoteResult.Rejected], 带电视给的原因;
     * 连不上回 [TvRemoteResult.Unreachable]. 电视太旧 ([outdated]) 时遥控用的接口不发, 算电视拒绝, 不带原因 (界面照 [outdated] 提示).
     */
    suspend fun post(path: String, vararg fields: Pair<String, String>, timeout: Duration = POST_TIMEOUT): TvRemoteResult {
        if (refused(path)) return TvRemoteResult.Rejected("")
        val (status, answer) = request(timeout) {
            val response = client.submitForm(
                root + path,
                parameters { for ((k, v) in fields) append(k, v) },
            ) {
                expectSuccess = false
                header(HttpHeaders.Connection, "close")
                timeout { requestTimeoutMillis = timeout.inWholeMilliseconds }
            }
            response.status to if (response.status.isSuccess()) response.bodyAsText() else null
        } ?: return TvRemoteResult.Unreachable
        checkAddress(status)
        return answer?.let(::parseResult) ?: TvRemoteResult.Unreachable
    }

    /**
     * 发表单 [fields] 到 [path], 回 HTTP 状态码与回包 (成功时才有); 连不上时 null。给要自己看状态码的用:
     * 同步 (见 [TvRemoteSync]) 的对面不一定是电视, 太旧与否按它自己的接口在不在算, 不看 [outdated]。
     */
    suspend fun postForStatus(path: String, vararg fields: Pair<String, String>, timeout: Duration = POST_TIMEOUT): Pair<Int, String?>? =
        request(timeout) {
            val response = client.submitForm(
                root + path,
                parameters { for ((k, v) in fields) append(k, v) },
            ) {
                expectSuccess = false
                header(HttpHeaders.Connection, "close")
                timeout { requestTimeoutMillis = timeout.inWholeMilliseconds }
            }
            response.status.value to if (response.status.isSuccess()) response.bodyAsText() else null
        }

    /** 把 [bytes] 放在请求体里发到 [path] ([params] 进地址, 如导入弹幕文件的文件名); 结果同 [post]. */
    suspend fun postBytes(path: String, bytes: ByteArray, vararg params: Pair<String, String>, timeout: Duration = SLOW_TIMEOUT): TvRemoteResult {
        if (refused(path)) return TvRemoteResult.Rejected("")
        val (_, answer) = request(timeout) {
            val response = client.post(root + path) {
                expectSuccess = false
                for ((k, v) in params) parameter(k, v)
                contentType(ContentType.Application.OctetStream)
                setBody(bytes)
                header(HttpHeaders.Connection, "close")
                timeout { requestTimeoutMillis = timeout.inWholeMilliseconds }
            }
            response.status to if (response.status.isSuccess()) response.bodyAsText() else null
        } ?: return TvRemoteResult.Unreachable
        return answer?.let(::parseResult) ?: TvRemoteResult.Unreachable
    }

    /** 电视对一个操作的回包 (`ok` + `message`); 不是 JSON 时当连不上 */
    private fun parseResult(body: String): TvRemoteResult {
        val json = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return TvRemoteResult.Unreachable
        val ok = (json["ok"] as? JsonPrimitive)?.booleanOrNull == true
        val message = (json["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        return if (ok) TvRemoteResult.Ok(json) else TvRemoteResult.Rejected(message, json)
    }

    /** 播放控制 (`api/player/control`): play / pause / toggle / mute, 或 seek (ms) / speed (v) / volume (v, 0~1). */
    suspend fun control(action: String, vararg extra: Pair<String, String>): TvRemoteResult =
        post(PATH_CONTROL, "action" to action, *extra)

    /**
     * 让电视播 [subjectId] 的 [episodeId] (前台就是这部时就地换集, 本来就在播时什么也不做).
     * @param source 手机上这部番记住的来源 ([TvCastSource.sourceOf]), 电视自己没记过时照它找
     */
    suspend fun play(subjectId: Int, episodeId: Int, source: String? = null): TvRemoteResult =
        post(PATH_PLAY, "subject" to subjectId.toString(), "episode" to episodeId.toString(), *listOfNotNull(source?.let { "source" to it }).toTypedArray())

    /**
     * 关掉电视上的播放器 (`api/player/close`, 手机上「关闭」了跟着电视的会话): 电视退出播放页, 连同退出后留着的后台会话一起关。
     * 带上手机上的这一集 ([subjectId] / [episodeId]): 电视此刻播的不是它时电视不动、回拒绝 (两边一时对不上时别关掉别人正在看的)。
     * 电视等播放页退出才回 (最多三秒多)。
     */
    suspend fun closePlayer(subjectId: Int, episodeId: Int): TvRemoteResult =
        post(PATH_PLAYER_CLOSE, "subject" to subjectId.toString(), "episode" to episodeId.toString())

    /** 连接上出的错 (电视刚关掉的连接之类) 当场再试一次; 超时不重试. */
    private suspend fun <T> request(timeout: Duration, block: suspend () -> T?): T? {
        repeat(2) {
            try {
                var answered = false
                val result = withTimeoutOrNull(timeout) { block().also { answered = true } }
                if (answered) {
                    noteMet()
                    onAnswered?.invoke()
                }
                if (result == null) {
                    logger.info { "TV console request returned nothing (HTTP error or no answer within $timeout)" }
                    // 到点没回算连不上; 回了 (HTTP 出错) 不算
                    if (!answered) noteUnreachable()
                }
                return result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 消息里可能带着地址, 地址里的 token 不进日志
                logger.info { "TV console request failed: ${e::class.simpleName}: ${e.message?.replace(root, "http://$host/…/")}" }
            }
        }
        noteUnreachable()
        return null
    }

    /** 读一份 JSON (GET); 连不上 / 电视拒绝 / 电视太旧而 [path] 是遥控用的接口时 null */
    suspend fun getJson(path: String, vararg params: Pair<String, String>, timeout: Duration = POLL_TIMEOUT): JsonObject? {
        if (refused(path)) return null
        val (status, body) = request(timeout) {
            val response = client.get(root + path) {
                expectSuccess = false
                for ((k, v) in params) parameter(k, v)
                header(HttpHeaders.Connection, "close")
                timeout { requestTimeoutMillis = timeout.inWholeMilliseconds }
            }
            response.status to if (response.status.isSuccess()) response.bodyAsText() else null
        } ?: return null
        checkAddress(status)
        body ?: return null
        return runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
    }

    /**
     * 取电视给的一张图 ([path] 是状态里的相对地址, 如封面候选 [TvPlayerSnapshot.art] 那种 `api/img?u=…`, 电视转发, 手机连不上图床也取得到;
     * 写全了的地址原样取): 原样的图片字节; 取不到时 null.
     */
    suspend fun image(path: String, timeout: Duration = POLL_TIMEOUT): ByteArray? = request(timeout) {
        val response = client.get(resolve(path)) {
            expectSuccess = false
            header(HttpHeaders.Connection, "close")
            timeout { requestTimeoutMillis = timeout.inWholeMilliseconds }
        }
        if (response.status.isSuccess()) response.readRawBytes().takeIf { it.isNotEmpty() } else null
    }

    /** 状态里给的地址 [path] 放到这台电视下 (同网页上 `new URL(src, location.href)`): 相对地址接在 [root] 后面, 写全了的原样 */
    internal fun resolve(path: String): String = when {
        path.startsWith("http://") || path.startsWith("https://") -> path
        else -> root + path.removePrefix("/")
    }

    /** 弹幕开关 (`api/player/danmaku/enable`, 同网页版控制台) */
    suspend fun setDanmakuEnabled(enabled: Boolean): TvRemoteResult =
        post(PATH_DANMAKU_ENABLE, "on" to if (enabled) "1" else "0")

    /**
     * 数据源 [mediaSourceId] 的图标 (`api/source-icon`, 同网页版控制台): 内置源打包在应用里的图标与源自己配置的图标地址都由电视给,
     * 两样都没有时电视回 404.
     */
    fun sourceIconUrl(mediaSourceId: String): String = root + "api/source-icon?id=" + mediaSourceId.encodeURLParameter()

    /** 发一条弹幕 (`api/player/danmaku/send`, 同网页版控制台): 电视按它此刻的进度、用它匹配的弹幕库发, 发出去马上画在电视上 */
    suspend fun sendDanmaku(text: String): TvRemoteResult = post(PATH_DANMAKU_SEND, "text" to text)

    /**
     * 这个地址上还是不是那台电视: 带 token 读 [PATH_NOTICE] (不带个人数据)。正式包的控制台端口都一样, 电视换了 IP 后
     * 旧地址可能落到另一台 Izuko 上, 它不认这个 token, 回 404 (电视重置过地址时也是); 也可能落到别的服务上, 回 401 / 403 或一张网页。
     * 认得 = 回成功且正文是电视状态那份 JSON (带 `seq`), 返回 true。404 / 401 / 403 与成功但正文不对都算不是那台电视:
     * 当连不上报给 [onUnreachable] (按设备编号找回, 见 TvRemoteLink), 返回 false。连不上与其他错误 (这会儿说不准) 返回 null。
     * 发个人数据之前 (见 TvRemoteLink.meet) 先看它, 只在 true 时发。
     */
    suspend fun verifyToken(): Boolean? = checkToken(me = null)?.valid

    /** [checkToken] 的结果: [valid] 见 [verifyToken]; [peer] = 那台认不认得这台, 它是电视时为 null */
    internal class TokenCheck(val valid: Boolean, val peer: TvPeerState?)

    /** 同 [verifyToken], 顺带报上这台是谁 [me] (见 [TvPeers]) */
    internal suspend fun checkToken(me: TvRemoteSelf?): TokenCheck? {
        val (status, body) = request(POLL_TIMEOUT) {
            val response = client.get(root + PATH_NOTICE) {
                for ((k, v) in me.introduction()) parameter(k, v)
                expectSuccess = false
                header(HttpHeaders.Connection, "close")
                timeout { requestTimeoutMillis = POLL_TIMEOUT.inWholeMilliseconds }
            }
            response.status to if (response.status.isSuccess()) response.bodyAsText() else null
        } ?: return null
        val notice = body?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }?.takeIf { "seq" in it }
        if (notice != null) {
            noteProtocol(notice)
            return TokenCheck(valid = true, peer = TvAppState.parse(notice).peer)
        }
        if (status.isSuccess() || status in NOT_THIS_TV) {
            logger.info { "TV console at $host does not take this token (${status.value}): another device has the address now, or the TV reset it" }
            onUnreachable?.invoke()
            return TokenCheck(valid = false, peer = null)
        }
        logger.info { "TV console at $host answered ${status.value} to the token check" }
        return null
    }

    /** 电视上的 Izuko 此刻的样子 (`api/notice`, 网页控制台也轮询它): 在不在前台、二维码弹窗开着没有等; 连不上时 null. [me] 同 [checkToken] */
    suspend fun appState(me: TvRemoteSelf? = null): TvAppState? =
        getJson(PATH_NOTICE, *me.introduction())?.also(::noteProtocol)?.let(TvAppState::parse)

    /** 把电视上的 Izuko 切到前台 (`api/tv/front`, 同网页上「打开 Izuko」); 电视给的结果那句在回包的 `message` 里 */
    suspend fun bringToFront(): TvRemoteResult = post(PATH_TV_FRONT)

    /** 开 / 关电视上的「从手机打开 Izuko」(`api/settings/front`); 回包带 `granted` (授没授权) 与下一步的说法 `message` */
    suspend fun setBringToFront(on: Boolean): TvRemoteResult = post(PATH_SETTINGS_FRONT, "on" to if (on) "1" else "0")

    /**
     * 关掉电视上启动时的二维码弹窗 (`api/launch-dialog/close`); [auto] = 照「自动关闭」关的 (电视先留一小会儿, 看得到手机连上了).
     * 回 true = 关了, false = 本来就没开着, null = 连不上.
     */
    suspend fun closeLaunchDialog(auto: Boolean): Boolean? {
        val body = when (val result = post(PATH_LAUNCH_DIALOG_CLOSE, *if (auto) arrayOf("auto" to "1") else emptyArray<Pair<String, String>>())) {
            is TvRemoteResult.Ok -> result.body
            is TvRemoteResult.Rejected -> result.body
            TvRemoteResult.Unreachable -> return null
        }
        return (body?.get("closed") as? JsonPrimitive)?.booleanOrNull == true
    }

    companion object {
        /**
         * 手机遥控电视的接口版本, 电视在 [PATH_NOTICE] 里报 ([KEY_PROTOCOL]). 改了遥控用的接口、更早的电视配不上时加一:
         * 手机对报得更小或不报的电视只提示先更新 (见 [outdated]), 各处不用分别顾着电视少哪一项.
         */
        const val PROTOCOL = 1
        const val KEY_PROTOCOL = "remote"

        const val PATH_PLAYER = "api/player"

        /** 长轮询, 同 ui-tv 的 RemotePhonePlayback.PATH_WAIT */
        const val PATH_WAIT = "api/player/wait"
        const val PATH_CONTROL = "api/player/control"
        const val PATH_PLAY = "api/player/play"
        const val PATH_SELECT = "api/player/select"
        const val PATH_EPISODE = "api/player/episode"
        const val PATH_DANMAKU_ENABLE = "api/player/danmaku/enable"
        const val PATH_DANMAKU_SEND = "api/player/danmaku/send"

        /** 弹幕来源: 开关、时间偏移、重新匹配 (搜条目 → 选集 → 换上), 同网页版控制台 */
        const val PATH_DANMAKU_SOURCE = "api/player/danmaku/source"
        const val PATH_DANMAKU_SHIFT = "api/player/danmaku/shift"
        const val PATH_DANMAKU_SEARCH = "api/player/danmaku/search"
        const val PATH_DANMAKU_EPISODES = "api/player/danmaku/episodes"
        const val PATH_DANMAKU_APPLY = "api/player/danmaku/apply"

        /** 给电视正在播的这一集导入弹幕 (列表 / 文件 / 链接 / 删除), 同网页版控制台 */
        const val PATH_DANMAKU_IMPORT_PREFIX = "api/danmaku/import/"
        const val PATH_TRACK = "api/player/track"

        /** 「选择数据源」面板的整份数据与重试一个源, 同 ui-tv 的 RemotePhonePlayback */
        const val PATH_SOURCES = "api/player/sources"
        const val PATH_SOURCE_RESTART = "api/player/sources/restart"
        const val PATH_SOURCE_CAPTCHA = "api/player/sources/captcha"
        const val PATH_REFETCH = "api/player/refetch"
        const val PATH_FULL_SEARCH = "api/player/full-search"
        const val PATH_CACHE = "api/player/cache"

        /** 手动查找的几个接口, 同 ui-tv 的 RemotePhoneManualBrowse */
        const val PATH_MANUAL_PREFIX = "api/player/manual/"

        /** 网页控制台本来就有的几个 (同 ui-tv 的 TvRemoteControl / RemoteSettings): 轮询的提示与状态、切到前台、「从手机打开 Izuko」开关、关二维码弹窗 */
        const val PATH_NOTICE = "api/notice"
        const val PATH_TV_FRONT = "api/tv/front"
        const val PATH_SETTINGS_FRONT = "api/settings/front"
        const val PATH_LAUNCH_DIALOG_CLOSE = "api/launch-dialog/close"

        /** 关掉电视上的播放器 (手机遥控用) */
        const val PATH_PLAYER_CLOSE = "api/player/close"

        /** 投屏时下载页的几个接口, 同 ui-tv 的 RemotePhoneDownloads */
        const val PATH_DOWNLOADS = "api/phone/downloads"

        /** 遥控播放与下载用的接口 (电视太旧时不发, 见 [outdated]); 电视的通知、应用更新、切到前台这些照发 */
        private fun isRemote(path: String): Boolean =
            path.startsWith("$PATH_PLAYER/") || path.startsWith(PATH_DANMAKU_IMPORT_PREFIX) || path.startsWith(PATH_DOWNLOADS)

        private val logger = logger<TvRemoteConsole>()

        private val POLL_TIMEOUT = 4.seconds

        /** 核对 token 时这几种回应说明这个地址上不是那台电视 (见 verifyToken) */
        private val NOT_THIS_TV = setOf(HttpStatusCode.NotFound, HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden)

        /** 电视那边长轮询最多等这么久 (同 RemotePhonePlayback.MAX_WAIT_MILLIS) */
        private val LONG_POLL_WAIT = 15.seconds

        /** 操作要等电视把 Izuko 叫回前台 (最多五六秒) 或拉起界面 (最多十秒) */
        private val POST_TIMEOUT = 15.seconds

        /** 电视那边要打开分享、列网盘目录、等重查出来的操作 (几秒到几十秒) */
        val SLOW_TIMEOUT = 60.seconds
    }
}

/** [TvRemoteConsole.post] 的结果 */
sealed interface TvRemoteResult {
    class Ok(val body: JsonObject) : TvRemoteResult

    /** 电视收到了但做不了, [message] 是电视给的原因 (可能为空) */
    class Rejected(val message: String, val body: JsonObject? = null) : TvRemoteResult

    data object Unreachable : TvRemoteResult
}

/**
 * 电视播放器某一刻的样子 (`api/player` 的回应). [available] = 电视上有播放页 (前台, 或 [background] 的保留会话).
 * [content] 是整份状态 (选集、数据源、候选、弹幕…), 给遥控模式的面板用; 播放进度那几项单独拆出来.
 */
class TvPlayerSnapshot(
    val version: String?,
    val content: JsonObject,
    val available: Boolean,
    val background: Boolean,
    val subjectId: Int?,
    val episodeId: Int?,
    val title: String?,
    val episodeText: String?,
    /** idle / opening / ready / ended / error; 电视上没有播放器时 null */
    val status: String?,
    val playWhenReady: Boolean,
    val buffering: Boolean,
    val playing: Boolean,
    val positionMillis: Long,
    val durationMillis: Long,
    val speed: Float?,
    val volume: Float?,
    val muted: Boolean,
    val volumeStep: Float?,
    /** 电视此刻在做什么的那一类: ready / busy / attention / error (出了问题要换源之类) */
    val sessionKind: String?,
    /** 电视此刻在做什么 (「准备中 · 已查完 9/14 个数据源」这类), 见电视那边的 sessionStatusJson */
    val sessionLabel: String?,
    val sessionText: String?,
    /** 播放状态那几项的指纹 (电视给的 `pk`), 长轮询时带回去; 电视上没有播放器时 null */
    val playbackKey: String?,
    /**
     * 这一集的封面候选 (电视给的 `art`: 这一集的剧照, 没有就整部的横屏图, 都是经电视转发的相对地址, 见 [TvRemoteConsole.image]); 网页控制台的锁屏控件
     * 与播放卡片用的就是它. 电视还没查到 / 没有图 / NSFW 作品时为空.
     */
    val art: List<String> = emptyList(),
) {
    companion object {
        fun parse(json: JsonObject, previous: TvPlayerSnapshot?): TvPlayerSnapshot {
            val same = json.bool("same") == true && previous != null
            val content = if (same) previous.content else json
            val playback = json["playback"] as? JsonObject
            val session = content["session"] as? JsonObject
            return TvPlayerSnapshot(
                version = json.string("v") ?: previous?.version,
                content = content,
                available = content.bool("available") == true,
                background = content.bool("background") == true,
                subjectId = playback?.int("subjectId") ?: content.int("subjectId"),
                // 电视的播放页还在加载时报的是占位的集号 (-1): 当作还不知道在播哪一集, 别跟过去
                episodeId = playback?.int("episodeId")?.takeIf { it > 0 },
                title = content.string("title"),
                episodeText = content.string("episode"),
                status = playback?.string("status"),
                playWhenReady = playback?.bool("playWhenReady") == true,
                buffering = playback?.bool("buffering") == true,
                playing = playback?.bool("playing") == true,
                positionMillis = playback?.long("position") ?: 0L,
                durationMillis = playback?.long("duration") ?: 0L,
                speed = playback?.float("speed"),
                volume = playback?.float("volume"),
                muted = playback?.bool("muted") == true,
                volumeStep = playback?.float("volumeStep"),
                sessionKind = session?.string("kind"),
                sessionLabel = session?.string("label"),
                sessionText = session?.string("text"),
                playbackKey = playback?.string("pk"),
                art = (content["art"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }.orEmpty(),
            )
        }

        private fun JsonObject.primitive(key: String) = this[key] as? JsonPrimitive
        private fun JsonObject.string(key: String) = primitive(key)?.contentOrNull
        private fun JsonObject.bool(key: String) = primitive(key)?.booleanOrNull
        private fun JsonObject.int(key: String) = primitive(key)?.intOrNull
        private fun JsonObject.long(key: String) = primitive(key)?.longOrNull
        private fun JsonObject.float(key: String) = primitive(key)?.floatOrNull
    }
}
