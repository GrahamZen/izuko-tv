/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import me.him188.ani.app.data.models.preference.BangumiEndpointSettings
import me.him188.ani.app.data.models.preference.BangumiRouteKind
import me.him188.ani.app.ui.remote.RemoteBangumiRoutes.Outcome
import me.him188.ani.app.ui.settings.tv.BangumiRouteState
import me.him188.ani.app.ui.settings.tv.BangumiRouteSwitch
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 控制台「Bangumi 连接方式」卡片 ([RemoteBangumiRoutes]): 改一项时直接存、先问还是不许; 卡片在页面里, 该重读的时候都重读. */
class RemoteBangumiRoutesTest {
    private fun state(vararg on: BangumiRouteKind, custom: String = "", loggedIn: Boolean = false, ech: Boolean = true) = BangumiRouteState(
        BangumiEndpointSettings(customBaseUrl = custom, routes = BangumiRouteKind.entries.associate { it.id to (it in on) }),
        mirrors = listOf("mirror.example.com"), loggedIn = loggedIn, echAvailable = ech,
    )

    @Test
    fun `an ordinary route change is saved at once`() {
        val state = state(BangumiRouteKind.ORIGIN, BangumiRouteKind.MIRRORS, loggedIn = true)
        assertEquals(Outcome.Save(), RemoteBangumiRoutes.decide(state, BangumiRouteSwitch.ECH, true, ""))
        assertEquals(Outcome.Save(), RemoteBangumiRoutes.decide(state, BangumiRouteSwitch.MIRRORS, false, ""))
    }

    /** 开着却用不了的 (没填地址的自建、这台设备没有的加密直连) 不算还有线路. */
    @Test
    fun `the last usable route cannot be turned off`() {
        assertEquals(Outcome.LastRoute, RemoteBangumiRoutes.decide(state(BangumiRouteKind.ORIGIN), BangumiRouteSwitch.ORIGIN, false, ""))
        val unusable = state(BangumiRouteKind.ORIGIN, BangumiRouteKind.CUSTOM, BangumiRouteKind.ECH, ech = false)
        assertEquals(Outcome.LastRoute, RemoteBangumiRoutes.decide(unusable, BangumiRouteSwitch.ORIGIN, false, ""))
        assertEquals(Outcome.Save(), RemoteBangumiRoutes.decide(unusable.copy(echAvailable = true), BangumiRouteSwitch.ORIGIN, false, ""))
    }

    @Test
    fun `leaving only mirrors while signed in is saved with the chosen answer`() {
        val state = state(BangumiRouteKind.ORIGIN, BangumiRouteKind.MIRRORS, loggedIn = true)
        fun answer(answer: String) = RemoteBangumiRoutes.decide(state, BangumiRouteSwitch.ORIGIN, false, answer)
        val ask = assertIs<Outcome.Ask>(answer(""))
        assertEquals(listOf("allow", "logout"), ask.question.choices.map { it.first })
        assertEquals(Outcome.Save(allowCredentials = true), answer("allow"))
        assertEquals(Outcome.Save(logout = true), answer("logout"))
        // 另一句问话的答案不算数
        assertIs<Outcome.Ask>(answer("confirm"))
    }

    @Test
    fun `sending credentials through mirrors asks first`() {
        val state = state(BangumiRouteKind.ORIGIN, BangumiRouteKind.MIRRORS)
        fun answer(answer: String) = RemoteBangumiRoutes.decide(state, BangumiRouteSwitch.CREDENTIALS, true, answer)
        val ask = assertIs<Outcome.Ask>(answer(""))
        assertEquals("confirm", ask.question.danger)
        assertIs<Outcome.Ask>(answer("allow"))
        assertEquals(Outcome.Save(), answer("confirm"))
    }

    @Test
    fun `the card is on the page and reloads when routes may have changed`() {
        val page = renderRemoteControlPage(initialTab = "settings", searchFormHtml = "", requestSectionHtml = "")
        assertContains(page, BANGUMI_ROUTES_SCRIPT)
        assertContains(BANGUMI_ROUTES_SCRIPT, "getJson('api/settings/bangumi/routes')")
        assertContains(BANGUMI_ROUTES_SCRIPT, "post('api/settings/bangumi/routes', { key: key, on: on ? '1' : '', answer: answer })")
        // 进设置标签、存了自建镜像的地址、电视上改了线路
        assertContains(page, "if (window.loadBangumiRoutes) window.loadBangumiRoutes();")
        assertContains(page, "if (box === formBoxes.network && window.loadBangumiRoutes) window.loadBangumiRoutes();")
        assertContains(page, "if (lastBgm !== null && window.loadBangumiRoutes) window.loadBangumiRoutes();")
        val keys = REMOTE_I18N_TABLE.map { it.zh }.toSet()
        for (text in bangumiRoutesTexts()) assertTrue(text.zh in keys)
    }
}
