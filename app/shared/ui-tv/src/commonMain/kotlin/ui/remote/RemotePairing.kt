/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.him188.ani.app.domain.tvremote.TvPairingAsk
import me.him188.ani.app.domain.tvremote.TvPairingBook
import me.him188.ani.app.domain.tvremote.TvPairingState
import me.him188.ani.app.domain.tvremote.TvPairingSubmit
import me.him188.ani.app.domain.tvremote.TvRemoteDiscoveryProtocol
import me.him188.ani.app.domain.tvremote.TvSyncStore
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.focus.tvWindowInitialFocus
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.foundation.lan.LanHttpResponse
import me.him188.ani.app.ui.foundation.widgets.AniFocusActionButton
import me.him188.ani.app.ui.foundation.widgets.AniFullScreenDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_remote_pair_cancel
import me.him188.ani.app.ui.lang.tv_remote_pair_code_hint
import me.him188.ani.app.ui.lang.tv_remote_pair_message
import me.him188.ani.app.ui.lang.tv_remote_pair_other_account
import me.him188.ani.app.ui.lang.tv_remote_pair_same_account
import me.him188.ani.app.ui.lang.tv_remote_pair_title
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.jetbrains.compose.resources.stringResource
import android.os.SystemClock
import java.net.URLDecoder
import java.util.UUID

/**
 * 第一次连接 (配对码): 手机在局域网里找到这台设备 (见 [TvRemoteDiscovery]), 不带 token 发起请求, 这里整屏显示一个 4 位配对码
 * ([TvRemotePairingHost]), 手机上输对了才交出控制台的 token. 记录、换码、过期与输错后的间隔在 [TvPairingBook], 接口的样子见
 * [TvRemoteDiscoveryProtocol], 设计见 docs/contributing/code/tv-rediscovery.md「第一次连接」.
 *
 * 三个接口都是不带 token 的 GET (控制台服务的 publicHandlers 只接 GET), 都不阻塞: 手机每秒问一次请求还在不在, 输满 4 位交一次码.
 */
internal object RemotePairing {
    private val logger = logger("RemotePairing")

    // 量时长用开机以来的时钟: 改系统时间 (校时) 不会把冷却、换码、过期算歪
    val book = TvPairingBook(now = SystemClock::elapsedRealtime)

    /** [TvRemoteDiscoveryProtocol.PATH_PAIR]: 发起 (或带 `cancel=1` 撤回). */
    fun ask(request: LanHttpRequest): LanHttpResponse {
        val client = request.param(TvRemoteDiscoveryProtocol.PARAM_CLIENT)?.take(MAX_CLIENT_LENGTH)?.ifBlank { null }
            ?: return LanHttpResponse.status(400, "Bad Request")
        if (request.param(TvRemoteDiscoveryProtocol.PARAM_CANCEL) == "1") {
            book.cancel(client)
            logger.info { "Pairing request withdrawn by the phone" }
            return json(buildJsonObject { put(TvRemoteDiscoveryProtocol.KEY_STATE, TvPairingState.Denied.code) })
        }
        val device = request.param(TvRemoteDiscoveryProtocol.PARAM_DEVICE)?.trim()?.take(MAX_NAME_LENGTH)?.ifBlank { null } ?: "?"
        val accountId = request.param(TvRemoteDiscoveryProtocol.PARAM_ACCOUNT_ID)?.toIntOrNull()
        val accountName = request.param(TvRemoteDiscoveryProtocol.PARAM_ACCOUNT_NAME)?.trim()?.take(MAX_NAME_LENGTH)?.ifBlank { null }
        return when (val asked = book.ask(client, device, accountId, accountName) { UUID.randomUUID().toString() }) {
            is TvPairingAsk.Asked -> {
                logger.info { "Pairing requested by \"$device\"" }
                // 不在前台时能切就切过来 (授了「显示在其他应用的上层」), 只在新发起时切一次
                TvRemoteControl.bringToFrontForPairing()
                json(buildJsonObject { put(TvRemoteDiscoveryProtocol.KEY_REQUEST, asked.id) })
            }

            TvPairingAsk.Busy -> {
                logger.info { "Pairing request from \"$device\" refused: another device is pairing" }
                json(buildJsonObject { put(TvRemoteDiscoveryProtocol.KEY_STATE, TvRemoteDiscoveryProtocol.STATE_BUSY) })
            }
        }
    }

