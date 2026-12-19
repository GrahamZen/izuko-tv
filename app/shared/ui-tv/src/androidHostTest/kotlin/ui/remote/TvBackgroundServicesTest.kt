/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 后台运行时要不要起常驻服务、能不能再起 BT 服务 */
class TvBackgroundServicesTest {
    private val android11 = 30
    private val android12 = 31

    @Test
    fun `the wake alarm starts the keep-alive service only with background running on and up to Android 11`() {
        assertTrue(TvBackgroundServices.startsKeepAliveOnWake(keepAliveEnabled = true, sdkInt = android11))
        assertFalse(TvBackgroundServices.startsKeepAliveOnWake(keepAliveEnabled = false, sdkInt = android11))
        // 12 起后台起不了前台服务: 只在界面在前台时起
        assertFalse(TvBackgroundServices.startsKeepAliveOnWake(keepAliveEnabled = true, sdkInt = android12))
        // 开机广播里系统允许起前台服务, 只看开没开后台运行
        assertTrue(TvBackgroundServices.startsKeepAliveOnBoot(keepAliveEnabled = true))
        assertFalse(TvBackgroundServices.startsKeepAliveOnBoot(keepAliveEnabled = false))
    }

    @Test
    fun `the torrent service is started again in the background only up to Android 11 while the keep-alive service runs`() {
        assertTrue(TvBackgroundServices.startsBtServiceNow(android11, keepAliveRunning = true, inForeground = false))
        assertFalse(TvBackgroundServices.startsBtServiceNow(android11, keepAliveRunning = false, inForeground = false))
        assertFalse(TvBackgroundServices.startsBtServiceNow(android12, keepAliveRunning = true, inForeground = false))
        // 界面在前台时哪个版本都能起
        assertTrue(TvBackgroundServices.startsBtServiceNow(android12, keepAliveRunning = false, inForeground = true))
        assertTrue(TvBackgroundServices.startsBtServiceNow(android11, keepAliveRunning = false, inForeground = true))
    }
}
