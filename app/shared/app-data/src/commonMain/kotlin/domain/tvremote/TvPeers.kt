/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.concurrent.Volatile

/**
 * 两台手机或平板配对一次, 两边都记着对方 (docs/contributing/code/tv-sync.md「互相记住」); 安卓手机与平板连了电视, 电视也记着它,
 * 只为从它那里播下好的视频 ([TvRemoteLink.sharers], tv-remote.md「从电视播下好的文件」).
 *
 * 发起的那台同步之前读对面的 [TvRemoteConsole.PATH_NOTICE], 带上自己的设备编号 ([PARAM_PEER]), 对面回认不认得它 ([TvPeerState]):
 * 不认得就把自己的地址交给对面 (POST [PATH], [TvPeerRequest]), 对面记进绑定过的 ([KnownTv.syncOnly]), 以后对面也自己来同步;
 * 在一台上删掉另一台时当场告诉它一起删, 连不上的等它下次来时说删了 ([TvPeerState.REMOVED]). 发起的一头见 [TvRemoteLink.settlePeer], 答的一头见 [TvPeerResponder].
 */
internal object TvPeers {
    const val PATH = "api/sync/device"
    const val PARAM_PEER = "peer"

    /** 来的那台给不给下好的视频 ([TvRemoteSelf.sharesDownloads]): 给的带着 `1` */
    const val PARAM_DOWNLOADS = "downloads"

    /** `api/notice` 回包里认不认得来的那台; 对面是电视而来的那台不给下好的视频时没有 */
    const val KEY_PEER = "peer"

    const val MAX_NAME_LENGTH = 40

    /** 连一台设备用的地址: `http://IP:端口/token/` */
    val ROOT = Regex("""http://[^/\s]+:\d+/[^/\s]+/""")
}

/** 被连的那台认不认得来的那台 */
enum class TvPeerState(val code: String) {
    KNOWN("known"),
    UNKNOWN("unknown"),

    /** 用户在被连的那台上删掉了来的那台 */
    REMOVED("removed"),
    ;

    companion object {
        fun ofCode(code: String?): TvPeerState? = entries.firstOrNull { it.code == code }
    }
}

/**
 * @property id 来的那台的设备编号
 * @property root 连来的那台用的地址; [removed] 时没有
 * @property paired 用户刚在来的那台上连了这台: 在这台上删过它的也重新记上
 * @property removed 用户在来的那台上删掉了这台: 这台也删掉它
 * @property downloads 这台可以从来的那台播它下好的视频
 */
@Serializable
internal data class TvPeerRequest(
    val id: String,
    val name: String = "",
    val root: String? = null,
    val paired: Boolean = false,
    val removed: Boolean = false,
    val downloads: Boolean = false,
)

/** 这台设备给别的设备连的那一头: 安卓手机与平板是 Web 控制台, iPhone 与 iPad 是只能同步的小服务 (ui-tv 的 SyncOnlyServer). */
interface TvRemoteSelf {
    /** 设备编号, 同局域网广播里的 */
    val id: String
    val name: String

    /** 连这台用的地址 (`http://IP:端口/token/`), 没连局域网、服务没起来时为 null. 交出去以后别的设备随时会来, 服务要一直开着 */
    suspend fun root(): String?

    /** 别的设备能不能从这台播它下好的视频 ([TvDownloads.PATH]): 开着 Web 控制台的安卓手机与平板能 */
    val sharesDownloads: Boolean get() = false
}

/** 读对面的 [TvRemoteConsole.PATH_NOTICE] 时带上的参数: 来的是谁、给不给下好的视频 */
internal fun TvRemoteSelf?.introduction(): Array<Pair<String, String>> =
    if (this == null) emptyArray() else listOfNotNull(TvPeers.PARAM_PEER to id, (TvPeers.PARAM_DOWNLOADS to "1").takeIf { sharesDownloads }).toTypedArray()

/** 由起服务的那一头设; 电视 (不去连别的设备) 与电脑版 (没有给别的设备连的服务) 上回 null */
@Volatile
var platformTvRemoteSelf: () -> TvRemoteSelf? = { null }

/**
 * 被连的那一头: 说认不认得来的那台、记下它、跟着删掉它.
 *
 * @param remembers 这台列不列连过它的设备: 手机与平板列, 电视不列 (给下好的视频的那些照样记着, 见 [TvRemoteLink.sharers])
 */
class TvPeerResponder(private val link: () -> TvRemoteLink, private val remembers: () -> Boolean) {
    /**
     * `api/notice` 里回给来的那台的 [TvPeers.KEY_PEER], [param] 取它带的参数 ([introduction]).
     * 来的没报编号 (网页控制台)、这台是电视而它不给下好的视频时为 null
     */
    fun stateOf(param: (String) -> String?): String? {
        val id = param(TvPeers.PARAM_PEER)?.takeIf { it.isNotBlank() } ?: return null
        val downloads = param(TvPeers.PARAM_DOWNLOADS) == "1"
        val listed = remembers()
        return if (listed || downloads) link().visitedBy(id, listed, downloads).code else null
    }

    /** 这台换了地址, 连过它的设备都要重新来连: 电视把它们都忘掉 (手机与平板列着的由用户自己删) */
    suspend fun onAddressReset() {
        if (!remembers()) link().forgetSharers()
    }

    /** [TvPeers.PATH]; 读不懂、这台是电视而来的那台不给下好的视频时 `ok` 为 false */
    suspend fun answer(data: String?): JsonObject {
        val request = data?.let { runCatching { TvSyncJson.decodeFromString(TvPeerRequest.serializer(), it) }.getOrNull() }
        val root = request?.root?.takeIf(TvPeers.ROOT::matches)
        val listed = remembers()
        val ok = when {
            request == null || request.id.isBlank() -> false
            request.removed -> {
                logger.info { "\"${request.name}\" removed this device, removing it here too" }
                link().dropPeer(request.id)
                true
            }

            root == null || !listed && !request.downloads -> false
            else -> link().rememberPeer(request.copy(name = request.name.trim().take(TvPeers.MAX_NAME_LENGTH)), root, listed)
        }
        return buildJsonObject { put("ok", ok) }
    }

    private companion object {
        val logger = logger<TvPeerResponder>()
    }
}
