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
 * 两台手机或平板配对一次, 两边都记着对方 (docs/contributing/code/tv-sync.md「互相记住」).
 *
 * 发起的那台同步之前读对面的 [TvRemoteConsole.PATH_NOTICE], 带上自己的设备编号 ([PARAM_PEER]), 对面回认不认得它 ([TvPeerState]):
 * 不认得就把自己的地址交给对面 (POST [PATH], [TvPeerRequest]), 对面记进绑定过的 ([KnownTv.syncOnly]), 以后对面也自己来同步;
 * 在一台上删掉另一台时当场告诉它一起删, 连不上的等它下次来时说删了 ([TvPeerState.REMOVED]). 发起的一头见 [TvRemoteLink.settlePeer], 答的一头见 [TvPeerResponder].
 */
internal object TvPeers {
    const val PATH = "api/sync/device"
    const val PARAM_PEER = "peer"

    /** `api/notice` 回包里认不认得来的那台; 对面是电视或旧版本时没有 */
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
 */
@Serializable
internal data class TvPeerRequest(
    val id: String,
    val name: String = "",
    val root: String? = null,
    val paired: Boolean = false,
    val removed: Boolean = false,
)

/** 这台设备给别的设备连的那一头: 安卓手机与平板是 Web 控制台, iPhone 与 iPad 是只能同步的小服务 (ui-tv 的 SyncOnlyServer). */
interface TvRemoteSelf {
    /** 设备编号, 同局域网广播里的 */
    val id: String
    val name: String

    /** 连这台用的地址 (`http://IP:端口/token/`), 没连局域网、服务没起来时为 null. 交出去以后别的设备随时会来, 服务要一直开着 */
    suspend fun root(): String?
}

/** 由起服务的那一头设; 电视 (不列连过它的设备) 与电脑版 (没有给别的设备连的服务) 上回 null */
@Volatile
var platformTvRemoteSelf: () -> TvRemoteSelf? = { null }

/**
 * 被连的那一头: 说认不认得来的那台、记下它、跟着删掉它.
 *
 * @param remembers 这台列不列连过它的设备: 手机与平板列, 电视不列
 */
class TvPeerResponder(private val link: () -> TvRemoteLink, private val remembers: () -> Boolean) {
    /** `api/notice` 里回给编号是 [id] 的那台的 [TvPeers.KEY_PEER]; 来的没报编号 (网页控制台、旧版本)、这台是电视时为 null */
    fun stateOf(id: String?): String? = if (id.isNullOrBlank() || !remembers()) null else link().peerState(id).code

    /** [TvPeers.PATH]; 读不懂、这台是电视时 `ok` 为 false */
    suspend fun answer(data: String?): JsonObject {
        val request = data?.let { runCatching { TvSyncJson.decodeFromString(TvPeerRequest.serializer(), it) }.getOrNull() }
        val root = request?.root?.takeIf(TvPeers.ROOT::matches)
        val ok = when {
            request == null || request.id.isBlank() || !remembers() -> false
            request.removed -> {
                logger.info { "\"${request.name}\" removed this device, removing it here too" }
                link().dropPeer(request.id)
                true
            }

            root == null -> false
            else -> link().rememberPeer(request.id, request.name.trim().take(TvPeers.MAX_NAME_LENGTH), root, request.paired)
        }
        return buildJsonObject { put("ok", ok) }
    }

    private companion object {
        val logger = logger<TvPeerResponder>()
    }
}
