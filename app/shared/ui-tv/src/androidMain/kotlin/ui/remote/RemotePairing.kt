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
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.him188.ani.app.domain.tvremote.TvPairingAsk
import me.him188.ani.app.domain.tvremote.TvPairingBook
import me.him188.ani.app.domain.tvremote.TvPairingState
import me.him188.ani.app.domain.tvremote.TvRemoteDiscoveryProtocol
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.foundation.lan.LanHttpResponse
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_remote_pair_allow
import me.him188.ani.app.ui.lang.tv_remote_pair_deny
import me.him188.ani.app.ui.lang.tv_remote_pair_message
import me.him188.ani.app.ui.lang.tv_remote_pair_title
import me.him188.ani.app.ui.settings.SettingChoiceDialog
import me.him188.ani.app.ui.settings.SettingChoiceDialogAction
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.jetbrains.compose.resources.stringResource
import java.net.URLDecoder
import java.util.UUID

/**
 * 第一次连接 (配对): 手机在局域网里找到这台设备 (见 [TvRemoteDiscovery]), 不带 token 发起请求, 这里弹窗问要不要允许 ([TvRemotePairingHost]),
 * 允许了手机来取结果时交出控制台的 token. 记录与过期在 [TvPairingBook], 接口的样子见 [TvRemoteDiscoveryProtocol],
 * 设计见 docs/contributing/code/tv-rediscovery.md「第一次连接」.
 *
 * 两个接口都是不带 token 的 GET (控制台服务的 publicHandlers 只接 GET), 都不阻塞: 手机每秒取一次结果.
 */
internal object RemotePairing {
    private val logger = logger("RemotePairing")

    val book = TvPairingBook(now = System::currentTimeMillis)

    /** [TvRemoteDiscoveryProtocol.PATH_PAIR]: 发起 (或带 `cancel=1` 撤回). */
    fun ask(request: LanHttpRequest): LanHttpResponse {
        val client = request.param(TvRemoteDiscoveryProtocol.PARAM_CLIENT)?.take(MAX_CLIENT_LENGTH)?.ifBlank { null }
            ?: return LanHttpResponse.status(400, "Bad Request")
        if (request.param(TvRemoteDiscoveryProtocol.PARAM_CANCEL) == "1") {
            book.cancel(client)
            logger.info { "Pairing request withdrawn by the phone" }
            return json(buildJsonObject { put(TvRemoteDiscoveryProtocol.KEY_STATE, TvPairingState.Denied.code) })
        }
        val device = request.param(TvRemoteDiscoveryProtocol.PARAM_DEVICE)?.trim()?.take(MAX_DEVICE_LENGTH)?.ifBlank { null } ?: "?"
        return when (val asked = book.ask(client, device) { UUID.randomUUID().toString() }) {
            is TvPairingAsk.Asked -> {
                logger.info { "Pairing requested by \"$device\"" }
                json(buildJsonObject { put(TvRemoteDiscoveryProtocol.KEY_REQUEST, asked.id) })
            }

            TvPairingAsk.Busy -> {
                logger.info { "Pairing request from \"$device\" refused: another device is being asked" }
                json(buildJsonObject { put(TvRemoteDiscoveryProtocol.KEY_STATE, TvRemoteDiscoveryProtocol.STATE_BUSY) })
            }
        }
    }

    /** [TvRemoteDiscoveryProtocol.PATH_PAIR_RESULT]: 取结果; 允许了带上控制台的 token, 还在等时说电视上的 Izuko 在不在前台. */
    fun result(request: LanHttpRequest): LanHttpResponse {
        val id = request.param(TvRemoteDiscoveryProtocol.PARAM_REQUEST) ?: return LanHttpResponse.status(400, "Bad Request")
        val state = book.result(id)
        return json(
            buildJsonObject {
                put(TvRemoteDiscoveryProtocol.KEY_STATE, state.code)
                when (state) {
                    TvPairingState.Allowed -> TvRemoteControl.consolePath()?.trim('/')?.let { put(TvRemoteDiscoveryProtocol.KEY_TOKEN, it) }
                    TvPairingState.Waiting -> put(TvRemoteDiscoveryProtocol.KEY_AWAY, !TvRemoteControl.isTvForeground())
                    else -> {}
                }
            },
        )
    }

    /** 电视上答了 [id] 那一个. */
    fun answer(id: String, allow: Boolean) {
        book.answer(id, allow)
        logger.info { "Pairing ${if (allow) "allowed" else "denied"} on this device" }
    }

    private fun LanHttpRequest.param(name: String): String? =
        query.split('&').firstOrNull { it.substringBefore('=') == name }
            ?.substringAfter('=', "")
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }

    private fun json(obj: JsonObject): LanHttpResponse =
        LanHttpResponse.bytes(obj.toString().toByteArray(), "application/json; charset=utf-8")

    private const val MAX_CLIENT_LENGTH = 64
    private const val MAX_DEVICE_LENGTH = 40
}

/**
 * 有设备请求第一次连接时 (见 [RemotePairing]) 弹窗问要不要允许: 默认焦点在「拒绝」上 (同 [SettingChoiceDialog]: 遥控器上顺手按一下确定,
 * 不该就把控制权交出去), 按返回也算拒绝; 一分钟没人答自己收起. 挂在 TV 根组合上.
 */
@Composable
fun TvRemotePairingHost() {
    val request by RemotePairing.book.pending.collectAsState()
    val current = request ?: return
    LaunchedEffect(current.id) {
        while (true) {
            val left = RemotePairing.book.expireIfDue() ?: break
            delay(left.coerceAtLeast(1))
        }
    }
    SettingChoiceDialog(
        title = stringResource(Lang.tv_remote_pair_title, current.device),
        message = stringResource(Lang.tv_remote_pair_message),
        actions = listOf(SettingChoiceDialogAction(stringResource(Lang.tv_remote_pair_allow)) { RemotePairing.answer(current.id, allow = true) }),
        cancel = stringResource(Lang.tv_remote_pair_deny),
        onDismissRequest = { RemotePairing.answer(current.id, allow = false) },
    )
}
