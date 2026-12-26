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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.serialization.json.JsonObject
import me.him188.ani.app.domain.tvremote.TvPairingBook
import me.him188.ani.app.domain.tvremote.TvPairingResponder
import me.him188.ani.app.domain.tvremote.TvRemoteDiscoveryProtocol
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.foundation.lan.LanHttpResponse
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_remote_pair_code_hint_device
import me.him188.ani.app.ui.lang.tv_remote_pair_message
import org.jetbrains.compose.resources.stringResource
import android.os.SystemClock
import java.net.URLDecoder

/**
 * 第一次连接 (配对码): 手机在局域网里找到这台设备 (见 [TvRemoteDiscovery]), 不带 token 发起请求, 这里整屏显示一个 4 位配对码
 * ([TvRemotePairingHost]), 手机上输对了才交出控制台的 token. 怎么答在 [TvPairingResponder].
 * 三个接口都是不带 token 的 GET (控制台服务的 publicHandlers 只接 GET).
 */
internal object RemotePairing {
    val responder = TvPairingResponder(
        // 量时长用开机以来的时钟: 改系统时间 (校时) 不会把冷却、换码、过期算歪
        TvPairingBook(now = SystemClock::elapsedRealtime),
        token = { TvRemoteControl.consolePath()?.trim('/') },
        inForeground = { TvRemoteControl.isTvForeground() },
        // 不在前台时能切就切过来 (授了「显示在其他应用的上层」), 只在新发起时切一次
        onAsked = { TvRemoteControl.bringToFrontForPairing() },
    )

    /** [TvRemoteDiscoveryProtocol.PATH_PAIR] */
    fun ask(request: LanHttpRequest): LanHttpResponse = respond(responder.ask(request::param))

    /** [TvRemoteDiscoveryProtocol.PATH_PAIR_CODE] */
    fun code(request: LanHttpRequest): LanHttpResponse = respond(responder.code(request::param))

    /** [TvRemoteDiscoveryProtocol.PATH_PAIR_RESULT] */
    fun result(request: LanHttpRequest): LanHttpResponse = respond(responder.result(request::param))

    private fun respond(answer: JsonObject?): LanHttpResponse =
        if (answer == null) LanHttpResponse.status(400, "Bad Request")
        else LanHttpResponse.bytes(answer.toString().toByteArray(), "application/json; charset=utf-8")
}

private fun LanHttpRequest.param(name: String): String? =
    query.split('&').firstOrNull { it.substringBefore('=') == name }
        ?.substringAfter('=', "")
        ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }

/** 有设备请求第一次连接时 (见 [RemotePairing]) 整屏显示配对码 ([PairingCodeDialog]). 挂在 TV 根组合上. */
@Composable
fun TvRemotePairingHost() {
    val responder = RemotePairing.responder
    val request by responder.book.pending.collectAsState()
    val current = request ?: return
    // 这一次配对结束 (这一页收起) 时撤掉它叫到前台时留的补拉 (见 TvRemoteControl.endPairingFront)
    DisposableEffect(current.id) { onDispose { TvRemoteControl.endPairingFront() } }
    PairingCodeDialog(
        responder.book,
        current,
        codeHint = stringResource(Lang.tv_remote_pair_code_hint_device),
        message = stringResource(Lang.tv_remote_pair_message),
        onCancel = { responder.cancelHere(current.id) },
    )
}
