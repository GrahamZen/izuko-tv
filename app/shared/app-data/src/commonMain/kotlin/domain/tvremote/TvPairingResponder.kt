/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * 第一次连接 (配对码) 被连的那一头答三个接口: 别的设备在局域网里找到这台, 不带 token 发起请求, 这里整屏显示一个 4 位配对码, 对方输对了才交出 token。
 * 记录、换码、过期与输错后的间隔在 [book], 接口的样子见 [TvRemoteDiscoveryProtocol], 设计见 docs/contributing/code/tv-rediscovery.md「第一次连接」。
 *
 * 三个接口都不阻塞: 对方每秒问一次请求还在不在, 输满 4 位交一次码。参数经 `param` 取 (解过码的, 没有为 null); 返回 null = 参数不对。
 *
 * @param token 配上以后交出去的
 * @param inForeground 配对码此刻看不看得见
 * @param onAsked 有设备新发起了一次
 */
class TvPairingResponder(
    val book: TvPairingBook,
    private val token: () -> String?,
    private val inForeground: () -> Boolean,
    private val onAsked: () -> Unit = {},
) {
    /** [TvRemoteDiscoveryProtocol.PATH_PAIR]: 发起 (或带 `cancel=1` 撤回) */
    @OptIn(ExperimentalUuidApi::class)
    fun ask(param: (String) -> String?): JsonObject? {
        val client = param(TvRemoteDiscoveryProtocol.PARAM_CLIENT)?.take(MAX_CLIENT_LENGTH)?.ifBlank { null } ?: return null
        if (param(TvRemoteDiscoveryProtocol.PARAM_CANCEL) == "1") {
            book.cancel(client)
            logger.info { "Pairing request withdrawn by the phone" }
            return stateOf(TvPairingState.Denied.code)
        }
        val device = param(TvRemoteDiscoveryProtocol.PARAM_DEVICE)?.trim()?.take(MAX_NAME_LENGTH)?.ifBlank { null } ?: "?"
        val accountId = param(TvRemoteDiscoveryProtocol.PARAM_ACCOUNT_ID)?.toIntOrNull()
        val accountName = param(TvRemoteDiscoveryProtocol.PARAM_ACCOUNT_NAME)?.trim()?.take(MAX_NAME_LENGTH)?.ifBlank { null }
        return when (val asked = book.ask(client, device, accountId, accountName) { Uuid.random().toString() }) {
            is TvPairingAsk.Asked -> {
                logger.info { "Pairing requested by \"$device\"" }
                onAsked()
                buildJsonObject { put(TvRemoteDiscoveryProtocol.KEY_REQUEST, asked.id) }
            }

            TvPairingAsk.Busy -> {
                logger.info { "Pairing request from \"$device\" refused: another device is pairing" }
                stateOf(TvRemoteDiscoveryProtocol.STATE_BUSY)
            }
        }
    }

    /** [TvRemoteDiscoveryProtocol.PATH_PAIR_CODE]: 对方交它输的配对码; 对了带上 token */
    fun code(param: (String) -> String?): JsonObject? {
        val id = param(TvRemoteDiscoveryProtocol.PARAM_REQUEST) ?: return null
        val code = param(TvRemoteDiscoveryProtocol.PARAM_CODE)?.take(MAX_CODE_LENGTH) ?: return null
        return when (val submitted = book.submit(id, code)) {
            TvPairingSubmit.Allowed -> {
                logger.info { "Pairing code accepted" }
                stateOf(TvPairingState.Allowed.code) { putToken() }
            }

            TvPairingSubmit.Wrong -> {
                logger.info { "Pairing code refused: wrong code" }
                stateOf(TvRemoteDiscoveryProtocol.STATE_WRONG)
            }

            is TvPairingSubmit.Wait ->
                stateOf(TvRemoteDiscoveryProtocol.STATE_WAIT) { put(TvRemoteDiscoveryProtocol.KEY_RETRY_AFTER, submitted.millis) }

            // 已经配上 (上一次交码的回包丢了、对方重交): 同样带上 token, 拿着就能连
            is TvPairingSubmit.Ended -> stateOf(submitted.state.code) { if (submitted.state == TvPairingState.Allowed) putToken() }
        }
    }

    /** [TvRemoteDiscoveryProtocol.PATH_PAIR_RESULT]: 请求还在不在; 还在等时说这台上的 Izuko 在不在前台 (配对码看不看得到) */
    fun result(param: (String) -> String?): JsonObject? {
        val state = book.result(param(TvRemoteDiscoveryProtocol.PARAM_REQUEST) ?: return null)
        return stateOf(state.code) {
            when (state) {
                TvPairingState.Allowed -> putToken()
                TvPairingState.Waiting -> put(TvRemoteDiscoveryProtocol.KEY_AWAY, !inForeground())
                else -> {}
            }
        }
    }

    /** 这台上取消了 [id] 那一个 */
    fun cancelHere(id: String) {
        book.cancelOnTv(id)
        logger.info { "Pairing cancelled on this device" }
    }

    private fun stateOf(state: String, more: JsonObjectBuilder.() -> Unit = {}): JsonObject = buildJsonObject {
        put(TvRemoteDiscoveryProtocol.KEY_STATE, state)
        more()
    }

    private fun JsonObjectBuilder.putToken() {
        token()?.let { put(TvRemoteDiscoveryProtocol.KEY_TOKEN, it) }
    }

    private companion object {
        val logger = logger<TvPairingResponder>()

        const val MAX_CLIENT_LENGTH = 64
        const val MAX_NAME_LENGTH = 40
        const val MAX_CODE_LENGTH = 8
    }
}
