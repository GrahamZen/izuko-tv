/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.ktor

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 哪些地址算局域网 (发请求前要过「本地网络」权限的门), 见 [isLocalNetworkHost] */
class LocalNetworkGateTest {
    @Test
    fun `private and link local addresses are local`() {
        for (host in listOf("10.0.0.19", "172.16.0.1", "172.31.255.254", "192.168.1.157", "169.254.10.2", "fe80::1", "[fd12:3456::1]", "FC00::5")) {
            assertTrue(isLocalNetworkHost(host), host)
        }
    }

    @Test
    fun `mdns and single label names are local`() {
        for (host in listOf("nas.local", "Jellyfin.LOCAL", "nas", "emby")) {
            assertTrue(isLocalNetworkHost(host), host)
        }
    }

    @Test
    fun `public addresses names and this device are not local`() {
        for (host in listOf("api.bgm.tv", "8.8.8.8", "172.32.0.1", "172.15.0.1", "100.64.0.1", "2606:4700::1", "localhost", "127.0.0.1", "::1", "")) {
            assertFalse(isLocalNetworkHost(host), host)
        }
    }
}
