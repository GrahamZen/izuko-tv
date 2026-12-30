/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.user

import io.ktor.client.HttpClient
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.him188.ani.app.domain.backup.SettingsBackup
import me.him188.ani.app.domain.media.isPublicHttpUrl
import me.him188.ani.utils.ktor.createDefaultHttpClient
import kotlin.time.Duration.Companion.seconds

/**
 * 从别的设备取设置备份: 扫那台设备 (电视、平板) 上 Web 控制台的二维码, 照控制台「导出设置」取一份 ([EXPORT_PATH]),
 * 内容同导出的文件, 交给设置页列出来勾选 (见 [SettingsBackup.open]). 控制台地址里的 token 就是授权, 只用这一次、不存.
 * 连的是局域网地址, 用不带应用代理设置的客户端.
 */
object SettingsBackupFromDevice {
    /** 控制台导出设置备份的路径 (接在 `http://IP:端口/token/` 后面), 同 ui-tv 的 RemoteSettingsBackup.EXPORT_PATH */
    const val EXPORT_PATH = "api/settings/backup/export"

    sealed interface Result {
        /** 取到了: [content] 同导出的设置备份文件 */
        class Success(val content: String) : Result

        /** 连不上: 不在同一个网络, 或那台设备上没开着 */
        data object Unreachable : Result

        /** 连上了但没给备份: 二维码已失效 (控制台地址重置过), 或那台设备上的版本没有这个接口 */
        data object Rejected : Result
    }

    /**
     * 二维码里的文字是 Web 控制台的地址时, 整理成 `http://IP:端口/token/` (后面跟的页面、`#` 片段都去掉); 不是时为 null.
     * 控制台只在局域网里: 公网地址不认, 扫到普通网址的码不会去请求它.
     */
    fun consoleRootOf(text: String): String? {
        val match = URL_PATTERN.find(text.trim()) ?: return null
        val (scheme, hostPort, token) = match.destructured
        if (!TOKEN_PATTERN.matches(token)) return null
        val root = "$scheme://$hostPort/$token/"
        return root.takeUnless { isPublicHttpUrl(it) }
    }

    /** 主机部分 (`IP:端口`), 给提示里写「从哪台设备」 */
    fun hostOf(root: String): String = URL_PATTERN.find(root)?.groupValues?.get(2) ?: root

    /** 从 [root] (见 [consoleRootOf]) 取一份设置备份. */
    suspend fun fetch(root: String): Result {
        val client = createDefaultHttpClient(bare = true)
        try {
            return fetch(root, client)
        } finally {
            client.close()
        }
    }

    internal suspend fun fetch(root: String, client: HttpClient): Result {
        val body = try {
            withTimeout(FETCH_TIMEOUT) { client.get(root + EXPORT_PATH).bodyAsText() }
        } catch (e: ResponseException) {
            return Result.Rejected
        } catch (e: TimeoutCancellationException) {
            return Result.Unreachable
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result.Unreachable
        }
        val content = try {
            (Json.parseToJsonElement(body) as? JsonObject)?.get("content")?.jsonPrimitive?.content
        } catch (e: Exception) {
            null
        }
        return if (content.isNullOrBlank()) Result.Rejected else Result.Success(content)
    }

    private val FETCH_TIMEOUT = 15.seconds

    /** `http(s)://主机[:端口]/token`, token 后面可以跟别的路径、查询串、`#` 片段 */
    private val URL_PATTERN = Regex("""^(https?)://([^/\s?#]+)/([^/\s?#]+)""")

    /** 控制台 token 是 10 个小写字母与数字 (见 ui-foundation 的 LanHttpServer.generateToken); 放宽一点, 别的码 (网盘登录、网址) 的路径一般不像它 */
    private val TOKEN_PATTERN = Regex("""[a-z0-9]{8,32}""")
}