    /** [TvRemoteDiscoveryProtocol.PATH_PAIR_CODE]: 手机交它输的配对码; 对了带上控制台的 token. */
    fun code(request: LanHttpRequest): LanHttpResponse {
        val id = request.param(TvRemoteDiscoveryProtocol.PARAM_REQUEST) ?: return LanHttpResponse.status(400, "Bad Request")
        val code = request.param(TvRemoteDiscoveryProtocol.PARAM_CODE)?.take(MAX_CODE_LENGTH) ?: return LanHttpResponse.status(400, "Bad Request")
        return json(
            buildJsonObject {
                when (val submitted = book.submit(id, code)) {
                    TvPairingSubmit.Allowed -> {
                        logger.info { "Pairing code accepted" }
                        put(TvRemoteDiscoveryProtocol.KEY_STATE, TvPairingState.Allowed.code)
                        TvRemoteControl.consolePath()?.trim('/')?.let { put(TvRemoteDiscoveryProtocol.KEY_TOKEN, it) }
                    }

                    TvPairingSubmit.Wrong -> {
                        logger.info { "Pairing code refused: wrong code" }
                        put(TvRemoteDiscoveryProtocol.KEY_STATE, TvRemoteDiscoveryProtocol.STATE_WRONG)
                    }

                    is TvPairingSubmit.Wait -> {
                        put(TvRemoteDiscoveryProtocol.KEY_STATE, TvRemoteDiscoveryProtocol.STATE_WAIT)
                        put(TvRemoteDiscoveryProtocol.KEY_RETRY_AFTER, submitted.millis)
                    }

                    is TvPairingSubmit.Ended -> {
                        put(TvRemoteDiscoveryProtocol.KEY_STATE, submitted.state.code)
                        // 已经配上 (上一次交码的回包丢了、手机重交): 同样带上 token, 手机拿着就能连
                        if (submitted.state == TvPairingState.Allowed) {
                            TvRemoteControl.consolePath()?.trim('/')?.let { put(TvRemoteDiscoveryProtocol.KEY_TOKEN, it) }
                        }
                    }
                }
            },
        )
    }

    /** [TvRemoteDiscoveryProtocol.PATH_PAIR_RESULT]: 请求还在不在; 还在等时说电视上的 Izuko 在不在前台 (配对码看不看得到). */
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

    /** 电视上取消了 [id] 那一个. */
    fun cancelOnTv(id: String) {
        book.cancelOnTv(id)
        logger.info { "Pairing cancelled on this device" }
    }

    private fun LanHttpRequest.param(name: String): String? =
        query.split('&').firstOrNull { it.substringBefore('=') == name }
            ?.substringAfter('=', "")
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }

    private fun json(obj: JsonObject): LanHttpResponse =
        LanHttpResponse.bytes(obj.toString().toByteArray(), "application/json; charset=utf-8")

    private const val MAX_CLIENT_LENGTH = 64
    private const val MAX_NAME_LENGTH = 40
    private const val MAX_CODE_LENGTH = 8
}

/**
 * 有设备请求第一次连接时 (见 [RemotePairing]) 整屏 ([AniFullScreenDialog]) 显示配对码, 同 AirPlay: 上面是谁在请求连接, 中间是大号的 4 位码 (每分钟换一个, 换的时候淡入),
 * 手机报了 Bangumi 账号时写一行是不是跟这台设备同一个账号 (只是提示), 下面说连上后它能做什么, 只有「取消」(焦点在它上面, 按返回也算取消).
 * 手机上输对了、撤回了、5 分钟没配上, 这一屏自己收起. 挂在 TV 根组合上.
 */
@Composable
fun TvRemotePairingHost() {
    val request by RemotePairing.book.pending.collectAsState()
    val current = request ?: return
    // 到点换码、到点收起
    // 这一次配对结束 (这一页收起) 时撤掉它叫到前台时留的补拉 (见 TvRemoteControl.endPairingFront)
    DisposableEffect(current.id) { onDispose { TvRemoteControl.endPairingFront() } }
    LaunchedEffect(current.id) {
        while (true) {
            val next = RemotePairing.book.tick() ?: break
            delay(next.coerceAtLeast(1))
        }
    }
    // 这台设备登着哪个 Bangumi 账号 (本地用户、没登录为 null)
    val selfAccount by produceState<Int?>(null) {
        value = GlobalKoin.getOrNull<TvSyncStore>()?.identity()?.bangumiId
    }
    val onCancel = { RemotePairing.cancelOnTv(current.id) }
    AniFullScreenDialog(onDismissRequest = onCancel) {
        val scheme = MaterialTheme.colorScheme
        Column(
            Modifier.fillMaxSize().padding(48.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(Lang.tv_remote_pair_title, current.device),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(36.dp))
            Crossfade(current.code, label = "pairing code") { code ->
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    for (digit in code) {
                        Text(
                            digit.toString(),
                            style = MaterialTheme.typography.displayLarge.copy(
                                fontSize = 112.sp,
                                lineHeight = 120.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                            ),
                        )
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
            Text(
                stringResource(Lang.tv_remote_pair_code_hint),
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onBackground.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
            )
            val accountName = current.accountName
            val accountLine = when {
                current.accountId != null && current.accountId == selfAccount -> stringResource(Lang.tv_remote_pair_same_account)
                accountName != null -> stringResource(Lang.tv_remote_pair_other_account, accountName)
                else -> null
            }
            if (accountLine != null) {
                Spacer(Modifier.height(10.dp))
                Text(accountLine, style = MaterialTheme.typography.titleSmall, color = scheme.primary, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(Lang.tv_remote_pair_message),
                Modifier.widthIn(max = 640.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onBackground.copy(alpha = 0.6f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(40.dp))
            // 弹窗是独立窗口, 不指定的话遥控器上焦点不在任何按钮上
            AniFocusActionButton(onClick = onCancel, modifier = Modifier.tvWindowInitialFocus()) {
                Text(stringResource(Lang.tv_remote_pair_cancel), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
