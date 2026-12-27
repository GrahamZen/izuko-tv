/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import me.him188.ani.app.domain.tvremote.TV_SYNC_FIELD
import me.him188.ani.app.domain.tvremote.TvSyncLogin
import me.him188.ani.app.domain.tvremote.TvSyncLoginResponder
import me.him188.ani.app.domain.tvremote.TvSyncResponder
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.foundation.tv.TvInterfaceModeGate
import org.koin.mp.KoinPlatform

/**
 * Web 控制台里「手机与电视同步」的两个接口 `api/sync` 与 `api/sync/items` (docs/contributing/code/tv-sync.md「接口」)、互相记住的 `api/sync/device`、帮忙登录的 `api/sync/login`, 怎么答在 [TvSyncResponder]。
 * 因此整部都删了的番同网页控制台删一部那样记「删到哪一刻」([RemoteHistory.hideDeletedBySync])。
 */
internal object RemoteSync {
    val responder: TvSyncResponder by lazy {
        val koin = KoinPlatform.getKoin()
        TvSyncResponder(
            store = { koin.get() },
            items = { koin.get() },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            picksHere = { TvInterfaceModeGate.isTabletMode(koin.get<Context>()) },
            link = { koin.get() },
            login = TvSyncLoginResponder(account = { koin.get() }),
            onSubjectsDeleted = RemoteHistory::hideDeletedBySync,
        )
    }

    fun maxBodyBytes(path: String): Long? = if (path in TvSyncResponder.PATHS) TvSyncResponder.MAX_BODY_BYTES.toLong() else null

    /** `api/sync/items`; 方法不对时 null */
    fun handleItems(request: LanHttpRequest): JsonObject? = handle(request) { responder.answerItems(it) }

    /** `api/sync/device`; 方法不对时 null */
    fun handlePeer(request: LanHttpRequest): JsonObject? = handle(request) { responder.peers.answer(it) }

    /** [TvSyncLogin.PATH]; 方法不对时 null */
    fun handleLogin(request: LanHttpRequest): JsonObject? = handle(request) { responder.login.answer(it) }

    /** `api/sync`; 方法不对时 null */
    fun handle(request: LanHttpRequest): JsonObject? = handle(request) { responder.answer(it) }

    private fun handle(request: LanHttpRequest, answer: suspend (data: String?) -> JsonObject): JsonObject? {
        if (request.method != "POST") return null
        val data = request.formFields()[TV_SYNC_FIELD]
        return runBlocking(Dispatchers.IO) { answer(data) }
    }
}
