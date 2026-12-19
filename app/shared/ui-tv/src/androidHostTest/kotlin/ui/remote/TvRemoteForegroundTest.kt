/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Web 控制台认的「Izuko 在电视前台」(见 [TrackTvRemoteForeground]): 有一份界面开着就算在前台. */
class TvRemoteForegroundTest {
    @AfterTest
    fun tearDown() {
        repeat(3) { TvRemoteControl.pageStopped() }
    }

    @Test
    fun `an old page stopping after a new one started keeps the app in the foreground`() {
        // 换人重启的新进程里主界面开了两份 (中转页的兜底与落地页各开一次), 第二份清掉第一份
        TvRemoteControl.pageStarted()
        TvRemoteControl.pageStarted()
        TvRemoteControl.pageStopped()
        assertTrue(TvRemoteControl.isTvForeground(), "第二份还开着")
        TvRemoteControl.pageStopped()
        assertFalse(TvRemoteControl.isTvForeground(), "都停了才算不在前台")
    }

    @Test
    fun `a stop without a start does not count below zero`() {
        TvRemoteControl.pageStopped()
        TvRemoteControl.pageStarted()
        assertTrue(TvRemoteControl.isTvForeground())
    }
}
