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
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * 扫码从别的设备取设置: 只认局域网里控制台的地址 (后面跟的页面去掉); 取到内容、二维码失效、连不上分得清.
 */
class SettingsBackupFromDeviceTest {
    /** 取的时候有超时: runTest 的虚拟时间在等请求时会直接跳到超时, 换到真实时间上跑 */
    private suspend fun fetchOnRealTime(root: String, client: HttpClient) =
        withContext(Dispatchers.Default) { SettingsBackupFromDevice.fetch(root, client) }

    @Test
    fun `console addresses on the local network are recognized`() {
        assertEquals("http://192.168.1.5:8790/abcd2345ef/", SettingsBackupFromDevice.consoleRootOf("http://192.168.1.5:8790/abcd2345ef/"))
        // 电视上别的二维码在控制台地址后面接页面
        assertEquals("http://10.0.0.19:8790/abcd2345ef/", SettingsBackupFromDevice.consoleRootOf(" http://10.0.0.19:8790/abcd2345ef/#set-migrate\n"))
        assertEquals("http://10.0.0.19:8790/abcd2345ef/", SettingsBackupFromDevice.consoleRootOf("http://10.0.0.19:8790/abcd2345ef/search?q=1"))
        assertEquals("192.168.1.5:8790", SettingsBackupFromDevice.hostOf("http://192.168.1.5:8790/abcd2345ef/"))
    }

    @Test
    fun `other codes are not taken for a console`() {
        assertNull(SettingsBackupFromDevice.consoleRootOf("https://example.com/abcd2345ef"))
        assertNull(SettingsBackupFromDevice.consoleRootOf("http://192.168.1.5:8790/"))
        assertNull(SettingsBackupFromDevice.consoleRootOf("http://192.168.1.5:8790/login"))
        assertNull(SettingsBackupFromDevice.consoleRootOf("some text"))
    }

    @Test
    fun `the exported backup is taken from the console`() = runTest {
        var requested: String? = null
        val client = HttpClient(MockEngine { request ->
            requested = request.url.toString()
            respond("""{"ok":true,"content":"{\"danmakuEnabled\":true}"}""")
        }) { expectSuccess = true }
        val result = fetchOnRealTime("http://192.168.1.5:8790/abcd2345ef/", client)
        assertEquals("http://192.168.1.5:8790/abcd2345ef/api/settings/backup/export", requested)
        assertIs<SettingsBackupFromDevice.Result.Success>(result)
        assertEquals("""{"danmakuEnabled":true}""", result.content)
    }

    @Test
    fun `an expired code or an answer without a backup is rejected`() = runTest {
        val notFound = HttpClient(MockEngine { respond("", HttpStatusCode.NotFound) }) { expectSuccess = true }
        assertEquals(SettingsBackupFromDevice.Result.Rejected, fetchOnRealTime("http://192.168.1.5:8790/abcd2345ef/", notFound))
        val empty = HttpClient(MockEngine { respond("""{"ok":true}""") }) { expectSuccess = true }
        assertEquals(SettingsBackupFromDevice.Result.Rejected, fetchOnRealTime("http://192.168.1.5:8790/abcd2345ef/", empty))
    }

    @Test
    fun `a device that cannot be reached is told apart`() = runTest {
        val down = HttpClient(MockEngine { throw IOException("connect failed") }) { expectSuccess = true }
        assertEquals(SettingsBackupFromDevice.Result.Unreachable, fetchOnRealTime("http://192.168.1.5:8790/abcd2345ef/", down))
    }
}
