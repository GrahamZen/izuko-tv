/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.backup

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import me.him188.ani.app.data.repository.RepositoryAuthorizationException
import me.him188.ani.app.data.repository.user.TokenSave
import me.him188.ani.app.domain.session.AccessTokenPair
import me.him188.ani.app.domain.session.SessionManager
import me.him188.ani.app.domain.session.auth.OAuthResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 备份里的 Bangumi 登录还能不能用 */
class SettingsBackupLoginTest {
    private var restored: TokenSave? = null
    private val verified = mutableListOf<String>()
    private val refreshed = mutableListOf<String>()

    private fun login(
        verify: suspend () -> Unit = {},
        refresh: suspend () -> OAuthResult = { error("should not refresh") },
    ) = SettingsBackupLogin(
        verify = { verified += it; verify() },
        refresher = SessionManager.SessionRefresher { refreshed += it; refresh() },
        restore = { restored = it },
        clock = { NOW },
    )

    @Test
    fun `a login that Bangumi accepts is restored as it was`() = runTest {
        val save = save(refreshToken = "r")
        assertTrue(login().signIn(save))
        assertEquals(save, restored)
        assertEquals(listOf("b"), verified)
        assertEquals(emptyList(), refreshed)
    }

    @Test
    fun `a revoked token without a refresh token is not restored`() = runTest {
        assertFalse(login(verify = { throw RepositoryAuthorizationException() }).signIn(save()))
        assertNull(restored)
    }

    @Test
    fun `an expired token without a refresh token is not restored`() = runTest {
        assertFalse(login().signIn(save(expiresAt = NOW)))
        assertNull(restored)
        assertEquals(emptyList(), verified)
    }

    @Test
    fun `an expired token is renewed`() = runTest {
        assertTrue(login(refresh = { RENEWED }).signIn(save(refreshToken = "r", expiresAt = NOW)))
        assertEquals(save(token = "b2", refreshToken = "r2", expiresAt = NOW + 100), restored)
        assertEquals(emptyList(), verified)
        assertEquals(listOf("r"), refreshed)
    }

    @Test
    fun `a rejected token with a refresh token is renewed`() = runTest {
        assertTrue(login(verify = { throw RepositoryAuthorizationException() }, refresh = { RENEWED }).signIn(save(refreshToken = "r")))
        assertEquals("b2", restored?.accessTokens?.bangumiAccessToken)
    }

    @Test
    fun `a rejected refresh token is not restored`() = runTest {
        val login = login(verify = { throw RepositoryAuthorizationException() }, refresh = { throw RepositoryAuthorizationException() })
        assertFalse(login.signIn(save(refreshToken = "r")))
        assertNull(restored)
    }

    @Test
    fun `the login is restored as it was when Bangumi cannot be reached`() = runTest {
        for (failure in listOf<suspend () -> Unit>({ throw IOException("offline") }, { awaitCancellation() })) {
            restored = null
            assertTrue(login(verify = failure).signIn(save()))
            assertEquals(save(), restored)
        }
    }

    private fun save(token: String = "b", refreshToken: String? = null, expiresAt: Long = NOW + 1) =
        TokenSave(refreshToken, TokenSave.AccessTokens(token, aniAccessToken = "", expiresAtMillis = expiresAt), loginFlowVersion = 1)

    private companion object {
        const val NOW = 1_790_000_000_000L
        val RENEWED = OAuthResult(AccessTokenPair(aniAccessToken = "", expiresAtMillis = NOW + 100, bangumiAccessToken = "b2"), expiresInSeconds = 1, refreshToken = "r2")
    }
}
