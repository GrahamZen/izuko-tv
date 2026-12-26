/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.debugconsole

import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveRegistry
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveService
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.remote.socket.LanSocketRequest
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

/**
 * 网盘的登录, 给没有安卓 Web 控制台的平台 (iOS) 在开发机上测网盘用 (例如 `api/debug/drive-speed` 要一个登着的网盘):
 * - `api/debug/drives`: 配好的网盘与各自的登录情况 (昵称、档位), 不回 Cookie;
 * - `api/debug/drive-cookie` (`drive` 网盘 id, `cookie` 登录后的整段 Cookie): 用这段 Cookie 登录, 同 Web 控制台的 `api/drive/cookie`.
 *   Cookie 照常经混淆存进设置 (同扫码登录), 回应与日志里都不出现.
 */
internal object DebugConsoleDriveLogin {
    private val registry: CloudDriveRegistry get() = GlobalKoin.get()

    suspend fun drives(): JsonObject = status(ok = true, message = "")

    suspend fun loginWithCookie(request: LanSocketRequest): JsonObject {
        val driveId = request.params["drive"].orEmpty()
        val cookie = request.params["cookie"].orEmpty()
        if (cookie.isBlank()) return status(ok = false, message = "give cookie")
        val service = configured().firstOrNull { it.driveId == driveId }
            ?: return status(ok = false, message = "no drive $driveId")
        return try {
            service.loginWithCookie(cookie)
            status(ok = true, message = "signed in to $driveId")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // 异常信息里不会有 Cookie 的值 (loginWithCookie 只说缺了哪几项)
            status(ok = false, message = DebugConsoleProbes.describe(e))
        }
    }

    private suspend fun configured(): List<CloudDriveService> =
        registry.drives.value ?: withTimeoutOrNull(LOAD_TIMEOUT) { registry.drives.filterNotNull().first() } ?: emptyList()

    private suspend fun status(ok: Boolean, message: String): JsonObject {
        val drives = configured().map { it to it.account.first() }
        return buildJsonObject {
            put("ok", ok)
            put("message", message)
            putJsonArray("drives") {
                for ((service, account) in drives) {
                    addJsonObject {
                        put("id", service.driveId)
                        put("loggedIn", account.isLoggedIn)
                        put("nickname", account.nickname)
                        put("tier", account.tier)
                    }
                }
            }
        }
    }

    private val LOAD_TIMEOUT = 10.seconds
}
