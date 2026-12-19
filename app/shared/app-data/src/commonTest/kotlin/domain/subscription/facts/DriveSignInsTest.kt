/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.domain.subscription.facts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.preference.CloudDriveAccount
import kotlin.test.Test
import kotlin.test.assertEquals

/** J3a 网盘登录着没有: 没登录、登录过期的不查不等; 登录上了补查一次 */
class DriveSignInsTest {
    /** 没有配置的网盘不在里面 */
    private val accounts = MutableStateFlow(mapOf("a" to CloudDriveAccount(), "b" to CloudDriveAccount(cookie = "b1")))
    private val expired = MutableStateFlow(emptySet<String>())
    private val signIns = DriveSignIns({ id -> accounts.map { it[id] } }, expired)
    private var signedIn = 0

    private fun TestScope.collectSignIns() {
        backgroundScope.launch { signIns.signIns(setOf("a", "b", "gone")).collect { signedIn++ } }
        runCurrent()
    }

    private fun TestScope.login(driveId: String, cookie: String) {
        accounts.value += driveId to CloudDriveAccount(cookie = cookie)
        runCurrent()
    }

    @Test
    fun `a drive without an account or with an expired login is signed out`() = runTest {
        assertEquals(setOf("a"), signIns.signedOut(setOf("a", "b", "gone")).first())
        expired.value = setOf("b")
        assertEquals(setOf("a", "b"), signIns.signedOut(setOf("a", "b", "gone")).first())
        assertEquals(emptySet(), signIns.signedOut(emptySet()).first())
    }

    @Test
    fun `signing in is told once and a changed cookie of a signed in drive is not`() = runTest {
        collectSignIns()
        assertEquals(0, signedIn, "收集时已经登录着的不算")
        login("a", "a1")
        assertEquals(1, signedIn)
        login("a", "a2")
        login("b", "b2")
        assertEquals(1, signedIn)
        // 退出再登录又算一次
        accounts.value += "a" to CloudDriveAccount()
        runCurrent()
        login("a", "a3")
        assertEquals(2, signedIn)
    }

    @Test
    fun `an expired drive is told when it signs in again and not when another account changes`() = runTest {
        collectSignIns()
        expired.value = setOf("b")
        runCurrent()
        // 别的网盘的账号变了: 查询中心放开挡着的再试, 又说过期
        login("a", "a1")
        assertEquals(1, signedIn)
        expired.value = emptySet()
        runCurrent()
        expired.value = setOf("b")
        runCurrent()
        assertEquals(1, signedIn)
        // 重新登录: 账号先变、过期的记号后去掉
        login("b", "b2")
        assertEquals(1, signedIn, "过期的记号还在: 这时补查问不到它")
        expired.value = emptySet()
        runCurrent()
        assertEquals(2, signedIn)
    }
}
