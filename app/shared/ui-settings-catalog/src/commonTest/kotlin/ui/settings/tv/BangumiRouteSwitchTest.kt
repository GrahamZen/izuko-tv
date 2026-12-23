/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import me.him188.ani.app.data.models.preference.BangumiEndpointSettings
import me.him188.ani.app.data.models.preference.BangumiRouteKind
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_network_bangumi_mirror_credentials_off_title
import me.him188.ani.app.ui.lang.settings_network_bangumi_mirror_credentials_risk_title
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 「Bangumi 连接方式」的各个开关 ([BangumiRouteSwitch]): 什么时候列出来, 拨之前要问什么. */
class BangumiRouteSwitchTest {
    private fun state(vararg on: BangumiRouteKind, custom: String = "", loggedIn: Boolean = false, ech: Boolean = true, credentials: Boolean = false) =
        BangumiRouteState(
            BangumiEndpointSettings(
                customBaseUrl = custom,
                allowCredentialsViaMirror = credentials,
                routes = BangumiRouteKind.entries.associate { it.id to (it in on) },
            ),
            mirrors = listOf("mirror.example.com"), loggedIn = loggedIn, echAvailable = ech,
        )

    private fun visible(state: BangumiRouteState) = BangumiRouteSwitch.entries.filter { it.isVisible(state) }

    @Test
    fun `switches that cannot work here are not listed`() {
        assertEquals(
            listOf(BangumiRouteSwitch.ORIGIN, BangumiRouteSwitch.MIRRORS),
            visible(state(BangumiRouteKind.ORIGIN, ech = false)),
        )
        assertEquals(
            BangumiRouteSwitch.entries.toList(),
            visible(state(BangumiRouteKind.MIRRORS, custom = "bangumi.example.com")),
        )
    }

    @Test
    fun `turning a route changes only that route`() {
        val before = state(BangumiRouteKind.ORIGIN, BangumiRouteKind.MIRRORS).settings
        val after = BangumiRouteSwitch.ORIGIN.turned(before, false)
        assertEquals(listOf(BangumiRouteKind.MIRRORS), BangumiRouteKind.entries.filter { after.isEnabled(it) })
        assertFalse(after.allowCredentialsViaMirror)
        assertTrue(BangumiRouteSwitch.CREDENTIALS.turned(before, true).allowCredentialsViaMirror)
    }

    @Test
    fun `leaving only mirrors while signed in needs consent`() {
        val signedIn = state(BangumiRouteKind.ORIGIN, BangumiRouteKind.MIRRORS, loggedIn = true)
        assertTrue(BangumiRouteSwitch.ORIGIN.needsMirrorConsent(signedIn, false))
        assertFalse(BangumiRouteSwitch.ORIGIN.needsMirrorConsent(signedIn.copy(loggedIn = false), false))
        // 还有别的线路带得了凭证
        val withEch = state(BangumiRouteKind.ORIGIN, BangumiRouteKind.ECH, BangumiRouteKind.MIRRORS, loggedIn = true)
        assertFalse(BangumiRouteSwitch.ORIGIN.needsMirrorConsent(withEch, false))
        // 加密直连开着, 但这台设备用不了
        assertTrue(BangumiRouteSwitch.ORIGIN.needsMirrorConsent(withEch.copy(echAvailable = false), false))
    }

    @Test
    fun `credentials through mirrors are confirmed before they change`() {
        val state = state(BangumiRouteKind.ORIGIN, BangumiRouteKind.MIRRORS, loggedIn = true)
        assertEquals(
            tvText(Lang.settings_network_bangumi_mirror_credentials_risk_title),
            BangumiRouteSwitch.CREDENTIALS.confirm(state, true)?.title,
        )
        assertNull(BangumiRouteSwitch.CREDENTIALS.confirm(state, false))
        // 登录着又只剩镜像时关掉, 登录后的请求都会失败
        val onlyMirrors = state(BangumiRouteKind.MIRRORS, loggedIn = true, credentials = true)
        assertEquals(
            tvText(Lang.settings_network_bangumi_mirror_credentials_off_title),
            BangumiRouteSwitch.CREDENTIALS.confirm(onlyMirrors, false)?.title,
        )
        assertNull(BangumiRouteSwitch.MIRRORS.confirm(state, false))
    }
}
