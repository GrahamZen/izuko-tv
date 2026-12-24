/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import me.him188.ani.app.domain.tvremote.TvAppUpdateProgress.Text
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TvRemoteAppUpdateTest {
    /** 一台电视: [state] = null 是连不上 */
    private class FakeTv(var state: TvAppUpdateState?) : TvRemoteAppUpdateApi {
        val calls = mutableListOf<String>()
        var permission: TvRemoteResult = ok("allow it on the TV")
        var install: TvRemoteResult = ok()

        override suspend fun state() = state
        override suspend fun check() = ok().also { calls += "check"; state = state?.copy(checking = true) }
        override suspend fun openPermission() = permission.also { calls += "permission" }
        override suspend fun install(anyway: Boolean) = install.also {
            calls += if (anyway) "install anyway" else "install"
            if (it is TvRemoteResult.Ok) state = state?.copy(phase = "downloading", busy = true, text = "downloading")
        }
    }

    private fun TestScope.open(tv: FakeTv, version: String? = "2.0"): TvRemoteAppUpdate =
        TvRemoteAppUpdate(tv, version).also { update ->
            backgroundScope.launch { update.run() }
            runCurrent()
        }

    private fun TestScope.pass(seconds: Int) {
        advanceTimeBy(seconds * 1000L)
        runCurrent()
    }

    private val TvRemoteAppUpdate.now get() = progress.value
    private fun said(text: String) = Text.FromTv(text)

    @Test
    fun `nothing starts until the button is pressed`() = runTest {
        val tv = FakeTv(TvAppUpdateState(latest = "2.0"))
        val update = open(tv)
        pass(10)
        assertEquals(emptyList(), tv.calls)
        assertEquals(TvAppUpdateProgress(), update.now)
    }

    @Test
    fun `it checks then installs and reports the result after the tv app restarts`() = runTest {
        val tv = FakeTv(TvAppUpdateState())
        val update = open(tv)
        update.update()
        runCurrent()
        assertEquals(listOf("check"), tv.calls)
        assertEquals(TvAppUpdateProgress(Text.Checking, working = true), update.now)

        tv.state = TvAppUpdateState(checked = true, latest = "2.0")
        pass(2)
        assertEquals(listOf("check", "install"), tv.calls)
        assertEquals(TvAppUpdateProgress(said("downloading"), working = true), update.now)

        tv.state = tv.state!!.copy(phase = "preparing", progress = 0.5f, text = "writing")
        pass(1)
        assertEquals(TvAppUpdateProgress(said("writing"), 0.5f, working = true), update.now)

        // 系统关掉 Izuko 完成更新
        tv.state = null
        pass(30)
        assertEquals(TvAppUpdateProgress(Text.TvClosed, working = true), update.now)

        tv.state = TvAppUpdateState()
        pass(2)
        tv.state = TvAppUpdateState(lastOk = true, lastText = "updated to 2.0")
        pass(2)
        assertEquals(TvAppUpdateProgress(said("updated to 2.0")), update.now)
    }

    @Test
    fun `an update already running on the tv is shown right away`() = runTest {
        val tv = FakeTv(TvAppUpdateState(phase = "confirm", text = "confirm on the TV"))
        val update = open(tv)
        assertEquals(TvAppUpdateProgress(said("confirm on the TV"), working = true), update.now)
        tv.state = TvAppUpdateState(phase = "failed", text = "cancelled")
        pass(1)
        assertEquals(TvAppUpdateProgress(said("cancelled"), failed = true), update.now)
        assertEquals(emptyList(), tv.calls)
    }

    @Test
    fun `a version found earlier is checked again once`() = runTest {
        val tv = FakeTv(TvAppUpdateState(checked = true, latest = "1.5"))
        val update = open(tv)
        update.update()
        runCurrent()
        assertEquals(listOf("check"), tv.calls)
        // 检查后仍不是通知说的那一版 (又出了更新的): 装检查到的
        tv.state = TvAppUpdateState(checked = true, latest = "2.1")
        pass(1)
        assertEquals(listOf("check", "install"), tv.calls)
    }

    @Test
    fun `a failed check gives the reason and can be tried again`() = runTest {
        val tv = FakeTv(TvAppUpdateState())
        val update = open(tv)
        update.update()
        runCurrent()
        tv.state = TvAppUpdateState(checked = true, checkError = "no network")
        pass(1)
        assertEquals(TvAppUpdateProgress(said("no network"), failed = true), update.now)

        update.update()
        runCurrent()
        assertEquals(listOf("check", "check"), tv.calls)
        tv.state = TvAppUpdateState(checked = true)
        pass(1)
        assertEquals(TvAppUpdateProgress(Text.UpToDate, failed = true), update.now)
    }

    @Test
    fun `it waits for the permission and goes on after the tv app restarts`() = runTest {
        val tv = FakeTv(TvAppUpdateState(canInstall = false, latest = "2.0"))
        val update = open(tv)
        update.update()
        runCurrent()
        assertEquals(listOf("permission"), tv.calls)
        // 按钮还能按: 授权页被关掉时再打开一次
        assertEquals(TvAppUpdateProgress(said("allow it on the TV")), update.now)
        update.update()
        runCurrent()
        assertEquals(listOf("permission", "permission"), tv.calls)

        // 系统关掉 Izuko: 请用户重新打开
        tv.state = null
        pass(60)
        assertEquals(TvAppUpdateProgress(Text.TvClosed, working = true), update.now)

        // 回来了还没允许: 说的还是去哪里允许
        tv.state = TvAppUpdateState(canInstall = false, latest = "2.0")
        pass(2)
        assertEquals(TvAppUpdateProgress(said("allow it on the TV")), update.now)
        assertEquals(listOf("permission", "permission"), tv.calls)

        tv.state = TvAppUpdateState()
        pass(2)
        assertEquals("check", tv.calls.last())
        tv.state = TvAppUpdateState(checked = true, latest = "2.0")
        pass(1)
        assertEquals("install", tv.calls.last())
    }

    @Test
    fun `a tv without the permission page installs anyway`() = runTest {
        val tv = FakeTv(TvAppUpdateState(canInstall = false, latest = "2.0"))
        tv.permission = TvRemoteResult.Rejected("no such page")
        open(tv).update()
        runCurrent()
        assertEquals(listOf("permission", "install anyway"), tv.calls)
    }

    @Test
    fun `a refusal and an unreachable tv end with the reason`() = runTest {
        val tv = FakeTv(TvAppUpdateState(latest = "2.0"))
        tv.install = TvRemoteResult.Rejected("busy")
        val update = open(tv)
        update.update()
        runCurrent()
        assertEquals(TvAppUpdateProgress(said("busy"), failed = true), update.now)

        tv.state = null
        update.update()
        pass(10)
        assertEquals(TvAppUpdateProgress(Text.Unreachable, failed = true), update.now)
    }

    @Test
    fun `the answer of the tv is read`() {
        val state = TvAppUpdateState.parse(
            Json.parseToJsonElement(
                """{"ok":true,"current":"1.0","canInstall":false,"checking":false,"checked":true,"latest":{"name":"2.0","notes":["a"]},
                   "job":{"phase":"downloading","busy":true,"progress":0.25,"text":"38 MB"},"last":{"ok":false,"text":"not installed"}}""",
            ).jsonObject,
        )
        val expected = TvAppUpdateState(
            canInstall = false, checked = true, latest = "2.0", phase = "downloading", busy = true, progress = 0.25f, text = "38 MB",
            lastText = "not installed",
        )
        assertEquals(expected, state)
        assertTrue(state.running)
        assertEquals(TvAppUpdateState(), TvAppUpdateState.parse(JsonObject(emptyMap())))
    }

    private companion object {
        fun ok(message: String = "") = TvRemoteResult.Ok(JsonObject(mapOf("message" to JsonPrimitive(message))))
    }
}
